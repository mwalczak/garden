use axum::{
    extract::{Multipart, State},
    http::StatusCode,
};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, double_option, optional},
    photos::read_file,
};

/// A season of any year: spring from March, summer from June, autumn from September, winter from December.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize, ToSchema, sqlx::Type)]
#[serde(rename_all = "lowercase")]
#[sqlx(type_name = "text", rename_all = "lowercase")]
pub enum Season {
    Spring,
    Summer,
    Autumn,
    Winter,
}

/// An animal seen in the garden. It has a name, a photo, or both.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Sighting {
    pub id: Uuid,
    /// `null` when the user doesn't know what it is.
    #[schema(example = "Jeż")]
    pub name: Option<String>,
    /// The first day of the period it was seen in; `null` when it isn't known.
    pub seen_from: Option<NaiveDate>,
    /// The last day of the period. The same as `seen_from` for a sighting on one day.
    pub seen_to: Option<NaiveDate>,
    /// The seasons it is seen in, whatever the year; all four: the whole year. Empty when it has days or it isn't known.
    pub seasons: Vec<Season>,
    /// Get the picture from `/v1/gardens/{garden_id}/photos/{photo_id}/image`. It is not among the garden's photos.
    pub photo_id: Option<Uuid>,
}

const COLUMNS: &str = "id, name, seen_from, seen_to, seasons, photo_id";

/// List animals seen in the garden, the latest first and those without a date last.
#[utoipa::path(
    get, operation_id = "listSightings", path = "/v1/gardens/{garden_id}/sightings", tag = "sightings",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Sighting>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Sighting>>> {
    let sightings = sqlx::query_as(
        "SELECT * FROM sightings WHERE garden_id = $1 ORDER BY seen_to DESC NULLS LAST, seen_from DESC, id DESC",
    )
    .bind(garden_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(sightings))
}

/// The form of `POST …/sightings`, for the OpenAPI document. A `name` or a `file` is needed.
#[derive(ToSchema)]
#[allow(dead_code)]
pub struct SightingForm {
    #[schema(example = "Jeż")]
    name: Option<String>,
    /// The day, or the first day of a period, e.g. `2026-06-01` for summer.
    seen_from: Option<NaiveDate>,
    /// The last day of a period, e.g. `2026-08-31` for summer. Default: the same as `seen_from`.
    seen_to: Option<NaiveDate>,
    /// Instead of days: the seasons it is seen in, whatever the year, separated by commas.
    #[schema(example = "spring,summer")]
    seasons: Option<String>,
    /// A JPEG, PNG or WebP image, at most 25 MB. It is scaled down to 1920 pixels and its metadata is dropped.
    #[schema(value_type = Option<String>, format = Binary)]
    file: Option<Vec<u8>>,
}

/// The form of `PUT …/photo`, for the OpenAPI document.
#[derive(ToSchema)]
#[allow(dead_code)]
pub struct SightingPhotoForm {
    /// A JPEG, PNG or WebP image, at most 25 MB.
    #[schema(value_type = String, format = Binary)]
    file: Vec<u8>,
}

#[derive(Default)]
struct Fields {
    name: Option<String>,
    seen_from: Option<NaiveDate>,
    seen_to: Option<NaiveDate>,
    seasons: Vec<Season>,
    file: Option<Vec<u8>>,
}

impl Fields {
    async fn read(mut form: Multipart) -> ApiResult<Self> {
        let bad = |e: axum::extract::multipart::MultipartError| ApiError::bad_request(e.body_text());
        let mut fields = Self::default();
        while let Some(field) = form.next_field().await.map_err(bad)? {
            let name = field.name().unwrap_or_default().to_owned();
            if name == "file" {
                fields.file = Some(read_file(field).await.map_err(bad)?).filter(|file| !file.is_empty());
                continue;
            }
            let value = field.text().await.map_err(bad)?;
            let day = || match value.trim() {
                "" => Ok(None),
                day => day.parse().map(Some).map_err(|_| ApiError::bad_request(format!("{name} is not valid"))),
            };
            match name.as_str() {
                "name" => fields.name = animal(Some(value))?,
                "seen_from" => fields.seen_from = day()?,
                "seen_to" => fields.seen_to = day()?,
                "seasons" => {
                    let names = value.split(',').map(str::trim).filter(|name| !name.is_empty());
                    let list = names.map(|name| serde_json::from_value(name.into())).collect::<Result<_, _>>();
                    fields.seasons =
                        in_order(list.map_err(|_| ApiError::bad_request("seasons: spring, summer, autumn, winter"))?);
                }
                _ => {}
            }
        }
        Ok(fields)
    }
}

