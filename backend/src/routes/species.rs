use std::{collections::HashMap, slice};

use axum::{extract::State, http::StatusCode};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{PlantKind, check_batch, double_option, lock_for_batch, notes, text},
    routes::icons,
};

const MAX_SPECIES: i64 = 1000;
const MAX_PLANT_COUNT: i32 = 100_000;

/// A kind of plant in the garden's list.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Species {
    pub id: Uuid,
    #[schema(example = "Lawenda")]
    pub name: String,
    #[schema(example = "🪻")]
    pub emoji: String,
    pub kind: PlantKind,
    /// The icon shown in place of the emoji; `null`, or one that is no longer there, for the emoji.
    #[schema(example = "own-karczoch")]
    pub icon_key: Option<String>,
    /// How to care for it.
    pub notes: Option<String>,
    /// When it was put in the archive; `null` for a species in use.
    pub archived_at: Option<DateTime<Utc>>,
    /// The sections it was put in, by number, whether or not its plants are on the plan there. It grows in the sections its
    /// plants stand in too, which aren't repeated here.
    #[sqlx(skip)]
    pub section_ids: Vec<Uuid>,
    /// How many plants of it grow in a section, where the user said so. A plant on the plan may stand for a clump or a part of
    /// a row, so their number says nothing about this one, and doesn't change it.
    #[sqlx(skip)]
    pub plant_counts: Vec<PlantCount>,
}

#[derive(Serialize, ToSchema)]
pub struct PlantCount {
    pub section_id: Uuid,
    #[schema(example = 50)]
    pub count: i32,
}

#[derive(Deserialize, ToSchema)]
pub struct NewPlantCount {
    pub section_id: Uuid,
    /// `null` when it isn't known.
    #[schema(minimum = 1, maximum = 100000)]
    pub count: Option<i32>,
}

/// List the garden's species, by name, also those in the archive.
#[utoipa::path(
    get, operation_id = "listSpecies", path = "/v1/gardens/{garden_id}/species", tag = "species",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Species>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Species>>> {
    Ok(Json(load_all(&mut *state.db.acquire().await?, garden_id).await?))
}

pub async fn load_all(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<Species>> {
    let mut species: Vec<Species> = sqlx::query_as("SELECT * FROM species WHERE garden_id = $1 ORDER BY lower(name)")
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?;
    load_sections(db, garden_id, &mut species).await?;
    Ok(species)
}

/// Puts a species in these sections, and takes it out of the others.
async fn set_sections(db: &mut PgConnection, garden_id: Uuid, id: Uuid, sections: &[Uuid]) -> ApiResult<()> {
    let unknown: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM unnest($2::uuid[]) section
                        WHERE NOT EXISTS (SELECT 1 FROM sections WHERE garden_id = $1 AND id = section))",
    )
    .bind(garden_id)
    .bind(sections)
    .fetch_one(&mut *db)
    .await?;
    if unknown {
        return Err(ApiError::not_found("section"));
    }
    sqlx::query("DELETE FROM species_sections WHERE species_id = $1 AND section_id <> ALL($2)")
        .bind(id)
        .bind(sections)
        .execute(&mut *db)
        .await?;
    sqlx::query(
        "INSERT INTO species_sections (garden_id, species_id, section_id)
         SELECT $1, $2, section FROM unnest($3::uuid[]) section ON CONFLICT DO NOTHING",
    )
    .bind(garden_id)
    .bind(id)
    .bind(sections)
    .execute(db)
    .await?;
    Ok(())
}

