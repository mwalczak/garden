//! Plants and photos deleted in the last 30 days, which can be brought back.
use axum::{extract::State, http::StatusCode};
use chrono::{DateTime, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sqlx::{AssertSqlSafe, PgConnection, PgPool};
use utoipa::ToSchema;
use uuid::Uuid;

use super::{areas::lock_size, photos, plants};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::lock_for_batch,
    photos::PhotoStore,
};

/// How many days a deleted plant or photo can be brought back.
const KEPT_DAYS: i32 = 30;

/// Records of these tables may be about a plant; they forget it when it is deleted.
const ABOUT_PLANTS: [&str; 9] =
    ["tasks", "photos", "occurrences", "treatments", "checks", "events", "season_notes", "harvests", "expenses"];

/// What a photo's columns point at, but for its species.
const OF_PHOTOS: [(&str, &str); 11] = [
    ("plant_id", "plants"),
    ("occurrence_id", "occurrences"),
    ("check_id", "checks"),
    ("task_id", "tasks"),
    ("event_id", "events"),
    ("section_id", "sections"),
    ("product_id", "products"),
    ("equipment_id", "equipment"),
    ("seed_id", "seed_packets"),
    ("expense_id", "expenses"),
    ("harvest_id", "harvests"),
];

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum TrashKind {
    Plant,
    Photo,
}

/// A deleted plant or photo that can still be brought back. A photo's picture is under its old address.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct TrashItem {
    /// The plant's or the photo's.
    pub id: Uuid,
    pub kind: TrashKind,
    /// The plant's temporary name, or its species, also of a plant in the photo; or the tool, the seeds or the purchase
    /// it was of.
    pub name: Option<String>,
    pub emoji: Option<String>,
    /// The area the plant stood on.
    pub area: Option<String>,
    /// Whether the plant was in the archive. It comes back there.
    pub archived: bool,
    /// The day the photo was taken.
    pub taken_on: Option<NaiveDate>,
    pub notes: Option<String>,
    pub deleted_at: DateTime<Utc>,
    /// When it will be gone for good.
    pub gone_at: DateTime<Utc>,
}

/// Lists what was deleted in the last 30 days and can be brought back, the latest first.
#[utoipa::path(
    get, operation_id = "listTrash", path = "/v1/gardens/{garden_id}/trash", tag = "trash",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<TrashItem>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<TrashItem>>> {
    let items = sqlx::query_as(
        "SELECT t.id, t.kind, COALESCE(t.content->>'temporary_name', s.name, t.species->>'name', e.name, x.name, (SELECT name FROM species WHERE id = d.species_id)) AS name,
           COALESCE(s.emoji, t.species->>'emoji') AS emoji, a.name AS area,
           t.content->>'archived_at' IS NOT NULL AS archived, (t.content->>'taken_on')::date AS taken_on,
           t.content->>'notes' AS notes, t.deleted_at, t.deleted_at + make_interval(days => $2) AS gone_at
         FROM trash t
         LEFT JOIN species s ON s.garden_id = t.garden_id AND s.id = (t.content->>'species_id')::uuid
         LEFT JOIN equipment e ON e.garden_id = t.garden_id AND e.id = (t.content->>'equipment_id')::uuid
         LEFT JOIN seed_packets d ON d.garden_id = t.garden_id AND d.id = (t.content->>'seed_id')::uuid
         LEFT JOIN expenses x ON x.garden_id = t.garden_id AND x.id = (t.content->>'expense_id')::uuid
         LEFT JOIN areas a ON a.garden_id = t.garden_id AND a.id = (t.content->>'area_id')::uuid
         WHERE t.garden_id = $1 AND t.deleted_at > now() - make_interval(days => $2) ORDER BY t.deleted_at DESC, t.id",
    )
    .bind(garden_id)
    .bind(KEPT_DAYS)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(items))
}

