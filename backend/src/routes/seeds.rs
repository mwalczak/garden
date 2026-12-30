//! Packets of seeds the user has. The public link shows none of it.
use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    events::subject,
    photos::{self, Photo},
};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{SeedStock, check_room, delete_from, double_option, notes, optional},
};

const MAX_VARIETY: usize = 200;

/// A packet of seeds, or seeds from the user's own harvest. Having them plants nothing.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Seeds {
    pub id: Uuid,
    pub species_id: Uuid,
    #[schema(example = "Malinowy Ożarowski")]
    pub variety: Option<String>,
    pub stock: SeedStock,
    /// Gathered in the garden, not bought.
    pub own: bool,
    /// The last day they are good.
    pub expires_on: Option<NaiveDate>,
    pub notes: Option<String>,
    /// Both sides of the packet, oldest first. They aren't among the other photos of the garden.
    #[sqlx(skip)]
    pub photos: Vec<Photo>,
}

/// List the seeds with the photos of their packets, in the order they were added.
#[utoipa::path(
    get, operation_id = "listSeeds", path = "/v1/gardens/{garden_id}/seeds", tag = "seeds",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Seeds>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Seeds>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, None).await?))
}

async fn load(db: &mut PgConnection, garden_id: Uuid, id: Option<Uuid>) -> sqlx::Result<Vec<Seeds>> {
    let mut all: Vec<Seeds> = sqlx::query_as(
        "SELECT * FROM seed_packets WHERE garden_id = $1 AND ($2::uuid IS NULL OR id = $2) ORDER BY created_at, id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    for photo in photos::of_things(db, garden_id, "seed_id", id).await? {
        if let Some(one) = all.iter_mut().find(|one| Some(one.id) == photo.seed_id) {
            one.photos.push(photo);
        }
    }
    Ok(all)
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Seeds>> {
    Ok(load(db, garden_id, Some(id)).await?.pop())
}

#[derive(Deserialize, ToSchema)]
pub struct CreateSeeds {
    /// A new UUID chosen by the caller. Sending the same seeds again then gives back those already kept.
    pub id: Option<Uuid>,
    /// All that is needed.
    pub species_id: Uuid,
    pub variety: Option<String>,
    /// `full` when left out.
    pub stock: Option<SeedStock>,
    #[serde(default)]
    pub own: bool,
    pub expires_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

/// Add seeds the user has.
///
/// Then send photos of the packet with its `seed_id`.
#[utoipa::path(
    post, operation_id = "createSeeds", path = "/v1/gardens/{garden_id}/seeds", tag = "seeds",
    params(("garden_id" = Uuid, Path)), request_body = CreateSeeds,
    responses((status = 201, body = Seeds), (status = 200, body = Seeds, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many seeds"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateSeeds>,
) -> ApiResult<(StatusCode, Json<Seeds>)> {
    let variety = optional("variety", body.variety, MAX_VARIETY)?;
    let notes = notes(body.notes)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut db = state.db.acquire().await?;
    if let Some(seeds) = find(&mut db, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(seeds)));
    }
    check_room(&mut db, garden_id, "seed_packets").await?;
    subject(&mut db, garden_id, None, Some(body.species_id)).await?;
    let created = sqlx::query(
        "INSERT INTO seed_packets (id, garden_id, species_id, variety, stock, own, expires_on, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) ON CONFLICT (id) DO NOTHING",
    )
    .bind(id)
    .bind(garden_id)
    .bind(body.species_id)
    .bind(variety)
    .bind(body.stock.unwrap_or(SeedStock::Full))
    .bind(body.own)
    .bind(body.expires_on)
    .bind(notes)
    .execute(&mut *db)
    .await?;
    let seeds = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::conflict("this seeds id is taken"))?;
    Ok((if created.rows_affected() == 0 { StatusCode::OK } else { StatusCode::CREATED }, Json(seeds)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSeeds {
    pub species_id: Option<Uuid>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub variety: Option<Option<String>>,
    pub stock: Option<SeedStock>,
    pub own: Option<bool>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub expires_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change seeds, such as how much is left.
#[utoipa::path(
    patch, operation_id = "updateSeeds", path = "/v1/gardens/{garden_id}/seeds/{id}", tag = "seeds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSeeds,
    responses((status = 200, body = Seeds), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSeeds>,
) -> ApiResult<Json<Seeds>> {
    let mut db = state.db.acquire().await?;
    subject(&mut db, garden_id, None, body.species_id).await?;
    sqlx::query(
        "UPDATE seed_packets SET species_id = COALESCE($3, species_id), variety = CASE WHEN $4 THEN $5 ELSE variety END,
           stock = COALESCE($6, stock), own = COALESCE($7, own), expires_on = CASE WHEN $8 THEN $9 ELSE expires_on END,
           notes = CASE WHEN $10 THEN $11 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.species_id)
    .bind(body.variety.is_some())
    .bind(optional("variety", body.variety.flatten(), MAX_VARIETY)?)
    .bind(body.stock)
    .bind(body.own)
    .bind(body.expires_on.is_some())
    .bind(body.expires_on.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .execute(&mut *db)
    .await?;
    find(&mut db, garden_id, id).await?.map(Json).ok_or_else(|| ApiError::not_found("seeds"))
}

/// Delete seeds with the photos of their packet. To keep them in the list, set `stock` to `used_up` instead.
#[utoipa::path(
    delete, operation_id = "deleteSeeds", path = "/v1/gardens/{garden_id}/seeds/{id}", tag = "seeds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let files = photos::delete_of_thing(&mut tx, garden_id, "seed_id", id).await?;
    delete_from(&mut tx, "seed_packets", "seeds", garden_id, id).await?;
    tx.commit().await?;
    for id in files {
        state.photos.remove(garden_id, id).await;
    }
    Ok(StatusCode::NO_CONTENT)
}
