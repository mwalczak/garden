use std::collections::HashMap;

use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{checks::Check, treatments::Treatment};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{CheckResult, Diagnosis, Severity, check_room, delete_from, double_option, optional},
};

/// A problem seen on one plant, with everything that was done about it. The same problem can occur many times, on
/// different plants and in different seasons. Its pictures are the photos with its `occurrence_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Occurrence {
    pub id: Uuid,
    /// The plant's species.
    pub species_id: Uuid,
    /// `null` once the plant is taken off the plan.
    pub plant_id: Option<Uuid>,
    /// `null` exactly when `diagnosis` is `undetermined`.
    pub problem_id: Option<Uuid>,
    pub diagnosis: Diagnosis,
    pub noticed_on: NaiveDate,
    pub symptoms: Option<String>,
    /// As first seen; later ones are in the checks.
    pub severity: Option<Severity>,
    /// The day of the last check, when it showed that the problem is gone.
    #[sqlx(skip)]
    pub resolved_on: Option<NaiveDate>,
    /// What was really done, oldest first.
    #[sqlx(skip)]
    pub treatments: Vec<Treatment>,
    /// How it went, oldest first.
    #[sqlx(skip)]
    pub checks: Vec<Check>,
}

#[derive(Default, Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct OccurrenceFilter {
    pub plant_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub problem_id: Option<Uuid>,
    /// Only those treated with this product.
    pub product_id: Option<Uuid>,
    pub diagnosis: Option<Diagnosis>,
    /// Only those noticed on this day or later, e.g. the first day of a season.
    pub from: Option<NaiveDate>,
    /// Only those noticed on this day or earlier.
    pub to: Option<NaiveDate>,
    /// `true`: only those not resolved yet. `false`: only resolved ones.
    pub open: Option<bool>,
}

/// List occurrences of pests and diseases, oldest first.
#[utoipa::path(
    get, operation_id = "listOccurrences", path = "/v1/gardens/{garden_id}/occurrences", tag = "health",
    params(("garden_id" = Uuid, Path), OccurrenceFilter),
    responses((status = 200, body = Vec<Occurrence>), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<OccurrenceFilter>,
) -> ApiResult<Json<Vec<Occurrence>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, filter).await?))
}

pub async fn load(db: &mut PgConnection, garden_id: Uuid, filter: OccurrenceFilter) -> sqlx::Result<Vec<Occurrence>> {
    let mut found: Vec<Occurrence> = sqlx::query_as(
        "SELECT * FROM occurrences o WHERE garden_id = $1 AND ($2::uuid IS NULL OR plant_id = $2)
           AND ($3::uuid IS NULL OR species_id = $3) AND ($4::uuid IS NULL OR problem_id = $4)
           AND ($5::uuid IS NULL OR EXISTS (SELECT 1 FROM treatments t WHERE t.occurrence_id = o.id AND t.product_id = $5))
           AND ($6::text IS NULL OR diagnosis = $6) AND ($7::date IS NULL OR noticed_on >= $7)
           AND ($8::date IS NULL OR noticed_on <= $8) ORDER BY noticed_on, created_at, id",
    )
    .bind(garden_id)
    .bind(filter.plant_id)
    .bind(filter.species_id)
    .bind(filter.problem_id)
    .bind(filter.product_id)
    .bind(filter.diagnosis)
    .bind(filter.from)
    .bind(filter.to)
    .fetch_all(&mut *db)
    .await?;
    add_details(db, garden_id, &mut found).await?;
    if let Some(open) = filter.open {
        found.retain(|o| o.resolved_on.is_none() == open);
    }
    Ok(found)
}