/// Deletes a plant, keeping it here with what was about it. Run it in a transaction.
pub async fn put_plant(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    let about: Vec<String> = ABOUT_PLANTS
        .iter()
        .map(|t| format!("'{t}', (SELECT jsonb_agg(id) FROM {t} WHERE garden_id = $1 AND plant_id = $2)"))
        .collect();
    let kept = sqlx::query(AssertSqlSafe(format!(
        "INSERT INTO trash (id, garden_id, kind, content, species, links)
         SELECT p.id, p.garden_id, 'plant', to_jsonb(p), to_jsonb(s), jsonb_strip_nulls(jsonb_build_object({},
           'forecast_decisions', (SELECT jsonb_agg(to_jsonb(d)) FROM forecast_decisions d
                                  WHERE d.garden_id = $1 AND d.plant_id = $2),
           'utility_points', (SELECT jsonb_agg(to_jsonb(u)) FROM utility_points u
                              WHERE u.garden_id = $1 AND u.plant_id = $2)))
         FROM plants p JOIN species s ON s.id = p.species_id WHERE p.garden_id = $1 AND p.id = $2",
        about.join(", ")
    )))
    .bind(garden_id)
    .bind(id)
    .execute(&mut *db)
    .await?;
    if kept.rows_affected() == 0 {
        return Err(ApiError::not_found("plant"));
    }
    // The species stays in the section the plant stood in: only its place on the plan is gone.
    sqlx::query(
        r#"WITH added AS (
             INSERT INTO species_sections (garden_id, species_id, section_id)
             SELECT p.garden_id, p.species_id, c.section_id FROM plants p
             JOIN section_cells c ON c.area_id = p.area_id AND c."row" = floor(p.y) AND c.col = floor(p.x)
             WHERE p.garden_id = $1 AND p.id = $2 AND p.archived_at IS NULL
             ON CONFLICT DO NOTHING RETURNING section_id)
           UPDATE trash SET links = links || jsonb_build_object('added_to_section', section_id) FROM added WHERE id = $2"#,
    )
    .bind(garden_id)
    .bind(id)
    .execute(&mut *db)
    .await?;
    sqlx::query("DELETE FROM plants WHERE garden_id = $1 AND id = $2").bind(garden_id).bind(id).execute(db).await?;
    Ok(())
}

/// Deletes these photos, keeping them here with their files, and says how many there were. Run it in a transaction.
pub async fn put_photos(db: &mut PgConnection, garden_id: Uuid, ids: &[Uuid]) -> sqlx::Result<u64> {
    let kept = sqlx::query(
        "INSERT INTO trash (id, garden_id, kind, content)
         SELECT p.id, p.garden_id, 'photo', to_jsonb(p) FROM photos p WHERE garden_id = $1 AND id = ANY($2)
         ON CONFLICT (id) DO UPDATE SET content = excluded.content, deleted_at = now()",
    )
    .bind(garden_id)
    .bind(ids)
    .execute(&mut *db)
    .await?;
    sqlx::query("DELETE FROM photos WHERE garden_id = $1 AND id = ANY($2)")
        .bind(garden_id)
        .bind(ids)
        .execute(db)
        .await?;
    Ok(kept.rows_affected())
}

/// Takes the photos of a record that is being deleted out of the trash, and gives their ids, to remove the files. `column` is
/// the one that points at the record.
pub async fn forget_photos_of(
    db: &mut PgConnection,
    garden_id: Uuid,
    column: &'static str,
    id: Uuid,
) -> sqlx::Result<Vec<Uuid>> {
    sqlx::query_scalar(
        "DELETE FROM trash WHERE garden_id = $1 AND kind = 'photo' AND content->>$2 = $3::text RETURNING id",
    )
    .bind(garden_id)
    .bind(column)
    .bind(id)
    .fetch_all(db)
    .await
}

/// Bring back a deleted plant or photo.
///
/// A plant returns to its place, or to the archive if it was there, and its tasks, photos and health history are its again,
/// but for those moved elsewhere meanwhile. A photo returns to its plant, section, task and event, if they are still there.
#[utoipa::path(
    post, operation_id = "restoreFromTrash", path = "/v1/gardens/{garden_id}/trash/{id}/restore", tag = "trash",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Its area or its product was deleted"))
)]
pub async fn restore(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    let (kind, content, species, links): (TrashKind, Value, Option<Value>, Value) = sqlx::query_as(
        "DELETE FROM trash WHERE garden_id = $1 AND id = $2 AND deleted_at > now() - make_interval(days => $3)
         RETURNING kind, content, species, links",
    )
    .bind(garden_id)
    .bind(id)
    .bind(KEPT_DAYS)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::not_found("deleted plant or photo"))?;
    match kind {
        TrashKind::Plant => restore_plant(&mut tx, garden_id, id, content, species, links).await?,
        TrashKind::Photo => restore_photo(&mut tx, garden_id, id, content).await?,
    }
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

