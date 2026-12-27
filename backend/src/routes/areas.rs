use std::collections::HashMap;

use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{Zone, text},
};

const MAX_AREAS: i64 = 30;
const MAX_SIDE: i32 = 200;
const MAX_RECTS: usize = 1000;

/// A rectangle of ground, e.g. the front yard. Sizes are in metres.
#[derive(Serialize, ToSchema)]
pub struct Area {
    pub id: Uuid,
    pub name: String,
    pub width: i32,
    pub height: i32,
    /// The square metres with a known cover. Others are unmarked.
    pub zones: Vec<Cell>,
}

/// A square metre, counted from 0 at the top left corner, and what covers it.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Cell {
    pub row: i32,
    pub col: i32,
    pub zone: Zone,
}

#[derive(sqlx::FromRow)]
struct AreaRow {
    id: Uuid,
    name: String,
    width: i32,
    height: i32,
}

#[derive(sqlx::FromRow)]
struct ZoneRow {
    area_id: Uuid,
    #[sqlx(flatten)]
    cell: Cell,
}

pub async fn load_all(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<Area>> {
    let rows: Vec<AreaRow> =
        sqlx::query_as("SELECT id, name, width, height FROM areas WHERE garden_id = $1 ORDER BY position, id")
            .bind(garden_id)
            .fetch_all(&mut *db)
            .await?;
    let zones: Vec<ZoneRow> = sqlx::query_as(
        r#"SELECT z.area_id, z."row", z.col, z.zone FROM area_zones z JOIN areas a ON a.id = z.area_id
           WHERE a.garden_id = $1 ORDER BY z."row", z.col"#,
    )
    .bind(garden_id)
    .fetch_all(db)
    .await?;
    let mut by_area: HashMap<Uuid, Vec<Cell>> = HashMap::new();
    for z in zones {
        by_area.entry(z.area_id).or_default().push(z.cell);
    }
    Ok(rows
        .into_iter()
        .map(|a| Area {
            zones: by_area.remove(&a.id).unwrap_or_default(),
            id: a.id,
            name: a.name,
            width: a.width,
            height: a.height,
        })
        .collect())
}

#[derive(Deserialize, ToSchema)]
pub struct NewArea {
    #[schema(example = "Przed domem")]
    pub name: String,
    /// Metres, 1 to 200.
    pub width: i32,
    /// Metres, 1 to 200.
    pub height: i32,
}

fn side(field: &str, value: i32) -> ApiResult<i32> {
    match value {
        1..=MAX_SIDE => Ok(value),
        _ => Err(ApiError::bad_request(format!("{field} must be from 1 to {MAX_SIDE} metres"))),
    }
}

/// Adds an area after the others.
pub async fn insert(db: &mut PgConnection, garden_id: Uuid, area: NewArea) -> ApiResult<Area> {
    let name = text("name", &area.name, 100)?;
    let (width, height) = (side("width", area.width)?, side("height", area.height)?);
    sqlx::query("SELECT 1 FROM gardens WHERE id = $1 FOR UPDATE").bind(garden_id).execute(&mut *db).await?;
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM areas WHERE garden_id = $1")
        .bind(garden_id)
        .fetch_one(&mut *db)
        .await?;
    if count >= MAX_AREAS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_AREAS} areas")));
    }
    let id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO areas (id, garden_id, name, width, height, position)
         VALUES ($1, $2, $3, $4, $5, (SELECT COALESCE(max(position) + 1, 0) FROM areas WHERE garden_id = $2))",
    )
    .bind(id)
    .bind(garden_id)
    .bind(&name)
    .bind(width)
    .bind(height)
    .execute(db)
    .await?;
    Ok(Area { id, name, width, height, zones: Vec::new() })
}

