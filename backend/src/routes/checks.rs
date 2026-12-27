use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{
    occurrences::{follow_checks, species_of_plant},
    tasks,
};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{CheckResult, Severity, check_room, delete_from, double_option, notes},
};

/// A look at a plant. With an `occurrence_id` it says how that one is going; without, it is a preventive check whether
/// the `problem_id` of past seasons is back. Its pictures are the photos with its `check_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Check {
    pub id: Uuid,
    pub occurrence_id: Option<Uuid>,
    /// Only for a preventive check, like `plant_id` and `problem_id`.
    pub species_id: Option<Uuid>,
    /// `null` once the plant is taken off the plan.
    pub plant_id: Option<Uuid>,
    pub problem_id: Option<Uuid>,
    pub checked_on: NaiveDate,
    pub result: CheckResult,
    pub severity: Option<Severity>,
    pub notes: Option<String>,
}

#[derive(Default, Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct CheckFilter {
    pub plant_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub problem_id: Option<Uuid>,
}

/// List preventive checks, oldest first. The checks of an occurrence come with it.
#[utoipa::path(
    get, operation_id = "listPreventiveChecks", path = "/v1/gardens/{garden_id}/checks", tag = "health",
    params(("garden_id" = Uuid, Path), CheckFilter),
    responses((status = 200, body = Vec<Check>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<CheckFilter>,
) -> ApiResult<Json<Vec<Check>>> {
    Ok(Json(load_preventive(&mut *state.db.acquire().await?, garden_id, filter).await?))
}

pub async fn load_preventive(db: &mut PgConnection, garden_id: Uuid, filter: CheckFilter) -> sqlx::Result<Vec<Check>> {
    sqlx::query_as(
        "SELECT * FROM checks WHERE garden_id = $1 AND occurrence_id IS NULL AND ($2::uuid IS NULL OR plant_id = $2)
           AND ($3::uuid IS NULL OR species_id = $3) AND ($4::uuid IS NULL OR problem_id = $4)
         ORDER BY checked_on, created_at, id",
    )
    .bind(garden_id)
    .bind(filter.plant_id)
    .bind(filter.species_id)
    .bind(filter.problem_id)
    .fetch_all(db)
    .await
}

fn check_result(result: CheckResult, preventive: bool) -> ApiResult<()> {
    if result.is_preventive() == preventive {
        return Ok(());
    }
    Err(ApiError::bad_request(if preventive {
        "the result of a preventive check is `no_symptoms` or `symptoms`"
    } else {
        "the result of a check of an occurrence is `improved`, `unchanged`, `worse` or `resolved`"
    }))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateCheck {
    /// The occurrence that was looked at. Leave it out for a preventive check.
    pub occurrence_id: Option<Uuid>,
    /// Only for a preventive check, together with `problem_id`.
    pub plant_id: Option<Uuid>,
    pub problem_id: Option<Uuid>,
    /// The day of the check, in the user's time zone.
    pub checked_on: NaiveDate,
    /// `improved`, `unchanged`, `worse` or `resolved` for an occurrence; `no_symptoms` or `symptoms` for a preventive
    /// check.
    pub result: CheckResult,
    pub severity: Option<Severity>,
    pub notes: Option<String>,
    /// The reminder this check answers: an open task, which is marked as done.
    pub task_id: Option<Uuid>,
}

/// Record a check that was done.
///
/// When a preventive check finds symptoms, record a new occurrence too.
#[utoipa::path(
    post, operation_id = "createCheck", path = "/v1/gardens/{garden_id}/checks", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateCheck,
    responses((status = 201, body = Check), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The task is already done, or too many checks"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateCheck>,
) -> ApiResult<(StatusCode, Json<Check>)> {
    check_result(body.result, body.occurrence_id.is_none())?;
    let mut tx = state.db.begin().await?;
    check_room(&mut tx, garden_id, "checks").await?;
    let species_id = match (body.occurrence_id, body.plant_id, body.problem_id) {
        (Some(_), None, None) => None,
        (None, Some(plant), Some(_)) => Some(species_of_plant(&mut tx, garden_id, plant).await?),
        _ => return Err(ApiError::bad_request("give an occurrence_id, or else both plant_id and problem_id")),
    };
    let check: Check = sqlx::query_as(
        "INSERT INTO checks (id, garden_id, occurrence_id, species_id, plant_id, problem_id, checked_on, result, severity, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.occurrence_id)
    .bind(species_id)
    .bind(body.plant_id)
    .bind(body.problem_id)
    .bind(body.checked_on)
    .bind(body.result)
    .bind(body.severity)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *tx)
    .await?;
    if let Some(occurrence) = body.occurrence_id {
        follow_checks(&mut tx, garden_id, occurrence, Some(check.id)).await?;
    }
    if let Some(task) = body.task_id {
        tasks::finish(&mut tx, garden_id, task, body.checked_on).await?;
    }
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(check)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateCheck {
    pub checked_on: Option<NaiveDate>,
    pub result: Option<CheckResult>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Severity>)]
    pub severity: Option<Option<Severity>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a check.
#[utoipa::path(
    patch, operation_id = "updateCheck", path = "/v1/gardens/{garden_id}/checks/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateCheck,
    responses((status = 200, body = Check), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateCheck>,
) -> ApiResult<Json<Check>> {
    let mut tx = state.db.begin().await?;
    let check: Check = sqlx::query_as(
        "UPDATE checks SET checked_on = COALESCE($3, checked_on), severity = CASE WHEN $4 THEN $5 ELSE severity END,
           notes = CASE WHEN $6 THEN $7 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.checked_on)
    .bind(body.severity.is_some())
    .bind(body.severity.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::not_found("check"))?;
    let result = body.result.unwrap_or(check.result);
    check_result(result, check.occurrence_id.is_none())?;
    sqlx::query("UPDATE checks SET result = $2 WHERE id = $1").bind(id).bind(result).execute(&mut *tx).await?;
    if let Some(occurrence) = check.occurrence_id {
        follow_checks(&mut tx, garden_id, occurrence, Some(id)).await?;
    }
    tx.commit().await?;
    Ok(Json(Check { result, ..check }))
}

/// Delete a check recorded by mistake. Its photos stay with the plant.
#[utoipa::path(
    delete, operation_id = "deleteCheck", path = "/v1/gardens/{garden_id}/checks/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    // The one that said it is over.
    let closing: Option<Uuid> = sqlx::query_scalar(
        "SELECT occurrence_id FROM checks WHERE garden_id = $1 AND id = $2 AND occurrence_id IS NOT NULL AND result = 'resolved'",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_optional(&mut *tx)
    .await?;
    delete_from(&mut tx, "checks", "check", garden_id, id).await?;
    if let Some(occurrence) = closing {
        follow_checks(&mut tx, garden_id, occurrence, None).await?;
    }
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
