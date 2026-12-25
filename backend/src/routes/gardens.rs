use axum::{extract::State, http::StatusCode};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    areas::{self, Area, NewArea},
    plants::Plant,
    species::Species,
};
use crate::{
    AppState,
    auth::{EditableGarden, GardenAccess, GardenRole, OwnedGarden, Principal, email_key},
    error::{ApiError, ApiResult, ErrorBody},
    extract::Json,
    models::{PlantKind, text},
};

const MAX_GARDENS: i64 = 20;

/// The plants a new garden's list starts with.
const DEFAULT_SPECIES: [(&str, &str, PlantKind); 24] = [
    ("Róża", "🌹", PlantKind::Flower),
    ("Tulipan", "🌷", PlantKind::Flower),
    ("Słonecznik", "🌻", PlantKind::Flower),
    ("Lawenda", "🪻", PlantKind::Flower),
    ("Hibiskus", "🌺", PlantKind::Flower),
    ("Jabłoń", "🍎", PlantKind::Tree),
    ("Wiśnia", "🍒", PlantKind::Tree),
    ("Śliwa", "🟣", PlantKind::Tree),
    ("Sosna", "🌲", PlantKind::Tree),
    ("Brzoza", "🌳", PlantKind::Tree),
    ("Hortensja", "💮", PlantKind::Shrub),
    ("Budleja", "🦋", PlantKind::Shrub),
    ("Jałowiec", "🌿", PlantKind::Shrub),
    ("Borówka", "🫐", PlantKind::Fruit),
    ("Truskawka", "🍓", PlantKind::Fruit),
    ("Pomidor", "🍅", PlantKind::Vegetable),
    ("Ogórek", "🥒", PlantKind::Vegetable),
    ("Papryka", "🫑", PlantKind::Vegetable),
    ("Marchew", "🥕", PlantKind::Vegetable),
    ("Sałata", "🥬", PlantKind::Vegetable),
    ("Bazylia", "🌱", PlantKind::Herb),
    ("Mięta", "🍃", PlantKind::Herb),
    ("Trawa ozdobna", "🌾", PlantKind::Grass),
    ("Kamień", "🪨", PlantKind::Structure),
];

async fn insert_default_species(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<()> {
    for (name, emoji, kind) in DEFAULT_SPECIES {
        sqlx::query("INSERT INTO species (id, garden_id, name, emoji, kind) VALUES ($1, $2, $3, $4, $5)")
            .bind(Uuid::now_v7())
            .bind(garden_id)
            .bind(name)
            .bind(emoji)
            .bind(kind)
            .execute(&mut *db)
            .await?;
    }
    Ok(())
}

#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct GardenSummary {
    pub id: Uuid,
    #[schema(example = "Veggie Palace")]
    pub name: String,
    pub areas: i64,
    pub plants: i64,
    /// `owner` or `member`.
    pub role: GardenRole,
    pub owner_name: Option<String>,
    pub created_at: DateTime<Utc>,
}

/// A whole garden: everything needed to draw its plan.
#[derive(Serialize, ToSchema)]
pub struct Garden {
    pub id: Uuid,
    pub name: String,
    /// What the caller may do.
    pub role: GardenRole,
    pub created_at: DateTime<Utc>,
    pub areas: Vec<Area>,
    /// By name.
    pub species: Vec<Species>,
    pub plants: Vec<Plant>,
}