/// Add an area.
#[utoipa::path(
    post, operation_id = "createArea", path = "/v1/gardens/{garden_id}/areas", tag = "areas",
    params(("garden_id" = Uuid, Path)), request_body = NewArea,
    responses((status = 201, body = Area), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many areas"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<NewArea>,
) -> ApiResult<(StatusCode, Json<Area>)> {
    let mut tx = state.db.begin().await?;
    let area = insert(&mut tx, garden_id, body).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(area)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateArea {
    pub name: Option<String>,
    pub width: Option<i32>,
    pub height: Option<i32>,
}

/// The size of an area of this garden, locked until the transaction ends.
pub async fn lock_size(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<(i32, i32)> {
    sqlx::query_as("SELECT width, height FROM areas WHERE garden_id = $1 AND id = $2 FOR UPDATE")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::not_found("area"))
}

/// Rename or resize an area.
///
/// The top left corner stays where it is. Making the area smaller is refused while plants stand or beds, taps
/// or drip lines reach outside the new size.
#[utoipa::path(
    patch, operation_id = "updateArea", path = "/v1/gardens/{garden_id}/areas/{id}", tag = "areas",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateArea,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Plants stand outside the new size"))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateArea>,
) -> ApiResult<StatusCode> {
    let name = body.name.map(|n| text("name", &n, 100)).transpose()?;
    let mut tx = state.db.begin().await?;
    let (width, height) = lock_size(&mut tx, garden_id, id).await?;
    let width = side("width", body.width.unwrap_or(width))?;
    let height = side("height", body.height.unwrap_or(height))?;
    let outside: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM plants WHERE area_id = $1 AND archived_at IS NULL AND (x > $2 OR y > $3)",
    )
    .bind(id)
    .bind(f64::from(width))
    .bind(f64::from(height))
    .fetch_one(&mut *tx)
    .await?;
    if outside > 0 {
        return Err(ApiError::conflict(format!("{outside} plants stand outside the new size; move them first")));
    }
    let beds: i64 =
        sqlx::query_scalar("SELECT count(*) FROM beds WHERE area_id = $1 AND (x + width > $2 OR y + height > $3)")
            .bind(id)
            .bind(f64::from(width) + 1e-6)
            .bind(f64::from(height) + 1e-6)
            .fetch_one(&mut *tx)
            .await?;
    if beds > 0 {
        return Err(ApiError::conflict(format!("{beds} beds reach outside the new size; move them first")));
    }
    let utilities: i64 = sqlx::query_scalar(
        "SELECT (SELECT count(*) FROM utility_points WHERE area_id = $1 AND (x > $2 OR y > $3))
              + (SELECT count(*) FROM water_lines WHERE area_id = $1 AND EXISTS (
                   SELECT 1 FROM jsonb_to_recordset(points) AS p (x float8, y float8) WHERE p.x > $2 OR p.y > $3))",
    )
    .bind(id)
    .bind(f64::from(width))
    .bind(f64::from(height))
    .fetch_one(&mut *tx)
    .await?;
    if utilities > 0 {
        return Err(ApiError::conflict(format!(
            "{utilities} points or lines of water and power are outside the new size; move them first"
        )));
    }
    for cut in [
        r#"DELETE FROM area_zones WHERE area_id = $1 AND (col >= $2 OR "row" >= $3)"#,
        r#"DELETE FROM section_cells WHERE area_id = $1 AND (col >= $2 OR "row" >= $3)"#,
    ] {
        sqlx::query(cut).bind(id).bind(width).bind(height).execute(&mut *tx).await?;
    }
    sqlx::query(
        "UPDATE areas SET name = COALESCE($2, name), width = $3, height = $4, updated_at = now() WHERE id = $1",
    )
    .bind(id)
    .bind(name)
    .bind(width)
    .bind(height)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Delete an area with its plants. Refused while plants from it are in the archive, or its beds have a history of crops.
