use axum::{
    extract::{Multipart, State},
    http::{StatusCode, header},
    response::IntoResponse,
};
use chrono::{DateTime, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use sqlx::{AssertSqlSafe, PgConnection};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{sections, trash};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{check_batch, double_option, lock_for_batch, non_blank, notes},
    photos::{Version, read_file},
};

const MAX_PHOTOS: i64 = 10_000;
/// One file and some room for the texts.
pub const MAX_BODY: usize = 26 * 1024 * 1024;

/// A photo of a plant, of a species in general, of a product's label, or of the garden. It can also belong to work in the
/// calendar. Get the picture from its `/image`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Photo {
    pub id: Uuid,
    /// The plant's species. `null` when no plant was named, and for a product's label.
    pub species_id: Option<Uuid>,
    /// `null` for a photo of the species in general, and once the plant is taken off the plan.
    pub plant_id: Option<Uuid>,
    /// The pest or disease in the photo.
    pub occurrence_id: Option<Uuid>,
    /// The check the photo was taken at.
    pub check_id: Option<Uuid>,
    /// The product whose label is in the photo.
    pub product_id: Option<Uuid>,
    /// The tool or machine in the photo, which shows nothing else then.
    pub equipment_id: Option<Uuid>,
    /// The packet of seeds in the photo, which shows nothing else then.
    pub seed_id: Option<Uuid>,
    /// The purchase whose receipt is in the photo, which shows nothing else then.
    pub expense_id: Option<Uuid>,
    /// The harvest it is of, whatever else it shows.
    pub harvest_id: Option<Uuid>,
    /// The task the photo was added to, planned or done.
    pub task_id: Option<Uuid>,
    /// The event of the calendar it is in.
    pub event_id: Option<Uuid>,
    /// The section of the garden it was taken in. `null`: the whole garden, or nobody said.
    pub section_id: Option<Uuid>,
    /// Someone chose to leave it without a section or a plant, so there is nothing to ask about.
    pub general: bool,
    /// The day it was taken.
    pub taken_on: NaiveDate,
    pub notes: Option<String>,
    /// In pixels.
    pub width: i32,
    pub height: i32,
    pub created_at: DateTime<Utc>,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct PhotoFilter {
    pub plant_id: Option<Uuid>,
    pub species_id: Option<Uuid>,
    /// Photos of this occurrence of a pest or disease, those from its checks too.
    pub occurrence_id: Option<Uuid>,
    /// Photos of this product's label. Labels are left out otherwise.
    pub product_id: Option<Uuid>,
    /// Photos of this tool or machine. They are left out otherwise.
    pub equipment_id: Option<Uuid>,
    /// Photos of this packet of seeds. They are left out otherwise.
    pub seed_id: Option<Uuid>,
    /// Receipts of this purchase. They are left out otherwise.
    pub expense_id: Option<Uuid>,
    /// Photos of this harvest.
    pub harvest_id: Option<Uuid>,
    /// Photos of this task.
    pub task_id: Option<Uuid>,
    /// Photos of this event.
    pub event_id: Option<Uuid>,
    /// Photos put in this section. Those of plants that only stand in it are not among them.
    pub section_id: Option<Uuid>,
    /// `true`: photos of all tasks.
    pub of_tasks: Option<bool>,
    /// `true`: all photos of the garden, but labels, equipment, packets of seeds and receipts.
    pub all: Option<bool>,
    /// Only photos taken on this day or later.
    pub from: Option<NaiveDate>,
    /// Only photos taken on this day or earlier.
    pub to: Option<NaiveDate>,
}

