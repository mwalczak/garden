use axum::{extract::State, http::StatusCode};
use chrono::{DateTime, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{areas::lock_size, trash};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{check_batch, double_option, lock_for_batch, notes, optional},
};

const MAX_PLANTS: i64 = 10_000;
const MAX_NAME: usize = 100;
const UNKNOWN_SPECIES: &str = "Nieznana roślina";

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
    /// When it was put in the archive; `null` while it is on the plan.
    pub archived_at: Option<DateTime<Utc>>,
    /// Nobody has recognised it yet. Its species is a guess, or "Nieznana roślina".
    pub to_identify: bool,
    /// What the user calls it until then. It stays once the plant is recognised.
    #[schema(example = "Różowe przy płocie")]
    pub temporary_name: Option<String>,
    /// Given when it is first marked with `to_identify`; never changes, and no other plant of the garden gets it.
    pub identify_number: Option<i32>,
    /// The variety of this plant alone.
    #[schema(example = "Szampion")]
    pub variety: Option<String>,
    /// How many plants grow here, when the mark stands for a group. It isn't added to the species' `plant_counts`.
    #[schema(example = 7)]
    pub plant_count: Option<i32>,
}

fn check_count(count: Option<i32>) -> ApiResult<Option<i32>> {
    if count.is_some_and(|count| !(1..=10_000).contains(&count)) {
        return Err(ApiError::bad_request("plant_count must be from 1 to 10000"));
    }
    Ok(count)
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

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct PlantFilter {
    /// Only plants on this area.
    pub area_id: Option<Uuid>,
    /// Only plants of this species.
    pub species_id: Option<Uuid>,
    /// `true`: the plants in the archive instead of those on the plan.
    pub archived: Option<bool>,
}

/// List the plants on the plan, or those in the archive.
#[utoipa::path(
    get, operation_id = "listPlants", path = "/v1/gardens/{garden_id}/plants", tag = "plants",
    params(("garden_id" = Uuid, Path), PlantFilter),
    responses((status = 200, body = Vec<Plant>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<PlantFilter>,
) -> ApiResult<Json<Vec<Plant>>> {
    let plants = sqlx::query_as(
        "SELECT * FROM plants WHERE garden_id = $1 AND ($2::uuid IS NULL OR area_id = $2)
           AND ($3::uuid IS NULL OR species_id = $3) AND (archived_at IS NOT NULL) = $4 ORDER BY id",
    )
    .bind(garden_id)
    .bind(filter.area_id)
    .bind(filter.species_id)
    .bind(filter.archived.unwrap_or_default())
    .fetch_all(&state.db)
    .await?;
    Ok(Json(plants))
}

/// Refuses `adding` more plants when the garden would have too many.
pub async fn check_room(db: &mut PgConnection, garden_id: Uuid, adding: usize) -> ApiResult<()> {
    let count: i64 =
        sqlx::query_scalar("SELECT count(*) FROM plants WHERE garden_id = $1").bind(garden_id).fetch_one(db).await?;
    if count + adding as i64 > MAX_PLANTS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_PLANTS} plants")));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct CreatePlant {
    pub area_id: Uuid,
    /// May be left out with `to_identify`: the plant is then put under the species "Nieznana roślina".
    pub species_id: Option<Uuid>,
    pub x: f64,
    pub y: f64,
    /// Default 1.
    pub spread: Option<f64>,
    pub planted_on: Option<NaiveDate>,
    pub notes: Option<String>,
    /// Nobody has recognised the plant yet.
    #[serde(default)]
    pub to_identify: bool,
    /// What to call it until then, up to 100 characters.
    pub temporary_name: Option<String>,
    /// Up to 100 characters.
    pub variety: Option<String>,
    /// How many plants grow here, from 1 to 10000.
    pub plant_count: Option<i32>,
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
    let mut tx = state.db.begin().await?;
    check_room(&mut tx, garden_id, 1).await?;
    let plant = insert(&mut tx, garden_id, body).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(plant)))
}

