//! Icons that stand for species: shared ones, and those each garden adds.
use anyhow::Context;
use axum::{
    extract::State,
    http::{StatusCode, header},
    response::IntoResponse,
};
use base64::{Engine, engine::general_purpose::STANDARD};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path, Query},
    icons::{MAX_FILE, Picture, draw},
    models::{PlantKind, lock_for_batch, text},
};

/// A file in base64, and the rest of the request.
pub const MAX_BODY: usize = MAX_FILE / 3 * 4 + 64 * 1024;
const MAX_ICONS: i64 = 500;
const MAX_KEYWORDS: usize = 20;

/// An icon a species can have in place of its emoji.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Icon {
    /// Never changes, whatever the icon is called; a species refers to it with `icon_key`.
    #[schema(example = "own-karczoch")]
    pub key: String,
    #[schema(example = "Karczoch")]
    pub name: String,
    /// The group it is listed in.
    pub kind: PlantKind,
    /// Other names it is found by.
    pub keywords: Vec<String>,
    /// Of the picture: it changes only with the picture, so one kept under this hash needn't be downloaded again.
    pub hash: String,
    /// Added in this garden, and seen only there; otherwise it is shared by all gardens and can't be changed.
    pub own: bool,
}

const FIELDS: &str = "key, name, kind, keywords, hash, garden_id IS NOT NULL AS own";

/// All icons a garden can use.
#[derive(Serialize, ToSchema)]
pub struct IconCatalogue {
    /// Changes whenever anything in `icons` does.
    pub version: String,
    pub icons: Vec<Icon>,
}

pub async fn load_all(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<Icon>> {
    sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "SELECT {FIELDS} FROM icons WHERE garden_id = $1 OR garden_id IS NULL ORDER BY lower(name), key"
    )))
    .bind(garden_id)
    .fetch_all(db)
    .await
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct IconQuery {
    /// Only icons with all these words in their name or keywords, ignoring case and Polish accents.
    pub q: Option<String>,
    pub kind: Option<PlantKind>,
}

/// List the icons the garden's species can have, by name: the shared ones and the garden's own.
#[utoipa::path(
    get, operation_id = "listIcons", path = "/v1/gardens/{garden_id}/icons", tag = "icons",
    params(("garden_id" = Uuid, Path), IconQuery),
    responses((status = 200, body = IconCatalogue), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(query): Query<IconQuery>,
) -> ApiResult<Json<IconCatalogue>> {
    let mut icons = load_all(&mut *state.db.acquire().await?, garden_id).await?;
    let version = serde_json::to_vec(&icons).context("icons serialize")?;
    let version = hex::encode(&Sha256::digest(version)[..8]);
    let words = plain(query.q.as_deref().unwrap_or(""));
    icons.retain(|icon| {
        let names = plain(&format!("{} {}", icon.name, icon.keywords.join(" ")));
        query.kind.is_none_or(|k| k == icon.kind) && words.split_whitespace().all(|w| names.contains(w))
    });
    Ok(Json(IconCatalogue { version, icons }))
}

/// Lower case without Polish accents.
fn plain(s: &str) -> String {
    let accents = |c| match c {
        'ą' => 'a',
        'ć' => 'c',
        'ę' => 'e',
        'ł' => 'l',
        'ń' => 'n',
        'ó' => 'o',
        'ś' => 's',
        'ź' | 'ż' => 'z',
        c => c,
    };
    s.to_lowercase().chars().map(accents).collect()
}

#[derive(Deserialize)]
pub struct IconPath {
    key: String,
}

