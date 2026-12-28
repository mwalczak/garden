use axum::{extract::State, http::StatusCode};
use chrono::{Datelike, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path, Query},
    models::text,
};

const MAX_WORKS: i64 = 200;
const MAX_LENGTH: usize = 200;

/// What to do in a month. These are hints, not tasks: they have no day and are never overdue.
#[derive(Serialize, ToSchema)]
pub struct Month {
    /// 1 (January) to 12.
    pub month: i32,
    /// In the order to show them. Each says which years it is for.
    pub entries: Vec<MonthWork>,
    /// The texts of `entries` that are for this year or a later one. For older apps; use `entries`.
    #[schema(example = json!(["Usuń z drzew zaschnięte owoce (mumie)"]), deprecated)]
    pub works: Vec<String>,
    /// All ticks of `entries`. For older apps; use `entries`.
    #[schema(deprecated)]
    pub done: Vec<DoneWork>,
}

/// It is for a year from `from_year` to `until_year` that isn't in `skipped`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct MonthWork {
    pub id: Uuid,
    #[serde(skip)]
    month: i32,
    #[schema(example = "Usuń z drzew zaschnięte owoce (mumie)")]
    pub work: String,
    #[schema(example = 2027)]
    pub from_year: i32,
    /// The last year, the same as `from_year` for a work done once; `null` when it comes back every year.
    pub until_year: Option<i32>,
    /// Years left out in between.
    pub skipped: Vec<i32>,
    /// Years it was ticked off in.
    pub done: Vec<i32>,
}

impl MonthWork {
    fn is_for(&self, year: i32) -> bool {
        self.from_year <= year && self.until_year.is_none_or(|last| year <= last) && !self.skipped.contains(&year)
    }
}

#[derive(Serialize, ToSchema)]
pub struct DoneWork {
    #[schema(example = 2027)]
    pub year: i32,
    pub work: String,
}

impl Month {
    fn of(month: i32, entries: Vec<MonthWork>) -> Self {
        let this_year = Utc::now().year();
        let works =
            entries.iter().filter(|e| e.until_year.is_none_or(|last| last >= this_year)).map(|e| e.work.clone());
        let done = entries.iter().flat_map(|e| e.done.iter().map(|&year| DoneWork { year, work: e.work.clone() }));
        Self { month, works: works.collect(), done: done.collect(), entries }
    }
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
    let all: Vec<MonthWork> =
        sqlx::query_as("SELECT * FROM monthly_works WHERE garden_id = $1 ORDER BY month, position")
            .bind(garden_id)
            .fetch_all(&state.db)
            .await?;
    let mut months: Vec<(i32, Vec<MonthWork>)> = Vec::new();
    for work in all {
        match months.last_mut() {
            Some((month, works)) if *month == work.month => works.push(work),
            _ => months.push((work.month, vec![work])),
        }
    }
    Ok(Json(months.into_iter().map(|(month, works)| Month::of(month, works)).collect()))
}

/// The works of a month, which may be none. Locked, so that they don't change until the transaction ends.
async fn load(db: &mut PgConnection, garden_id: Uuid, month: i32) -> sqlx::Result<Vec<MonthWork>> {
    sqlx::query_as("SELECT * FROM monthly_works WHERE garden_id = $1 AND month = $2 ORDER BY position FOR UPDATE")
        .bind(garden_id)
        .bind(month)
        .fetch_all(db)
        .await
}

fn check_year(year: i32) -> ApiResult<()> {
    if (1900..=2200).contains(&year) { Ok(()) } else { Err(ApiError::bad_request("year must be from 1900 to 2200")) }
}

fn missing() -> ApiError {
    ApiError::not_found("work of this month")
}

#[derive(Deserialize)]
pub struct MonthPath {
    month: i32,
}

#[derive(Deserialize, ToSchema)]
pub struct NewMonthWork {
    /// Up to 200 characters.
    #[schema(example = "Usuń z drzew zaschnięte owoce (mumie)")]
    pub work: String,
    /// The year of the month it is for, or of the first one when it comes back.
    #[schema(example = 2027)]
    pub year: i32,
    /// It comes back every year from then on. Without it, it is only for that one month.
    #[serde(default)]
    pub yearly: bool,
}

/// Add a work to a month of one year, or of every year from then on.
#[utoipa::path(
    post, operation_id = "addMonthWork", path = "/v1/gardens/{garden_id}/months/{month}/works", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path, description = "1 (January) to 12")),
    request_body = NewMonthWork,
    responses((status = 201, body = Month), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many works"))
)]
pub async fn add(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(MonthPath { month }): Path<MonthPath>,
    Json(body): Json<NewMonthWork>,
) -> ApiResult<(StatusCode, Json<Month>)> {
    if !(1..=12).contains(&month) {
        return Err(ApiError::bad_request("month must be from 1 to 12"));
    }
    check_year(body.year)?;
    let work = text("work", &body.work, MAX_LENGTH)?;
    let mut tx = state.db.begin().await?;
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM monthly_works WHERE garden_id = $1 AND month = $2")
        .bind(garden_id)
        .bind(month)
        .fetch_one(&mut *tx)
        .await?;
    if count >= MAX_WORKS {
        return Err(ApiError::conflict(format!("a month can have at most {MAX_WORKS} works")));
    }
    sqlx::query(
        "INSERT INTO monthly_works (id, garden_id, month, work, from_year, until_year, position)
         SELECT $1, $2, $3, $4, $5, $6, COALESCE(max(position), 0) + 1 FROM monthly_works WHERE garden_id = $2 AND month = $3",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(month)
    .bind(work)
    .bind(body.year)
    .bind((!body.yearly).then_some(body.year))
    .execute(&mut *tx)
    .await?;
    let saved = load(&mut tx, garden_id, month).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(Month::of(month, saved))))
}