/// What is on the plan is not in the archive, so neither is its species.
pub async fn restore_species(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<()> {
    // Waits for the species being archived just now.
    sqlx::query("SELECT 1 FROM species WHERE garden_id = $1 AND id = $2 FOR KEY SHARE")
        .bind(garden_id)
        .bind(id)
        .execute(&mut *db)
        .await?;
    sqlx::query(
        "UPDATE species SET archived_at = NULL, updated_at = now()
         WHERE garden_id = $1 AND id = $2 AND archived_at IS NOT NULL",
    )
    .bind(garden_id)
    .bind(id)
    .execute(db)
    .await?;
    Ok(())
}

/// The species of plants nobody has recognised, added to the garden's list when needed.
async fn unknown_species(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Uuid> {
    sqlx::query(
        "INSERT INTO species (id, garden_id, name, emoji, kind) VALUES ($1, $2, $3, '❓', 'flower') ON CONFLICT DO NOTHING",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(UNKNOWN_SPECIES)
    .execute(&mut *db)
    .await?;
    sqlx::query_scalar("SELECT id FROM species WHERE garden_id = $1 AND lower(name) = lower($2)")
        .bind(garden_id)
        .bind(UNKNOWN_SPECIES)
        .fetch_one(db)
        .await
}

/// Run it in a transaction, which keeps the area's size locked.
async fn insert(db: &mut PgConnection, garden_id: Uuid, body: CreatePlant) -> ApiResult<Plant> {
    let spread = body.spread.unwrap_or(1.0);
    check_place(body.x, body.y, spread, lock_size(&mut *db, garden_id, body.area_id).await?)?;
    let species_id = match body.species_id {
        Some(id) => id,
        None if body.to_identify => unknown_species(&mut *db, garden_id).await?,
        None => return Err(ApiError::bad_request("species_id is needed, unless the plant is to be identified")),
    };
    let plant: Plant = sqlx::query_as(
        "INSERT INTO plants (id, garden_id, area_id, species_id, x, y, spread, planted_on, notes, to_identify, temporary_name, variety, plant_count)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.area_id)
    .bind(species_id)
    .bind(body.x)
    .bind(body.y)
    .bind(spread)
    .bind(body.planted_on)
    .bind(notes(body.notes)?)
    .bind(body.to_identify)
    .bind(optional("temporary_name", body.temporary_name, MAX_NAME)?)
    .bind(optional("variety", body.variety, MAX_NAME)?)
    .bind(check_count(body.plant_count)?)
    .fetch_one(&mut *db)
    .await?;
    restore_species(db, garden_id, plant.species_id).await?;
    Ok(plant)
}

#[derive(Deserialize, ToSchema)]
pub struct UpdatePlant {
    /// Moves the plant to another area; `x` and `y` are counted there.
    pub area_id: Option<Uuid>,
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
    /// `true` moves the plant to the archive: it leaves the plan, and keeps its photos, tasks and health history. Its open
    /// tasks are left out of the lists meanwhile. `false` puts it back where it was, and its species with it.
    pub archived: Option<bool>,
    /// `true`: nobody knows what plant it is. Once somebody does, send `false` with its `species_id`: only this plant changes, and
    /// it keeps its place, photos and history.
    pub to_identify: Option<bool>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub temporary_name: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub variety: Option<Option<String>>,
    /// From 1 to 10000.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<i32>)]
    pub plant_count: Option<Option<i32>>,
}

/// Move or change a plant, archive it or bring it back.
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
    let plant = change(&mut tx, garden_id, id, body).await?;
    tx.commit().await?;
    Ok(Json(plant))
}

/// Run it in a transaction, to be rolled back on an error: the place is checked after the change.
async fn change(db: &mut PgConnection, garden_id: Uuid, id: Uuid, body: UpdatePlant) -> ApiResult<Plant> {
    let old_area_id: Uuid = sqlx::query_scalar("SELECT area_id FROM plants WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(&mut *db)
        .await?
        .ok_or_else(|| ApiError::not_found("plant"))?;
    let area_id = body.area_id.unwrap_or(old_area_id);
    let size = lock_size(&mut *db, garden_id, area_id).await?;
    let plant: Plant = sqlx::query_as(
        "UPDATE plants SET species_id = COALESCE($3, species_id),
           x = CASE WHEN $13 = false THEN LEAST(COALESCE($4, x), $14) ELSE COALESCE($4, x) END,
           y = CASE WHEN $13 = false THEN LEAST(COALESCE($5, y), $15) ELSE COALESCE($5, y) END,
           archived_at = CASE WHEN $13 THEN COALESCE(archived_at, now()) WHEN NOT $13 THEN NULL ELSE archived_at END,
           spread = COALESCE($6, spread), planted_on = CASE WHEN $7 THEN $8 ELSE planted_on END,
           notes = CASE WHEN $9 THEN $10 ELSE notes END, area_id = $11, updated_at = now(),
           to_identify = COALESCE($16, to_identify), temporary_name = CASE WHEN $17 THEN $18 ELSE temporary_name END,
           variety = CASE WHEN $19 THEN $20 ELSE variety END, plant_count = CASE WHEN $21 THEN $22 ELSE plant_count END
         WHERE garden_id = $1 AND id = $2 AND area_id = $12 RETURNING *",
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
    .bind(area_id)
    .bind(old_area_id)
    .bind(body.archived)
    // The area may have shrunk in the meantime.
    .bind(f64::from(size.0))
    .bind(f64::from(size.1))
    .bind(body.to_identify)
    .bind(body.temporary_name.is_some())
    .bind(optional("temporary_name", body.temporary_name.flatten(), MAX_NAME)?)
    .bind(body.variety.is_some())
    .bind(optional("variety", body.variety.flatten(), MAX_NAME)?)
    .bind(body.plant_count.is_some())
    .bind(check_count(body.plant_count.flatten())?)
    .fetch_optional(&mut *db)
    .await?
    .ok_or_else(|| ApiError::not_found("plant"))?;
    if body.species_id.is_some() {
        for query in [
            "UPDATE photos SET species_id = $3 WHERE garden_id = $1 AND plant_id = $2",
            "UPDATE occurrences SET species_id = $3 WHERE garden_id = $1 AND plant_id = $2",
            "UPDATE checks SET species_id = $3 WHERE garden_id = $1 AND plant_id = $2",
            "UPDATE treatments SET species_id = $3 WHERE garden_id = $1 AND plant_id = $2",
            "UPDATE harvests SET species_id = $3 WHERE garden_id = $1 AND plant_id = $2",
        ] {
            sqlx::query(query).bind(garden_id).bind(id).bind(plant.species_id).execute(&mut *db).await?;
        }
    }
    if plant.archived_at.is_none() {
        check_place(plant.x, plant.y, plant.spread, size)?;
    }
    if plant.archived_at.is_none() && (body.archived.is_some() || body.species_id.is_some()) {
        restore_species(db, garden_id, plant.species_id).await?;
    }
    Ok(plant)
}

/// Delete a plant from the plan or the archive. It stays in the trash for 30 days. Tasks about it stay in the calendar, and its
/// photos and health history stay with its species, which also stays in the section the plant stood in. To keep them with
/// the plant, archive it instead.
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
    let mut tx = state.db.begin().await?;
    trash::put_plant(&mut tx, garden_id, id).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct PlantBatch {
    /// Plants to delete, which stay in the trash for 30 days. Done first.
    #[serde(default)]
    pub delete: Vec<Uuid>,
    #[serde(default)]
    pub update: Vec<PlantChange>,
    /// Plants to add. Done last.
    #[serde(default)]
    pub create: Vec<CreatePlant>,
}

#[derive(Deserialize, ToSchema)]
pub struct PlantChange {
    pub id: Uuid,
    #[serde(flatten)]
    pub change: UpdatePlant,
}

/// The records after the changes, in the order they were sent.
#[derive(Serialize, ToSchema)]
pub struct PlantBatchResult {
    pub updated: Vec<Plant>,
    pub created: Vec<Plant>,
}

/// Add, change and remove many plants at once.
///
/// At most 1000 items. All of it is done, or nothing: an error says which item is wrong, e.g. `create[3]: the plant
/// is outside the area`.
#[utoipa::path(
    post, operation_id = "batchPlants", path = "/v1/gardens/{garden_id}/plants/batch", tag = "plants",
    params(("garden_id" = Uuid, Path)), request_body = PlantBatch,
    responses((status = 200, body = PlantBatchResult), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody), (status = 409, body = ErrorBody, description = "Too many plants"))
)]
pub async fn batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<PlantBatch>,
) -> ApiResult<Json<PlantBatchResult>> {
    check_batch(&[body.delete.len(), body.update.len(), body.create.len()])?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    for (i, id) in body.delete.into_iter().enumerate() {
        trash::put_plant(&mut tx, garden_id, id).await.map_err(|e| e.at("delete", i))?;
    }
    let mut updated = Vec::with_capacity(body.update.len());
    for (i, item) in body.update.into_iter().enumerate() {
        updated.push(change(&mut tx, garden_id, item.id, item.change).await.map_err(|e| e.at("update", i))?);
    }
    check_room(&mut tx, garden_id, body.create.len()).await?;
    let mut created = Vec::with_capacity(body.create.len());
    for (i, item) in body.create.into_iter().enumerate() {
        created.push(insert(&mut tx, garden_id, item).await.map_err(|e| e.at("create", i))?);
    }
    tx.commit().await?;
    Ok(Json(PlantBatchResult { updated, created }))
}