/// The picture: a square PNG, 192 pixels wide, with a transparent background. It is the same as long as the icon's `hash` is.
#[utoipa::path(
    get, operation_id = "getIconImage", path = "/v1/gardens/{garden_id}/icons/{key}/image", tag = "icons",
    params(("garden_id" = Uuid, Path), ("key" = String, Path)),
    responses((status = 200, body = Vec<u8>, content_type = "image/png"), (status = 404, body = ErrorBody))
)]
pub async fn image(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(IconPath { key }): Path<IconPath>,
) -> ApiResult<impl IntoResponse> {
    let found: Option<(Vec<u8>, String)> =
        sqlx::query_as("SELECT picture, hash FROM icons WHERE (garden_id = $1 OR garden_id IS NULL) AND key = $2")
            .bind(garden_id)
            .bind(key)
            .fetch_optional(&state.db)
            .await?;
    let (picture, hash) = found.ok_or_else(|| ApiError::not_found("icon"))?;
    let headers = [
        (header::CONTENT_TYPE, "image/png".to_owned()),
        (header::CACHE_CONTROL, "private, no-cache".to_owned()),
        (header::ETAG, format!("\"{hash}\"")),
    ];
    Ok((headers, picture))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateIcon {
    #[schema(example = "Karczoch", max_length = 100)]
    pub name: String,
    pub kind: PlantKind,
    /// At most 20.
    #[serde(default)]
    pub keywords: Vec<String>,
    /// The text of an SVG file, at most 256 kB: only shapes, without scripts, letters, pictures or links to other files.
    /// Give either this or `png`.
    pub svg: Option<String>,
    /// A PNG file in base64, at most 1 MB and 2048 pixels.
    pub png: Option<String>,
}

fn keywords(words: Vec<String>) -> ApiResult<Vec<String>> {
    if words.len() > MAX_KEYWORDS {
        return Err(ApiError::bad_request(format!("an icon can have at most {MAX_KEYWORDS} keywords")));
    }
    words.iter().map(|w| text("keyword", w, 60)).collect()
}

async fn picture(state: &AppState, svg: Option<String>, png: Option<String>) -> ApiResult<Picture> {
    let file = match (svg, png) {
        (Some(svg), None) => svg.into_bytes(),
        (None, Some(png)) => {
            let png = STANDARD.decode(png.trim()).map_err(|_| ApiError::bad_request("png is not base64"))?;
            if !png.starts_with(b"\x89PNG") {
                return Err(ApiError::bad_request("png is not a PNG file"));
            }
            png
        }
        _ => return Err(ApiError::bad_request("give the icon as either svg or png")),
    };
    // One at a time, as with photos, to bound the memory.
    let _permit = state.photos.drawing().await?;
    tokio::task::spawn_blocking(move || draw(&file)).await.context("drawing an icon")?.map_err(ApiError::bad_request)
}

#[derive(Deserialize, ToSchema)]
pub struct IconFile {
    /// As when adding an icon; give either this or `png`.
    pub svg: Option<String>,
    pub png: Option<String>,
}

/// See how a file would look as an icon, without adding it.
#[utoipa::path(
    post, operation_id = "previewIcon", path = "/v1/gardens/{garden_id}/icons/preview", tag = "icons",
    params(("garden_id" = Uuid, Path)), request_body = IconFile,
    responses((status = 200, body = Vec<u8>, content_type = "image/png"),
              (status = 400, body = ErrorBody, description = "Not an icon that can be used; `message` says why"),
              (status = 404, body = ErrorBody))
)]
pub async fn preview(
    State(state): State<AppState>,
    EditableGarden(_garden_id): EditableGarden,
    Json(body): Json<IconFile>,
) -> ApiResult<impl IntoResponse> {
    let picture = picture(&state, body.svg, body.png).await?;
    Ok(([(header::CONTENT_TYPE, "image/png")], picture.png))
}

/// Add an icon to the garden from an SVG or a PNG. When the garden can already use one with the same picture, that one is
/// returned with status 200, and nothing is added.
#[utoipa::path(
    post, operation_id = "createIcon", path = "/v1/gardens/{garden_id}/icons", tag = "icons",
    params(("garden_id" = Uuid, Path)), request_body = CreateIcon,
    responses((status = 201, body = Icon), (status = 200, body = Icon, description = "The same picture is there already"),
              (status = 400, body = ErrorBody, description = "Not an icon that can be used; `message` says why"),
              (status = 404, body = ErrorBody), (status = 409, body = ErrorBody, description = "Too many icons"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateIcon>,
) -> ApiResult<(StatusCode, Json<Icon>)> {
    let name = text("name", &body.name, 100)?;
    let words = keywords(body.keywords)?;
    let picture = picture(&state, body.svg, body.png).await?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    let there = load_all(&mut tx, garden_id).await?;
    if there.iter().filter(|i| i.own).count() as i64 >= MAX_ICONS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_ICONS} icons of its own")));
    }
    // Another name is a keyword the owner can add.
    if let Some(at) = there.iter().position(|i| i.hash == picture.hash) {
        let same = there.into_iter().nth(at).expect("is there");
        return Ok((StatusCode::OK, Json(same)));
    }
    let base = format!("own-{}", slug(&name));
    let key = (1..)
        .map(|n| if n == 1 { base.clone() } else { format!("{base}-{n}") })
        .find(|key| there.iter().all(|i| i.key != *key))
        .expect("one is free");
    let icon = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO icons (id, garden_id, key, name, kind, keywords, hash, picture)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) RETURNING {FIELDS}"
    )))
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(key)
    .bind(name)
    .bind(body.kind)
    .bind(words)
    .bind(picture.hash)
    .bind(picture.png)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(icon)))
}

