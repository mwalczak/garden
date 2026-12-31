//! What was picked in the garden and how it tasted. The public link shows none of it.
use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{events::subject, sections};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{CropSize, GrowAgain, check_room, delete_from, double_option, notes, optional},
};

const MAX_VARIETY: usize = 200;
const MAX_TRAIT: usize = 40;
const MAX_TRAITS: usize = 20;

/// What was picked from a plant or a species on a day, or from one day to another. Its photos are those with its `harvest_id`; they stay among the photos of
/// the garden.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Harvest {
    pub id: Uuid,
    pub species_id: Uuid,
    /// `null` for the species in general, and once the plant is deleted.
    pub plant_id: Option<Uuid>,
    /// Harvests of the same species and variety are compared.
    #[schema(example = "Malinowy Ożarowski")]
    pub variety: Option<String>,
    /// Where it grew.
    pub section_id: Option<Uuid>,
    /// The only day, or the first one.
    pub harvested_on: NaiveDate,
    /// The last day. `null` when it was picked on one day, or the last one isn't known yet.
    pub last_on: Option<NaiveDate>,
    /// From 1 to 5 stars.
    pub taste: Option<i32>,
    /// What the taste was like, in any words.
    #[schema(example = json!(["słodki", "soczysty"]))]
    pub traits: Vec<String>,
    pub crop_size: Option<CropSize>,
    pub grow_again: Option<GrowAgain>,
    pub weight_kg: Option<f64>,
    pub pieces: Option<i32>,
    pub notes: Option<String>,
    /// The photo to show first. Ignore one that isn't among the photos of this harvest.
    pub cover_photo_id: Option<Uuid>,
}

const COLUMNS: &str =
    "id, species_id, plant_id, variety, section_id, harvested_on, taste, crop_size, grow_again, weight_kg,
    pieces, notes, last_on, traits, cover_photo_id";

/// List the harvests, the latest first.
#[utoipa::path(
    get, operation_id = "listHarvests", path = "/v1/gardens/{garden_id}/harvests", tag = "harvests",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Harvest>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Harvest>>> {
    let harvests =
        sqlx::query_as("SELECT * FROM harvests WHERE garden_id = $1 ORDER BY harvested_on DESC, created_at DESC, id")
            .bind(garden_id)
            .fetch_all(&state.db)
            .await?;
    Ok(Json(harvests))
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Harvest>> {
    sqlx::query_as("SELECT * FROM harvests WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

/// The same day twice is one day.
fn last_day(first: NaiveDate, last: Option<NaiveDate>) -> ApiResult<Option<NaiveDate>> {
    if last.is_some_and(|last| last < first) {
        return Err(ApiError::bad_request("last_on must not be before harvested_on"));
    }
    Ok(last.filter(|last| *last > first))
}

/// Each once, without empty ones.
fn traits(given: Vec<String>) -> ApiResult<Vec<String>> {
    let mut traits = Vec::new();
    for one in given {
        if let Some(one) = optional("traits", Some(one), MAX_TRAIT)?
            && !traits.contains(&one)
        {
            traits.push(one);
        }
    }
    if traits.len() > MAX_TRAITS {
        return Err(ApiError::bad_request(format!("a harvest has at most {MAX_TRAITS} traits")));
    }
    Ok(traits)
}

fn check_numbers(taste: Option<i32>, weight: Option<f64>, pieces: Option<i32>) -> ApiResult<()> {
    if taste.is_some_and(|t| !(1..=5).contains(&t)) {
        return Err(ApiError::bad_request("taste must be from 1 to 5"));
    }
    if weight.is_some_and(|w| !(0.0..=100_000.0).contains(&w)) {
        return Err(ApiError::bad_request("weight_kg must be from 0 to 100000"));
    }
    if pieces.is_some_and(|p| !(0..=1_000_000).contains(&p)) {
        return Err(ApiError::bad_request("pieces must be from 0 to 1000000"));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct CreateHarvest {
    /// A new UUID chosen by the caller. Sending the same harvest again then gives back the one already kept.
    pub id: Option<Uuid>,
    /// The plant it was picked from.
    pub plant_id: Option<Uuid>,
    /// The species in general. Not needed with `plant_id`.
    pub species_id: Option<Uuid>,
    /// Give that of the plant if it is known: it isn't copied from it.
    pub variety: Option<String>,
    pub section_id: Option<Uuid>,
    /// The only day, or the first one.
    pub harvested_on: NaiveDate,
    /// The last day, if it was picked for longer. It can be added later.
    pub last_on: Option<NaiveDate>,
    pub taste: Option<i32>,
    /// What the taste was like: see `growing_hints` of the garden for words to offer.
    #[serde(default)]
    pub traits: Vec<String>,
    pub crop_size: Option<CropSize>,
    pub grow_again: Option<GrowAgain>,
    pub weight_kg: Option<f64>,
    pub pieces: Option<i32>,
    pub notes: Option<String>,
    /// The photo to show first; it may be sent after the harvest.
    pub cover_photo_id: Option<Uuid>,
}

/// Write down a harvest.
///
/// Then send its photos with its `harvest_id`, or change that of photos already sent.
#[utoipa::path(
    post, operation_id = "createHarvest", path = "/v1/gardens/{garden_id}/harvests", tag = "harvests",
    params(("garden_id" = Uuid, Path)), request_body = CreateHarvest,
    responses((status = 201, body = Harvest), (status = 200, body = Harvest, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many harvests"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateHarvest>,
) -> ApiResult<(StatusCode, Json<Harvest>)> {
    let variety = optional("variety", body.variety, MAX_VARIETY)?;
    let notes = notes(body.notes)?;
    check_numbers(body.taste, body.weight_kg, body.pieces)?;
    let last_on = last_day(body.harvested_on, body.last_on)?;
    let traits = traits(body.traits)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut db = state.db.acquire().await?;
    if let Some(harvest) = find(&mut db, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(harvest)));
    }
    check_room(&mut db, garden_id, "harvests").await?;
    let (plant_id, species_id) = subject(&mut db, garden_id, body.plant_id, body.species_id).await?;
    let species_id = species_id.ok_or_else(|| ApiError::bad_request("plant_id or species_id is needed"))?;
    if let Some(section) = body.section_id {
        sections::check(&mut db, garden_id, section).await?;
    }
    let created = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO harvests (garden_id, {COLUMNS})
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16) ON CONFLICT (id) DO NOTHING RETURNING {COLUMNS}",
    )))
    .bind(garden_id)
    .bind(id)
    .bind(species_id)
    .bind(plant_id)
    .bind(variety)
    .bind(body.section_id)
    .bind(body.harvested_on)
    .bind(body.taste)
    .bind(body.crop_size)
    .bind(body.grow_again)
    .bind(body.weight_kg)
    .bind(body.pieces)
    .bind(notes)
    .bind(last_on)
    .bind(traits)
    .bind(body.cover_photo_id)
    .fetch_optional(&mut *db)
    .await?;
    match created {
        Some(harvest) => Ok((StatusCode::CREATED, Json(harvest))),
        // Sent twice at once.
        None => match find(&mut db, garden_id, id).await? {
            Some(harvest) => Ok((StatusCode::OK, Json(harvest))),
            None => Err(ApiError::conflict("this harvest id is taken")),
        },
    }
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateHarvest {
    /// Another plant, with its species. `null`: the species in general.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    /// A species in general, and no plant.
    pub species_id: Option<Uuid>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub variety: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub section_id: Option<Option<Uuid>>,
    pub harvested_on: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub last_on: Option<Option<NaiveDate>>,
    /// All of them: those left out are taken away.
    pub traits: Option<Vec<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub taste: Option<Option<i32>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<CropSize>)]
    pub crop_size: Option<Option<CropSize>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<GrowAgain>)]
    pub grow_again: Option<Option<GrowAgain>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub weight_kg: Option<Option<f64>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub pieces: Option<Option<i32>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub cover_photo_id: Option<Option<Uuid>>,
}

