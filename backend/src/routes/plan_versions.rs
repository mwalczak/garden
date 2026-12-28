//! What the plan looked like, to compare years. Looking at a version never changes the plan.
use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sqlx::{PgConnection, PgPool};
use utoipa::ToSchema;
use uuid::Uuid;

use super::{areas, sections};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{delete_from, lock_for_batch, optional},
};

/// Of those saved by people. The others are at most one a month.
const MAX_VERSIONS: i64 = 200;

/// A saved version of the plan.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct PlanVersion {
    pub id: Uuid,
    /// The day whose plan it is.
    pub saved_on: NaiveDate,
    #[schema(example = "Przed przesadzaniem róż")]
    pub name: Option<String>,
    /// Saved by itself: the plan's last state in a month in which it changed.
    pub automatic: bool,
    /// How many plants there were.
    pub plants: i64,
}

/// A saved version with the plan itself.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct SavedPlan {
    #[serde(flatten)]
    #[sqlx(flatten)]
    pub version: PlanVersion,
    /// `areas` with their zones and `sections` as in the garden; `plants` with `id`, `area_id`, `species_id`, `x`, `y`,
    /// `spread`, `plant_count`, `planted_on`, `to_identify` and `temporary_name`; and the `species` of these plants with `id`, `name`,
    /// `emoji` and `kind`. As it was then: some of it may be deleted by now.
    #[schema(value_type = Object)]
    pub plan: Value,
}

const COLUMNS: &str = "id, saved_on, name, automatic, jsonb_array_length(plan->'plants')::bigint AS plants";

/// List the saved versions of the plan, the latest first.
#[utoipa::path(
    get, operation_id = "listPlanVersions", path = "/v1/gardens/{garden_id}/plan-versions", tag = "plan versions",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<PlanVersion>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<PlanVersion>>> {
    let versions = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "SELECT {COLUMNS} FROM plan_versions WHERE garden_id = $1 ORDER BY saved_on DESC, updated_at DESC, id"
    )))
    .bind(garden_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(versions))
}

/// Get a saved version with its plan.
#[utoipa::path(
    get, operation_id = "getPlanVersion", path = "/v1/gardens/{garden_id}/plan-versions/{id}", tag = "plan versions",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 200, body = SavedPlan), (status = 404, body = ErrorBody))
)]
pub async fn get(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<Json<SavedPlan>> {
    let saved = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "SELECT {COLUMNS}, plan FROM plan_versions WHERE garden_id = $1 AND id = $2"
    )))
    .bind(garden_id)
    .bind(id)
    .fetch_optional(&state.db)
    .await?
    .ok_or_else(|| ApiError::not_found("version of the plan"))?;
    Ok(Json(saved))
}

/// The plan as it is now.
async fn current(db: &mut PgConnection, garden_id: Uuid) -> anyhow::Result<Value> {
    let (plants, species): (Value, Value) = sqlx::query_as(
        "SELECT
           (SELECT COALESCE(jsonb_agg(jsonb_build_object('id', id, 'area_id', area_id, 'species_id', species_id, 'x', x,
                     'y', y, 'spread', spread, 'planted_on', planted_on, 'plant_count', plant_count, 'to_identify', to_identify,
                     'temporary_name', temporary_name) ORDER BY id), '[]')
            FROM plants WHERE garden_id = $1 AND archived_at IS NULL),
           (SELECT COALESCE(jsonb_agg(jsonb_build_object('id', id, 'name', name, 'emoji', emoji, 'kind', kind)
                     ORDER BY id), '[]')
            FROM species s WHERE garden_id = $1
              AND EXISTS (SELECT 1 FROM plants p WHERE p.species_id = s.id AND p.archived_at IS NULL))",
    )
    .bind(garden_id)
    .fetch_one(&mut *db)
    .await?;
    let areas = serde_json::to_value(areas::load_all(&mut *db, garden_id).await?)?;
    let sections = serde_json::to_value(sections::load(db, garden_id, None).await?)?;
    Ok(json!({ "areas": areas, "sections": sections, "plants": plants, "species": species }))
}

