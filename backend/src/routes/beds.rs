use std::collections::HashMap;

use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{areas::lock_size, season_notes::check_year};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, delete_from, double_option, notes, text},
};

const MAX_NAME: usize = 100;
/// The entries of the calendar one crop can be linked with, of each kind.
const MAX_LINKS: usize = 100;

/// A place where crops change from year to year: a raised bed, a patch or a part of the greenhouse.
#[derive(Serialize, ToSchema)]
pub struct Bed {
    pub id: Uuid,
    pub area_id: Uuid,
    #[schema(example = "Skrzynia przy tarasie")]
    pub name: String,
    /// `null`: not marked on the plan yet.
    pub place: Option<Rect>,
    /// What grew there and what is planned, the latest year first; in a year in the order of the stages.
    pub crops: Vec<Crop>,
}

/// A rectangle on an area, in metres from its top left corner.
#[derive(Clone, Copy, Debug, Serialize, Deserialize, ToSchema)]
pub struct Rect {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
}

/// What a crop is in the season of its bed.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[serde(rename_all = "snake_case")]
#[sqlx(type_name = "text", rename_all = "snake_case")]
pub enum Stage {
    /// Before the main one, such as spinach in early spring.
    Before,
    Main,
    /// After the main one, such as green manure in autumn.
    After,
}

/// A species grown in a bed in one season, or planned there. Many can grow at once.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Crop {
    pub id: Uuid,
    pub bed_id: Uuid,
    pub species_id: Uuid,
    /// The season it belongs to: garlic planted in October 2025 can be of 2026.
    pub year: i32,
    pub stage: Stage,
    /// The first day in the bed; `null`: not known.
    pub grown_from: Option<NaiveDate>,
    /// The last day in the bed; `null`: not known, or still growing.
    pub grown_to: Option<NaiveDate>,
    /// Grown at the same time as another crop of the bed on purpose, such as basil under tomatoes.
    pub companion: bool,
    pub notes: Option<String>,
    /// The work in the calendar it is linked with.
    pub task_ids: Vec<Uuid>,
    /// The events of the calendar it is linked with.
    pub event_ids: Vec<Uuid>,
}

const CROPS: &str = "SELECT c.*,
    ARRAY(SELECT task_id FROM crop_tasks t WHERE t.crop_id = c.id ORDER BY 1) AS task_ids,
    ARRAY(SELECT event_id FROM crop_events e WHERE e.crop_id = c.id ORDER BY 1) AS event_ids
  FROM crops c WHERE c.garden_id = $1 AND ($2::uuid IS NULL OR c.id = $2)
  ORDER BY c.year DESC, array_position(ARRAY['before', 'main', 'after'], c.stage), c.grown_from, c.id";

#[derive(sqlx::FromRow)]
struct BedRow {
    id: Uuid,
    area_id: Uuid,
    name: String,
    x: Option<f64>,
    y: Option<f64>,
    width: Option<f64>,
    height: Option<f64>,
}

impl BedRow {
    fn place(&self) -> Option<Rect> {
        Some(Rect { x: self.x?, y: self.y?, width: self.width?, height: self.height? })
    }

    fn with(self, crops: Vec<Crop>) -> Bed {
        Bed { place: self.place(), id: self.id, area_id: self.area_id, name: self.name, crops }
    }
}

