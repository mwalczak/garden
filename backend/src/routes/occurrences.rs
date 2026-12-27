use std::collections::HashMap;

use axum::{extract::State, http::StatusCode};
use chrono::{Datelike, NaiveDate};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{checks::Check, season_notes::check_year, sections, treatments::Treatment};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{CheckResult, Diagnosis, OccurrenceStatus, Severity, check_room, delete_from, double_option, optional},
};

/// A problem seen on one plant or in a whole section, with everything that was done about it. The same problem can occur
/// many times, on different plants and in different seasons. Its pictures are the photos with its `occurrence_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Occurrence {
    pub id: Uuid,
    /// The plant's species. `null` for a problem of a section.
    pub species_id: Option<Uuid>,
    /// `null` once the plant is taken off the plan.
    pub plant_id: Option<Uuid>,
    /// The section it was seen in, instead of a plant. `null` also once that section is deleted.
    pub section_id: Option<Uuid>,
    /// `null` exactly when `diagnosis` is `undetermined`.
    pub problem_id: Option<Uuid>,
    pub diagnosis: Diagnosis,
    /// `null` when nobody knows the day; then `noticed_year` and `noticed_month` say as much as is known.
    pub noticed_on: Option<NaiveDate>,
    pub noticed_year: Option<i32>,
    pub noticed_month: Option<i32>,
    pub status: OccurrenceStatus,
    pub symptoms: Option<String>,
    /// As first seen; later ones are in the checks.
    pub severity: Option<Severity>,
    /// For a resolved one: the day of the last check, when that is what showed it.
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
    /// Those of the whole section, not of plants in it.
    pub section_id: Option<Uuid>,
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

/// The first day it can be of: an unknown day is the first of its month or year.
const NOTICED: &str = "COALESCE(noticed_on, make_date(noticed_year, COALESCE(noticed_month, 1), 1))";

