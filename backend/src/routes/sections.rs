use std::collections::HashMap;

use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::areas::{CellPosition, CellRect, covered, lock_size};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{delete_from, double_option, lock_for_batch, optional},
};

const MAX_NAME: usize = 100;
const MAX_NUMBER: i32 = 999;

/// A numbered part of the garden, such as "1. Warzywnik": any square metres, whatever covers them. A plant is in the section
/// of the square metre its centre is on.
#[derive(Serialize, ToSchema)]
pub struct Section {
    pub id: Uuid,
    /// Each section of a garden has another one.
    #[schema(example = 1)]
    pub number: i32,
    #[schema(example = "Warzywnik")]
    pub name: Option<String>,
    /// Its square metres on each area it is on; none until some are marked.
    pub places: Vec<SectionPlace>,
}

#[derive(Serialize, ToSchema)]
pub struct SectionPlace {
    pub area_id: Uuid,
    pub cells: Vec<CellPosition>,
}

#[derive(sqlx::FromRow)]
struct SectionRow {
    id: Uuid,
    number: i32,
    name: Option<String>,
}

#[derive(sqlx::FromRow)]
struct CellRow {
    section_id: Uuid,
    area_id: Uuid,
    row: i32,
    col: i32,
}

/// The garden's sections by number, or only the one with this `id`.
pub async fn load(db: &mut PgConnection, garden_id: Uuid, id: Option<Uuid>) -> sqlx::Result<Vec<Section>> {
    let sections: Vec<SectionRow> = sqlx::query_as(
        "SELECT id, number, name FROM sections WHERE garden_id = $1 AND ($2::uuid IS NULL OR id = $2) ORDER BY number",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    let cells: Vec<CellRow> = sqlx::query_as(
        r#"SELECT section_id, area_id, "row", col FROM section_cells
           WHERE garden_id = $1 AND ($2::uuid IS NULL OR section_id = $2) ORDER BY section_id, area_id, "row", col"#,
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(db)
    .await?;
    let mut places: HashMap<Uuid, Vec<SectionPlace>> = HashMap::new();
    for CellRow { section_id, area_id, row, col } in cells {
        let places = places.entry(section_id).or_default();
        if places.last().is_none_or(|p| p.area_id != area_id) {
            places.push(SectionPlace { area_id, cells: Vec::new() });
        }
        places.last_mut().expect("just added").cells.push(CellPosition { row, col });
    }
    Ok(sections
        .into_iter()
        .map(|SectionRow { id, number, name }| Section {
            places: places.remove(&id).unwrap_or_default(),
            id,
            number,
            name,
        })
        .collect())
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<Option<Section>> {
    Ok(load(db, garden_id, Some(id)).await?.pop())
}

/// Refuses a section that is not in this garden.
pub async fn check(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<()> {
    let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM sections WHERE garden_id = $1 AND id = $2)")
        .bind(garden_id)
        .bind(id)
        .fetch_one(db)
        .await?;
    if exists { Ok(()) } else { Err(ApiError::not_found("section")) }
}

/// Run it in a transaction that holds `lock_for_batch`, so that nobody takes the number meanwhile.
async fn check_number(db: &mut PgConnection, garden_id: Uuid, id: Uuid, number: i32) -> ApiResult<()> {
    if !(1..=MAX_NUMBER).contains(&number) {
        return Err(ApiError::bad_request(format!("number must be from 1 to {MAX_NUMBER}")));
    }
    let taken: bool =
        sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM sections WHERE garden_id = $1 AND number = $2 AND id <> $3)")
            .bind(garden_id)
            .bind(number)
            .bind(id)
            .fetch_one(db)
            .await?;
    if taken { Err(ApiError::conflict(format!("there is already a section with number {number}"))) } else { Ok(()) }
}

/// List the sections by number, with their square metres. They are in the garden too.
#[utoipa::path(
    get, operation_id = "listSections", path = "/v1/gardens/{garden_id}/sections", tag = "sections",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Section>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Section>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, None).await?))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateSection {
    /// A new UUID chosen by the caller. Sending the same section again then gives back the one already kept.
    pub id: Option<Uuid>,
    /// 1 to 999. The lowest free one when left out.
    pub number: Option<i32>,
    #[schema(example = "Warzywnik")]
    pub name: Option<String>,
}

