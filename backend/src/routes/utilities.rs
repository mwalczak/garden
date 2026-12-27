use std::collections::HashMap;

use axum::extract::State;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::Json,
    models::{check_batch, check_room, lock_for_batch, notes, optional},
};

const MAX_NAME: usize = 100;
const MAX_NUMBER: i32 = 999;
const MAX_LINE_POINTS: usize = 500;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[serde(rename_all = "snake_case")]
#[sqlx(type_name = "text", rename_all = "snake_case")]
pub enum UtilityKind {
    Tap,
    /// Another source of water, such as a well or a pump.
    Source,
    Tank,
    Sprinkler,
    /// A socket or another place with electricity.
    Power,
}

/// A place with water or electricity, in metres from its area's top left corner.
#[derive(Serialize, Deserialize, ToSchema, sqlx::FromRow)]
pub struct UtilityPoint {
    /// A new UUID when left out.
    #[serde(default = "Uuid::now_v7")]
    #[schema(required = false)]
    pub id: Uuid,
    pub kind: UtilityKind,
    #[schema(example = "Kran przy tarasie")]
    pub name: Option<String>,
    pub notes: Option<String>,
    /// The mark on the plan that already shows it, such as a tap. The point is then where the mark is, and leaves the layer
    /// while the mark is in the archive. A mark has one point at most.
    pub plant_id: Option<Uuid>,
    /// Always given back. To be sent, with `x` and `y`, only without a `plant_id`.
    pub area_id: Option<Uuid>,
    pub x: Option<f64>,
    pub y: Option<f64>,
    /// How far a sprinkler reaches, in metres, 0.1 to 50.
    pub radius: Option<f64>,
}

/// A drip circuit. It may water several beds, and its number has nothing to do with the numbers of sections.
#[derive(Serialize, Deserialize, ToSchema, sqlx::FromRow)]
pub struct WaterCircuit {
    /// A new UUID when left out.
    #[serde(default = "Uuid::now_v7")]
    #[schema(required = false)]
    pub id: Uuid,
    /// 1 to 999, another one for each circuit of the garden.
    #[schema(example = 1)]
    pub number: i32,
    #[schema(example = "Szklarnia i skrzynie")]
    pub name: Option<String>,
    pub notes: Option<String>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[serde(rename_all = "snake_case")]
#[sqlx(type_name = "text", rename_all = "snake_case")]
pub enum WaterLineKind {
    /// Where a drip line really runs.
    Drip,
    /// The outline of the ground that is more or less watered; its last point is joined with the first.
    Watered,
}

#[derive(Serialize, Deserialize, ToSchema)]
pub struct LinePoint {
    pub x: f64,
    pub y: f64,
}

/// A piece of a drip line, or a watered patch.
#[derive(Serialize, Deserialize, ToSchema, sqlx::FromRow)]
pub struct WaterLine {
    /// A new UUID when left out.
    #[serde(default = "Uuid::now_v7")]
    #[schema(required = false)]
    pub id: Uuid,
    pub area_id: Uuid,
    /// `null` while it is in no circuit.
    pub circuit_id: Option<Uuid>,
    pub kind: WaterLineKind,
    /// In metres from the area's top left corner: at least 2 for a drip line and 3 for a watered patch, 500 at most.
    #[schema(value_type = Vec<LinePoint>)]
    pub points: sqlx::types::Json<Vec<LinePoint>>,
}

/// Water and power on the plan.
#[derive(Serialize, ToSchema)]
pub struct Utilities {
    /// By number.
    pub circuits: Vec<WaterCircuit>,
    pub points: Vec<UtilityPoint>,
    pub lines: Vec<WaterLine>,
}

async fn load(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Utilities> {
    Ok(Utilities {
        circuits: sqlx::query_as(
            "SELECT id, number, name, notes FROM water_circuits WHERE garden_id = $1 ORDER BY number",
        )
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?,
        points: sqlx::query_as(
            "SELECT u.id, u.kind, u.name, u.notes, u.plant_id, u.radius,
                    COALESCE(p.area_id, u.area_id) AS area_id, COALESCE(p.x, u.x) AS x, COALESCE(p.y, u.y) AS y
             FROM utility_points u LEFT JOIN plants p ON p.id = u.plant_id
             WHERE u.garden_id = $1 AND p.archived_at IS NULL ORDER BY u.id",
        )
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?,
        lines: sqlx::query_as(
            "SELECT id, area_id, circuit_id, kind, points FROM water_lines WHERE garden_id = $1 ORDER BY id",
        )
        .bind(garden_id)
        .fetch_all(db)
        .await?,
    })
}

/// Water and power on the plan: taps, tanks, sprinklers, power sockets, and drip lines with their circuits.
#[utoipa::path(
    get, operation_id = "getUtilities", path = "/v1/gardens/{garden_id}/utilities", tag = "utilities",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Utilities), (status = 404, body = ErrorBody))
)]
pub async fn get(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Utilities>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id).await?))
}

