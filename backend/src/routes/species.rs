use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{PlantKind, double_option, notes, text},
};

const MAX_SPECIES: i64 = 1000;

/// A kind of plant in the garden's list.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Species {
    pub id: Uuid,
    #[schema(example = "Lawenda")]
    pub name: String,
    #[schema(example = "🪻")]
    pub emoji: String,
    pub kind: PlantKind,
    /// How to care for it.
    pub notes: Option<String>,
}

#[derive(Deserialize, ToSchema)]
pub struct CreateSpecies {
    pub name: String,
    pub emoji: String,
    pub kind: PlantKind,
    pub notes: Option<String>,
}

/// Add a species to the garden's list.
#[utoipa::path(
    post, operation_id = "createSpecies", path = "/v1/gardens/{garden_id}/species", tag = "species",
    params(("garden_id" = Uuid, Path)), request_body = CreateSpecies,
    responses((status = 201, body = Species), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken, or too many species"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateSpecies>,
) -> ApiResult<(StatusCode, Json<Species>)> {
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM species WHERE garden_id = $1")
        .bind(garden_id)
        .fetch_one(&state.db)
        .await?;
    if count >= MAX_SPECIES {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_SPECIES} species")));
    }
    let species = sqlx::query_as(
        "INSERT INTO species (id, garden_id, name, emoji, kind, notes) VALUES ($1, $2, $3, $4, $5, $6) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 100)?)
    .bind(text("emoji", &body.emoji, 16)?)
    .bind(body.kind)
    .bind(notes(body.notes)?)
    .fetch_one(&state.db)
    .await?;
    Ok((StatusCode::CREATED, Json(species)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSpecies {
    pub name: Option<String>,
    pub emoji: Option<String>,
    pub kind: Option<PlantKind>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a species. All its plants on the plan change with it.
#[utoipa::path(
    patch, operation_id = "updateSpecies", path = "/v1/gardens/{garden_id}/species/{id}", tag = "species",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSpecies,
    responses((status = 200, body = Species), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken"))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSpecies>,
) -> ApiResult<Json<Species>> {
    sqlx::query_as(
        "UPDATE species SET name = COALESCE($3, name), emoji = COALESCE($4, emoji), kind = COALESCE($5, kind),
           notes = CASE WHEN $6 THEN $7 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 100)).transpose()?)
    .bind(body.emoji.map(|e| text("emoji", &e, 16)).transpose()?)
    .bind(body.kind)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .fetch_optional(&state.db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("species"))
}

/// Remove a species from the list. Refused while plants of it are on the plan.
#[utoipa::path(
    delete, operation_id = "deleteSpecies", path = "/v1/gardens/{garden_id}/species/{id}", tag = "species",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Plants of this species are on the plan"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let deleted = sqlx::query("DELETE FROM species WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(&state.db)
        .await
        .map_err(|e| match &e {
            sqlx::Error::Database(db) if db.is_foreign_key_violation() => {
                ApiError::conflict("plants of this species are on the plan")
            }
            _ => e.into(),
        })?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("species"));
    }
    Ok(StatusCode::NO_CONTENT)
}