/// Letters a to z and digits, with dashes between words.
fn slug(name: &str) -> String {
    let words: Vec<String> =
        plain(name).split(|c: char| !c.is_ascii_alphanumeric()).filter(|w| !w.is_empty()).map(str::to_owned).collect();
    let slug: String = words.join("-").chars().take(60).collect();
    if slug.is_empty() { "ikona".to_owned() } else { slug.trim_end_matches('-').to_owned() }
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateIcon {
    pub name: Option<String>,
    pub kind: Option<PlantKind>,
    /// The whole new list.
    pub keywords: Option<Vec<String>>,
    /// Another picture, given as when adding an icon. The key stays, so every species with this icon gets it.
    pub svg: Option<String>,
    pub png: Option<String>,
}

/// Change one of the garden's own icons.
#[utoipa::path(
    patch, operation_id = "updateIcon", path = "/v1/gardens/{garden_id}/icons/{key}", tag = "icons",
    params(("garden_id" = Uuid, Path), ("key" = String, Path)), request_body = UpdateIcon,
    responses((status = 200, body = Icon), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(IconPath { key }): Path<IconPath>,
    Json(body): Json<UpdateIcon>,
) -> ApiResult<Json<Icon>> {
    let name = body.name.map(|n| text("name", &n, 100)).transpose()?;
    let words = body.keywords.map(keywords).transpose()?;
    let drawn =
        if body.svg.is_some() || body.png.is_some() { Some(picture(&state, body.svg, body.png).await?) } else { None };
    let (hash, png) = drawn.map(|p| (p.hash, p.png)).unzip();
    let icon = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "UPDATE icons SET name = COALESCE($3, name), kind = COALESCE($4, kind), keywords = COALESCE($5, keywords),
           hash = COALESCE($6, hash), picture = COALESCE($7, picture), updated_at = now()
         WHERE garden_id = $1 AND key = $2 RETURNING {FIELDS}"
    )))
    .bind(garden_id)
    .bind(key)
    .bind(name)
    .bind(body.kind)
    .bind(words)
    .bind(hash)
    .bind(png)
    .fetch_optional(&state.db)
    .await?;
    icon.map(Json).ok_or_else(|| ApiError::not_found("icon of this garden"))
}

/// Delete one of the garden's own icons. Species that have it show their emoji again.
#[utoipa::path(
    delete, operation_id = "deleteIcon", path = "/v1/gardens/{garden_id}/icons/{key}", tag = "icons",
    params(("garden_id" = Uuid, Path), ("key" = String, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(IconPath { key }): Path<IconPath>,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    let deleted = sqlx::query("DELETE FROM icons WHERE garden_id = $1 AND key = $2")
        .bind(garden_id)
        .bind(&key)
        .execute(&mut *tx)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("icon of this garden"));
    }
    sqlx::query("UPDATE species SET icon_key = NULL, updated_at = now() WHERE garden_id = $1 AND icon_key = $2")
        .bind(garden_id)
        .bind(&key)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Refuses a key of no icon the garden can use.
pub async fn check(db: &mut PgConnection, garden_id: Uuid, key: &str) -> ApiResult<()> {
    let known: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM icons WHERE (garden_id = $1 OR garden_id IS NULL) AND key = $2)",
    )
    .bind(garden_id)
    .bind(key)
    .fetch_one(db)
    .await?;
    if known { Ok(()) } else { Err(ApiError::not_found("icon")) }
}