/// List photos, oldest first.
///
/// With `plant_id`, `species_id` or `occurrence_id`, those added to tasks too. Without any of these, or `product_id`,
/// `equipment_id`, `seed_id`, `expense_id`, `harvest_id`, `task_id`, `event_id`, `section_id`, `of_tasks` or `all`, only photos of plants and species that are in no task.
#[utoipa::path(
    get, operation_id = "listPhotos", path = "/v1/gardens/{garden_id}/photos", tag = "photos",
    params(("garden_id" = Uuid, Path), PhotoFilter),
    responses((status = 200, body = Vec<Photo>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<PhotoFilter>,
) -> ApiResult<Json<Vec<Photo>>> {
    let photos = sqlx::query_as(
        "SELECT * FROM photos WHERE garden_id = $1 AND ($2::uuid IS NULL OR plant_id = $2)
           AND ($3::uuid IS NULL OR species_id = $3) AND ($4::date IS NULL OR taken_on >= $4)
           AND ($5::date IS NULL OR taken_on <= $5) AND ($6::uuid IS NULL OR occurrence_id = $6)
           AND ($8::uuid IS NULL OR task_id = $8) AND (NOT $9 OR task_id IS NOT NULL)
           AND ($11::uuid IS NULL OR event_id = $11) AND ($12::uuid IS NULL OR section_id = $12)
           AND product_id IS NOT DISTINCT FROM $7 AND equipment_id IS NOT DISTINCT FROM $13
           AND seed_id IS NOT DISTINCT FROM $14 AND expense_id IS NOT DISTINCT FROM $15 AND ($16::uuid IS NULL OR harvest_id = $16)
           AND ($10 OR $9 OR num_nonnulls($2, $3, $6, $7, $8, $11, $12, $13, $14, $15, $16) > 0 OR (task_id IS NULL AND species_id IS NOT NULL))
         ORDER BY taken_on, created_at, id",
    )
    .bind(garden_id)
    .bind(filter.plant_id)
    .bind(filter.species_id)
    .bind(filter.from)
    .bind(filter.to)
    .bind(filter.occurrence_id)
    .bind(filter.product_id)
    .bind(filter.task_id)
    .bind(filter.of_tasks.unwrap_or_default())
    .bind(filter.all.unwrap_or_default())
    .bind(filter.event_id)
    .bind(filter.section_id)
    .bind(filter.equipment_id)
    .bind(filter.seed_id)
    .bind(filter.expense_id)
    .bind(filter.harvest_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(photos))
}

/// The form of `POST …/photos`, for the OpenAPI document.
#[derive(ToSchema)]
#[allow(dead_code)]
pub struct PhotoForm {
    /// A new UUID chosen by the caller. Sending the same photo again, when it is unclear whether it arrived, then
    /// gives back the one already kept.
    id: Option<Uuid>,
    /// The plant in the photo.
    plant_id: Option<Uuid>,
    /// For a photo of a species in general. Not needed with `plant_id`.
    species_id: Option<Uuid>,
    /// For a photo of a pest or disease already recorded. The plant is known from it, so give nothing else.
    occurrence_id: Option<Uuid>,
    /// For a photo taken at a check already recorded. Give nothing else.
    check_id: Option<Uuid>,
    /// For a photo of a product's label. Give nothing else.
    product_id: Option<Uuid>,
    /// For a photo of a tool or a machine. Give nothing else.
    equipment_id: Option<Uuid>,
    /// For a photo of a packet of seeds. Give nothing else.
    seed_id: Option<Uuid>,
    /// For a photo of a receipt. Give nothing else.
    expense_id: Option<Uuid>,
    /// The harvest in the photo. Give also its plant or species, and it will be among their photos too.
    harvest_id: Option<Uuid>,
    /// The work in the calendar the photo is added to, planned or done. Give also a plant or a species when one is in
    /// the photo, and it will be among its photos too. A photo of neither shows the garden in general.
    task_id: Option<Uuid>,
    /// The event of the calendar the photo is added to, instead of a task.
    event_id: Option<Uuid>,
    /// The section of the garden it was taken in, on its own or next to a plant or anything else but a product.
    section_id: Option<Uuid>,
    /// The day the photo was taken, in the user's time zone.
    taken_on: NaiveDate,
    notes: Option<String>,
    /// A JPEG, PNG or WebP image, at most 25 MB. It is scaled down to 1920 pixels and its metadata is dropped.
    #[schema(value_type = String, format = Binary)]
    file: Vec<u8>,
}

#[derive(Default)]
struct Fields {
    id: Option<Uuid>,
    shows: Shows,
    section_id: Option<Uuid>,
    taken_on: Option<NaiveDate>,
    notes: Option<String>,
    file: Option<Vec<u8>>,
}

impl Fields {
    async fn read(mut form: Multipart) -> ApiResult<Self> {
        let bad = |e: axum::extract::multipart::MultipartError| ApiError::bad_request(e.body_text());
        let mut fields = Self::default();
        while let Some(field) = form.next_field().await.map_err(bad)? {
            let name = field.name().unwrap_or_default().to_owned();
            if name == "file" {
                fields.file = Some(read_file(field).await.map_err(bad)?);
                continue;
            }
            let Some(value) = non_blank(Some(field.text().await.map_err(bad)?)) else { continue };
            let wrong = || ApiError::bad_request(format!("{name} is not valid"));
            let id = || Uuid::parse_str(&value).map_err(|_| wrong());
            match name.as_str() {
                "id" => fields.id = Some(id()?),
                "plant_id" => fields.shows.plant_id = Some(id()?),
                "species_id" => fields.shows.species_id = Some(id()?),
                "occurrence_id" => fields.shows.occurrence_id = Some(id()?),
                "check_id" => fields.shows.check_id = Some(id()?),
                "product_id" => fields.shows.product_id = Some(id()?),
                "equipment_id" => fields.shows.equipment_id = Some(id()?),
                "seed_id" => fields.shows.seed_id = Some(id()?),
                "expense_id" => fields.shows.expense_id = Some(id()?),
                "harvest_id" => fields.shows.harvest_id = Some(id()?),
                "task_id" => fields.shows.task_id = Some(id()?),
                "event_id" => fields.shows.event_id = Some(id()?),
                "section_id" => fields.section_id = Some(id()?),
                "taken_on" => fields.taken_on = Some(value.parse().map_err(|_| wrong())?),
                "notes" => fields.notes = notes(Some(value))?,
                _ => {}
            }
        }
        Ok(fields)
    }
}

/// What a photo shows: one of these, or none (a species next to its plant does no harm). And the task or event it is in and the
/// harvest it is of, if any.
#[derive(Clone, Copy, Default, sqlx::FromRow)]
struct Shows {
    species_id: Option<Uuid>,
    plant_id: Option<Uuid>,
    #[sqlx(default)]
    occurrence_id: Option<Uuid>,
    #[sqlx(default)]
    check_id: Option<Uuid>,
    #[sqlx(default)]
    product_id: Option<Uuid>,
    #[sqlx(default)]
    equipment_id: Option<Uuid>,
    #[sqlx(default)]
    seed_id: Option<Uuid>,
    #[sqlx(default)]
    expense_id: Option<Uuid>,
    #[sqlx(default)]
    harvest_id: Option<Uuid>,
    #[sqlx(default)]
    task_id: Option<Uuid>,
    #[sqlx(default)]
    event_id: Option<Uuid>,
    /// Where a problem of a whole section is.
    #[sqlx(default)]
    section_id: Option<Uuid>,
}

impl Shows {
    /// What a photo that shows nothing of the garden is of.
    fn alone(&self) -> Option<Uuid> {
        self.product_id.or(self.equipment_id).or(self.seed_id).or(self.expense_id)
    }

    /// Fills in the rest, e.g. the species of the plant.
    async fn complete(self, db: &mut PgConnection, garden_id: Uuid) -> ApiResult<Self> {
        let plant_or_species = self.plant_id.or(self.species_id);
        let given = [
            plant_or_species,
            self.occurrence_id,
            self.check_id,
            self.product_id,
            self.equipment_id,
            self.seed_id,
            self.expense_id,
        ];
        if given.iter().flatten().count() > 1 {
            return Err(ApiError::bad_request(
                "give only one of plant_id, species_id, occurrence_id, check_id, product_id, equipment_id, seed_id, expense_id",
            ));
        }
        if self.task_id.is_some() && self.event_id.is_some() {
            return Err(ApiError::bad_request("give only one of task_id, event_id"));
        }
        if self.alone().is_some() && self.task_id.or(self.event_id).or(self.harvest_id).is_some() {
            return Err(ApiError::bad_request(
                "a photo of a product's label, a tool, seeds or a receipt has no task_id, event_id or harvest_id",
            ));
        }
        for (id, what, query) in [
            (self.task_id, "task", "SELECT EXISTS (SELECT 1 FROM tasks WHERE garden_id = $1 AND id = $2)"),
            (self.event_id, "event", "SELECT EXISTS (SELECT 1 FROM events WHERE garden_id = $1 AND id = $2)"),
            (self.harvest_id, "harvest", "SELECT EXISTS (SELECT 1 FROM harvests WHERE garden_id = $1 AND id = $2)"),
        ] {
            let Some(id) = id else { continue };
            let exists: bool = sqlx::query_scalar(query).bind(garden_id).bind(id).fetch_one(&mut *db).await?;
            if !exists {
                return Err(ApiError::not_found(what));
            }
        }
        let (query, id, what) = match self {
            Self { product_id: Some(id), .. } => (
                "SELECT NULL::uuid AS species_id, NULL::uuid AS plant_id, id AS product_id FROM products
                 WHERE garden_id = $1 AND id = $2",
                id,
                "product",
            ),
            Self { equipment_id: Some(id), .. } => (
                "SELECT NULL::uuid AS species_id, NULL::uuid AS plant_id, id AS equipment_id FROM equipment
                 WHERE garden_id = $1 AND id = $2",
                id,
                "equipment",
            ),
            Self { seed_id: Some(id), .. } => (
                "SELECT NULL::uuid AS species_id, NULL::uuid AS plant_id, id AS seed_id FROM seed_packets
                 WHERE garden_id = $1 AND id = $2",
                id,
                "seeds",
            ),
            Self { expense_id: Some(id), .. } => (
                "SELECT NULL::uuid AS species_id, NULL::uuid AS plant_id, id AS expense_id FROM expenses
                 WHERE garden_id = $1 AND id = $2",
                id,
                "expense",
            ),
            Self { check_id: Some(id), .. } => (
                "SELECT COALESCE(c.species_id, o.species_id) AS species_id, COALESCE(c.plant_id, o.plant_id) AS plant_id,
                   o.id AS occurrence_id, c.id AS check_id, o.section_id
                 FROM checks c LEFT JOIN occurrences o ON o.id = c.occurrence_id WHERE c.garden_id = $1 AND c.id = $2",
                id,
                "check",
            ),
            Self { occurrence_id: Some(id), .. } => (
                "SELECT species_id, plant_id, id AS occurrence_id, section_id FROM occurrences WHERE garden_id = $1 AND id = $2",
                id,
                "occurrence",
            ),
            Self { plant_id: Some(id), .. } => {
                ("SELECT species_id, id AS plant_id FROM plants WHERE garden_id = $1 AND id = $2", id, "plant")
            }
            Self { species_id: Some(id), .. } => (
                "SELECT id AS species_id, NULL::uuid AS plant_id FROM species WHERE garden_id = $1 AND id = $2",
                id,
                "species",
            ),
            _ => return Ok(self),
        };
        let shows: Self = sqlx::query_as(query)
            .bind(garden_id)
            .bind(id)
            .fetch_optional(db)
            .await?
            .ok_or_else(|| ApiError::not_found(what))?;
        Ok(Self { task_id: self.task_id, event_id: self.event_id, harvest_id: self.harvest_id, ..shows })
    }
}

/// `alone`: what is in a photo that shows nothing of the garden.
async fn check_section(
    db: &mut PgConnection,
    garden_id: Uuid,
    section: Option<Uuid>,
    alone: Option<Uuid>,
) -> ApiResult<()> {
    let Some(id) = section else { return Ok(()) };
    if alone.is_some() {
        return Err(ApiError::bad_request("a photo of a product's label, a tool, seeds or a receipt is in no section"));
    }
    sections::check(db, garden_id, id).await
}

pub async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Photo>> {
    sqlx::query_as("SELECT * FROM photos WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

/// The photos that show only things of one kind, such as tools, or one of these, oldest first. `column` points at the thing.
pub async fn of_things(
    db: &mut PgConnection,
    garden_id: Uuid,
    column: &'static str,
    id: Option<Uuid>,
) -> sqlx::Result<Vec<Photo>> {
    sqlx::query_as(AssertSqlSafe(format!(
        "SELECT * FROM photos WHERE garden_id = $1 AND {column} IS NOT NULL AND ($2::uuid IS NULL OR {column} = $2)
         ORDER BY taken_on, created_at, id"
    )))
    .bind(garden_id)
    .bind(id)
    .fetch_all(db)
    .await
}

/// Deletes for good the photos that show only a thing that is being deleted, also those in the trash, which can't come back
/// without it. Gives their ids, to remove the files once that is committed.
pub async fn delete_of_thing(
    db: &mut PgConnection,
    garden_id: Uuid,
    column: &'static str,
    id: Uuid,
) -> sqlx::Result<Vec<Uuid>> {
    let mut files: Vec<Uuid> = sqlx::query_scalar(AssertSqlSafe(format!(
        "DELETE FROM photos WHERE garden_id = $1 AND {column} = $2 RETURNING id"
    )))
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    files.extend(trash::forget_photos_of(db, garden_id, column, id).await?);
    Ok(files)
}

/// Add a photo of a plant, of a species in general, of a product's label, or of the garden, also to work in the calendar.
///
/// A photo of a plant records no pest or disease: that is an occurrence, made separately.
#[utoipa::path(
    post, operation_id = "createPhoto", path = "/v1/gardens/{garden_id}/photos", tag = "photos",
    params(("garden_id" = Uuid, Path)),
    request_body(content = PhotoForm, content_type = "multipart/form-data"),
    responses((status = 201, body = Photo), (status = 200, body = Photo, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many photos"),
              (status = 503, body = ErrorBody, description = "Too many photos at once, or too slow; try again"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    form: Multipart,
) -> ApiResult<(StatusCode, Json<Photo>)> {
    let (fields, _place) = state.photos.receive(Fields::read(form)).await?;
    let taken_on = fields.taken_on.ok_or_else(|| ApiError::bad_request("taken_on is needed"))?;
    let file = fields.file.ok_or_else(|| ApiError::bad_request("file is needed"))?;
    let id = fields.id.unwrap_or_else(Uuid::now_v7);

    // No connection is held while the picture is worked on.
    {
        let mut db = state.db.acquire().await?;
        if let Some(photo) = find(&mut db, garden_id, id).await? {
            return Ok((StatusCode::OK, Json(photo)));
        }
        fields.shows.complete(&mut db, garden_id).await?;
        check_section(&mut db, garden_id, fields.section_id, fields.shows.alone()).await?;
        let count: i64 = sqlx::query_scalar("SELECT count(*) FROM photos WHERE garden_id = $1")
            .bind(garden_id)
            .fetch_one(&mut *db)
            .await?;
        if count >= MAX_PHOTOS {
            return Err(ApiError::conflict(format!("a garden can have at most {MAX_PHOTOS} photos")));
        }
    }
    let (width, height) = state.photos.save(garden_id, id, file).await?;

    let mut db = state.db.acquire().await?;
    let inserted: ApiResult<Option<Photo>> = async {
        let shows = fields.shows.complete(&mut db, garden_id).await?;
        Ok(sqlx::query_as(
            "INSERT INTO photos (id, garden_id, species_id, plant_id, occurrence_id, check_id, product_id, task_id, taken_on,
               notes, width, height, event_id, section_id, equipment_id, seed_id,
               expense_id, harvest_id)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16, $17, $18) ON CONFLICT (id) DO NOTHING RETURNING *",
        )
        .bind(id)
        .bind(garden_id)
        .bind(shows.species_id)
        .bind(shows.plant_id)
        .bind(shows.occurrence_id)
        .bind(shows.check_id)
        .bind(shows.product_id)
        .bind(shows.task_id)
        .bind(taken_on)
        .bind(fields.notes)
        .bind(width as i32)
        .bind(height as i32)
        .bind(shows.event_id)
        .bind(fields.section_id.or(shows.section_id))
        .bind(shows.equipment_id)
        .bind(shows.seed_id)
        .bind(shows.expense_id)
        .bind(shows.harvest_id)
        .fetch_optional(&mut *db)
        .await?)
    }
    .await;
    match inserted {
        Ok(Some(photo)) => Ok((StatusCode::CREATED, Json(photo))),
        failed => {
            // The same photo sent twice at once: the other request keeps it, and the files are the same.
            if let Some(photo) = find(&mut db, garden_id, id).await? {
                return Ok((StatusCode::OK, Json(photo)));
            }
            state.photos.remove(garden_id, id).await;
            Err(failed.err().unwrap_or_else(|| ApiError::conflict("this photo id is taken")))
        }
    }
}

#[derive(Clone, Copy, Default, Deserialize, ToSchema)]
#[serde(rename_all = "snake_case")]
pub enum PhotoSize {
    /// At most 1920 pixels on the longer side; 2560 in photos added until 26 December 2026.
    #[default]
    Full,
    /// At most 480 pixels, for lists.
    Small,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct ImageQuery {
    /// Default `full`.
    #[serde(default)]
    #[param(inline)]
    pub size: PhotoSize,
}

/// The picture itself, as JPEG; also that of a sighting, by its `photo_id`. It never changes, so it can be cached for good.
#[utoipa::path(
    get, operation_id = "getPhotoImage", path = "/v1/gardens/{garden_id}/photos/{id}/image", tag = "photos",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path), ImageQuery),
    responses((status = 200, body = Vec<u8>, content_type = "image/jpeg"), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody))
)]
pub async fn image(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Query(query): Query<ImageQuery>,
) -> ApiResult<impl IntoResponse> {
    let exists: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM photos WHERE garden_id = $1 AND id = $2)
           OR EXISTS (SELECT 1 FROM sightings WHERE garden_id = $1 AND photo_id = $2)
           OR EXISTS (SELECT 1 FROM trash WHERE garden_id = $1 AND id = $2)",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_one(&state.db)
    .await?;
    let version = match query.size {
        PhotoSize::Full => Version::Full,
        PhotoSize::Small => Version::Small,
    };
    let file = if exists { state.photos.read(garden_id, id, version).await? } else { None };
    let file = file.ok_or_else(|| ApiError::not_found("photo"))?;
    let headers =
        [(header::CONTENT_TYPE, "image/jpeg"), (header::CACHE_CONTROL, "private, max-age=31536000, immutable")];
    Ok((headers, file))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdatePhoto {
    pub taken_on: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// Moves the photo to another plant, and to its species. `null`: it shows the species in general.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    /// Moves the photo to another species in general, off its plant. Not together with a `plant_id`. `null`: it shows
    /// the garden, and no plant.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub species_id: Option<Option<Uuid>>,
    /// Adds the photo to work in the calendar, and takes it out of an event. `null` takes it out; the photo stays.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub task_id: Option<Option<Uuid>>,
    /// Adds the photo to an event of the calendar, and takes it out of work. `null` takes it out; the photo stays.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub event_id: Option<Option<Uuid>>,
    /// Makes it a photo of a harvest, whatever else it shows. `null` takes it out; the photo stays.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub harvest_id: Option<Option<Uuid>>,
    /// Links the photo with a recorded pest or disease, and with its plant. `null` only takes the link away.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub occurrence_id: Option<Option<Uuid>>,
    /// Links the photo with a check, and with its plant. `null` only takes the link away.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub check_id: Option<Option<Uuid>>,
    /// Puts the photo in a section of the garden, whatever else it shows. `null`: the whole garden. Moving the photo to
    /// another plant doesn't change it.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub section_id: Option<Option<Uuid>>,
    /// `true`: the photo stays without a section or a plant on purpose.
    pub general: Option<bool>,
}