fn animal(name: Option<String>) -> ApiResult<Option<String>> {
    optional("name", name, 200)
}

/// A single day is a period of one day.
fn period(from: Option<NaiveDate>, to: Option<NaiveDate>) -> ApiResult<(Option<NaiveDate>, Option<NaiveDate>)> {
    match (from, to) {
        (Some(from), None) => Ok((Some(from), Some(from))),
        (None, Some(_)) => Err(ApiError::bad_request("seen_to needs seen_from")),
        (Some(from), Some(to)) if to < from => Err(ApiError::bad_request("seen_to is before seen_from")),
        both => Ok(both),
    }
}

fn in_order(mut seasons: Vec<Season>) -> Vec<Season> {
    seasons.sort();
    seasons.dedup();
    seasons
}

fn check_one_way(seen_from: Option<NaiveDate>, seasons: &[Season]) -> ApiResult<()> {
    if seen_from.is_some() && !seasons.is_empty() {
        return Err(ApiError::bad_request("give either days or seasons"));
    }
    Ok(())
}

fn nothing() -> ApiError {
    ApiError::bad_request("a sighting needs a name or a photo")
}

/// Add an animal seen in the garden.
#[utoipa::path(
    post, operation_id = "createSighting", path = "/v1/gardens/{garden_id}/sightings", tag = "sightings",
    params(("garden_id" = Uuid, Path)),
    request_body(content = SightingForm, content_type = "multipart/form-data"),
    responses((status = 201, body = Sighting), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many sightings"),
              (status = 503, body = ErrorBody, description = "Too many photos at once, or too slow; try again"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    form: Multipart,
) -> ApiResult<(StatusCode, Json<Sighting>)> {
    let (fields, _place) = state.photos.receive(Fields::read(form)).await?;
    let (seen_from, seen_to) = period(fields.seen_from, fields.seen_to)?;
    check_one_way(seen_from, &fields.seasons)?;
    if fields.name.is_none() && fields.file.is_none() {
        return Err(nothing());
    }
    check_room(&mut *state.db.acquire().await?, garden_id, "sightings").await?;
    let photo_id = match fields.file {
        Some(file) => Some(save(&state, garden_id, file).await?),
        None => None,
    };
    let created = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO sightings (id, garden_id, name, seen_from, seen_to, seasons, photo_id)
         VALUES ($1, $2, $3, $4, $5, $6, $7)
         RETURNING {COLUMNS}",
    )))
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(fields.name)
    .bind(seen_from)
    .bind(seen_to)
    .bind(fields.seasons)
    .bind(photo_id)
    .fetch_one(&state.db)
    .await;
    if created.is_err() {
        drop_file(&state, garden_id, photo_id).await;
    }
    Ok((StatusCode::CREATED, Json(created?)))
}

async fn save(state: &AppState, garden_id: Uuid, file: Vec<u8>) -> ApiResult<Uuid> {
    let id = Uuid::now_v7();
    state.photos.save(garden_id, id, file).await?;
    Ok(id)
}

async fn drop_file(state: &AppState, garden_id: Uuid, photo_id: Option<Uuid>) {
    if let Some(id) = photo_id {
        state.photos.remove(garden_id, id).await;
    }
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSighting {
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub name: Option<Option<String>>,
    /// When it was seen. Changes together with `seen_to`; `null`: it isn't known.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub seen_from: Option<Option<NaiveDate>>,
    /// Left out or `null`: the same day as `seen_from`.
    pub seen_to: Option<NaiveDate>,
    /// The seasons it is seen in, whatever the year; they take the place of its days, and new days take theirs.
    pub seasons: Option<Vec<Season>>,
}

/// Change a sighting's name or when it was. The photo has its own operations.
#[utoipa::path(
    patch, operation_id = "updateSighting", path = "/v1/gardens/{garden_id}/sightings/{id}", tag = "sightings",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSighting,
    responses((status = 200, body = Sighting), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSighting>,
) -> ApiResult<Json<Sighting>> {
    let (seen_from, seen_to) = period(body.seen_from.flatten(), body.seen_to)?;
    let seasons = body.seasons.map(in_order);
    check_one_way(seen_from, seasons.as_deref().unwrap_or_default())?;
    let to_seasons = seasons.as_ref().is_some_and(|seasons| !seasons.is_empty());
    let seasons = if seen_from.is_some() { Some(vec![]) } else { seasons };
    sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE sightings SET name = CASE WHEN $3 THEN $4 ELSE name END,
           seen_from = CASE WHEN $5 THEN $6 ELSE seen_from END, seen_to = CASE WHEN $5 THEN $7 ELSE seen_to END,
           seasons = COALESCE($8, seasons), updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING {COLUMNS}",
    )))
    .bind(garden_id)
    .bind(id)
    .bind(body.name.is_some())
    .bind(animal(body.name.flatten())?)
    .bind(body.seen_from.is_some() || to_seasons)
    .bind(seen_from)
    .bind(seen_to)
    .bind(seasons)
    .fetch_optional(&state.db)
    .await
    .map_err(needs_something)?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("sighting"))
}

