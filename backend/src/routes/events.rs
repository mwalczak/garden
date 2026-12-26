use axum::{extract::State, http::StatusCode};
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
    models::{check_room, delete_from, double_option, notes, text},
};

const MAX_NAME: usize = 200;

/// Something to remember in the calendar, with photos: those with its `event_id`. It is not work, so it is never done nor
/// overdue.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Event {
    pub id: Uuid,
    #[schema(example = "Pierwsze kwiaty magnolii")]
    pub name: String,
    pub day: NaiveDate,
    pub notes: Option<String>,
    /// The plant's species, or the species it is about in general.
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    /// The first of its kind in its season, such as the first crocus: those of the same name are compared between years.
    pub first_sign: bool,
}

const COLUMNS: &str = "id, name, day, notes, species_id, plant_id, first_sign";

/// List events, oldest first.
#[utoipa::path(
    get, operation_id = "listEvents", path = "/v1/gardens/{garden_id}/events", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Event>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Event>>> {
    let events = sqlx::query_as("SELECT * FROM events WHERE garden_id = $1 ORDER BY day, id")
        .bind(garden_id)
        .fetch_all(&state.db)
        .await?;
    Ok(Json(events))
}

/// A species is not needed with `plant_id`: it is the plant's.
pub async fn subject(
    db: &mut PgConnection,
    garden_id: Uuid,
    plant_id: Option<Uuid>,
    species_id: Option<Uuid>,
) -> ApiResult<(Option<Uuid>, Option<Uuid>)> {
    let (query, id, what) = match (plant_id, species_id) {
        (Some(id), _) => ("SELECT species_id FROM plants WHERE garden_id = $1 AND id = $2", id, "plant"),
        (None, Some(id)) => ("SELECT id FROM species WHERE garden_id = $1 AND id = $2", id, "species"),
        (None, None) => return Ok((None, None)),
    };
    let species = sqlx::query_scalar(query).bind(garden_id).bind(id).fetch_optional(db).await?;
    Ok((plant_id, Some(species.ok_or_else(|| ApiError::not_found(what))?)))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateEvent {
    /// A new UUID chosen by the caller. Sending the same event again then gives back the one already kept.
    pub id: Option<Uuid>,
    #[schema(example = "Pierwsze kwiaty magnolii")]
    pub name: String,
    pub day: NaiveDate,
    pub notes: Option<String>,
    /// The plant it is about.
    pub plant_id: Option<Uuid>,
    /// The species it is about in general. Not needed with `plant_id`.
    pub species_id: Option<Uuid>,
    /// Whether it is the first of its kind in its season. Name it as in other years, so that they are compared.
    #[serde(default)]
    pub first_sign: bool,
}

/// Add an event to the calendar.
///
/// Then send its photos with its `event_id`, or change that of photos already sent.
#[utoipa::path(
    post, operation_id = "createEvent", path = "/v1/gardens/{garden_id}/events", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = CreateEvent,
    responses((status = 201, body = Event), (status = 200, body = Event, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many events"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateEvent>,
) -> ApiResult<(StatusCode, Json<Event>)> {
    let name = text("name", &body.name, MAX_NAME)?;
    let notes = notes(body.notes)?;
    let mut db = state.db.acquire().await?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    if let Some(event) = find(&mut db, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(event)));
    }
    check_room(&mut db, garden_id, "events").await?;
    let (plant_id, species_id) = subject(&mut db, garden_id, body.plant_id, body.species_id).await?;
    let created = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO events (id, garden_id, name, day, notes, species_id, plant_id, first_sign)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
         ON CONFLICT (id) DO NOTHING RETURNING {COLUMNS}",
    )))
    .bind(id)
    .bind(garden_id)
    .bind(name)
    .bind(body.day)
    .bind(notes)
    .bind(species_id)
    .bind(plant_id)
    .bind(body.first_sign)
    .fetch_optional(&mut *db)
    .await?;
    match created {
        Some(event) => Ok((StatusCode::CREATED, Json(event))),
        // Sent twice at once.
        None => match find(&mut db, garden_id, id).await? {
            Some(event) => Ok((StatusCode::OK, Json(event))),
            None => Err(ApiError::conflict("this event id is taken")),
        },
    }
}

pub async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Event>> {
    sqlx::query_as("SELECT * FROM events WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateEvent {
    pub name: Option<String>,
    pub day: Option<NaiveDate>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// Another plant, with its species. `null`: the species in general.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    /// A species in general, and no plant. `null`: neither.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub species_id: Option<Option<Uuid>>,
    pub first_sign: Option<bool>,
}

/// Change an event. Its photos keep the days they were taken on.
#[utoipa::path(
    patch, operation_id = "updateEvent", path = "/v1/gardens/{garden_id}/events/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateEvent,
    responses((status = 200, body = Event), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateEvent>,
) -> ApiResult<Json<Event>> {
    let name = body.name.map(|name| text("name", &name, MAX_NAME)).transpose()?;
    let mut db = state.db.acquire().await?;
    let old = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::not_found("event"))?;
    let (plant_id, species_id) = match (body.plant_id, body.species_id) {
        (Some(Some(plant)), _) => subject(&mut db, garden_id, Some(plant), None).await?,
        (_, Some(species)) => subject(&mut db, garden_id, None, species).await?,
        (Some(None), None) => (None, old.species_id),
        (None, None) => (old.plant_id, old.species_id),
    };
    sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE events SET name = COALESCE($3, name), day = COALESCE($4, day), notes = CASE WHEN $5 THEN $6 ELSE notes END,
           plant_id = $7, species_id = $8, first_sign = COALESCE($9, first_sign), updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING {COLUMNS}",
    )))
    .bind(garden_id)
    .bind(id)
    .bind(name)
    .bind(body.day)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(plant_id)
    .bind(species_id)
    .bind(body.first_sign)
    .fetch_optional(&mut *db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("event"))
}

/// Delete an event. Its photos stay.
#[utoipa::path(
    delete, operation_id = "deleteEvent", path = "/v1/gardens/{garden_id}/events/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "events", "event", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