/// Change a photo's day, notes, or what it shows.
#[utoipa::path(
    patch, operation_id = "updatePhoto", path = "/v1/gardens/{garden_id}/photos/{id}", tag = "photos",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdatePhoto,
    responses((status = 200, body = Photo), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdatePhoto>,
) -> ApiResult<Json<Photo>> {
    Ok(Json(change(&mut *state.db.acquire().await?, garden_id, id, body).await?))
}

async fn change(db: &mut PgConnection, garden_id: Uuid, id: Uuid, body: UpdatePhoto) -> ApiResult<Photo> {
    let old = find(&mut *db, garden_id, id).await?.ok_or_else(|| ApiError::not_found("photo"))?;
    let new = Shows {
        plant_id: body.plant_id.flatten(),
        species_id: body.species_id.flatten(),
        occurrence_id: body.occurrence_id.flatten(),
        check_id: body.check_id.flatten(),
        // Into one entry of the calendar, out of the other.
        task_id: body.task_id.unwrap_or(old.task_id.filter(|_| body.event_id.flatten().is_none())),
        event_id: body.event_id.unwrap_or(old.event_id.filter(|_| body.task_id.flatten().is_none())),
        harvest_id: body.harvest_id.unwrap_or(old.harvest_id),
        ..Shows::default()
    };
    let moved = new.plant_id.or(new.species_id).or(new.occurrence_id).or(new.check_id).is_some();
    let links = [
        &body.plant_id,
        &body.species_id,
        &body.occurrence_id,
        &body.check_id,
        &body.task_id,
        &body.event_id,
        &body.harvest_id,
    ];
    let alone = old.product_id.or(old.equipment_id).or(old.seed_id).or(old.expense_id);
    if alone.is_some() && links.iter().any(|field| field.is_some()) {
        return Err(ApiError::bad_request(
            "a photo of a product's label, a tool, seeds or a receipt can't show anything else",
        ));
    }
    check_section(&mut *db, garden_id, body.section_id.flatten(), alone).await?;
    if new.plant_id.is_some() && new.species_id.is_some() {
        return Err(ApiError::bad_request("give plant_id or species_id, not both"));
    }
    let shows = if moved {
        new.complete(&mut *db, garden_id).await?
    } else {
        // Off its plant, a photo doesn't show the pest on that plant either.
        let off_species = body.species_id.is_some();
        let off_plant = off_species || body.plant_id.is_some();
        let off_occurrence = off_plant || body.occurrence_id.is_some();
        // Checks the task, the event and the harvest.
        Shows { task_id: new.task_id, event_id: new.event_id, harvest_id: new.harvest_id, ..Shows::default() }
            .complete(&mut *db, garden_id)
            .await?;
        Shows {
            species_id: old.species_id.filter(|_| !off_species),
            plant_id: old.plant_id.filter(|_| !off_plant),
            occurrence_id: old.occurrence_id.filter(|_| !off_occurrence),
            check_id: old.check_id.filter(|_| !off_occurrence && body.check_id.is_none()),
            task_id: new.task_id,
            event_id: new.event_id,
            harvest_id: new.harvest_id,
            ..Shows::default()
        }
    };
    let section = body.section_id.or(shows.section_id.map(Some));
    sqlx::query_as(
        "UPDATE photos SET taken_on = COALESCE($3, taken_on), notes = CASE WHEN $4 THEN $5 ELSE notes END,
           plant_id = $6, species_id = $7, occurrence_id = $8, check_id = $9, task_id = $10, event_id = $11,
           section_id = CASE WHEN $12 THEN $13 ELSE section_id END, general = COALESCE($14, general),
           harvest_id = $15,   updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.taken_on)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(shows.plant_id)
    .bind(shows.species_id)
    .bind(shows.occurrence_id)
    .bind(shows.check_id)
    .bind(shows.task_id)
    .bind(shows.event_id)
    .bind(section.is_some())
    .bind(section.flatten())
    .bind(body.general)
    .bind(shows.harvest_id)
    .fetch_optional(db)
    .await?
    .ok_or_else(|| ApiError::not_found("photo"))
}