fn needs_something(e: sqlx::Error) -> ApiError {
    match &e {
        sqlx::Error::Database(db) if db.constraint() == Some("sightings_name_or_photo") => nothing(),
        _ => e.into(),
    }
}

/// Changes the photo and gives the sighting with the photo it had before.
async fn set_photo(
    db: &mut PgConnection,
    garden_id: Uuid,
    id: Uuid,
    photo_id: Option<Uuid>,
) -> ApiResult<(Sighting, Option<Uuid>)> {
    let old: Option<Uuid> =
        sqlx::query_scalar("SELECT photo_id FROM sightings WHERE garden_id = $1 AND id = $2 FOR UPDATE")
            .bind(garden_id)
            .bind(id)
            .fetch_optional(&mut *db)
            .await?
            .ok_or_else(|| ApiError::not_found("sighting"))?;
    let sighting = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE sightings SET photo_id = $2, updated_at = now() WHERE id = $1 RETURNING {COLUMNS}",
    )))
    .bind(id)
    .bind(photo_id)
    .fetch_one(&mut *db)
    .await
    .map_err(needs_something)?;
    Ok((sighting, old))
}

/// Add a photo to a sighting, or replace the one it has.
#[utoipa::path(
    put, operation_id = "setSightingPhoto", path = "/v1/gardens/{garden_id}/sightings/{id}/photo", tag = "sightings",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    request_body(content = SightingPhotoForm, content_type = "multipart/form-data"),
    responses((status = 200, body = Sighting), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 503, body = ErrorBody, description = "Too many photos at once, or too slow; try again"))
)]
pub async fn put_photo(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    form: Multipart,
) -> ApiResult<Json<Sighting>> {
    let (fields, _place) = state.photos.receive(Fields::read(form)).await?;
    let file = fields.file.ok_or_else(|| ApiError::bad_request("file is needed"))?;
    let photo_id = save(&state, garden_id, file).await?;
    let changed: ApiResult<_> = async {
        let mut tx = state.db.begin().await?;
        let changed = set_photo(&mut tx, garden_id, id, Some(photo_id)).await?;
        tx.commit().await?;
        Ok(changed)
    }
    .await;
    if changed.is_err() {
        drop_file(&state, garden_id, Some(photo_id)).await;
    }
    let (sighting, old) = changed?;
    drop_file(&state, garden_id, old).await;
    Ok(Json(sighting))
}

/// Delete a sighting's photo for good. Refused when it has no name.
#[utoipa::path(
    delete, operation_id = "deleteSightingPhoto", path = "/v1/gardens/{garden_id}/sightings/{id}/photo",
    tag = "sightings", params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 200, body = Sighting), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn delete_photo(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<Json<Sighting>> {
    let mut tx = state.db.begin().await?;
    let (sighting, old) = set_photo(&mut tx, garden_id, id, None).await?;
    tx.commit().await?;
    drop_file(&state, garden_id, old).await;
    Ok(Json(sighting))
}

/// Delete a sighting with its photo.
#[utoipa::path(
    delete, operation_id = "deleteSighting", path = "/v1/gardens/{garden_id}/sightings/{id}", tag = "sightings",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let photo_id: Option<Uuid> =
        sqlx::query_scalar("DELETE FROM sightings WHERE garden_id = $1 AND id = $2 RETURNING photo_id")
            .bind(garden_id)
            .bind(id)
            .fetch_optional(&state.db)
            .await?
            .ok_or_else(|| ApiError::not_found("sighting"))?;
    drop_file(&state, garden_id, photo_id).await;
    Ok(StatusCode::NO_CONTENT)
}
