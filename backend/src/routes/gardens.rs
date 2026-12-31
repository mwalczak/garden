use axum::{extract::State, http::StatusCode};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    areas::{self, Area, NewArea},
    plants::Plant,
    sections::{self, Section},
    species::{self, Species},
    yearly_dates::{self, YearlyDate},
};
use crate::{
    AppState,
    auth::{EditableGarden, GardenAccess, GardenRole, OwnedGarden, Principal, email_key},
    error::{ApiError, ApiResult, ErrorBody},
    extract::Json,
    hints::{GrowingHints, HINTS},
    models::{MoonPhase, PlantKind, double_option, text},
    moon::{self, MoonAdvice},
};

const MAX_GARDENS: i64 = 20;
const MAX_REST_YEARS: i32 = 10;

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

/// Where a garden is. Sunrise, sunset, moonrise and moonset depend on it.
#[derive(Clone, Serialize, Deserialize, ToSchema)]
pub struct Location {
    /// The town or village, for people.
    #[schema(example = "Piaseczno")]
    pub place: String,
    /// Kept to 0.01 of a degree, about a kilometre.
    #[schema(example = 52.08)]
    pub latitude: f64,
    #[schema(example = 21.02)]
    pub longitude: f64,
    /// Its name in the IANA database.
    #[schema(example = "Europe/Warsaw")]
    pub time_zone: String,
}

pub(super) fn check_position(latitude: f64, longitude: f64, time_zone: &str) -> ApiResult<()> {
    if !(-90.0..=90.0).contains(&latitude) || !(-180.0..=180.0).contains(&longitude) {
        return Err(ApiError::bad_request("latitude must be from -90 to 90 and longitude from -180 to 180"));
    }
    if time_zone.parse::<chrono_tz::Tz>().is_err() {
        return Err(ApiError::bad_request("time_zone is not a known time zone, such as Europe/Warsaw"));
    }
    Ok(())
}

impl Location {
    fn checked(self) -> ApiResult<Self> {
        check_position(self.latitude, self.longitude, &self.time_zone)?;
        let round = |degrees: f64| (degrees * 100.0).round() / 100.0;
        Ok(Self {
            place: text("place", &self.place, 100)?,
            latitude: round(self.latitude),
            longitude: round(self.longitude),
            time_zone: self.time_zone,
        })
    }
}