async fn add_details(db: &mut PgConnection, garden_id: Uuid, occurrences: &mut [Occurrence]) -> sqlx::Result<()> {
    let ids: Vec<Uuid> = occurrences.iter().map(|o| o.id).collect();
    let treatments: Vec<Treatment> = sqlx::query_as(
        "SELECT * FROM treatments WHERE garden_id = $1 AND occurrence_id = ANY($2) ORDER BY done_on, created_at, id",
    )
    .bind(garden_id)
    .bind(&ids)
    .fetch_all(&mut *db)
    .await?;
    let checks: Vec<Check> = sqlx::query_as(
        "SELECT * FROM checks WHERE garden_id = $1 AND occurrence_id = ANY($2) ORDER BY checked_on, created_at, id",
    )
    .bind(garden_id)
    .bind(&ids)
    .fetch_all(db)
    .await?;
    let mut by_id: HashMap<Uuid, &mut Occurrence> = occurrences.iter_mut().map(|o| (o.id, o)).collect();
    for treatment in treatments {
        if let Some(o) = by_id.get_mut(&treatment.occurrence_id) {
            o.treatments.push(treatment);
        }
    }
    for check in checks {
        if let Some(o) = check.occurrence_id.and_then(|id| by_id.get_mut(&id)) {
            // The last one counts.
            o.resolved_on = (check.result == CheckResult::Resolved).then_some(check.checked_on);
            o.checks.push(check);
        }
    }
    Ok(())
}