#[derive(Deserialize, ToSchema)]
pub struct SaveUtilities {
    /// Ids of circuits, points and lines to delete. Done first; those already gone are passed over. The lines of a deleted
    /// circuit stay, in no circuit, and so does the mark of a deleted point.
    #[serde(default)]
    pub delete: Vec<Uuid>,
    #[serde(default)]
    pub circuits: Vec<WaterCircuit>,
    #[serde(default)]
    pub points: Vec<UtilityPoint>,
    #[serde(default)]
    pub lines: Vec<WaterLine>,
}

/// Areas of a garden with their sizes.
struct Sizes(HashMap<Uuid, (i32, i32)>);

impl Sizes {
    fn check(&self, area_id: Uuid, x: f64, y: f64) -> ApiResult<()> {
        let (width, height) = self.0.get(&area_id).ok_or_else(|| ApiError::not_found("area"))?;
        if !(0.0..=f64::from(*width)).contains(&x) || !(0.0..=f64::from(*height)).contains(&y) {
            return Err(ApiError::bad_request("a point is outside the area"));
        }
        Ok(())
    }
}

/// Add, change and delete water and power on the plan, all together or not at all.
///
/// Each circuit, point and line is saved as it is sent, as a whole: added, or put in place of the one with its `id`. Those not
/// sent stay as they are. Plants, zones and sections are never changed. Gives back everything after the changes.
#[utoipa::path(
    patch, operation_id = "saveUtilities", path = "/v1/gardens/{garden_id}/utilities", tag = "utilities",
    params(("garden_id" = Uuid, Path)), request_body = SaveUtilities,
    responses((status = 200, body = Utilities), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "Its area, circuit or mark isn't in this garden"),
              (status = 409, body = ErrorBody, description = "An `id`, a circuit's number or a mark is taken"))
)]
pub async fn save(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<SaveUtilities>,
) -> ApiResult<Json<Utilities>> {
    check_batch(&[body.delete.len(), body.circuits.len(), body.points.len(), body.lines.len()])?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    let sizes: Vec<(Uuid, i32, i32)> =
        sqlx::query_as("SELECT id, width, height FROM areas WHERE garden_id = $1 ORDER BY id FOR SHARE")
            .bind(garden_id)
            .fetch_all(&mut *tx)
            .await?;
    let sizes = Sizes(sizes.into_iter().map(|(id, width, height)| (id, (width, height))).collect());
    for delete in [
        "DELETE FROM water_lines WHERE garden_id = $1 AND id = ANY($2)",
        "DELETE FROM utility_points WHERE garden_id = $1 AND id = ANY($2)",
        "DELETE FROM water_circuits WHERE garden_id = $1 AND id = ANY($2)",
    ] {
        sqlx::query(delete).bind(garden_id).bind(&body.delete).execute(&mut *tx).await?;
    }
    for circuit in body.circuits {
        save_circuit(&mut tx, garden_id, circuit).await?;
    }
    let taken: Option<i32> = sqlx::query_scalar(
        "SELECT number FROM water_circuits WHERE garden_id = $1 GROUP BY number HAVING count(*) > 1 LIMIT 1",
    )
    .bind(garden_id)
    .fetch_optional(&mut *tx)
    .await?;
    if let Some(number) = taken {
        return Err(ApiError::conflict(format!("there is already a circuit with number {number}")));
    }
    for point in body.points {
        save_point(&mut tx, garden_id, point, &sizes).await?;
    }
    for line in body.lines {
        save_line(&mut tx, garden_id, line, &sizes).await?;
    }
    for table in ["water_circuits", "utility_points", "water_lines"] {
        check_room(&mut tx, garden_id, table).await?;
    }
    let saved = load(&mut tx, garden_id).await?;
    tx.commit().await?;
    Ok(Json(saved))
}

/// Refuses an `id` kept by another garden, which the query then left alone.
fn check_saved(result: &sqlx::postgres::PgQueryResult) -> ApiResult<()> {
    if result.rows_affected() == 0 { Err(ApiError::conflict("this id is taken")) } else { Ok(()) }
}