fn id_in(content: &Value, column: &str) -> Option<Uuid> {
    content[column].as_str()?.parse().ok()
}

async fn restore_plant(
    db: &mut PgConnection,
    garden_id: Uuid,
    id: Uuid,
    mut content: Value,
    species: Option<Value>,
    links: Value,
) -> ApiResult<()> {
    plants::check_room(&mut *db, garden_id, 1).await?;
    let area_id = id_in(&content, "area_id").unwrap_or_default();
    let (width, height) = match lock_size(&mut *db, garden_id, area_id).await {
        Err(ApiError::NotFound(_)) => return Err(ApiError::conflict("the area the plant stood on was deleted")),
        size => size?,
    };
    // Its species may be deleted meanwhile, and another one may have the same name.
    let old_species = id_in(&content, "species_id");
    let known: Option<Uuid> = sqlx::query_scalar(
        "WITH added AS (
           INSERT INTO species SELECT s.* FROM jsonb_populate_record(NULL::species, $3) s
           WHERE NOT EXISTS (SELECT 1 FROM species WHERE garden_id = $1 AND id = $2) ON CONFLICT DO NOTHING RETURNING id)
         SELECT id FROM added UNION ALL SELECT id FROM species WHERE garden_id = $1 AND id = $2
         UNION ALL SELECT id FROM species WHERE garden_id = $1 AND lower(name) = lower($3->>'name') LIMIT 1",
    )
    .bind(garden_id)
    .bind(old_species)
    .bind(species)
    .fetch_optional(&mut *db)
    .await?;
    let species_id = known.ok_or_else(|| ApiError::conflict("the plant's species was deleted"))?;
    content["species_id"] = species_id.to_string().into();
    // The area may have shrunk.
    for (column, side) in [("x", width), ("y", height)] {
        content[column] = content[column].as_f64().unwrap_or_default().min(f64::from(side)).into();
    }
    sqlx::query("INSERT INTO plants SELECT * FROM jsonb_populate_record(NULL::plants, $1)")
        .bind(&content)
        .execute(&mut *db)
        .await?;
    if content["archived_at"].is_null() {
        plants::restore_species(&mut *db, garden_id, species_id).await?;
    }
    for table in ABOUT_PLANTS {
        // Not what is about something else by now. Photos and a plant's health always name its species too.
        let same_species = match table {
            "tasks" | "events" | "season_notes" | "expenses" => "(species_id IS NULL OR species_id = $4)",
            _ => "species_id = $4",
        };
        sqlx::query(AssertSqlSafe(format!(
            "UPDATE {table} SET plant_id = $2 WHERE garden_id = $1 AND plant_id IS NULL AND {same_species}
               AND id IN (SELECT jsonb_array_elements_text($3)::uuid)"
        )))
        .bind(garden_id)
        .bind(id)
        .bind(links.get(table).cloned().unwrap_or_else(|| Value::Array(Vec::new())))
        .bind(species_id)
        .execute(&mut *db)
        .await?;
    }
    if let Some(decisions) = links.get("forecast_decisions") {
        sqlx::query(
            "INSERT INTO forecast_decisions SELECT d.* FROM jsonb_populate_recordset(NULL::forecast_decisions, $1) d
             WHERE EXISTS (SELECT 1 FROM problems p WHERE p.id = d.problem_id) ON CONFLICT DO NOTHING",
        )
        .bind(decisions)
        .execute(&mut *db)
        .await?;
    }
    if let Some(points) = links.get("utility_points") {
        sqlx::query(
            "INSERT INTO utility_points SELECT * FROM jsonb_populate_recordset(NULL::utility_points, $1)
             ON CONFLICT DO NOTHING",
        )
        .bind(points)
        .execute(&mut *db)
        .await?;
    }
    // Deleting it had put its species in the section on its own.
    sqlx::query("DELETE FROM species_sections WHERE garden_id = $1 AND species_id = $2 AND section_id = $3 AND plant_count IS NULL")
        .bind(garden_id)
        .bind(species_id)
        .bind(id_in(&links, "added_to_section"))
        .execute(db)
        .await?;
    Ok(())
}

