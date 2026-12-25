use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, delete_from, double_option, notes, optional},
};

/// Something really done about an occurrence. A recommendation is not a treatment.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Treatment {
    pub id: Uuid,
    pub occurrence_id: Uuid,
    pub done_on: NaiveDate,
    /// A natural or mechanical method, or how the product was used. There is a method, a product, or both.
    #[schema(example = "Spłukanie wodą")]
    pub method: Option<String>,
    pub product_id: Option<Uuid>,
    /// How much was used.
    #[schema(example = "2 ml na 1 l wody")]
    pub dose: Option<String>,
    pub notes: Option<String>,
}

#[derive(Deserialize, ToSchema)]
pub struct CreateTreatment {
    pub occurrence_id: Uuid,
    /// The day it was done, in the user's time zone.
    pub done_on: NaiveDate,
    /// Needed without a `product_id`.
    pub method: Option<String>,
    pub product_id: Option<Uuid>,
    pub dose: Option<String>,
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
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "treatments").await?;
    let treatment = sqlx::query_as(
        "INSERT INTO treatments (id, garden_id, occurrence_id, done_on, method, product_id, dose, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.occurrence_id)
    .bind(body.done_on)
    .bind(method)
    .bind(body.product_id)
    .bind(optional("dose", body.dose, 200)?)
    .bind(notes(body.notes)?)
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
           notes = CASE WHEN $10 THEN $11 ELSE notes END, updated_at = now()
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
    .fetch_optional(&state.db)
    .await
    .map_err(|e| match &e {
        sqlx::Error::Database(db) if db.constraint() == Some("treatments_how_check") => {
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