/// One occurrence.
#[utoipa::path(
    get, operation_id = "getOccurrence", path = "/v1/gardens/{garden_id}/occurrences/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 200, body = Occurrence), (status = 404, body = ErrorBody))
)]
pub async fn get(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<Json<Occurrence>> {
    Ok(Json(find(&mut *state.db.acquire().await?, garden_id, id).await?))
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<Occurrence> {
    let mut occurrence: Occurrence = sqlx::query_as("SELECT * FROM occurrences WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(&mut *db)
        .await?
        .ok_or_else(|| ApiError::not_found("occurrence"))?;
    add_details(db, garden_id, std::slice::from_mut(&mut occurrence)).await?;
    Ok(occurrence)
}

/// The species of a plant on the plan.
pub async fn species_of_plant(db: &mut PgConnection, garden_id: Uuid, plant_id: Uuid) -> ApiResult<Uuid> {
    sqlx::query_scalar("SELECT species_id FROM plants WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(plant_id)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::not_found("plant"))
}

fn check_diagnosis(diagnosis: Diagnosis, problem_id: Option<Uuid>) -> ApiResult<()> {
    match (diagnosis, problem_id) {
        (Diagnosis::Undetermined, Some(_)) => {
            Err(ApiError::bad_request("an undetermined diagnosis has no problem_id; use `suspected`"))
        }
        (Diagnosis::Suspected | Diagnosis::Confirmed, None) => {
            Err(ApiError::bad_request("a suspected or confirmed diagnosis needs a problem_id"))
        }
        _ => Ok(()),
    }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateOccurrence {
    /// The plant on the plan it was seen on.
    pub plant_id: Uuid,
    /// From the garden's list of problems. Leave it out when nobody knows yet what it is.
    pub problem_id: Option<Uuid>,
    /// `undetermined` without a `problem_id`, otherwise `suspected` or `confirmed`.
    pub diagnosis: Diagnosis,
    /// The day it was noticed, in the user's time zone.
    pub noticed_on: NaiveDate,
    pub symptoms: Option<String>,
    pub severity: Option<Severity>,
}

/// Record a problem seen on a plant.
#[utoipa::path(
    post, operation_id = "createOccurrence", path = "/v1/gardens/{garden_id}/occurrences", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateOccurrence,
    responses((status = 201, body = Occurrence), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many occurrences"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateOccurrence>,
) -> ApiResult<(StatusCode, Json<Occurrence>)> {
    check_diagnosis(body.diagnosis, body.problem_id)?;
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "occurrences").await?;
    let species_id = species_of_plant(&mut db, garden_id, body.plant_id).await?;
    let occurrence = sqlx::query_as(
        "INSERT INTO occurrences (id, garden_id, species_id, plant_id, problem_id, diagnosis, noticed_on, symptoms, severity)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(species_id)
    .bind(body.plant_id)
    .bind(body.problem_id)
    .bind(body.diagnosis)
    .bind(body.noticed_on)
    .bind(optional("symptoms", body.symptoms, 4000)?)
    .bind(body.severity)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(occurrence)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateOccurrence {
    /// Moves it to another plant, together with its photos.
    pub plant_id: Option<Uuid>,
    /// Corrects the diagnosis. `null` together with `"diagnosis": "undetermined"`.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub problem_id: Option<Option<Uuid>>,
    pub diagnosis: Option<Diagnosis>,
    pub noticed_on: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub symptoms: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Severity>)]
    pub severity: Option<Option<Severity>>,
}

/// Change an occurrence, e.g. correct its diagnosis.
#[utoipa::path(
    patch, operation_id = "updateOccurrence", path = "/v1/gardens/{garden_id}/occurrences/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateOccurrence,
    responses((status = 200, body = Occurrence), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateOccurrence>,
) -> ApiResult<Json<Occurrence>> {
    let mut tx = state.db.begin().await?;
    let (diagnosis, problem_id): (Diagnosis, Option<Uuid>) =
        sqlx::query_as("SELECT diagnosis, problem_id FROM occurrences WHERE garden_id = $1 AND id = $2 FOR UPDATE")
            .bind(garden_id)
            .bind(id)
            .fetch_optional(&mut *tx)
            .await?
            .ok_or_else(|| ApiError::not_found("occurrence"))?;
    let diagnosis = body.diagnosis.unwrap_or(diagnosis);
    let problem_id = body.problem_id.unwrap_or(problem_id);
    check_diagnosis(diagnosis, problem_id)?;
    let species_id = match body.plant_id {
        Some(plant) => Some(species_of_plant(&mut tx, garden_id, plant).await?),
        None => None,
    };
    sqlx::query(
        "UPDATE occurrences SET plant_id = COALESCE($3, plant_id), species_id = COALESCE($4, species_id),
           problem_id = $5, diagnosis = $6, noticed_on = COALESCE($7, noticed_on),
           symptoms = CASE WHEN $8 THEN $9 ELSE symptoms END,
           severity = CASE WHEN $10 THEN $11 ELSE severity END, updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.plant_id)
    .bind(species_id)
    .bind(problem_id)
    .bind(diagnosis)
    .bind(body.noticed_on)
    .bind(body.symptoms.is_some())
    .bind(optional("symptoms", body.symptoms.flatten(), 4000)?)
    .bind(body.severity.is_some())
    .bind(body.severity.flatten())
    .execute(&mut *tx)
    .await?;
    if species_id.is_some() {
        sqlx::query("UPDATE photos SET plant_id = $3, species_id = $4 WHERE garden_id = $1 AND occurrence_id = $2")
            .bind(garden_id)
            .bind(id)
            .bind(body.plant_id)
            .bind(species_id)
            .execute(&mut *tx)
            .await?;
        sqlx::query(
            "UPDATE tasks SET plant_id = $3 WHERE garden_id = $1 AND occurrence_id = $2 AND plant_id IS NOT NULL",
        )
        .bind(garden_id)
        .bind(id)
        .bind(body.plant_id)
        .execute(&mut *tx)
        .await?;
    }
    let occurrence = find(&mut tx, garden_id, id).await?;
    tx.commit().await?;
    Ok(Json(occurrence))
}

/// Delete an occurrence with its treatments, checks and open reminders. Its photos stay with the plant.
#[utoipa::path(
    delete, operation_id = "deleteOccurrence", path = "/v1/gardens/{garden_id}/occurrences/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    sqlx::query(
        "DELETE FROM tasks WHERE garden_id = $1 AND occurrence_id = $2 AND done_on IS NULL
           AND NOT EXISTS (SELECT 1 FROM photos WHERE task_id = tasks.id)",
    )
    .bind(garden_id)
    .bind(id)
    .execute(&mut *tx)
    .await?;
    delete_from(&mut tx, "occurrences", "occurrence", garden_id, id).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