/// Change a harvest. Its photos keep what they show.
#[utoipa::path(
    patch, operation_id = "updateHarvest", path = "/v1/gardens/{garden_id}/harvests/{id}", tag = "harvests",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateHarvest,
    responses((status = 200, body = Harvest), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateHarvest>,
) -> ApiResult<Json<Harvest>> {
    check_numbers(body.taste.flatten(), body.weight_kg.flatten(), body.pieces.flatten())?;
    let mut db = state.db.acquire().await?;
    let old = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::not_found("harvest"))?;
    let (plant_id, species_id) = match (body.plant_id, body.species_id) {
        (Some(Some(plant)), _) => subject(&mut db, garden_id, Some(plant), None).await?,
        (_, Some(species)) => subject(&mut db, garden_id, None, Some(species)).await?,
        (Some(None), None) => (None, Some(old.species_id)),
        (None, None) => (old.plant_id, Some(old.species_id)),
    };
    let harvested_on = body.harvested_on.unwrap_or(old.harvested_on);
    let last_on = last_day(harvested_on, body.last_on.unwrap_or(old.last_on))?;
    if let Some(section) = body.section_id.flatten() {
        sections::check(&mut db, garden_id, section).await?;
    }
    sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE harvests SET species_id = $3, plant_id = $4, variety = CASE WHEN $5 THEN $6 ELSE variety END,
           section_id = CASE WHEN $7 THEN $8 ELSE section_id END, harvested_on = $9,
           taste = CASE WHEN $10 THEN $11 ELSE taste END, crop_size = CASE WHEN $12 THEN $13 ELSE crop_size END,
           grow_again = CASE WHEN $14 THEN $15 ELSE grow_again END, weight_kg = CASE WHEN $16 THEN $17 ELSE weight_kg END,
           pieces = CASE WHEN $18 THEN $19 ELSE pieces END, notes = CASE WHEN $20 THEN $21 ELSE notes END,
           last_on = $22, traits = COALESCE($23, traits), cover_photo_id = CASE WHEN $24 THEN $25 ELSE cover_photo_id END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING {COLUMNS}",
    )))
    .bind(garden_id)
    .bind(id)
    .bind(species_id)
    .bind(plant_id)
    .bind(body.variety.is_some())
    .bind(optional("variety", body.variety.flatten(), MAX_VARIETY)?)
    .bind(body.section_id.is_some())
    .bind(body.section_id.flatten())
    .bind(harvested_on)
    .bind(body.taste.is_some())
    .bind(body.taste.flatten())
    .bind(body.crop_size.is_some())
    .bind(body.crop_size.flatten())
    .bind(body.grow_again.is_some())
    .bind(body.grow_again.flatten())
    .bind(body.weight_kg.is_some())
    .bind(body.weight_kg.flatten())
    .bind(body.pieces.is_some())
    .bind(body.pieces.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(last_on)
    .bind(body.traits.map(traits).transpose()?)
    .bind(body.cover_photo_id.is_some())
    .bind(body.cover_photo_id.flatten())
    .fetch_optional(&mut *db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("harvest"))
}

/// Delete a harvest. Its photos stay.
#[utoipa::path(
    delete, operation_id = "deleteHarvest", path = "/v1/gardens/{garden_id}/harvests/{id}", tag = "harvests",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "harvests", "harvest", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