/// List the gardens you own or manage with their owner.
#[utoipa::path(
    get, operation_id = "listGardens", path = "/v1/gardens", tag = "gardens",
    responses((status = 200, body = Vec<GardenSummary>))
)]
pub async fn list(State(state): State<AppState>, user: Principal) -> ApiResult<Json<Vec<GardenSummary>>> {
    let gardens = sqlx::query_as(
        "SELECT g.id, g.name, g.created_at, o.name AS owner_name,
           CASE WHEN g.owner_id = $1 THEN 'owner' ELSE 'member' END AS role, (SELECT count(*) FROM areas a WHERE a.garden_id = g.id) AS areas,
           (SELECT count(*) FROM plants p WHERE p.garden_id = g.id) AS plants
         FROM gardens g JOIN users o ON o.id = g.owner_id
         WHERE g.owner_id = $1 OR EXISTS (SELECT 1 FROM garden_members m WHERE m.garden_id = g.id AND m.email_key = $2)
         ORDER BY g.owner_id <> $1, g.created_at, g.id",
    )
    .bind(user.id)
    .bind(email_key(&user.email))
    .fetch_all(&state.db)
    .await?;
    Ok(Json(gardens))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateGarden {
    #[schema(example = "Veggie Palace")]
    pub name: String,
    /// The first areas, if already known.
    #[serde(default)]
    pub areas: Vec<NewArea>,
}

/// Create a garden.
///
/// It starts with a default list of species.
#[utoipa::path(
    post, operation_id = "createGarden", path = "/v1/gardens", tag = "gardens", request_body = CreateGarden,
    responses((status = 201, body = Garden), (status = 400, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many gardens"))
)]
pub async fn create(
    State(state): State<AppState>,
    user: Principal,
    Json(body): Json<CreateGarden>,
) -> ApiResult<(StatusCode, Json<Garden>)> {
    let name = text("name", &body.name, 100)?;
    let mut tx = state.db.begin().await?;
    // The lock makes the count hold until the garden is in.
    sqlx::query("SELECT 1 FROM users WHERE id = $1 FOR UPDATE").bind(user.id).execute(&mut *tx).await?;
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM gardens WHERE owner_id = $1")
        .bind(user.id)
        .fetch_one(&mut *tx)
        .await?;
    if count >= MAX_GARDENS {
        return Err(ApiError::conflict(format!("you can have at most {MAX_GARDENS} gardens")));
    }
    let id = Uuid::now_v7();
    sqlx::query("INSERT INTO gardens (id, owner_id, name) VALUES ($1, $2, $3)")
        .bind(id)
        .bind(user.id)
        .bind(name)
        .execute(&mut *tx)
        .await?;
    insert_default_species(&mut tx, id).await?;
    for area in body.areas {
        areas::insert(&mut tx, id, area).await?;
    }
    let garden = load(&mut tx, id, GardenRole::Owner).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(garden)))
}

/// Get a garden with its whole plan.
#[utoipa::path(
    get, operation_id = "getGarden", path = "/v1/gardens/{garden_id}", tag = "gardens",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Garden), (status = 404, body = ErrorBody))
)]
pub async fn get(State(state): State<AppState>, garden: GardenAccess) -> ApiResult<Json<Garden>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden.id, garden.role).await?))
}

pub async fn load(db: &mut PgConnection, id: Uuid, role: GardenRole) -> ApiResult<Garden> {
    let (name, created_at) = sqlx::query_as("SELECT name, created_at FROM gardens WHERE id = $1")
        .bind(id)
        .fetch_optional(&mut *db)
        .await?
        .ok_or_else(|| ApiError::not_found("garden"))?;
    let areas = areas::load_all(&mut *db, id).await?;
    let species = sqlx::query_as("SELECT * FROM species WHERE garden_id = $1 ORDER BY lower(name)")
        .bind(id)
        .fetch_all(&mut *db)
        .await?;
    let plants = sqlx::query_as("SELECT * FROM plants WHERE garden_id = $1 ORDER BY id").bind(id).fetch_all(db).await?;
    Ok(Garden { id, name, role, created_at, areas, species, plants })
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateGarden {
    pub name: String,
}

/// Rename a garden.
#[utoipa::path(
    patch, operation_id = "updateGarden", path = "/v1/gardens/{garden_id}", tag = "gardens",
    params(("garden_id" = Uuid, Path)), request_body = UpdateGarden,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(id): EditableGarden,
    Json(body): Json<UpdateGarden>,
) -> ApiResult<StatusCode> {
    sqlx::query("UPDATE gardens SET name = $2, updated_at = now() WHERE id = $1")
        .bind(id)
        .bind(text("name", &body.name, 100)?)
        .execute(&state.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Delete a garden with everything in it. Only its owner can.
#[utoipa::path(
    delete, operation_id = "deleteGarden", path = "/v1/gardens/{garden_id}", tag = "gardens",
    params(("garden_id" = Uuid, Path)), 
    responses((status = 204), (status = 403, body = ErrorBody, description = "Not the owner"),
              (status = 404, body = ErrorBody))
)]
pub async fn delete(State(state): State<AppState>, OwnedGarden(id): OwnedGarden) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM gardens WHERE id = $1").bind(id).execute(&state.db).await?;
    Ok(StatusCode::NO_CONTENT)
}