/// List occurrences of pests and diseases, oldest first; those of an unknown date before others.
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
    let mut found: Vec<Occurrence> = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "SELECT * FROM occurrences o WHERE garden_id = $1 AND ($2::uuid IS NULL OR plant_id = $2)
           AND ($3::uuid IS NULL OR species_id = $3) AND ($4::uuid IS NULL OR problem_id = $4)
           AND ($5::uuid IS NULL OR EXISTS (SELECT 1 FROM treatments t WHERE t.occurrence_id = o.id AND t.product_id = $5))
           AND ($6::text IS NULL OR diagnosis = $6) AND ($7::date IS NULL OR {NOTICED} >= $7)
           AND ($8::date IS NULL OR {NOTICED} <= $8) AND ($9::uuid IS NULL OR section_id = $9)
         ORDER BY {NOTICED} NULLS FIRST, created_at, id",
    )))
    .bind(garden_id)
    .bind(filter.plant_id)
    .bind(filter.species_id)
    .bind(filter.problem_id)
    .bind(filter.product_id)
    .bind(filter.diagnosis)
    .bind(filter.from)
    .bind(filter.to)
    .bind(filter.section_id)
    .fetch_all(&mut *db)
    .await?;
    add_details(db, garden_id, &mut found).await?;
    if let Some(open) = filter.open {
        found.retain(|o| (o.status != OccurrenceStatus::Resolved) == open);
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
        if let Some(o) = treatment.occurrence_id.and_then(|id| by_id.get_mut(&id)) {
            o.treatments.push(treatment);
        }
    }
    for check in checks {
        if let Some(o) = check.occurrence_id.and_then(|id| by_id.get_mut(&id)) {
            // The last one counts.
            o.resolved_on = (o.status == OccurrenceStatus::Resolved && check.result == CheckResult::Resolved)
                .then_some(check.checked_on);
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

/// Makes the status follow the checks: after a change of `check`, when it is the last one, or after one is deleted.
pub async fn follow_checks(db: &mut PgConnection, garden_id: Uuid, id: Uuid, check: Option<Uuid>) -> sqlx::Result<()> {
    let last: Option<(Uuid, CheckResult)> = sqlx::query_as(
        "SELECT id, result FROM checks WHERE garden_id = $1 AND occurrence_id = $2
         ORDER BY checked_on DESC, created_at DESC, id DESC LIMIT 1",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_optional(&mut *db)
    .await?;
    if check.is_some() && check != last.map(|(last, _)| last) {
        return Ok(());
    }
    let over = last.is_some_and(|(_, result)| result == CheckResult::Resolved);
    sqlx::query(
        "UPDATE occurrences SET status = CASE WHEN $3 THEN 'resolved' WHEN status = 'resolved' THEN 'active' ELSE status END
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(over)
    .execute(db)
    .await?;
    Ok(())
}

/// When a problem was noticed: a day, or only a year with or without the month, or nothing.
fn check_noticed(day: Option<NaiveDate>, year: Option<i32>, month: Option<i32>) -> ApiResult<()> {
    if day.is_some() && (year.is_some() || month.is_some()) {
        return Err(ApiError::bad_request("give noticed_on, or else noticed_year and noticed_month"));
    }
    if month.is_some_and(|m| !(1..=12).contains(&m)) {
        return Err(ApiError::bad_request("noticed_month must be from 1 to 12"));
    }
    if month.is_some() && year.is_none() {
        return Err(ApiError::bad_request("noticed_month needs a noticed_year"));
    }
    year.or(day.map(|d| d.year())).map(check_year).transpose()?;
    Ok(())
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
    /// A new UUID chosen by the caller. Sending the same occurrence again then gives back the one already kept.
    pub id: Option<Uuid>,
    /// The plant on the plan it was seen on.
    pub plant_id: Option<Uuid>,
    /// The section it was seen in, instead of a plant.
    pub section_id: Option<Uuid>,
    /// From the garden's list of problems. Leave it out when nobody knows yet what it is.
    pub problem_id: Option<Uuid>,
    /// `undetermined` without a `problem_id`, otherwise `suspected` or `confirmed`.
    pub diagnosis: Diagnosis,
    /// The day it was noticed, in the user's time zone. Never make one up: when only the year or the month is known, give
    /// `noticed_year` and `noticed_month` instead, and when nothing is, none of them.
    pub noticed_on: Option<NaiveDate>,
    pub noticed_year: Option<i32>,
    /// Only with `noticed_year`.
    pub noticed_month: Option<i32>,
    /// `active` when left out.
    pub status: Option<OccurrenceStatus>,
    pub symptoms: Option<String>,
    pub severity: Option<Severity>,
}

/// Record a problem seen on a plant or in a section.
#[utoipa::path(
    post, operation_id = "createOccurrence", path = "/v1/gardens/{garden_id}/occurrences", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateOccurrence,
    responses((status = 201, body = Occurrence),
              (status = 200, body = Occurrence, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many occurrences"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateOccurrence>,
) -> ApiResult<(StatusCode, Json<Occurrence>)> {
    check_diagnosis(body.diagnosis, body.problem_id)?;
    check_noticed(body.noticed_on, body.noticed_year, body.noticed_month)?;
    let mut db = state.db.acquire().await?;
    if let Some(id) = body.id {
        match find(&mut db, garden_id, id).await {
            Ok(occurrence) => return Ok((StatusCode::OK, Json(occurrence))),
            Err(ApiError::NotFound(_)) => {}
            Err(e) => return Err(e),
        }
    }
    check_room(&mut db, garden_id, "occurrences").await?;
    let species_id = match (body.plant_id, body.section_id) {
        (Some(plant), None) => Some(species_of_plant(&mut db, garden_id, plant).await?),
        (None, Some(section)) => {
            sections::check(&mut db, garden_id, section).await?;
            None
        }
        _ => return Err(ApiError::bad_request("give a plant_id or a section_id")),
    };
    let occurrence = sqlx::query_as(
        "INSERT INTO occurrences (id, garden_id, species_id, plant_id, problem_id, diagnosis, noticed_on, symptoms, severity,
           section_id, noticed_year, noticed_month, status)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13) ON CONFLICT (id) DO NOTHING RETURNING *",
    )
    .bind(body.id.unwrap_or_else(Uuid::now_v7))
    .bind(garden_id)
    .bind(species_id)
    .bind(body.plant_id)
    .bind(body.problem_id)
    .bind(body.diagnosis)
    .bind(body.noticed_on)
    .bind(optional("symptoms", body.symptoms, 4000)?)
    .bind(body.severity)
    .bind(body.section_id)
    .bind(body.noticed_year)
    .bind(body.noticed_month)
    .bind(body.status.unwrap_or(OccurrenceStatus::Active))
    .fetch_optional(&mut *db)
    .await?
    .ok_or_else(|| ApiError::conflict("this occurrence id is taken"))?;
    Ok((StatusCode::CREATED, Json(occurrence)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateOccurrence {
    /// Moves it to another plant, together with its photos.
    pub plant_id: Option<Uuid>,
    /// Makes it a problem of a whole section, together with its photos.
    pub section_id: Option<Uuid>,
    /// Corrects the diagnosis. `null` together with `"diagnosis": "undetermined"`.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub problem_id: Option<Option<Uuid>>,
    pub diagnosis: Option<Diagnosis>,
    /// These three change together: a change of one clears those left out.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub noticed_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub noticed_year: Option<Option<i32>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub noticed_month: Option<Option<i32>>,
    /// A check changes it too: to `resolved`, or back to `active` when a resolved problem turns out not to be over.
    pub status: Option<OccurrenceStatus>,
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
    let species_id = match (body.plant_id, body.section_id) {
        (Some(_), Some(_)) => return Err(ApiError::bad_request("give plant_id or section_id, not both")),
        (Some(plant), None) => Some(species_of_plant(&mut tx, garden_id, plant).await?),
        (None, Some(section)) => {
            sections::check(&mut tx, garden_id, section).await?;
            None
        }
        (None, None) => None,
    };
    let moved = body.plant_id.is_some() || body.section_id.is_some();
    let noticed = (body.noticed_on.flatten(), body.noticed_year.flatten(), body.noticed_month.flatten());
    check_noticed(noticed.0, noticed.1, noticed.2)?;
    let redated = body.noticed_on.is_some() || body.noticed_year.is_some() || body.noticed_month.is_some();
    sqlx::query(
        "UPDATE occurrences SET plant_id = CASE WHEN $12 THEN $3 ELSE plant_id END,
           species_id = CASE WHEN $12 THEN $4 ELSE species_id END, section_id = CASE WHEN $12 THEN $13 ELSE section_id END,
           problem_id = $5, diagnosis = $6, noticed_on = CASE WHEN $14 THEN $7 ELSE noticed_on END,
           noticed_year = CASE WHEN $14 THEN $15 ELSE noticed_year END,
           noticed_month = CASE WHEN $14 THEN $16 ELSE noticed_month END, status = COALESCE($17, status),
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
    .bind(noticed.0)
    .bind(body.symptoms.is_some())
    .bind(optional("symptoms", body.symptoms.flatten(), 4000)?)
    .bind(body.severity.is_some())
    .bind(body.severity.flatten())
    .bind(moved)
    .bind(body.section_id)
    .bind(redated)
    .bind(noticed.1)
    .bind(noticed.2)
    .bind(body.status)
    .execute(&mut *tx)
    .await?;
    if moved {
        sqlx::query(
            "UPDATE photos SET plant_id = $3, species_id = $4, section_id = COALESCE($5, section_id)
             WHERE garden_id = $1 AND occurrence_id = $2",
        )
        .bind(garden_id)
        .bind(id)
        .bind(body.plant_id)
        .bind(species_id)
        .bind(body.section_id)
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
