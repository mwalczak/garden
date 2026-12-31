use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::events::{self, subject};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, delete_from, double_option, text},
};

const MAX_TEXT: usize = 4000;

/// A conclusion for the next season, to read when it is planned. It is not work, so it has no date and is never overdue. It
/// stays when what it is about is deleted.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct SeasonNote {
    pub id: Uuid,
    /// The season it was drawn from, not the one it is for.
    #[schema(example = 2026)]
    pub year: i32,
    #[schema(example = "Posadzić pomidory w większych odstępach")]
    pub text: String,
    /// The plant's species, or the species it is about in general.
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    /// The event it is about, instead of a plant or a species.
    pub event_id: Option<Uuid>,
    /// An important one, to show before the others.
    pub pinned: bool,
}

const COLUMNS: &str = "id, year, text, species_id, plant_id, event_id, pinned";

/// List the conclusions for next seasons, those of the latest year first.
#[utoipa::path(
    get, operation_id = "listSeasonNotes", path = "/v1/gardens/{garden_id}/season-notes", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<SeasonNote>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<SeasonNote>>> {
    let notes = sqlx::query_as("SELECT * FROM season_notes WHERE garden_id = $1 ORDER BY year DESC, created_at, id")
        .bind(garden_id)
        .fetch_all(&state.db)
        .await?;
    Ok(Json(notes))
}

pub fn check_year(year: i32) -> ApiResult<i32> {
    if (1900..=2200).contains(&year) { Ok(year) } else { Err(ApiError::bad_request("year must be from 1900 to 2200")) }
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<SeasonNote>> {
    sqlx::query_as("SELECT * FROM season_notes WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await
}

#[derive(Deserialize, ToSchema)]
pub struct CreateSeasonNote {
    /// A new UUID chosen by the caller. Sending the same note again then gives back the one already kept.
    pub id: Option<Uuid>,
    #[schema(example = 2026)]
    pub year: i32,
    #[schema(example = "Posadzić pomidory w większych odstępach")]
    pub text: String,
    /// The plant it is about.
    pub plant_id: Option<Uuid>,
    /// The species it is about in general. Not needed with `plant_id`.
    pub species_id: Option<Uuid>,
    /// The event it is about, instead of a plant or a species.
    pub event_id: Option<Uuid>,
    #[serde(default)]
    pub pinned: bool,
}

/// Note down a conclusion for the next season.
#[utoipa::path(
    post, operation_id = "createSeasonNote", path = "/v1/gardens/{garden_id}/season-notes", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = CreateSeasonNote,
    responses((status = 201, body = SeasonNote), (status = 200, body = SeasonNote, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many notes"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateSeasonNote>,
) -> ApiResult<(StatusCode, Json<SeasonNote>)> {
    let (year, text) = (check_year(body.year)?, text("text", &body.text, MAX_TEXT)?);
    if body.event_id.is_some() && (body.plant_id.is_some() || body.species_id.is_some()) {
        return Err(ApiError::bad_request("a note is about an event, or about a plant or species"));
    }
    let mut db = state.db.acquire().await?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    if let Some(note) = find(&mut db, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(note)));
    }
    check_room(&mut db, garden_id, "season_notes").await?;
    if let Some(event) = body.event_id {
        events::find(&mut db, garden_id, event).await?.ok_or_else(|| ApiError::not_found("event"))?;
    }
    let (plant_id, species_id) = subject(&mut db, garden_id, body.plant_id, body.species_id).await?;
    let created = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO season_notes (id, garden_id, year, text, species_id, plant_id, event_id, pinned)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) ON CONFLICT (id) DO NOTHING RETURNING {COLUMNS}",
    )))
    .bind(id)
    .bind(garden_id)
    .bind(year)
    .bind(text)
    .bind(species_id)
    .bind(plant_id)
    .bind(body.event_id)
    .bind(body.pinned)
    .fetch_optional(&mut *db)
    .await?;
    match created {
        Some(note) => Ok((StatusCode::CREATED, Json(note))),
        // Sent twice at once.
        None => match find(&mut db, garden_id, id).await? {
            Some(note) => Ok((StatusCode::OK, Json(note))),
            None => Err(ApiError::conflict("this note id is taken")),
        },
    }
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSeasonNote {
    pub year: Option<i32>,
    pub text: Option<String>,
    pub pinned: Option<bool>,
    /// Another plant, with its species. `null`: the species in general.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    /// A species in general, and no plant. `null`: neither.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub species_id: Option<Option<Uuid>>,
}

/// Change a conclusion for the next season. One that gets a plant or a species is no longer about its event.
#[utoipa::path(
    patch, operation_id = "updateSeasonNote", path = "/v1/gardens/{garden_id}/season-notes/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSeasonNote,
    responses((status = 200, body = SeasonNote), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSeasonNote>,
) -> ApiResult<Json<SeasonNote>> {
    let year = body.year.map(check_year).transpose()?;
    let text = body.text.map(|value| text("text", &value, MAX_TEXT)).transpose()?;
    let mut db = state.db.acquire().await?;
    let old = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::not_found("note"))?;
    let (plant_id, species_id) = match (body.plant_id, body.species_id) {
        (Some(Some(plant)), _) => subject(&mut db, garden_id, Some(plant), None).await?,
        (_, Some(species)) => subject(&mut db, garden_id, None, species).await?,
        (Some(None), None) => (None, old.species_id),
        (None, None) => (old.plant_id, old.species_id),
    };
    sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE season_notes SET year = COALESCE($3, year), text = COALESCE($4, text), plant_id = $5, species_id = $6,
           event_id = CASE WHEN $6::uuid IS NULL THEN event_id END, pinned = COALESCE($7, pinned), updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING {COLUMNS}",
    )))
    .bind(garden_id)
    .bind(id)
    .bind(year)
    .bind(text)
    .bind(plant_id)
    .bind(species_id)
    .bind(body.pinned)
    .fetch_optional(&mut *db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("note"))
}

/// Delete a conclusion.
#[utoipa::path(
    delete, operation_id = "deleteSeasonNote", path = "/v1/gardens/{garden_id}/season-notes/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "season_notes", "note", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