async fn restore_photo(db: &mut PgConnection, garden_id: Uuid, id: Uuid, mut content: Value) -> ApiResult<()> {
    // Sent again after it was deleted.
    if photos::find(&mut *db, garden_id, id).await?.is_some() {
        return Ok(());
    }
    if let Some(plant_id) = id_in(&content, "plant_id") {
        // Its plant may be deleted too, and brought back later.
        sqlx::query(
            "UPDATE trash SET links = jsonb_set(links, '{photos}', COALESCE(links->'photos', '[]') || to_jsonb($3::uuid))
             WHERE garden_id = $1 AND id = $2",
        )
        .bind(garden_id)
        .bind(plant_id)
        .bind(id)
        .execute(&mut *db)
        .await?;
        // Recognised as another species meanwhile.
        let species_id: Option<Uuid> =
            sqlx::query_scalar("SELECT species_id FROM plants WHERE garden_id = $1 AND id = $2")
                .bind(garden_id)
                .bind(plant_id)
                .fetch_optional(&mut *db)
                .await?;
        if let Some(species_id) = species_id {
            content["species_id"] = species_id.to_string().into();
        }
    }
    for (column, table) in OF_PHOTOS.into_iter().chain([("species_id", "species")]) {
        let Some(target) = id_in(&content, column) else { continue };
        let exists: bool = sqlx::query_scalar(AssertSqlSafe(format!(
            "SELECT EXISTS (SELECT 1 FROM {table} WHERE garden_id = $1 AND id = $2 FOR KEY SHARE)"
        )))
        .bind(garden_id)
        .bind(target)
        .fetch_one(&mut *db)
        .await?;
        // A photo of nothing else would become one of the garden.
        if !exists && matches!(column, "product_id" | "equipment_id" | "seed_id" | "expense_id") {
            return Err(ApiError::conflict("the product, tool, seeds or purchase in the photo was deleted"));
        }
        if !exists {
            content[column] = Value::Null;
        }
    }
    // One deleted before there was such a column has no `general`.
    sqlx::query("INSERT INTO photos SELECT * FROM jsonb_populate_record(NULL::photos, '{\"general\": false}' || $1)")
        .bind(content)
        .execute(db)
        .await?;
    Ok(())
}

/// Delete one thing from the trash for good.
#[utoipa::path(
    delete, operation_id = "deleteFromTrash", path = "/v1/gardens/{garden_id}/trash/{id}", tag = "trash",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let gone = sqlx::query_as("DELETE FROM trash WHERE garden_id = $1 AND id = $2 RETURNING garden_id, id, kind")
        .bind(garden_id)
        .bind(id)
        .fetch_all(&state.db)
        .await?;
    if gone.is_empty() {
        return Err(ApiError::not_found("deleted plant or photo"));
    }
    remove_files(&state.db, &state.photos, gone).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Empty the trash: everything in it is gone for good. Ask the user first.
#[utoipa::path(
    delete, operation_id = "emptyTrash", path = "/v1/gardens/{garden_id}/trash", tag = "trash",
    params(("garden_id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn empty(State(state): State<AppState>, EditableGarden(garden_id): EditableGarden) -> ApiResult<StatusCode> {
    let gone = sqlx::query_as("DELETE FROM trash WHERE garden_id = $1 RETURNING garden_id, id, kind")
        .bind(garden_id)
        .fetch_all(&state.db)
        .await?;
    remove_files(&state.db, &state.photos, gone).await?;
    Ok(StatusCode::NO_CONTENT)
}

type Gone = (Uuid, Uuid, TrashKind);

async fn remove_files(db: &PgPool, store: &PhotoStore, gone: Vec<Gone>) -> sqlx::Result<()> {
    for (garden_id, id, kind) in gone {
        // The same photo may have been sent again after it was deleted.
        let used: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM photos WHERE garden_id = $1 AND id = $2)")
            .bind(garden_id)
            .bind(id)
            .fetch_one(db)
            .await?;
        if kind == TrashKind::Photo && !used {
            store.remove(garden_id, id).await;
        }
    }
    Ok(())
}

/// Deletes for good what has been in the trash long enough.
pub async fn purge(db: &PgPool, store: &PhotoStore) -> sqlx::Result<()> {
    let gone = sqlx::query_as(
        "DELETE FROM trash WHERE deleted_at <= now() - make_interval(days => $1) RETURNING garden_id, id, kind",
    )
    .bind(KEPT_DAYS)
    .fetch_all(db)
    .await?;
    remove_files(db, store, gone).await
}