/// Says how many plants of a species grow in these sections, which puts it there; `null` forgets the number.
async fn set_plant_counts(db: &mut PgConnection, garden_id: Uuid, id: Uuid, counts: &[NewPlantCount]) -> ApiResult<()> {
    for NewPlantCount { section_id, count } in counts {
        if count.is_some_and(|c| !(1..=MAX_PLANT_COUNT).contains(&c)) {
            return Err(ApiError::bad_request(format!("count must be from 1 to {MAX_PLANT_COUNT}, or null")));
        }
        let saved = sqlx::query(
            "INSERT INTO species_sections (garden_id, species_id, section_id, plant_count)
             SELECT garden_id, $2, id, $4 FROM sections WHERE garden_id = $1 AND id = $3
             ON CONFLICT (species_id, section_id) DO UPDATE SET plant_count = excluded.plant_count",
        )
        .bind(garden_id)
        .bind(id)
        .bind(section_id)
        .bind(count)
        .execute(&mut *db)
        .await?;
        if saved.rows_affected() == 0 {
            return Err(ApiError::not_found("section"));
        }
    }
    Ok(())
}

/// Fills in the sections these species of a garden were put in.
async fn load_sections(db: &mut PgConnection, garden_id: Uuid, species: &mut [Species]) -> sqlx::Result<()> {
    let ids: Vec<Uuid> = species.iter().map(|s| s.id).collect();
    let rows: Vec<(Uuid, Uuid, Option<i32>)> = sqlx::query_as(
        "SELECT g.species_id, g.section_id, g.plant_count FROM species_sections g JOIN sections n ON n.id = g.section_id
         WHERE g.garden_id = $1 AND g.species_id = ANY($2) ORDER BY n.number",
    )
    .bind(garden_id)
    .bind(ids)
    .fetch_all(db)
    .await?;
    let mut places: HashMap<Uuid, usize> = HashMap::new();
    for (i, one) in species.iter_mut().enumerate() {
        places.insert(one.id, i);
        one.section_ids.clear();
        one.plant_counts.clear();
    }
    for (id, section_id, count) in rows {
        let one = &mut species[places[&id]];
        one.section_ids.push(section_id);
        one.plant_counts.extend(count.map(|count| PlantCount { section_id, count }));
    }
    Ok(())
}

/// Refuses `adding` more species when the garden would have too many.
async fn check_room(db: &mut PgConnection, garden_id: Uuid, adding: usize) -> ApiResult<()> {
    let count: i64 =
        sqlx::query_scalar("SELECT count(*) FROM species WHERE garden_id = $1").bind(garden_id).fetch_one(db).await?;
    if count + adding as i64 > MAX_SPECIES {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_SPECIES} species")));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct CreateSpecies {
    pub name: String,
    pub emoji: String,
    pub kind: PlantKind,
    /// The `key` of an icon to show in place of the emoji, which is still needed where there are only letters.
    pub icon_key: Option<String>,
    pub notes: Option<String>,
    /// The sections it grows in.
    #[serde(default)]
    pub section_ids: Vec<Uuid>,
}

/// Add a species to the garden's list.
#[utoipa::path(
    post, operation_id = "createSpecies", path = "/v1/gardens/{garden_id}/species", tag = "species",
    params(("garden_id" = Uuid, Path)), request_body = CreateSpecies,
    responses((status = 201, body = Species), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken, or too many species"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateSpecies>,
) -> ApiResult<(StatusCode, Json<Species>)> {
    let mut tx = state.db.begin().await?;
    check_room(&mut tx, garden_id, 1).await?;
    let species = insert(&mut tx, garden_id, body).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(species)))
}