/// Add a section. Then mark its square metres, see `PUT …/areas/{id}/sections`.
#[utoipa::path(
    post, operation_id = "createSection", path = "/v1/gardens/{garden_id}/sections", tag = "sections",
    params(("garden_id" = Uuid, Path)), request_body = CreateSection,
    responses((status = 201, body = Section), (status = 200, body = Section, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` or the number is taken"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateSection>,
) -> ApiResult<(StatusCode, Json<Section>)> {
    let name = optional("name", body.name, MAX_NAME)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    if let Some(section) = find(&mut tx, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(section)));
    }
    let number = match body.number {
        Some(number) => number,
        None => sqlx::query_scalar::<_, Option<i32>>(
            "SELECT min(n) FROM generate_series(1, $2) n
             WHERE NOT EXISTS (SELECT 1 FROM sections WHERE garden_id = $1 AND number = n)",
        )
        .bind(garden_id)
        .bind(MAX_NUMBER)
        .fetch_one(&mut *tx)
        .await?
        .ok_or_else(|| ApiError::conflict(format!("a garden can have at most {MAX_NUMBER} sections")))?,
    };
    check_number(&mut tx, garden_id, id, number).await?;
    let created = sqlx::query(
        "INSERT INTO sections (id, garden_id, number, name) VALUES ($1, $2, $3, $4) ON CONFLICT (id) DO NOTHING",
    )
    .bind(id)
    .bind(garden_id)
    .bind(number)
    .bind(&name)
    .execute(&mut *tx)
    .await?;
    if created.rows_affected() == 0 {
        return Err(ApiError::conflict("this section id is taken"));
    }
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(Section { id, number, name, places: Vec::new() })))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateSection {
    pub number: Option<i32>,
    /// `null`: only the number.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub name: Option<Option<String>>,
}

/// Rename or renumber a section.
#[utoipa::path(
    patch, operation_id = "updateSection", path = "/v1/gardens/{garden_id}/sections/{id}", tag = "sections",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateSection,
    responses((status = 200, body = Section), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The number is taken"))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateSection>,
) -> ApiResult<Json<Section>> {
    let renamed = body.name.is_some();
    let name = optional("name", body.name.flatten(), MAX_NAME)?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    if let Some(number) = body.number {
        check_number(&mut tx, garden_id, id, number).await?;
    }
    sqlx::query(
        "UPDATE sections SET number = COALESCE($3, number), name = CASE WHEN $4 THEN $5 ELSE name END, updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.number)
    .bind(renamed)
    .bind(name)
    .execute(&mut *tx)
    .await?;
    let section = find(&mut tx, garden_id, id).await?.ok_or_else(|| ApiError::not_found("section"))?;
    tx.commit().await?;
    Ok(Json(section))
}

/// Delete a section. What covers its square metres, the plants on them and its photos stay; species are no longer in it.
#[utoipa::path(
    delete, operation_id = "deleteSection", path = "/v1/gardens/{garden_id}/sections/{id}", tag = "sections",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "sections", "section", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct MarkSection {
    #[serde(default)]
    pub cells: Vec<CellPosition>,
    /// Whole rectangles, at most 1000, besides `cells`.
    #[serde(default)]
    pub rects: Vec<CellRect>,
    /// The section the cells are in now, and no longer in another one; `null` takes them out of any.
    pub section_id: Option<Uuid>,
}

/// Put square metres of an area in a section, or take them out. What covers them stays as it is.
#[utoipa::path(
    put, operation_id = "markSection", path = "/v1/gardens/{garden_id}/areas/{id}/sections", tag = "sections",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path, description = "The area")), request_body = MarkSection,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn mark(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(area_id): ItemId,
    Json(body): Json<MarkSection>,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let size = lock_size(&mut tx, garden_id, area_id).await?;
    let (rows, cols) = covered(body.cells, body.rects, size)?;
    let query = match body.section_id {
        Some(id) => {
            check(&mut tx, garden_id, id).await?;
            r#"INSERT INTO section_cells (garden_id, area_id, "row", col, section_id)
               SELECT $1, $2, r, c, $5 FROM unnest($3::int[], $4::int[]) AS cells (r, c)
               ON CONFLICT (area_id, "row", col) DO UPDATE SET section_id = excluded.section_id"#
        }
        None => {
            r#"DELETE FROM section_cells s USING unnest($3::int[], $4::int[]) AS cells (r, c)
               WHERE s.garden_id = $1 AND s.area_id = $2 AND s."row" = r AND s.col = c AND $5::uuid IS NULL"#
        }
    };
    sqlx::query(query)
        .bind(garden_id)
        .bind(area_id)
        .bind(rows)
        .bind(cols)
        .bind(body.section_id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