/// The day it is in the garden.
const TODAY: &str = "(now() AT TIME ZONE COALESCE(g.time_zone, 'Europe/Warsaw'))::date";

#[derive(Deserialize, ToSchema)]
pub struct SavePlan {
    #[schema(example = "Przed przesadzaniem róż")]
    pub name: Option<String>,
}

/// Save the plan as it is today.
#[utoipa::path(
    post, operation_id = "savePlanVersion", path = "/v1/gardens/{garden_id}/plan-versions", tag = "plan versions",
    params(("garden_id" = Uuid, Path)), request_body = SavePlan,
    responses((status = 201, body = PlanVersion), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many versions"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<SavePlan>,
) -> ApiResult<(StatusCode, Json<PlanVersion>)> {
    let name = optional("name", body.name, 100)?;
    let mut tx = state.db.begin().await?;
    lock_for_batch(&mut tx, garden_id).await?;
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM plan_versions WHERE garden_id = $1 AND NOT automatic")
        .bind(garden_id)
        .fetch_one(&mut *tx)
        .await?;
    if count >= MAX_VERSIONS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_VERSIONS} saved versions of the plan")));
    }
    let plan = current(&mut tx, garden_id).await?;
    let version = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "INSERT INTO plan_versions (id, garden_id, saved_on, name, automatic, plan)
         SELECT $1, g.id, {TODAY}, $3, false, $4 FROM gardens g WHERE g.id = $2 RETURNING {COLUMNS}"
    )))
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(name)
    .bind(plan)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(version)))
}

/// Delete a saved version. The plan stays as it is.
#[utoipa::path(
    delete, operation_id = "deletePlanVersion", path = "/v1/gardens/{garden_id}/plan-versions/{id}",
    tag = "plan versions", params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "plan_versions", "version of the plan", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Saves the plans that changed since their last version. A month has one such version, its last.
pub async fn save_changed(db: &PgPool) -> anyhow::Result<()> {
    let gardens: Vec<Uuid> = sqlx::query_scalar(
        "SELECT id FROM gardens g WHERE EXISTS (SELECT 1 FROM plants p WHERE p.garden_id = g.id AND p.archived_at IS NULL)
           OR EXISTS (SELECT 1 FROM plan_versions v WHERE v.garden_id = g.id)",
    )
    .fetch_all(db)
    .await?;
    for garden_id in gardens {
        let mut tx = db.begin().await?;
        lock_for_batch(&mut tx, garden_id).await?;
        let plan = current(&mut tx, garden_id).await?;
        let same: Option<bool> = sqlx::query_scalar(
            "SELECT plan = $2 FROM plan_versions WHERE garden_id = $1 ORDER BY saved_on DESC, updated_at DESC, id LIMIT 1",
        )
        .bind(garden_id)
        .bind(&plan)
        .fetch_optional(&mut *tx)
        .await?;
        if same == Some(true) {
            continue;
        }
        let saved = sqlx::query(sqlx::AssertSqlSafe(format!(
            "UPDATE plan_versions v SET plan = $2, saved_on = {TODAY}, updated_at = now() FROM gardens g
             WHERE g.id = $1 AND v.garden_id = g.id AND v.automatic
               AND date_trunc('month', v.saved_on) = date_trunc('month', {TODAY})"
        )))
        .bind(garden_id)
        .bind(&plan)
        .execute(&mut *tx)
        .await?;
        if saved.rows_affected() == 0 {
            sqlx::query(sqlx::AssertSqlSafe(format!(
                "INSERT INTO plan_versions (id, garden_id, saved_on, automatic, plan)
                 SELECT $1, g.id, {TODAY}, true, $3 FROM gardens g WHERE g.id = $2"
            )))
            .bind(Uuid::now_v7())
            .bind(garden_id)
            .bind(&plan)
            .execute(&mut *tx)
            .await?;
        }
        tx.commit().await?;
    }
    Ok(())
}