#[derive(Deserialize)]
pub struct WorkPath {
    month: i32,
    id: Uuid,
}

#[derive(Deserialize, ToSchema)]
pub struct ChangeMonthWork {
    /// Another text, in all its years.
    pub work: Option<String>,
    /// `true`: it comes back every year from its first one on. To end it, delete it with `following`.
    #[serde(default)]
    pub yearly: bool,
}

/// Change the text of a month's work, or let it come back every year.
#[utoipa::path(
    patch, operation_id = "updateMonthWork", path = "/v1/gardens/{garden_id}/months/{month}/works/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path), ("id" = Uuid, Path)), request_body = ChangeMonthWork,
    responses((status = 200, body = Month), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(WorkPath { month, id }): Path<WorkPath>,
    Json(body): Json<ChangeMonthWork>,
) -> ApiResult<Json<Month>> {
    let work = body.work.map(|work| text("work", &work, MAX_LENGTH)).transpose()?;
    let mut tx = state.db.begin().await?;
    let changed = sqlx::query(
        "UPDATE monthly_works SET work = COALESCE($4, work), until_year = CASE WHEN $5 THEN NULL ELSE until_year END
         WHERE garden_id = $1 AND month = $2 AND id = $3",
    )
    .bind(garden_id)
    .bind(month)
    .bind(id)
    .bind(work)
    .bind(body.yearly)
    .execute(&mut *tx)
    .await?;
    if changed.rows_affected() == 0 {
        return Err(missing());
    }
    let saved = load(&mut tx, garden_id, month).await?;
    tx.commit().await?;
    Ok(Json(Month::of(month, saved)))
}

#[derive(Deserialize, ToSchema, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum DeletedYears {
    /// Only the given year.
    One,
    /// The given year and all after it.
    Following,
    /// All years, with their ticks.
    All,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct DeleteWork {
    /// Which years to delete it from. The other years stay with their ticks.
    #[param(inline)]
    pub years: DeletedYears,
    /// Needed but for `all`.
    #[param(example = 2027)]
    pub year: Option<i32>,
}

/// Delete a month's work from one year, from it and all after it, or from all.
#[utoipa::path(
    delete, operation_id = "deleteMonthWork", path = "/v1/gardens/{garden_id}/months/{month}/works/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path), ("id" = Uuid, Path), DeleteWork),
    responses((status = 200, body = Month, description = "What the month still has"), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "The month has no such work that year"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(WorkPath { month, id }): Path<WorkPath>,
    Query(DeleteWork { years, year }): Query<DeleteWork>,
) -> ApiResult<Json<Month>> {
    let mut tx = state.db.begin().await?;
    let mut works = load(&mut tx, garden_id, month).await?;
    let at = works.iter().position(|w| w.id == id).ok_or_else(missing)?;
    let work = &mut works[at];
    let left = if years == DeletedYears::All {
        false
    } else {
        let year = year.ok_or_else(|| ApiError::bad_request("year is needed"))?;
        if !work.is_for(year) {
            return Err(missing());
        }
        if years == DeletedYears::One {
            work.skipped.push(year);
            work.done.retain(|&y| y != year);
        } else {
            work.until_year = Some(year - 1);
            work.skipped.retain(|&y| y < year);
            work.done.retain(|&y| y < year);
        }
        work.until_year.is_none_or(|last| (work.from_year..=last).any(|y| work.is_for(y)))
    };
    if left {
        sqlx::query("UPDATE monthly_works SET until_year = $2, skipped = $3, done = $4 WHERE id = $1")
            .bind(id)
            .bind(work.until_year)
            .bind(&work.skipped)
            .bind(&work.done)
            .execute(&mut *tx)
            .await?;
    } else {
        sqlx::query("DELETE FROM monthly_works WHERE id = $1").bind(id).execute(&mut *tx).await?;
        works.remove(at);
    }
    tx.commit().await?;
    Ok(Json(Month::of(month, works)))
}

#[derive(Deserialize, ToSchema)]
pub struct TickWork {
    /// The year it was done in; a work that comes back is open again the next year.
    #[schema(example = 2027)]
    pub year: i32,
    /// Which of the month's `entries`.
    pub id: Option<Uuid>,
    /// Its text, for older apps, which don't know the `id`.
    pub work: Option<String>,
    /// `false` takes the tick back.
    pub done: bool,
}

/// Tick off a work of a month in one year, or take that back.
#[utoipa::path(
    put, operation_id = "tickMonthWork", path = "/v1/gardens/{garden_id}/months/{month}/done", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path, description = "1 (January) to 12")),
    request_body = TickWork,
    responses((status = 200, body = Month), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "The month has no such work that year"))
)]
pub async fn tick(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(MonthPath { month }): Path<MonthPath>,
    Json(body): Json<TickWork>,
) -> ApiResult<Json<Month>> {
    check_year(body.year)?;
    if body.id.is_none() && body.work.is_none() {
        return Err(ApiError::bad_request("id is needed"));
    }
    let mut tx = state.db.begin().await?;
    let mut works = load(&mut tx, garden_id, month).await?;
    let work = works
        .iter_mut()
        .find(|w| body.id.map_or_else(|| Some(&w.work) == body.work.as_ref(), |id| w.id == id) && w.is_for(body.year))
        .ok_or_else(missing)?;
    work.done.retain(|&y| y != body.year);
    if body.done {
        work.done.push(body.year);
        work.done.sort_unstable();
    }
    sqlx::query("UPDATE monthly_works SET done = $2 WHERE id = $1")
        .bind(work.id)
        .bind(&work.done)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(Json(Month::of(month, works)))
}