async fn insert(db: &mut PgConnection, garden_id: Uuid, body: CreateSpecies) -> ApiResult<Species> {
    if let Some(key) = &body.icon_key {
        icons::check(db, garden_id, key).await?;
    }
    let mut species: Species = sqlx::query_as(
        "INSERT INTO species (id, garden_id, name, emoji, kind, notes, icon_key) VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 100)?)
    .bind(text("emoji", &body.emoji, 16)?)
    .bind(body.kind)
    .bind(notes(body.notes)?)
    .bind(body.icon_key)
    .fetch_one(&mut *db)
    .await?;
    set_sections(db, garden_id, species.id, &body.section_ids).await?;
    load_sections(db, garden_id, slice::from_mut(&mut species)).await?;
    Ok(species)
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSpecies {
    pub name: Option<String>,
    pub emoji: Option<String>,
    pub kind: Option<PlantKind>,
    /// The `key` of an icon to show in place of the emoji; `null` for the emoji.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub icon_key: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// `true` moves the species to the archive, with its history; refused while plants of it are on the plan. `false`
    /// brings it back, without its archived plants.
    pub archived: Option<bool>,
    /// The whole new list of sections it grows in, which needs no plant on the plan; empty for none. The number of plants in
    /// a section left out is forgotten.
    pub section_ids: Option<Vec<Uuid>>,
    /// How many plants of it grow in these sections, which puts it there too. The other sections stay as they are.
    pub plant_counts: Option<Vec<NewPlantCount>>,
}

/// Change a species, archive it or bring it back. All its plants change with it.
#[utoipa::path(
    patch, operation_id = "updateSpecies", path = "/v1/gardens/{garden_id}/species/{id}", tag = "species",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSpecies,
    responses((status = 200, body = Species), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken, or archived with plants on the plan"))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSpecies>,
) -> ApiResult<Json<Species>> {
    let mut tx = state.db.begin().await?;
    let species = change(&mut tx, garden_id, id, body).await?;
    tx.commit().await?;
    Ok(Json(species))
}

async fn change(db: &mut PgConnection, garden_id: Uuid, id: Uuid, body: UpdateSpecies) -> ApiResult<Species> {
    let archived = body.archived;
    if archived == Some(true) {
        // No plant of it can be added or brought back meanwhile.
        sqlx::query("SELECT 1 FROM species WHERE garden_id = $1 AND id = $2 FOR UPDATE")
            .bind(garden_id)
            .bind(id)
            .execute(&mut *db)
            .await?;
    }
    if let Some(Some(key)) = &body.icon_key {
        icons::check(db, garden_id, key).await?;
    }
    let mut species: Species = sqlx::query_as(
        "UPDATE species SET name = COALESCE($3, name), emoji = COALESCE($4, emoji), kind = COALESCE($5, kind),
           notes = CASE WHEN $6 THEN $7 ELSE notes END,
           archived_at = CASE WHEN $8 THEN COALESCE(archived_at, now()) WHEN NOT $8 THEN NULL ELSE archived_at END,
           icon_key = CASE WHEN $9 THEN $10 ELSE icon_key END,
           updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 100)).transpose()?)
    .bind(body.emoji.map(|e| text("emoji", &e, 16)).transpose()?)
    .bind(body.kind)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(archived)
    .bind(body.icon_key.is_some())
    .bind(body.icon_key.flatten())
    .fetch_optional(&mut *db)
    .await?
    .ok_or_else(|| ApiError::not_found("species"))?;
    if archived == Some(true) {
        let planted: bool = sqlx::query_scalar(
            "SELECT EXISTS (SELECT 1 FROM plants WHERE garden_id = $1 AND species_id = $2 AND archived_at IS NULL)",
        )
        .bind(garden_id)
        .bind(id)
        .fetch_one(&mut *db)
        .await?;
        if planted {
            return Err(ApiError::conflict("archive the plants on the plan first"));
        }
    }
    if let Some(sections) = body.section_ids {
        set_sections(db, garden_id, id, &sections).await?;
    }
    if let Some(counts) = body.plant_counts {
        set_plant_counts(db, garden_id, id, &counts).await?;
    }
    load_sections(db, garden_id, slice::from_mut(&mut species)).await?;
    Ok(species)
}