/// Delete a photo. It stays in the trash for 30 days.
#[utoipa::path(
    delete, operation_id = "deletePhoto", path = "/v1/gardens/{garden_id}/photos/{id}", tag = "photos",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    remove(&mut tx, garden_id, id).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn remove(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    if trash::put_photos(db, garden_id, &[id]).await? == 0 {
        return Err(ApiError::not_found("photo"));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct PhotoBatch {
    /// Photos to delete, which stay in the trash for 30 days. Done first.
    #[serde(default)]
    pub delete: Vec<Uuid>,
    #[serde(default)]
    pub update: Vec<PhotoChange>,
}

#[derive(Deserialize, ToSchema)]
pub struct PhotoChange {
    pub id: Uuid,
    #[serde(flatten)]
    pub change: UpdatePhoto,
}

/// The records after the changes, in the order they were sent.
#[derive(Serialize, ToSchema)]
pub struct PhotoBatchResult {
    pub updated: Vec<Photo>,
}

/// Change and delete many photos at once.
///
/// At most 1000 items. All of it is done, or nothing: an error says which item is wrong, e.g. `update[3]: photo not
/// found`.
#[utoipa::path(
    post, operation_id = "batchPhotos", path = "/v1/gardens/{garden_id}/photos/batch", tag = "photos",
    params(("garden_id" = Uuid, Path)), request_body = PhotoBatch,
    responses((status = 200, body = PhotoBatchResult), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody))
)]
pub async fn batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<PhotoBatch>,
) -> ApiResult<Json<PhotoBatchResult>> {
    check_batch(&[body.delete.len(), body.update.len()])?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    for (i, id) in body.delete.iter().enumerate() {
        remove(&mut tx, garden_id, *id).await.map_err(|e| e.at("delete", i))?;
    }
    let mut updated = Vec::with_capacity(body.update.len());
    for (i, item) in body.update.into_iter().enumerate() {
        updated.push(change(&mut tx, garden_id, item.id, item.change).await.map_err(|e| e.at("update", i))?);
    }
    tx.commit().await?;
    Ok(Json(PhotoBatchResult { updated }))
}
