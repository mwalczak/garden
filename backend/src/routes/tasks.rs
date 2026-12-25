use axum::{extract::State, http::StatusCode};
use chrono::{Days, NaiveDate};
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{TaskKind, double_option, notes},
};

/// Care work: planned for `due_on`, done on `done_on`. It may concern an area, every plant of a species, or one
/// plant; with none of these, the whole garden.
#[derive(Clone, Serialize, ToSchema, sqlx::FromRow)]
pub struct Task {
    pub id: Uuid,
    pub kind: TaskKind,
    pub notes: Option<String>,
    pub area_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    pub due_on: NaiveDate,
    pub done_on: Option<NaiveDate>,
    /// Completing the task plans the next one this many days later.
    pub repeat_days: Option<i32>,
}

fn check_repeat(days: Option<i32>) -> ApiResult<Option<i32>> {
    match days {
        Some(d) if !(1..=3650).contains(&d) => Err(ApiError::bad_request("repeat_days must be from 1 to 3650")),
        _ => Ok(days),
    }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateTask {
    pub kind: TaskKind,
    pub notes: Option<String>,
    pub area_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    pub due_on: NaiveDate,
    /// Set it to record work that is already done.
    pub done_on: Option<NaiveDate>,
    /// 1 to 3650.
    pub repeat_days: Option<i32>,
}

/// Plan a task, or record one already done.
///
/// A repeating task recorded as done also plans the next one.
#[utoipa::path(
    post, operation_id = "createTask", path = "/v1/gardens/{garden_id}/tasks", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = CreateTask,
    responses((status = 201, body = Task), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateTask>,
) -> ApiResult<(StatusCode, Json<Task>)> {
    let mut tx = state.db.begin().await?;
    let task: Task = sqlx::query_as(
        "INSERT INTO tasks (id, garden_id, kind, notes, area_id, species_id, plant_id, due_on, done_on, repeat_days)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.kind)
    .bind(notes(body.notes)?)
    .bind(body.area_id)
    .bind(body.species_id)
    .bind(body.plant_id)
    .bind(body.due_on)
    .bind(body.done_on)
    .bind(check_repeat(body.repeat_days)?)
    .fetch_one(&mut *tx)
    .await?;
    if let Some(done_on) = task.done_on {
        plan_next(&mut tx, garden_id, &task, done_on).await?;
    }
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(task)))
}

/// Plans the task that follows a completed repeating one.
async fn plan_next(
    db: &mut sqlx::PgConnection,
    garden_id: Uuid,
    task: &Task,
    done_on: NaiveDate,
) -> ApiResult<Option<Task>> {
    let Some(days) = task.repeat_days else { return Ok(None) };
    let due_on = done_on
        .checked_add_days(Days::new(days.unsigned_abs().into()))
        .ok_or_else(|| ApiError::bad_request("the date is out of range"))?;
    let next = sqlx::query_as(
        "INSERT INTO tasks (id, garden_id, kind, notes, area_id, species_id, plant_id, repeat_days, due_on, previous_id)
         SELECT $1, garden_id, kind, notes, area_id, species_id, plant_id, repeat_days, $4, id
         FROM tasks WHERE garden_id = $2 AND id = $3 RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(task.id)
    .bind(due_on)
    .fetch_one(db)
    .await?;
    Ok(Some(next))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateTask {
    pub kind: Option<TaskKind>,
    pub due_on: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// `null` stops the repeating.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub repeat_days: Option<Option<i32>>,
}

/// Change a task.
#[utoipa::path(
    patch, operation_id = "updateTask", path = "/v1/gardens/{garden_id}/tasks/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateTask,
    responses((status = 200, body = Task), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateTask>,
) -> ApiResult<Json<Task>> {
    sqlx::query_as(
        "UPDATE tasks SET kind = COALESCE($3, kind), due_on = COALESCE($4, due_on),
           notes = CASE WHEN $5 THEN $6 ELSE notes END,
           repeat_days = CASE WHEN $7 THEN $8 ELSE repeat_days END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.kind)
    .bind(body.due_on)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(body.repeat_days.is_some())
    .bind(check_repeat(body.repeat_days.flatten())?)
    .fetch_optional(&state.db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("task"))
}

/// Delete a task. Deleting an open repeating task ends the series.
#[utoipa::path(
    delete, operation_id = "deleteTask", path = "/v1/gardens/{garden_id}/tasks/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let deleted = sqlx::query("DELETE FROM tasks WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(&state.db)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("task"));
    }
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct CompleteTask {
    /// The day the work was done, in the user's time zone.
    pub done_on: NaiveDate,
}

#[derive(Serialize, ToSchema)]
pub struct Completed {
    pub task: Task,
    /// The next task, when this one repeats.
    pub next: Option<Task>,
}

/// Mark a task as done.
///
/// For a repeating task, this also plans the next one, `repeat_days` after `done_on`.
#[utoipa::path(
    post, operation_id = "completeTask", path = "/v1/gardens/{garden_id}/tasks/{id}/complete", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = CompleteTask,
    responses((status = 200, body = Completed), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Already done"))
)]
pub async fn complete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<CompleteTask>,
) -> ApiResult<Json<Completed>> {
    let mut tx = state.db.begin().await?;
    let task: Option<Task> = sqlx::query_as(
        "UPDATE tasks SET done_on = $3, updated_at = now()
         WHERE garden_id = $1 AND id = $2 AND done_on IS NULL RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.done_on)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(task) = task else {
        let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM tasks WHERE garden_id = $1 AND id = $2)")
            .bind(garden_id)
            .bind(id)
            .fetch_one(&mut *tx)
            .await?;
        return Err(if exists { ApiError::conflict("the task is already done") } else { ApiError::not_found("task") });
    };
    let next = plan_next(&mut tx, garden_id, &task, body.done_on).await?;
    tx.commit().await?;
    Ok(Json(Completed { task, next }))
}

/// Mark a done task as not done.
///
/// The next task planned from it is removed, unless that one is done too.
#[utoipa::path(
    post, operation_id = "reopenTask", path = "/v1/gardens/{garden_id}/tasks/{id}/reopen", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 200, body = Task), (status = 404, body = ErrorBody))
)]
pub async fn reopen(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<Json<Task>> {
    let mut tx = state.db.begin().await?;
    let task = sqlx::query_as(
        "UPDATE tasks SET done_on = NULL, updated_at = now() WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::not_found("task"))?;
    sqlx::query("DELETE FROM tasks WHERE garden_id = $1 AND previous_id = $2 AND done_on IS NULL")
        .bind(garden_id)
        .bind(id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(Json(task))
}