#[utoipa::path(
    delete, operation_id = "deleteArea", path = "/v1/gardens/{garden_id}/areas/{id}", tag = "areas",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Plants from the area are in the archive"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    lock_size(&mut tx, garden_id, id).await?;
    let archived: bool =
        sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM plants WHERE area_id = $1 AND archived_at IS NOT NULL)")
            .bind(id)
            .fetch_one(&mut *tx)
            .await?;
    if archived {
        return Err(ApiError::conflict("plants from this area are in the archive"));
    }
    let grown: bool =
        sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM beds b JOIN crops c ON c.bed_id = b.id WHERE b.area_id = $1)")
            .bind(id)
            .fetch_one(&mut *tx)
            .await?;
    if grown {
        return Err(ApiError::conflict("beds of this area have a history of crops"));
    }
    let deleted = sqlx::query("DELETE FROM areas WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found("area"));
    }
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct Paint {
    #[serde(default)]
    pub cells: Vec<CellPosition>,
    /// Whole rectangles to paint, at most 1000, besides `cells`.
    #[serde(default)]
    pub rects: Vec<CellRect>,
    /// What covers the cells now; `null` unmarks them.
    pub zone: Option<Zone>,
}

/// A square metre, counted from 0 at the top left corner.
#[derive(Serialize, Deserialize, ToSchema)]
pub struct CellPosition {
    pub row: i32,
    pub col: i32,
}

/// A rectangle of square metres: `rows` down and `cols` to the right from its top left cell.
#[derive(Deserialize, ToSchema)]
pub struct CellRect {
    pub row: i32,
    pub col: i32,
    pub rows: i32,
    pub cols: i32,
}

/// Paint square metres of an area with a zone.
#[utoipa::path(
    put, operation_id = "paintArea", path = "/v1/gardens/{garden_id}/areas/{id}/zones", tag = "areas",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = Paint,
    responses((status = 204), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn paint(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<Paint>,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let size = lock_size(&mut tx, garden_id, id).await?;
    let (rows, cols) = covered(body.cells, body.rects, size)?;
    set_zone(&mut tx, id, &rows, &cols, body.zone).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The rows and columns of all these cells, each once, on an area of this width and height.
pub fn covered(
    cells: Vec<CellPosition>,
    rects: Vec<CellRect>,
    (width, height): (i32, i32),
) -> ApiResult<(Vec<i32>, Vec<i32>)> {
    if rects.len() > MAX_RECTS {
        return Err(ApiError::bad_request(format!("at most {MAX_RECTS} rects at once")));
    }
    let singles = cells.into_iter().map(|CellPosition { row, col }| CellRect { row, col, rows: 1, cols: 1 });
    let mut painted = vec![false; (width * height) as usize];
    for CellRect { row, col, rows, cols } in singles.chain(rects) {
        // No overflow: the sizes are checked against the area before they are added.
        let fits = (1..=height).contains(&rows)
            && (1..=width).contains(&cols)
            && (0..=height - rows).contains(&row)
            && (0..=width - cols).contains(&col);
        if !fits {
            return Err(ApiError::bad_request("a cell is outside the area"));
        }
        for r in row..row + rows {
            painted[(r * width + col) as usize..(r * width + col + cols) as usize].fill(true);
        }
    }
    Ok((0..width * height).filter(|i| painted[*i as usize]).map(|i| (i / width, i % width)).unzip())
}

/// Sets the zone of the cells `(rows[i], cols[i])`.
pub async fn set_zone(
    db: &mut PgConnection,
    area_id: Uuid,
    rows: &[i32],
    cols: &[i32],
    zone: Option<Zone>,
) -> sqlx::Result<()> {
    let query = match zone {
        Some(_) => {
            r#"INSERT INTO area_zones (area_id, "row", col, zone)
               SELECT DISTINCT $1, r, c, $4 FROM unnest($2::int[], $3::int[]) AS cells (r, c)
               ON CONFLICT (area_id, "row", col) DO UPDATE SET zone = excluded.zone"#
        }
        None => {
            r#"DELETE FROM area_zones z USING unnest($2::int[], $3::int[]) AS cells (r, c)
               WHERE z.area_id = $1 AND z."row" = r AND z.col = c AND $4::text IS NULL"#
        }
    };
    sqlx::query(query).bind(area_id).bind(rows).bind(cols).bind(zone).execute(db).await?;
    Ok(())
}
