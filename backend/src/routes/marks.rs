//! What people mark things of the garden with: a star of their own, and tags they share.
use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::{EditableGarden, GardenAccess},
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, delete_from, lock_for_batch, text},
};

const MAX_NAME: usize = 40;
/// Of one garden, and of one thing.
const MAX_TAGS: i64 = 200;
const MAX_TAGS_OF_ONE: usize = 20;

/// What can have tags.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum SubjectKind {
    Species,
    Plant,
    Photo,
    Task,
    Event,
    Occurrence,
    Treatment,
    Check,
    Sighting,
}

impl SubjectKind {
    fn table(self) -> &'static str {
        match self {
            Self::Species => "species",
            Self::Plant => "plants",
            Self::Photo => "photos",
            Self::Task => "tasks",
            Self::Event => "events",
            Self::Occurrence => "occurrences",
            Self::Treatment => "treatments",
            Self::Check => "checks",
            Self::Sighting => "sightings",
        }
    }
}

/// Something of the garden: a record of this kind with this id.
#[derive(Clone, Copy, Debug, Serialize, Deserialize, ToSchema, sqlx::FromRow)]
pub struct Marked {
    pub kind: SubjectKind,
    #[sqlx(rename = "subject_id")]
    pub id: Uuid,
}

/// A tag and what it is on. What is in the trash, or was deleted for good, may still be here.
#[derive(Serialize, ToSchema)]
pub struct Tag {
    pub id: Uuid,
    #[schema(example = "do przesadzenia")]
    pub name: String,
    pub on: Vec<Marked>,
}

async fn check(db: &mut PgConnection, garden_id: Uuid, subject: Marked) -> ApiResult<()> {
    let table = subject.kind.table();
    let known: bool = sqlx::query_scalar(sqlx::AssertSqlSafe(format!(
        "SELECT EXISTS (SELECT 1 FROM {table} WHERE garden_id = $1 AND id = $2)"
    )))
    .bind(garden_id)
    .bind(subject.id)
    .fetch_one(db)
    .await?;
    if known { Ok(()) } else { Err(ApiError::not_found("record")) }
}

/// List the caller's favourites: species and photos. Nobody else sees them.
#[utoipa::path(
    get, operation_id = "listFavourites", path = "/v1/gardens/{garden_id}/favourites", tag = "marks",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Marked>), (status = 404, body = ErrorBody))
)]
pub async fn favourites(State(state): State<AppState>, garden: GardenAccess) -> ApiResult<Json<Vec<Marked>>> {
    let all = sqlx::query_as(
        "SELECT kind, subject_id FROM favourites WHERE garden_id = $1 AND user_id = $2 ORDER BY created_at, subject_id",
    )
    .bind(garden.id)
    .bind(garden.user_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(all))
}

#[derive(Deserialize, ToSchema)]
pub struct PutFavourite {
    #[serde(flatten)]
    pub subject: Marked,
    pub favourite: bool,
}