/// A whole garden: everything needed to draw its plan.
#[derive(Serialize, ToSchema)]
pub struct Garden {
    pub id: Uuid,
    pub name: String,
    /// What the caller may do.
    pub role: GardenRole,
    pub created_at: DateTime<Utc>,
    /// `null` until someone picks a place, and through the public link.
    pub location: Option<Location>,
    /// Days of these phases of the moon are for rest: the calendar advises against sowing and planting.
    pub rest_phases: Vec<MoonPhase>,
    /// The same for all gardens.
    pub moon_advice: MoonAdvice,
    /// The same for all gardens.
    pub growing_hints: GrowingHints,
    /// What the calendar reminds of every year, from January. Empty through the public link.
    pub yearly_dates: Vec<YearlyDate>,
    /// Crop rotation: the same species is pointed out when it grew in the bed in so many years before; 0 for never.
    #[schema(example = 3)]
    pub crop_rest_years: i32,
    pub areas: Vec<Area>,
    /// By number. Empty through the public link.
    pub sections: Vec<Section>,
    /// By name, also those in the archive.
    pub species: Vec<Species>,
    /// Those on the plan.
    pub plants: Vec<Plant>,
    /// Those in the archive, off the plan. Empty through the public link.
    pub archived_plants: Vec<Plant>,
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
           (SELECT count(*) FROM plants p WHERE p.garden_id = g.id AND p.archived_at IS NULL) AS plants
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
/// It starts with a default list of species, and the "ice saints" of May in its calendar.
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
    yearly_dates::insert_default(&mut tx, id).await?;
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

#[derive(sqlx::FromRow)]
struct GardenRow {
    name: String,
    created_at: DateTime<Utc>,
    place: Option<String>,
    latitude: Option<f64>,
    longitude: Option<f64>,
    time_zone: Option<String>,
    rest_phases: Vec<MoonPhase>,
    crop_rest_years: i32,
}

pub async fn load(db: &mut PgConnection, id: Uuid, role: GardenRole) -> ApiResult<Garden> {
    let row: GardenRow = sqlx::query_as("SELECT * FROM gardens WHERE id = $1")
        .bind(id)
        .fetch_optional(&mut *db)
        .await?
        .ok_or_else(|| ApiError::not_found("garden"))?;
    let location = match (row.place, row.latitude, row.longitude, row.time_zone) {
        (Some(place), Some(latitude), Some(longitude), Some(time_zone)) => {
            Some(Location { place, latitude, longitude, time_zone })
        }
        _ => None,
    };
    let areas = areas::load_all(&mut *db, id).await?;
    let sections = sections::load(&mut *db, id, None).await?;
    let species = species::load_all(&mut *db, id).await?;
    let yearly_dates = yearly_dates::load_all(&mut *db, id).await?;
    let plants: Vec<Plant> =
        sqlx::query_as("SELECT * FROM plants WHERE garden_id = $1 ORDER BY id").bind(id).fetch_all(db).await?;
    let (archived_plants, plants) = plants.into_iter().partition(|p| p.archived_at.is_some());
    Ok(Garden {
        id,
        name: row.name,
        role,
        created_at: row.created_at,
        location,
        rest_phases: row.rest_phases,
        moon_advice: moon::ADVICE,
        growing_hints: HINTS,
        yearly_dates,
        crop_rest_years: row.crop_rest_years,
        areas,
        sections,
        species,
        plants,
        archived_plants,
    })
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateGarden {
    pub name: Option<String>,
    /// Where the garden is; `GET /v1/places` finds a place by its name. `null` forgets it.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Location>)]
    pub location: Option<Option<Location>>,
    /// The whole new list; empty for no rest days.
    pub rest_phases: Option<Vec<MoonPhase>>,
    /// 0 to 10.
    pub crop_rest_years: Option<i32>,
}

/// Rename a garden, say where it is, or choose its rest days and how long crops rest.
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
    let moved = body.location.is_some();
    let location = body.location.flatten().map(Location::checked).transpose()?;
    if body.crop_rest_years.is_some_and(|years| !(0..=MAX_REST_YEARS).contains(&years)) {
        return Err(ApiError::bad_request(format!("crop_rest_years must be from 0 to {MAX_REST_YEARS}")));
    }
    let rest_phases = body.rest_phases.map(|mut phases| {
        phases.sort_by_key(|p| *p as u8);
        phases.dedup();
        phases
    });
    sqlx::query(
        "UPDATE gardens SET name = COALESCE($2, name), rest_phases = COALESCE($3, rest_phases),
           place = CASE WHEN $4 THEN $5 ELSE place END, latitude = CASE WHEN $4 THEN $6 ELSE latitude END,
           longitude = CASE WHEN $4 THEN $7 ELSE longitude END,
           time_zone = CASE WHEN $4 THEN $8 ELSE time_zone END,
           crop_rest_years = COALESCE($9, crop_rest_years), updated_at = now()
         WHERE id = $1",
    )
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 100)).transpose()?)
    .bind(rest_phases)
    .bind(moved)
    .bind(location.as_ref().map(|l| &l.place))
    .bind(location.as_ref().map(|l| l.latitude))
    .bind(location.as_ref().map(|l| l.longitude))
    .bind(location.as_ref().map(|l| &l.time_zone))
    .bind(body.crop_rest_years)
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
    state.photos.remove_garden(id).await;
    Ok(StatusCode::NO_CONTENT)
}