/// List the beds by name, with what grew in each.
#[utoipa::path(
    get, operation_id = "listBeds", path = "/v1/gardens/{garden_id}/beds", tag = "beds",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Bed>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Bed>>> {
    let mut db = state.db.acquire().await?;
    let beds: Vec<BedRow> = sqlx::query_as("SELECT * FROM beds WHERE garden_id = $1 ORDER BY lower(name), id")
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?;
    let crops: Vec<Crop> = sqlx::query_as(CROPS).bind(garden_id).bind(None::<Uuid>).fetch_all(&mut *db).await?;
    let mut by_bed: HashMap<Uuid, Vec<Crop>> = HashMap::new();
    for crop in crops {
        by_bed.entry(crop.bed_id).or_default().push(crop);
    }
    Ok(Json(
        beds.into_iter()
            .map(|b| {
                let crops = by_bed.remove(&b.id).unwrap_or_default();
                b.with(crops)
            })
            .collect(),
    ))
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<BedRow>> {
    sqlx::query_as("SELECT * FROM beds WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

async fn with_crops(db: &mut PgConnection, garden_id: Uuid, bed: BedRow) -> ApiResult<Bed> {
    let mut crops: Vec<Crop> = sqlx::query_as(CROPS).bind(garden_id).bind(None::<Uuid>).fetch_all(db).await?;
    crops.retain(|c| c.bed_id == bed.id);
    Ok(bed.with(crops))
}

/// Run it in a transaction, which keeps the area's size locked.
async fn check_place(db: &mut PgConnection, garden_id: Uuid, area_id: Uuid, place: Option<Rect>) -> ApiResult<()> {
    let (width, height) = lock_size(db, garden_id, area_id).await?;
    let Some(r) = place else { return Ok(()) };
    let sides = [(r.x, r.width, width), (r.y, r.height, height)];
    // Tenths of metres don't add up exactly.
    if sides.iter().any(|(at, side, max)| !(*at >= 0.0 && *side > 0.0 && at + side <= f64::from(*max) + 1e-6)) {
        return Err(ApiError::bad_request("the bed is outside the area"));
    }
    if sides.iter().any(|(_, side, _)| *side < 0.2) {
        return Err(ApiError::bad_request("a bed must have at least 0.2 metres"));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct CreateBed {
    /// A new UUID chosen by the caller. Sending the same bed again then gives back the one already kept.
    pub id: Option<Uuid>,
    pub area_id: Uuid,
    #[schema(example = "Skrzynia przy tarasie")]
    pub name: String,
    /// Where it is on the area; it can be marked later.
    pub place: Option<Rect>,
}

/// Name a place where crops change.
#[utoipa::path(
    post, operation_id = "createBed", path = "/v1/gardens/{garden_id}/beds", tag = "beds",
    params(("garden_id" = Uuid, Path)), request_body = CreateBed,
    responses((status = 201, body = Bed), (status = 200, body = Bed, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many beds"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateBed>,
) -> ApiResult<(StatusCode, Json<Bed>)> {
    let name = text("name", &body.name, MAX_NAME)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut tx = state.db.begin().await?;
    if let Some(bed) = find(&mut tx, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(with_crops(&mut tx, garden_id, bed).await?)));
    }
    check_room(&mut tx, garden_id, "beds").await?;
    check_place(&mut tx, garden_id, body.area_id, body.place).await?;
    let created: Option<BedRow> = sqlx::query_as(
        "INSERT INTO beds (id, garden_id, area_id, name, x, y, width, height) VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
         ON CONFLICT (id) DO NOTHING RETURNING *",
    )
    .bind(id)
    .bind(garden_id)
    .bind(body.area_id)
    .bind(name)
    .bind(body.place.map(|p| p.x))
    .bind(body.place.map(|p| p.y))
    .bind(body.place.map(|p| p.width))
    .bind(body.place.map(|p| p.height))
    .fetch_optional(&mut *tx)
    .await?;
    let bed = created.ok_or_else(|| ApiError::conflict("this bed id is taken"))?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(bed.with(Vec::new()))))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateBed {
    pub name: Option<String>,
    /// Another area. Without a new `place` it isn't marked on the plan then.
    pub area_id: Option<Uuid>,
    /// `null`: not marked on the plan.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Rect>)]
    pub place: Option<Option<Rect>>,
}

/// Rename a bed, or change where it is. Its crops stay with it.
#[utoipa::path(
    patch, operation_id = "updateBed", path = "/v1/gardens/{garden_id}/beds/{id}", tag = "beds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateBed,
    responses((status = 200, body = Bed), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateBed>,
) -> ApiResult<Json<Bed>> {
    let name = body.name.map(|n| text("name", &n, MAX_NAME)).transpose()?;
    let mut tx = state.db.begin().await?;
    let old = find(&mut tx, garden_id, id).await?.ok_or_else(|| ApiError::not_found("bed"))?;
    let area_id = body.area_id.unwrap_or(old.area_id);
    let place = body.place.unwrap_or_else(|| old.place().filter(|_| area_id == old.area_id));
    if body.area_id.is_some() || body.place.is_some() {
        check_place(&mut tx, garden_id, area_id, place).await?;
    }
    let bed: BedRow = sqlx::query_as(
        "UPDATE beds SET name = COALESCE($3, name), area_id = $4, x = $5, y = $6, width = $7, height = $8, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(name)
    .bind(area_id)
    .bind(place.map(|p| p.x))
    .bind(place.map(|p| p.y))
    .bind(place.map(|p| p.width))
    .bind(place.map(|p| p.height))
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::not_found("bed"))?;
    let bed = with_crops(&mut tx, garden_id, bed).await?;
    tx.commit().await?;
    Ok(Json(bed))
}

/// Delete a bed with the history of its crops.
#[utoipa::path(
    delete, operation_id = "deleteBed", path = "/v1/gardens/{garden_id}/beds/{id}", tag = "beds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "beds", "bed", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct CreateCrop {
    /// A new UUID chosen by the caller. Sending the same crop again then gives back the one already kept.
    pub id: Option<Uuid>,
    pub species_id: Uuid,
    #[schema(example = 2026)]
    pub year: i32,
    pub stage: Stage,
    pub grown_from: Option<NaiveDate>,
    pub grown_to: Option<NaiveDate>,
    /// Whether it grows at the same time as another crop of the bed on purpose.
    #[serde(default)]
    pub companion: bool,
    pub notes: Option<String>,
    #[serde(default)]
    pub task_ids: Vec<Uuid>,
    #[serde(default)]
    pub event_ids: Vec<Uuid>,
}

fn check_days(from: Option<NaiveDate>, to: Option<NaiveDate>) -> ApiResult<()> {
    match (from, to) {
        (Some(from), Some(to)) if from > to => Err(ApiError::bad_request("grown_to is before grown_from")),
        _ => Ok(()),
    }
}

async fn check_species(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    sqlx::query_scalar::<_, i32>("SELECT 1 FROM species WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await?
        .map(|_| ())
        .ok_or_else(|| ApiError::not_found("species"))
}

async fn find_crop(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Crop>> {
    sqlx::query_as(CROPS).bind(garden_id).bind(Some(id)).fetch_optional(db).await
}

/// Links a crop with these entries of the calendar and no others.
async fn link(
    db: &mut PgConnection,
    garden_id: Uuid,
    crop: Uuid,
    tasks: Option<&[Uuid]>,
    events: Option<&[Uuid]>,
) -> ApiResult<()> {
    let kinds = [
        (
            tasks,
            "task",
            "DELETE FROM crop_tasks WHERE crop_id = $1",
            "INSERT INTO crop_tasks (crop_id, task_id) SELECT $1, id FROM tasks WHERE garden_id = $2 AND id = ANY($3)",
        ),
        (
            events,
            "event",
            "DELETE FROM crop_events WHERE crop_id = $1",
            "INSERT INTO crop_events (crop_id, event_id) SELECT $1, id FROM events WHERE garden_id = $2 AND id = ANY($3)",
        ),
    ];
    for (ids, what, clear, add) in kinds {
        let Some(ids) = ids else { continue };
        if ids.len() > MAX_LINKS {
            return Err(ApiError::bad_request(format!("a crop can be linked with at most {MAX_LINKS} {what}s")));
        }
        let mut ids = ids.to_vec();
        ids.sort_unstable();
        ids.dedup();
        sqlx::query(clear).bind(crop).execute(&mut *db).await?;
        let added = sqlx::query(add).bind(crop).bind(garden_id).bind(&ids).execute(&mut *db).await?;
        if added.rows_affected() != ids.len() as u64 {
            return Err(ApiError::not_found(what));
        }
    }
    Ok(())
}

/// Write down what grew in a bed, or plan what will.
#[utoipa::path(
    post, operation_id = "createCrop", path = "/v1/gardens/{garden_id}/beds/{id}/crops", tag = "beds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path, description = "The bed")), request_body = CreateCrop,
    responses((status = 201, body = Crop), (status = 200, body = Crop, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many crops"))
)]
pub async fn create_crop(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(bed_id): ItemId,
    Json(body): Json<CreateCrop>,
) -> ApiResult<(StatusCode, Json<Crop>)> {
    let year = check_year(body.year)?;
    let notes = notes(body.notes)?;
    check_days(body.grown_from, body.grown_to)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut tx = state.db.begin().await?;
    if let Some(crop) = find_crop(&mut tx, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(crop)));
    }
    find(&mut tx, garden_id, bed_id).await?.ok_or_else(|| ApiError::not_found("bed"))?;
    check_species(&mut tx, garden_id, body.species_id).await?;
    check_room(&mut tx, garden_id, "crops").await?;
    let created = sqlx::query(
        "INSERT INTO crops (id, garden_id, bed_id, species_id, year, stage, grown_from, grown_to, notes, companion)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) ON CONFLICT (id) DO NOTHING",
    )
    .bind(id)
    .bind(garden_id)
    .bind(bed_id)
    .bind(body.species_id)
    .bind(year)
    .bind(body.stage)
    .bind(body.grown_from)
    .bind(body.grown_to)
    .bind(notes)
    .bind(body.companion)
    .execute(&mut *tx)
    .await?;
    if created.rows_affected() == 0 {
        return Err(ApiError::conflict("this crop id is taken"));
    }
    link(&mut tx, garden_id, id, Some(&body.task_ids), Some(&body.event_ids)).await?;
    let crop = find_crop(&mut tx, garden_id, id).await?.ok_or_else(|| ApiError::not_found("crop"))?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(crop)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateCrop {
    /// Another bed.
    pub bed_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    pub year: Option<i32>,
    pub stage: Option<Stage>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub grown_from: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub grown_to: Option<Option<NaiveDate>>,
    pub companion: Option<bool>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// Instead of those linked before.
    pub task_ids: Option<Vec<Uuid>>,
    /// Instead of those linked before.
    pub event_ids: Option<Vec<Uuid>>,
}

/// Change a crop.
#[utoipa::path(
    patch, operation_id = "updateCrop", path = "/v1/gardens/{garden_id}/crops/{id}", tag = "beds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateCrop,
    responses((status = 200, body = Crop), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update_crop(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateCrop>,
) -> ApiResult<Json<Crop>> {
    let year = body.year.map(check_year).transpose()?;
    let mut tx = state.db.begin().await?;
    let old = find_crop(&mut tx, garden_id, id).await?.ok_or_else(|| ApiError::not_found("crop"))?;
    let (from, to) = (body.grown_from.unwrap_or(old.grown_from), body.grown_to.unwrap_or(old.grown_to));
    check_days(from, to)?;
    if let Some(bed) = body.bed_id {
        find(&mut tx, garden_id, bed).await?.ok_or_else(|| ApiError::not_found("bed"))?;
    }
    if let Some(species) = body.species_id {
        check_species(&mut tx, garden_id, species).await?;
    }
    sqlx::query(
        "UPDATE crops SET bed_id = COALESCE($3, bed_id), species_id = COALESCE($4, species_id), year = COALESCE($5, year),
           stage = COALESCE($6, stage), grown_from = $7, grown_to = $8, notes = CASE WHEN $9 THEN $10 ELSE notes END,
           companion = COALESCE($11, companion), updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.bed_id)
    .bind(body.species_id)
    .bind(year)
    .bind(body.stage)
    .bind(from)
    .bind(to)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(body.companion)
    .execute(&mut *tx)
    .await?;
    link(&mut tx, garden_id, id, body.task_ids.as_deref(), body.event_ids.as_deref()).await?;
    let crop = find_crop(&mut tx, garden_id, id).await?.ok_or_else(|| ApiError::not_found("crop"))?;
    tx.commit().await?;
    Ok(Json(crop))
}

/// Delete a crop. The entries of the calendar it was linked with stay.
#[utoipa::path(
    delete, operation_id = "deleteCrop", path = "/v1/gardens/{garden_id}/crops/{id}", tag = "beds",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete_crop(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "crops", "crop", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