/// Remove a species from the list. Refused while plants of it are on the plan or in the archive, or it has photos, a history of
/// pests and diseases, seeds or harvests, or is in the history of crops.
#[utoipa::path(
    delete, operation_id = "deleteSpecies", path = "/v1/gardens/{garden_id}/species/{id}", tag = "species",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Plants of this species are on the plan, or it has photos or a health history"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    remove(&mut *state.db.acquire().await?, garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn remove(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    let deleted = sqlx::query("DELETE FROM species WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(db)
        .await
        .map_err(|e| match &e {
            sqlx::Error::Database(db) if db.constraint() == Some("photos_species_fkey") => {
                ApiError::conflict("there are photos of this species")
            }
            sqlx::Error::Database(db)
                if matches!(db.constraint(), Some("occurrences_species_fkey" | "checks_species_fkey")) =>
            {
                ApiError::conflict("this species has a history of pests or diseases")
            }
            sqlx::Error::Database(db) if db.constraint() == Some("crops_species_fkey") => {
                ApiError::conflict("this species is in the history of crops")
            }
            sqlx::Error::Database(db) if db.constraint() == Some("seed_packets_species_fkey") => {
                ApiError::conflict("there are seeds of this species")
            }
            sqlx::Error::Database(db) if db.constraint() == Some("harvests_species_fkey") => {
                ApiError::conflict("this species has harvests")
            }
            sqlx::Error::Database(db) if db.is_foreign_key_violation() => {
                ApiError::conflict("plants of this species are on the plan or in the archive")
            }
            _ => e.into(),
        })?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("species"));
    }
    Ok(())
}

#[derive(Deserialize, ToSchema)]
pub struct SpeciesBatch {
    /// Species to remove. Done first.
    #[serde(default)]
    pub delete: Vec<Uuid>,
    /// Species to change. Names can be swapped.
    #[serde(default)]
    pub update: Vec<SpeciesChange>,
    /// Species to add. Done last.
    #[serde(default)]
    pub create: Vec<CreateSpecies>,
}

#[derive(Deserialize, ToSchema)]
pub struct SpeciesChange {
    pub id: Uuid,
    #[serde(flatten)]
    pub change: UpdateSpecies,
}

/// The records after the changes, in the order they were sent.
#[derive(Serialize, ToSchema)]
pub struct SpeciesBatchResult {
    pub updated: Vec<Species>,
    pub created: Vec<Species>,
}

/// Add, change and remove many species at once, e.g. to translate their names.
///
/// At most 1000 items. All of it is done, or nothing: an error says which item is wrong, e.g. `update[3]: already
/// exists`.
#[utoipa::path(
    post, operation_id = "batchSpecies", path = "/v1/gardens/{garden_id}/species/batch", tag = "species",
    params(("garden_id" = Uuid, Path)), request_body = SpeciesBatch,
    responses((status = 200, body = SpeciesBatchResult), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "A name is taken, a removed species is on the plan, or too many species"))
)]
pub async fn batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<SpeciesBatch>,
) -> ApiResult<Json<SpeciesBatchResult>> {
    check_batch(&[body.delete.len(), body.update.len(), body.create.len()])?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    for (i, id) in body.delete.into_iter().enumerate() {
        remove(&mut tx, garden_id, id).await.map_err(|e| e.at("delete", i))?;
    }
    // Names about to change make way first, so one species can take the old name of another.
    let renamed: Vec<Uuid> = body.update.iter().filter(|u| u.change.name.is_some()).map(|u| u.id).collect();
    sqlx::query("UPDATE species SET name = id::text WHERE garden_id = $1 AND id = ANY($2)")
        .bind(garden_id)
        .bind(renamed)
        .execute(&mut *tx)
        .await?;
    let mut updated = Vec::with_capacity(body.update.len());
    for (i, item) in body.update.into_iter().enumerate() {
        updated.push(change(&mut tx, garden_id, item.id, item.change).await.map_err(|e| e.at("update", i))?);
    }
    check_room(&mut tx, garden_id, body.create.len()).await?;
    let mut created = Vec::with_capacity(body.create.len());
    for (i, item) in body.create.into_iter().enumerate() {
        created.push(insert(&mut tx, garden_id, item).await.map_err(|e| e.at("create", i))?);
    }
    tx.commit().await?;
    Ok(Json(SpeciesBatchResult { updated, created }))
}
