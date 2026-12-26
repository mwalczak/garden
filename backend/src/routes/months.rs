use axum::extract::State;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path},
    models::text,
};

const MAX_WORKS: usize = 50;

/// What to do in a month of every year. These are hints, not tasks: they have no day and are never overdue.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Month {
    /// 1 (January) to 12.
    pub month: i32,
    #[schema(example = json!(["Usuń z drzew zaschnięte owoce (mumie)"]))]
    pub works: Vec<String>,
    /// Those ticked off, each in its year.
    #[sqlx(skip)]
    pub done: Vec<DoneWork>,
}

#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct DoneWork {
    #[schema(example = 2027)]
    pub year: i32,
    /// As in `works`.
    pub work: String,
}

/// List the months that have any works, from January.
#[utoipa::path(
    get, operation_id = "listMonths", path = "/v1/gardens/{garden_id}/months", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Month>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Month>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, None).await?))
}

/// All months with works, or one.
async fn load(db: &mut PgConnection, garden_id: Uuid, month: Option<i32>) -> sqlx::Result<Vec<Month>> {
    let mut months: Vec<Month> = sqlx::query_as(
        "SELECT month, works FROM month_works WHERE garden_id = $1 AND ($2::int IS NULL OR month = $2) ORDER BY month",
    )
    .bind(garden_id)
    .bind(month)
    .fetch_all(&mut *db)
    .await?;
    let done: Vec<(i32, i32, String)> = sqlx::query_as(
        "SELECT month, year, work FROM month_works_done WHERE garden_id = $1 AND ($2::int IS NULL OR month = $2)
         ORDER BY year, work",
    )
    .bind(garden_id)
    .bind(month)
    .fetch_all(db)
    .await?;
    for (month, year, work) in done {
        if let Some(of) = months.iter_mut().find(|m| m.month == month) {
            of.done.push(DoneWork { year, work });
        }
    }
    Ok(months)
}

#[derive(Deserialize)]
pub struct MonthPath {
    month: i32,
}

#[derive(Deserialize, ToSchema)]
pub struct MonthWorks {
    /// All works of the month, in the order to show them: at most 50, each up to 200 characters. Empty ones are dropped.
    pub works: Vec<String>,
}

/// Set the works of a month. They replace those it had; an empty list clears it. Those that stay in it stay ticked off.
#[utoipa::path(
    put, operation_id = "setMonth", path = "/v1/gardens/{garden_id}/months/{month}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path, description = "1 (January) to 12")),
    request_body = MonthWorks,
    responses((status = 200, body = Month), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn put(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(MonthPath { month }): Path<MonthPath>,
    Json(body): Json<MonthWorks>,
) -> ApiResult<Json<Month>> {
    if !(1..=12).contains(&month) {
        return Err(ApiError::bad_request("month must be from 1 to 12"));
    }
    let works = body.works.iter().filter(|work| !work.trim().is_empty());
    let works = works.map(|work| text("a work", work, 200)).collect::<ApiResult<Vec<_>>>()?;
    if works.len() > MAX_WORKS {
        return Err(ApiError::bad_request(format!("a month can have at most {MAX_WORKS} works")));
    }
    let mut tx = state.db.begin().await?;
    if works.is_empty() {
        sqlx::query("DELETE FROM month_works WHERE garden_id = $1 AND month = $2")
            .bind(garden_id)
            .bind(month)
            .execute(&mut *tx)
            .await?;
    } else {
        sqlx::query(
            "INSERT INTO month_works (garden_id, month, works) VALUES ($1, $2, $3)
             ON CONFLICT (garden_id, month) DO UPDATE SET works = EXCLUDED.works, updated_at = now()",
        )
        .bind(garden_id)
        .bind(month)
        .bind(&works)
        .execute(&mut *tx)
        .await?;
        sqlx::query("DELETE FROM month_works_done WHERE garden_id = $1 AND month = $2 AND work <> ALL ($3)")
            .bind(garden_id)
            .bind(month)
            .bind(&works)
            .execute(&mut *tx)
            .await?;
    }
    let saved = load(&mut tx, garden_id, Some(month)).await?.pop();
    tx.commit().await?;
    Ok(Json(saved.unwrap_or(Month { month, works, done: Vec::new() })))
}

#[derive(Deserialize, ToSchema)]
pub struct TickWork {
    /// The year it was done in; the same work comes back open the next year.
    #[schema(example = 2027)]
    pub year: i32,
    /// One of the month's `works`, exactly as it is there.
    pub work: String,
    /// `false` takes the tick back.
    pub done: bool,
}

/// Tick off a work of a month in one year, or take that back.
#[utoipa::path(
    put, operation_id = "tickMonthWork", path = "/v1/gardens/{garden_id}/months/{month}/done", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path, description = "1 (January) to 12")),
    request_body = TickWork,
    responses((status = 200, body = Month), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "The month has no such work"))
)]
pub async fn tick(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(MonthPath { month }): Path<MonthPath>,
    Json(TickWork { year, work, done }): Json<TickWork>,
) -> ApiResult<Json<Month>> {
    if !(1900..=2200).contains(&year) {
        return Err(ApiError::bad_request("year must be from 1900 to 2200"));
    }
    let mut tx = state.db.begin().await?;
    // Locked, so that its works don't change meanwhile.
    let known: Option<bool> =
        sqlx::query_scalar("SELECT $3 = ANY (works) FROM month_works WHERE garden_id = $1 AND month = $2 FOR UPDATE")
            .bind(garden_id)
            .bind(month)
            .bind(&work)
            .fetch_optional(&mut *tx)
            .await?;
    if known != Some(true) {
        return Err(ApiError::not_found("work of this month"));
    }
    sqlx::query(if done {
        "INSERT INTO month_works_done (garden_id, year, month, work) VALUES ($1, $2, $3, $4) ON CONFLICT DO NOTHING"
    } else {
        "DELETE FROM month_works_done WHERE garden_id = $1 AND year = $2 AND month = $3 AND work = $4"
    })
    .bind(garden_id)
    .bind(year)
    .bind(month)
    .bind(&work)
    .execute(&mut *tx)
    .await?;
    let saved = load(&mut tx, garden_id, Some(month)).await?.pop();
    tx.commit().await?;
    saved.map(Json).ok_or_else(|| ApiError::not_found("month"))
}