async fn save_circuit(db: &mut PgConnection, garden_id: Uuid, circuit: WaterCircuit) -> ApiResult<()> {
    if !(1..=MAX_NUMBER).contains(&circuit.number) {
        return Err(ApiError::bad_request(format!("number must be from 1 to {MAX_NUMBER}")));
    }
    let saved = sqlx::query(
        "INSERT INTO water_circuits AS c (id, garden_id, number, name, notes) VALUES ($1, $2, $3, $4, $5)
         ON CONFLICT (id) DO UPDATE SET number = excluded.number, name = excluded.name, notes = excluded.notes
         WHERE c.garden_id = excluded.garden_id",
    )
    .bind(circuit.id)
    .bind(garden_id)
    .bind(circuit.number)
    .bind(optional("name", circuit.name, MAX_NAME)?)
    .bind(notes(circuit.notes)?)
    .execute(db)
    .await?;
    check_saved(&saved)
}

async fn save_point(db: &mut PgConnection, garden_id: Uuid, point: UtilityPoint, sizes: &Sizes) -> ApiResult<()> {
    if let Some(radius) = point.radius {
        if point.kind != UtilityKind::Sprinkler {
            return Err(ApiError::bad_request("only a sprinkler has a radius"));
        }
        if !(0.1..=50.0).contains(&radius) {
            return Err(ApiError::bad_request("radius must be from 0.1 to 50 metres"));
        }
    }
    let place = match (point.plant_id, point.area_id, point.x, point.y) {
        (Some(plant_id), ..) => {
            let taken: Option<bool> = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM utility_points WHERE plant_id = p.id AND id <> $3)
                 FROM plants p WHERE p.garden_id = $1 AND p.id = $2",
            )
            .bind(garden_id)
            .bind(plant_id)
            .bind(point.id)
            .fetch_optional(&mut *db)
            .await?;
            match taken {
                None => return Err(ApiError::not_found("plant")),
                Some(true) => return Err(ApiError::conflict("this mark has a point already")),
                Some(false) => None,
            }
        }
        (None, Some(area_id), Some(x), Some(y)) => {
            sizes.check(area_id, x, y)?;
            Some((area_id, x, y))
        }
        _ => return Err(ApiError::bad_request("a point needs a plant_id, or area_id, x and y")),
    };
    let saved = sqlx::query(
        "INSERT INTO utility_points AS u (id, garden_id, kind, name, notes, plant_id, area_id, x, y, radius)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)
         ON CONFLICT (id) DO UPDATE SET kind = excluded.kind, name = excluded.name, notes = excluded.notes,
           plant_id = excluded.plant_id, area_id = excluded.area_id, x = excluded.x, y = excluded.y, radius = excluded.radius
         WHERE u.garden_id = excluded.garden_id",
    )
    .bind(point.id)
    .bind(garden_id)
    .bind(point.kind)
    .bind(optional("name", point.name, MAX_NAME)?)
    .bind(notes(point.notes)?)
    .bind(point.plant_id)
    .bind(place.map(|(area_id, ..)| area_id))
    .bind(place.map(|(_, x, _)| x))
    .bind(place.map(|(.., y)| y))
    .bind(point.radius)
    .execute(db)
    .await?;
    check_saved(&saved)
}

async fn save_line(db: &mut PgConnection, garden_id: Uuid, line: WaterLine, sizes: &Sizes) -> ApiResult<()> {
    let least = match line.kind {
        WaterLineKind::Drip => 2,
        WaterLineKind::Watered => 3,
    };
    if !(least..=MAX_LINE_POINTS).contains(&line.points.len()) {
        return Err(ApiError::bad_request(format!("this line must have from {least} to {MAX_LINE_POINTS} points")));
    }
    for point in &*line.points {
        sizes.check(line.area_id, point.x, point.y)?;
    }
    if let Some(circuit_id) = line.circuit_id {
        let exists: bool =
            sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM water_circuits WHERE garden_id = $1 AND id = $2)")
                .bind(garden_id)
                .bind(circuit_id)
                .fetch_one(&mut *db)
                .await?;
        if !exists {
            return Err(ApiError::not_found("circuit"));
        }
    }
    let saved = sqlx::query(
        "INSERT INTO water_lines AS l (id, garden_id, area_id, circuit_id, kind, points) VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (id) DO UPDATE SET area_id = excluded.area_id, circuit_id = excluded.circuit_id,
           kind = excluded.kind, points = excluded.points
         WHERE l.garden_id = excluded.garden_id",
    )
    .bind(line.id)
    .bind(garden_id)
    .bind(line.area_id)
    .bind(line.circuit_id)
    .bind(line.kind)
    .bind(&line.points)
    .execute(db)
    .await?;
    check_saved(&saved)
}