/// Make a species or a photo the caller's favourite, or not any more. The species or photo itself doesn't change.
#[utoipa::path(
    put, operation_id = "putFavourite", path = "/v1/gardens/{garden_id}/favourites", tag = "marks",
    params(("garden_id" = Uuid, Path)), request_body = PutFavourite,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many favourites"))
)]
pub async fn put_favourite(
    State(state): State<AppState>,
    garden: GardenAccess,
    Json(PutFavourite { subject, favourite }): Json<PutFavourite>,
) -> ApiResult<StatusCode> {
    if !matches!(subject.kind, SubjectKind::Species | SubjectKind::Photo) {
        return Err(ApiError::bad_request("only a species or a photo can be a favourite"));
    }
    let mut db = state.db.acquire().await?;
    let query = if favourite {
        check(&mut db, garden.id, subject).await?;
        check_room(&mut db, garden.id, "favourites").await?;
        "INSERT INTO favourites (garden_id, user_id, kind, subject_id) VALUES ($1, $2, $3, $4) ON CONFLICT DO NOTHING"
    } else {
        "DELETE FROM favourites WHERE garden_id = $1 AND user_id = $2 AND kind = $3 AND subject_id = $4"
    };
    sqlx::query(query)
        .bind(garden.id)
        .bind(garden.user_id)
        .bind(subject.kind)
        .bind(subject.id)
        .execute(&mut *db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn all_tags(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<Tag>> {
    let names: Vec<(Uuid, String)> =
        sqlx::query_as("SELECT id, name FROM tags WHERE garden_id = $1 ORDER BY lower(name), id")
            .bind(garden_id)
            .fetch_all(&mut *db)
            .await?;
    let on: Vec<(Uuid, SubjectKind, Uuid)> =
        sqlx::query_as("SELECT tag_id, kind, subject_id FROM tagged WHERE garden_id = $1 ORDER BY kind, subject_id")
            .bind(garden_id)
            .fetch_all(&mut *db)
            .await?;
    let mut tags: Vec<Tag> = names.into_iter().map(|(id, name)| Tag { id, name, on: Vec::new() }).collect();
    let places: std::collections::HashMap<Uuid, usize> = tags.iter().enumerate().map(|(i, t)| (t.id, i)).collect();
    for (tag, kind, id) in on {
        if let Some(&i) = places.get(&tag) {
            tags[i].on.push(Marked { kind, id });
        }
    }
    Ok(tags)
}

/// List the garden's tags by name, with what each is on.
#[utoipa::path(
    get, operation_id = "listTags", path = "/v1/gardens/{garden_id}/tags", tag = "marks",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Tag>), (status = 404, body = ErrorBody))
)]
pub async fn tags(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Tag>>> {
    Ok(Json(all_tags(&mut *state.db.acquire().await?, garden_id).await?))
}

#[derive(Deserialize, ToSchema)]
pub struct PutTagged {
    #[serde(flatten)]
    pub subject: Marked,
    /// All its tags by name; those it had and aren't here are taken off. Upper and lower case are the same, and a name
    /// not used yet makes a new tag.
    #[schema(example = json!(["do przycięcia", "obserwować"]))]
    pub tags: Vec<String>,
}

/// Say which tags something has. Gives back all tags of the garden.
#[utoipa::path(
    put, operation_id = "putTagged", path = "/v1/gardens/{garden_id}/tagged", tag = "marks",
    params(("garden_id" = Uuid, Path)), request_body = PutTagged,
    responses((status = 200, body = Vec<Tag>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many tags"))
)]
pub async fn put_tagged(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(PutTagged { subject, tags }): Json<PutTagged>,
) -> ApiResult<Json<Vec<Tag>>> {
    if tags.len() > MAX_TAGS_OF_ONE {
        return Err(ApiError::bad_request(format!("one thing can have at most {MAX_TAGS_OF_ONE} tags")));
    }
    let names = tags.iter().map(|t| text("tag", t, MAX_NAME)).collect::<ApiResult<Vec<_>>>()?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    check(&mut tx, garden_id, subject).await?;
    let mut ids = Vec::with_capacity(names.len());
    for name in names {
        sqlx::query("INSERT INTO tags (id, garden_id, name) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
            .bind(Uuid::now_v7())
            .bind(garden_id)
            .bind(&name)
            .execute(&mut *tx)
            .await?;
        let id: Uuid = sqlx::query_scalar("SELECT id FROM tags WHERE garden_id = $1 AND lower(name) = lower($2)")
            .bind(garden_id)
            .bind(&name)
            .fetch_one(&mut *tx)
            .await?;
        ids.push(id);
    }
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM tags WHERE garden_id = $1")
        .bind(garden_id)
        .fetch_one(&mut *tx)
        .await?;
    if count > MAX_TAGS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_TAGS} tags")));
    }
    sqlx::query("DELETE FROM tagged WHERE garden_id = $1 AND kind = $2 AND subject_id = $3 AND tag_id <> ALL ($4)")
        .bind(garden_id)
        .bind(subject.kind)
        .bind(subject.id)
        .bind(&ids)
        .execute(&mut *tx)
        .await?;
    sqlx::query(
        "INSERT INTO tagged (garden_id, kind, subject_id, tag_id) SELECT $1, $2, $3, unnest($4::uuid[])
         ON CONFLICT DO NOTHING",
    )
    .bind(garden_id)
    .bind(subject.kind)
    .bind(subject.id)
    .bind(&ids)
    .execute(&mut *tx)
    .await?;
    let all = all_tags(&mut tx, garden_id).await?;
    tx.commit().await?;
    Ok(Json(all))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateTag {
    pub name: String,
}

/// Rename a tag, on everything it is on.
#[utoipa::path(
    patch, operation_id = "updateTag", path = "/v1/gardens/{garden_id}/tags/{id}", tag = "marks",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateTag,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Another tag has this name"))
)]
pub async fn rename_tag(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateTag>,
) -> ApiResult<StatusCode> {
    let name = text("name", &body.name, MAX_NAME)?;
    let renamed = sqlx::query("UPDATE tags SET name = $3, updated_at = now() WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .bind(name)
        .execute(&state.db)
        .await
        .map_err(|e| match e.as_database_error() {
            Some(d) if d.is_unique_violation() => ApiError::conflict("another tag has this name"),
            _ => e.into(),
        })?;
    if renamed.rows_affected() == 0 { Err(ApiError::not_found("tag")) } else { Ok(StatusCode::NO_CONTENT) }
}

/// Delete a tag. What it was on stays.
#[utoipa::path(
    delete, operation_id = "deleteTag", path = "/v1/gardens/{garden_id}/tags/{id}", tag = "marks",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete_tag(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "tags", "tag", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
