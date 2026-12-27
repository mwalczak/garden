use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use super::{events::subject, sections};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{TreatmentEffect, check_room, delete_from, double_option, notes, optional},
};

/// Something really done about an occurrence, or a product used without any, such as a fertilizer. A recommendation is not a
/// treatment.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Treatment {
    pub id: Uuid,
    /// `null` for a product used without any problem. Then the next three say on what; all `null`: the whole garden.
    pub occurrence_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    /// `null` once the plant is taken off the plan.
    pub plant_id: Option<Uuid>,
    pub section_id: Option<Uuid>,
    pub done_on: NaiveDate,
    /// A natural or mechanical method, or how the product was used. There is a method, a product, or both.
    #[schema(example = "Spłukanie wodą")]
    pub method: Option<String>,
    pub product_id: Option<Uuid>,
    /// How much was used.
    #[schema(example = "2 ml na 1 l wody")]
    pub dose: Option<String>,
    /// Whether it helped, once the user can say.
    pub effect: Option<TreatmentEffect>,
    pub notes: Option<String>,
}

#[derive(Deserialize, ToSchema)]
pub struct CreateTreatment {
    /// What it was done about. Leave it out for a product used without any problem.
    pub occurrence_id: Option<Uuid>,
    /// Without an occurrence: the plant it was used on.
    pub plant_id: Option<Uuid>,
    /// Without an occurrence: the species it was used on. Not needed with `plant_id`.
    pub species_id: Option<Uuid>,
    /// Without an occurrence: the section it was used in, instead of a plant or a species.
    pub section_id: Option<Uuid>,
    /// The day it was done, in the user's time zone.
    pub done_on: NaiveDate,
    /// Needed without a `product_id`.
    pub method: Option<String>,
    pub product_id: Option<Uuid>,
    pub dose: Option<String>,
    pub effect: Option<TreatmentEffect>,
    pub notes: Option<String>,
}

const NO_METHOD: &str = "a treatment needs a method or a product_id";

/// Record a treatment that was done.
#[utoipa::path(
    post, operation_id = "createTreatment", path = "/v1/gardens/{garden_id}/treatments", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateTreatment,
    responses((status = 201, body = Treatment), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many treatments"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateTreatment>,
) -> ApiResult<(StatusCode, Json<Treatment>)> {
    let method = optional("method", body.method, 500)?;
    if method.is_none() && body.product_id.is_none() {
        return Err(ApiError::bad_request(NO_METHOD));
    }
    if body.occurrence_id.is_none() && body.product_id.is_none() {
        return Err(ApiError::bad_request("give an occurrence_id or a product_id"));
    }
    let about = body.plant_id.or(body.species_id);
    if [body.occurrence_id, about, body.section_id].iter().flatten().count() > 1 {
        return Err(ApiError::bad_request("give an occurrence_id, a plant or species, or a section_id"));
    }
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "treatments").await?;
    let (plant_id, species_id) = subject(&mut db, garden_id, body.plant_id, body.species_id).await?;
    if let Some(section) = body.section_id {
        sections::check(&mut db, garden_id, section).await?;
    }
    let treatment = sqlx::query_as(
        "INSERT INTO treatments (id, garden_id, occurrence_id, done_on, method, product_id, dose, notes,
           effect, species_id, plant_id, section_id)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.occurrence_id)
    .bind(body.done_on)
    .bind(method)
    .bind(body.product_id)
    .bind(optional("dose", body.dose, 200)?)
    .bind(notes(body.notes)?)
    .bind(body.effect)
    .bind(species_id)
    .bind(plant_id)
    .bind(body.section_id)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(treatment)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateTreatment {
    pub done_on: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub method: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub product_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub dose: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<TreatmentEffect>)]
    pub effect: Option<Option<TreatmentEffect>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a treatment.
#[utoipa::path(
    patch, operation_id = "updateTreatment", path = "/v1/gardens/{garden_id}/treatments/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateTreatment,
    responses((status = 200, body = Treatment), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateTreatment>,
) -> ApiResult<Json<Treatment>> {
    sqlx::query_as(
        "UPDATE treatments SET done_on = COALESCE($3, done_on), method = CASE WHEN $4 THEN $5 ELSE method END,
           product_id = CASE WHEN $6 THEN $7 ELSE product_id END, dose = CASE WHEN $8 THEN $9 ELSE dose END,
           notes = CASE WHEN $10 THEN $11 ELSE notes END, effect = CASE WHEN $12 THEN $13 ELSE effect END,
           updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.done_on)
    .bind(body.method.is_some())
    .bind(optional("method", body.method.flatten(), 500)?)
    .bind(body.product_id.is_some())
    .bind(body.product_id.flatten())
    .bind(body.dose.is_some())
    .bind(optional("dose", body.dose.flatten(), 200)?)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(body.effect.is_some())
    .bind(body.effect.flatten())
    .fetch_optional(&state.db)
    .await
    .map_err(|e| match &e {
        sqlx::Error::Database(db)
            if matches!(db.constraint(), Some("treatments_how_check" | "treatments_subject_check")) =>
        {
            ApiError::bad_request(NO_METHOD)
        }
        _ => e.into(),
    })?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("treatment"))
}

/// Delete a treatment recorded by mistake.
#[utoipa::path(
    delete, operation_id = "deleteTreatment", path = "/v1/gardens/{garden_id}/treatments/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "treatments", "treatment", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
