use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use super::areas::lock_size;
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{double_option, notes},
};

const MAX_PLANTS: i64 = 10_000;

/// A plant on the plan: a circle of diameter `spread` centred at (`x`, `y`), in metres from the area's top left
/// corner.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Plant {
    pub id: Uuid,
    pub area_id: Uuid,
    pub species_id: Uuid,
    pub x: f64,
    pub y: f64,
    pub spread: f64,
    pub planted_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

fn check_place(x: f64, y: f64, spread: f64, (width, height): (i32, i32)) -> ApiResult<()> {
    if !(0.0..=f64::from(width)).contains(&x) || !(0.0..=f64::from(height)).contains(&y) {
        return Err(ApiError::bad_request("the plant is outside the area"));
    }
    if !(0.1..=30.0).contains(&spread) {
        return Err(ApiError::bad_request("spread must be from 0.1 to 30 metres"));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct CreatePlant {
    pub area_id: Uuid,
    pub species_id: Uuid,
    pub x: f64,
    pub y: f64,
    /// Default 1.
    pub spread: Option<f64>,
    pub planted_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

/// Put a plant on the plan.
#[utoipa::path(
    post, operation_id = "createPlant", path = "/v1/gardens/{garden_id}/plants", tag = "plants",
    params(("garden_id" = Uuid, Path)), request_body = CreatePlant,
    responses((status = 201, body = Plant), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many plants"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreatePlant>,
) -> ApiResult<(StatusCode, Json<Plant>)> {
    let spread = body.spread.unwrap_or(1.0);
    let mut tx = state.db.begin().await?;
    check_place(body.x, body.y, spread, lock_size(&mut tx, garden_id, body.area_id).await?)?;
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM plants WHERE garden_id = $1")
        .bind(garden_id)
        .fetch_one(&mut *tx)
        .await?;
    if count >= MAX_PLANTS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_PLANTS} plants")));
    }
    let plant = sqlx::query_as(
        "INSERT INTO plants (id, garden_id, area_id, species_id, x, y, spread, planted_on, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.area_id)
    .bind(body.species_id)
    .bind(body.x)
    .bind(body.y)
    .bind(spread)
    .bind(body.planted_on)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(plant)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdatePlant {
    pub species_id: Option<Uuid>,
    pub x: Option<f64>,
    pub y: Option<f64>,
    pub spread: Option<f64>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub planted_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Move or change a plant.
#[utoipa::path(
    patch, operation_id = "updatePlant", path = "/v1/gardens/{garden_id}/plants/{id}", tag = "plants",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdatePlant,
    responses((status = 200, body = Plant), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdatePlant>,
) -> ApiResult<Json<Plant>> {
    let mut tx = state.db.begin().await?;
    let area_id: Uuid = sqlx::query_scalar("SELECT area_id FROM plants WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(&mut *tx)
        .await?
        .ok_or_else(|| ApiError::not_found("plant"))?;
    let size = lock_size(&mut tx, garden_id, area_id).await?;
    let plant: Plant = sqlx::query_as(
        "UPDATE plants SET species_id = COALESCE($3, species_id), x = COALESCE($4, x), y = COALESCE($5, y),
           spread = COALESCE($6, spread), planted_on = CASE WHEN $7 THEN $8 ELSE planted_on END,
           notes = CASE WHEN $9 THEN $10 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.species_id)
    .bind(body.x)
    .bind(body.y)
    .bind(body.spread)
    .bind(body.planted_on.is_some())
    .bind(body.planted_on.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::not_found("plant"))?;
    // Checked after the update, which is rolled back when the place is wrong.
    check_place(plant.x, plant.y, plant.spread, size)?;
    tx.commit().await?;
    Ok(Json(plant))
}

/// Take a plant off the plan. Tasks about it stay in the calendar.
#[utoipa::path(
    delete, operation_id = "deletePlant", path = "/v1/gardens/{garden_id}/plants/{id}", tag = "plants",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let deleted = sqlx::query("DELETE FROM plants WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(&state.db)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("plant"));
    }
    Ok(StatusCode::NO_CONTENT)
}
