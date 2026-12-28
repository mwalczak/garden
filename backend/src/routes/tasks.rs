use axum::{extract::State, http::StatusCode};
use chrono::{Days, NaiveDate};
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{equipment::check_money, trash};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{TaskKind, check_batch, double_option, lock_for_batch, not_archived, notes},
};

/// Care work: planned for `due_on`, done on `done_on`. It may concern an area, a section, every plant of a species, or
/// one plant; with none of these, the whole garden.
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
    /// A reminder to check how this occurrence of a pest or disease is going. Answer it with `POST …/checks`.
    pub occurrence_id: Option<Uuid>,
    /// A reminder of a preventive check of `plant_id`: whether this pest or disease is back.
    pub problem_id: Option<Uuid>,
    /// The tool it was or will be done with, or the one to be serviced. Once done, it belongs to the tool's history.
    pub equipment_id: Option<Uuid>,
    /// What it cost, such as a service of the tool.
    pub cost: Option<f64>,
    pub section_id: Option<Uuid>,
    /// The product it needs. The use of a product is written down as a treatment.
    pub product_id: Option<Uuid>,
}

fn check_repeat(days: Option<i32>) -> ApiResult<Option<i32>> {
    match days {
        Some(d) if !(1..=3650).contains(&d) => Err(ApiError::bad_request("repeat_days must be from 1 to 3650")),
        _ => Ok(days),
    }
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct TaskFilter {
    /// `true`: only tasks still to do. `false`: only done ones.
    pub open: Option<bool>,
    /// Only tasks done, or else due, on this day or later.
    pub from: Option<NaiveDate>,
    /// Only tasks done, or else due, on this day or earlier.
    pub to: Option<NaiveDate>,
    pub kind: Option<TaskKind>,
    pub area_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    /// Only tasks with this tool.
    pub equipment_id: Option<Uuid>,
    /// Only tasks for this section.
    pub section_id: Option<Uuid>,
}

/// List tasks, by the day they were done or are due.
#[utoipa::path(
    get, operation_id = "listTasks", path = "/v1/gardens/{garden_id}/tasks", tag = "calendar",
    params(("garden_id" = Uuid, Path), TaskFilter),
    responses((status = 200, body = Vec<Task>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<TaskFilter>,
) -> ApiResult<Json<Vec<Task>>> {
    let tasks = sqlx::query_as(concat!(
        "SELECT * FROM tasks WHERE garden_id = $1 AND ($2::bool IS NULL OR (done_on IS NULL) = $2)
               AND ($3::date IS NULL OR COALESCE(done_on, due_on) >= $3)
               AND ($4::date IS NULL OR COALESCE(done_on, due_on) <= $4)
               AND ($5::text IS NULL OR kind = $5) AND ($6::uuid IS NULL OR area_id = $6)
               AND ($7::uuid IS NULL OR species_id = $7) AND ($8::uuid IS NULL OR plant_id = $8)
               AND ($9::uuid IS NULL OR equipment_id = $9)
               AND ($10::uuid IS NULL OR section_id = $10) AND ",
        not_archived!(),
        " ORDER BY COALESCE(done_on, due_on), id"
    ))
    .bind(garden_id)
    .bind(filter.open)
    .bind(filter.from)
    .bind(filter.to)
    .bind(filter.kind)
    .bind(filter.area_id)
    .bind(filter.species_id)
    .bind(filter.plant_id)
    .bind(filter.equipment_id)
    .bind(filter.section_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(tasks))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateTask {
    /// A new UUID chosen by the caller. Sending the same task again then gives back the one already kept.
    pub id: Option<Uuid>,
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
    /// Makes it a reminder to check how this occurrence is going. Without an area, species or plant, the task concerns
    /// the plant of the occurrence.
    pub occurrence_id: Option<Uuid>,
    /// Makes it a reminder of a preventive check for this pest or disease.
    pub problem_id: Option<Uuid>,
    /// The tool it was or will be done with, or the one to be serviced.
    pub equipment_id: Option<Uuid>,
    /// Not copied to the next task when this one repeats.
    pub cost: Option<f64>,
    pub section_id: Option<Uuid>,
    /// The product it needs.
    pub product_id: Option<Uuid>,
}

/// Plan a task, or record one already done.
///
/// A repeating task recorded as done also plans the next one.
#[utoipa::path(
    post, operation_id = "createTask", path = "/v1/gardens/{garden_id}/tasks", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = CreateTask,
    responses((status = 201, body = Task), (status = 200, body = Task, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateTask>,
) -> ApiResult<(StatusCode, Json<Task>)> {
    if let Some(id) = body.id
        && let Some(task) = find(&state.db, garden_id, id).await?
    {
        return Ok((StatusCode::OK, Json(task)));
    }
    let mut tx = state.db.begin().await?;
    let task = insert(&mut tx, garden_id, body).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(task)))
}

async fn find(db: &PgPool, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Task>> {
    sqlx::query_as("SELECT * FROM tasks WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

pub async fn insert(db: &mut PgConnection, garden_id: Uuid, body: CreateTask) -> ApiResult<Task> {
    let task: Option<Task> = sqlx::query_as(
        "INSERT INTO tasks (id, garden_id, kind, notes, area_id, species_id, plant_id, due_on, done_on, repeat_days,
           occurrence_id, problem_id, equipment_id, cost, section_id, product_id)
         VALUES ($1, $2, $3, $4, $5, $6, CASE WHEN COALESCE($5, $6, $7, $15) IS NULL
           THEN (SELECT plant_id FROM occurrences WHERE garden_id = $2 AND id = $11) ELSE $7 END,
           $8, $9, $10, $11, $12, $13, $14, $15, $16) ON CONFLICT (id) DO NOTHING RETURNING *",
    )
    .bind(body.id.unwrap_or_else(Uuid::now_v7))
    .bind(garden_id)
    .bind(body.kind)
    .bind(notes(body.notes)?)
    .bind(body.area_id)
    .bind(body.species_id)
    .bind(body.plant_id)
    .bind(body.due_on)
    .bind(body.done_on)
    .bind(check_repeat(body.repeat_days)?)
    .bind(body.occurrence_id)
    .bind(body.problem_id)
    .bind(body.equipment_id)
    .bind(check_money("cost", body.cost)?)
    .bind(body.section_id)
    .bind(body.product_id)
    .fetch_optional(&mut *db)
    .await?;
    let task = task.ok_or_else(|| ApiError::conflict("this task id is taken"))?;
    if let Some(done_on) = task.done_on {
        plan_next(db, garden_id, &task, done_on).await?;
    }
    Ok(task)
}

/// Plans the task that follows a completed repeating one.
async fn plan_next(db: &mut PgConnection, garden_id: Uuid, task: &Task, done_on: NaiveDate) -> ApiResult<Option<Task>> {
    let Some(days) = task.repeat_days else { return Ok(None) };
    let due_on = done_on
        .checked_add_days(Days::new(days.unsigned_abs().into()))
        .ok_or_else(|| ApiError::bad_request("the date is out of range"))?;
    let next = sqlx::query_as(
        "INSERT INTO tasks (id, garden_id, kind, notes, area_id, species_id, plant_id, occurrence_id, problem_id,
           equipment_id, section_id, product_id, repeat_days, due_on, previous_id)
         SELECT $1, garden_id, kind, notes, area_id, species_id, plant_id, occurrence_id, problem_id, equipment_id,
           section_id, product_id, repeat_days, $4, id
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
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub area_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub species_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub equipment_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub cost: Option<Option<f64>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub section_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub product_id: Option<Option<Uuid>>,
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
    Ok(Json(change(&mut *state.db.acquire().await?, garden_id, id, body).await?))
}

async fn change(db: &mut PgConnection, garden_id: Uuid, id: Uuid, body: UpdateTask) -> ApiResult<Task> {
    sqlx::query_as(
        "UPDATE tasks SET kind = COALESCE($3, kind), due_on = COALESCE($4, due_on),
           notes = CASE WHEN $5 THEN $6 ELSE notes END,
           repeat_days = CASE WHEN $7 THEN $8 ELSE repeat_days END,
           area_id = CASE WHEN $9 THEN $10 ELSE area_id END,
           species_id = CASE WHEN $11 THEN $12 ELSE species_id END,
           plant_id = CASE WHEN $13 THEN $14 ELSE plant_id END,
           equipment_id = CASE WHEN $15 THEN $16 ELSE equipment_id END,
           cost = CASE WHEN $17 THEN $18 ELSE cost END,
           section_id = CASE WHEN $19 THEN $20 ELSE section_id END,
           product_id = CASE WHEN $21 THEN $22 ELSE product_id END, updated_at = now()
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
    .bind(body.area_id.is_some())
    .bind(body.area_id.flatten())
    .bind(body.species_id.is_some())
    .bind(body.species_id.flatten())
    .bind(body.plant_id.is_some())
    .bind(body.plant_id.flatten())
    .bind(body.equipment_id.is_some())
    .bind(body.equipment_id.flatten())
    .bind(body.cost.is_some())
    .bind(check_money("cost", body.cost.flatten())?)
    .bind(body.section_id.is_some())
    .bind(body.section_id.flatten())
    .bind(body.product_id.is_some())
    .bind(body.product_id.flatten())
    .fetch_optional(db)
    .await?
    .ok_or_else(|| ApiError::not_found("task"))
}

/// Delete a task. Its photos of plants stay with the plants, and the others go with it.
///
/// Deleting an open repeating task ends the series.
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
    let mut tx = state.db.begin().await?;
    remove(&mut tx, garden_id, id).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Its photos go to the trash, but for those of plants.
async fn remove(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    sqlx::query("UPDATE photos SET task_id = NULL WHERE garden_id = $1 AND task_id = $2 AND species_id IS NOT NULL")
        .bind(garden_id)
        .bind(id)
        .execute(&mut *db)
        .await?;
    let photos: Vec<Uuid> = sqlx::query_scalar("SELECT id FROM photos WHERE garden_id = $1 AND task_id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_all(&mut *db)
        .await?;
    trash::put_photos(&mut *db, garden_id, &photos).await?;
    let deleted =
        sqlx::query("DELETE FROM tasks WHERE garden_id = $1 AND id = $2").bind(garden_id).bind(id).execute(db).await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("task"));
    }
    Ok(())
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
    let completed = finish(&mut tx, garden_id, id, body.done_on).await?;
    tx.commit().await?;
    Ok(Json(completed))
}

pub async fn finish(db: &mut PgConnection, garden_id: Uuid, id: Uuid, done_on: NaiveDate) -> ApiResult<Completed> {
    let task: Option<Task> = sqlx::query_as(
        "UPDATE tasks SET done_on = $3, updated_at = now()
         WHERE garden_id = $1 AND id = $2 AND done_on IS NULL RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(done_on)
    .fetch_optional(&mut *db)
    .await?;
    let Some(task) = task else {
        let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM tasks WHERE garden_id = $1 AND id = $2)")
            .bind(garden_id)
            .bind(id)
            .fetch_one(db)
            .await?;
        return Err(if exists { ApiError::conflict("the task is already done") } else { ApiError::not_found("task") });
    };
    let next = plan_next(db, garden_id, &task, done_on).await?;
    Ok(Completed { task, next })
}

/// Mark a done task as not done.
///
/// The next task planned from it is removed, unless that one is done too or has photos.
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
    sqlx::query(
        "DELETE FROM tasks WHERE garden_id = $1 AND previous_id = $2 AND done_on IS NULL
           AND NOT EXISTS (SELECT 1 FROM photos WHERE task_id = tasks.id)",
    )
    .bind(garden_id)
    .bind(id)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(Json(task))
}

#[derive(Deserialize, ToSchema)]
pub struct TaskBatch {
    /// Tasks to delete. Done first.
    #[serde(default)]
    pub delete: Vec<Uuid>,
    #[serde(default)]
    pub update: Vec<TaskChange>,
    /// Tasks to mark as done, after the changes above.
    #[serde(default)]
    pub complete: Vec<TaskDone>,
    /// Tasks to plan or record. Done last.
    #[serde(default)]
    pub create: Vec<CreateTask>,
}

#[derive(Deserialize, ToSchema)]
pub struct TaskChange {
    pub id: Uuid,
    #[serde(flatten)]
    pub change: UpdateTask,
}

#[derive(Deserialize, ToSchema)]
pub struct TaskDone {
    pub id: Uuid,
    /// The day the work was done, in the user's time zone.
    pub done_on: NaiveDate,
}

/// The records after the changes, in the order they were sent.
#[derive(Serialize, ToSchema)]
pub struct TaskBatchResult {
    pub updated: Vec<Task>,
    pub completed: Vec<Completed>,
    pub created: Vec<Task>,
}

/// Plan, change, complete and delete many tasks at once.
///
/// At most 1000 items. All of it is done, or nothing: an error says which item is wrong, e.g. `complete[3]: the task
/// is already done`.
#[utoipa::path(
    post, operation_id = "batchTasks", path = "/v1/gardens/{garden_id}/tasks/batch", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = TaskBatch,
    responses((status = 200, body = TaskBatchResult), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody), (status = 409, body = ErrorBody, description = "A task is already done"))
)]
pub async fn batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<TaskBatch>,
) -> ApiResult<Json<TaskBatchResult>> {
    check_batch(&[body.delete.len(), body.update.len(), body.complete.len(), body.create.len()])?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    for (i, id) in body.delete.into_iter().enumerate() {
        remove(&mut tx, garden_id, id).await.map_err(|e| e.at("delete", i))?;
    }
    let mut updated = Vec::with_capacity(body.update.len());
    for (i, item) in body.update.into_iter().enumerate() {
        updated.push(change(&mut tx, garden_id, item.id, item.change).await.map_err(|e| e.at("update", i))?);
    }
    let mut completed = Vec::with_capacity(body.complete.len());
    for (i, item) in body.complete.into_iter().enumerate() {
        completed.push(finish(&mut tx, garden_id, item.id, item.done_on).await.map_err(|e| e.at("complete", i))?);
    }
    let mut created = Vec::with_capacity(body.create.len());
    for (i, item) in body.create.into_iter().enumerate() {
        created.push(insert(&mut tx, garden_id, item).await.map_err(|e| e.at("create", i))?);
    }
    tx.commit().await?;
    Ok(Json(TaskBatchResult { updated, completed, created }))
}
