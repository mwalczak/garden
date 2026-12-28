//! Problems that may come back: confirmed on the same plant at a similar time in two seasons in a row, so the plant is
//! worth a look a little earlier in the next one.
use std::collections::{HashMap, HashSet};

use axum::{extract::State, http::StatusCode};
use chrono::{Datelike, Days, Months, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::tasks::{self, CreateTask, Task};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::Json,
    models::TaskKind,
};

/// How far from exactly a year apart two occurrences can be, in days.
const SIMILAR_DAYS: i64 = 31;
/// How long before the expected return to check the plant.
const DAYS_AHEAD: u64 = 14;
/// Occurrences closer than this belong to one season.
const SEASON_DAYS: i64 = 180;

/// A proposal to look at a plant before a problem of the last two seasons is expected back. It is only a look, not a
/// reason to spray. Each is proposed until it is accepted, rejected or out of date.
#[derive(Serialize, ToSchema)]
pub struct Forecast {
    pub plant_id: Uuid,
    pub problem_id: Uuid,
    /// The year the problem is expected in.
    pub season: i32,
    /// The earliest day it may be back, judging by the past seasons.
    pub expected_on: NaiveDate,
    /// The proposed day of the check.
    pub check_on: NaiveDate,
    /// The occurrences it is based on, oldest first.
    pub based_on: Vec<PastOccurrence>,
}

#[derive(Clone, Debug, PartialEq, Serialize, ToSchema)]
pub struct PastOccurrence {
    pub occurrence_id: Uuid,
    pub noticed_on: NaiveDate,
}

/// When a problem may be back, given when it was confirmed on the plant (oldest first): the day, and what shows it.
fn next_return(past: &[PastOccurrence]) -> Option<(NaiveDate, Vec<PastOccurrence>)> {
    let year_apart =
        |a: &PastOccurrence, b: &PastOccurrence| ((b.noticed_on - a.noticed_on).num_days() - 365).abs() <= SIMILAR_DAYS;
    let pairs: Vec<_> =
        past.iter().flat_map(|b| past.iter().filter(|a| year_apart(a, b)).map(move |a| (a, b))).collect();
    let latest = pairs.iter().map(|(_, b)| b.noticed_on).max()?;
    let same_season = |day: NaiveDate| (day - latest).num_days().abs() < SEASON_DAYS;
    // It has already come back since then, at another time.
    if past.last().is_some_and(|p| !same_season(p.noticed_on)) {
        return None;
    }
    let pairs: Vec<_> = pairs.into_iter().filter(|(_, b)| same_season(b.noticed_on)).collect();
    let expected = pairs
        .iter()
        .flat_map(|(a, b)| {
            [a.noticed_on.checked_add_months(Months::new(24)), b.noticed_on.checked_add_months(Months::new(12))]
        })
        .flatten()
        .min()?;
    let used: HashSet<Uuid> = pairs.iter().flat_map(|(a, b)| [a.occurrence_id, b.occurrence_id]).collect();
    Some((expected, past.iter().filter(|p| used.contains(&p.occurrence_id)).cloned().collect()))
}

pub async fn load(db: &mut PgConnection, garden_id: Uuid, today: NaiveDate) -> sqlx::Result<Vec<Forecast>> {
    let confirmed: Vec<(Uuid, Uuid, Uuid, NaiveDate)> = sqlx::query_as(
        "SELECT o.plant_id, o.problem_id, o.id, o.noticed_on FROM occurrences o JOIN plants p ON p.id = o.plant_id
         WHERE o.garden_id = $1 AND o.diagnosis = 'confirmed' AND o.noticed_on IS NOT NULL AND p.archived_at IS NULL ORDER BY o.noticed_on, o.id",
    )
    .bind(garden_id)
    .fetch_all(&mut *db)
    .await?;
    let decided: HashSet<(Uuid, Uuid, i32)> =
        sqlx::query_as("SELECT plant_id, problem_id, season FROM forecast_decisions WHERE garden_id = $1")
            .bind(garden_id)
            .fetch_all(db)
            .await?
            .into_iter()
            .collect();
    let mut histories: HashMap<(Uuid, Uuid), Vec<PastOccurrence>> = HashMap::new();
    for (plant, problem, occurrence_id, noticed_on) in confirmed {
        histories.entry((plant, problem)).or_default().push(PastOccurrence { occurrence_id, noticed_on });
    }
    let mut forecasts: Vec<Forecast> = histories
        .into_iter()
        .filter_map(|((plant_id, problem_id), past)| {
            let (expected_on, based_on) = next_return(&past)?;
            let season = expected_on.year();
            if expected_on < today || decided.contains(&(plant_id, problem_id, season)) {
                return None;
            }
            let check_on = expected_on.checked_sub_days(Days::new(DAYS_AHEAD))?.max(today);
            Some(Forecast { plant_id, problem_id, season, expected_on, check_on, based_on })
        })
        .collect();
    forecasts.sort_by_key(|f| (f.check_on, f.plant_id, f.problem_id));
    Ok(forecasts)
}

/// List proposed early checks, by day.
///
/// One appears when the same confirmed problem was noticed on the same plant at a similar time of the year (within
/// 31 days) in two seasons in a row. The check is proposed two weeks before the problem may be back.
#[utoipa::path(
    get, operation_id = "listForecasts", path = "/v1/gardens/{garden_id}/forecasts", tag = "health",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Forecast>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Forecast>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, Utc::now().date_naive()).await?))
}

#[derive(Deserialize, ToSchema)]
pub struct ForecastKey {
    pub plant_id: Uuid,
    pub problem_id: Uuid,
    pub season: i32,
}

#[derive(Deserialize, ToSchema)]
pub struct AcceptForecast {
    #[serde(flatten)]
    pub forecast: ForecastKey,
    /// Another day for the check than the proposed one.
    pub check_on: Option<NaiveDate>,
}

/// Notes down the decision about a forecast, which is then gone.
async fn decide(db: &mut PgConnection, garden_id: Uuid, key: &ForecastKey, accepted: bool) -> ApiResult<Forecast> {
    let forecast = load(&mut *db, garden_id, Utc::now().date_naive())
        .await?
        .into_iter()
        .find(|f| (f.plant_id, f.problem_id, f.season) == (key.plant_id, key.problem_id, key.season))
        .ok_or_else(|| ApiError::not_found("forecast"))?;
    sqlx::query(
        "INSERT INTO forecast_decisions (garden_id, plant_id, problem_id, season, accepted) VALUES ($1, $2, $3, $4, $5)",
    )
    .bind(garden_id)
    .bind(key.plant_id)
    .bind(key.problem_id)
    .bind(key.season)
    .bind(accepted)
    .execute(db)
    .await?;
    Ok(forecast)
}

/// Accept a proposed check: adds one reminder to the calendar.
///
/// The task has the `plant_id` and the `problem_id`. Record what the check showed with `POST …/checks`.
#[utoipa::path(
    post, operation_id = "acceptForecast", path = "/v1/gardens/{garden_id}/forecasts/accept", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = AcceptForecast,
    responses((status = 201, body = Task), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "Not proposed, or already decided"),
              (status = 409, body = ErrorBody, description = "Just decided"))
)]
pub async fn accept(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<AcceptForecast>,
) -> ApiResult<(StatusCode, Json<Task>)> {
    let mut tx = state.db.begin().await?;
    let forecast = decide(&mut tx, garden_id, &body.forecast, true).await?;
    let problem: String = sqlx::query_scalar("SELECT name FROM problems WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(forecast.problem_id)
        .fetch_one(&mut *tx)
        .await?;
    let task = CreateTask {
        id: None,
        // The apps name such a task by the first phrase of its notes.
        kind: TaskKind::Other,
        notes: Some(format!("Kontrola ({problem}). Obejrzyj roślinę, bez oprysku na zapas.")),
        area_id: None,
        species_id: None,
        plant_id: Some(forecast.plant_id),
        due_on: body.check_on.unwrap_or(forecast.check_on),
        done_on: None,
        repeat_days: None,
        occurrence_id: None,
        problem_id: Some(forecast.problem_id),
        equipment_id: None,
        cost: None,
        section_id: None,
        product_id: None,
    };
    let task = tasks::insert(&mut tx, garden_id, task).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(task)))
}

/// Reject a proposed check. It is not proposed again for that season.
#[utoipa::path(
    post, operation_id = "rejectForecast", path = "/v1/gardens/{garden_id}/forecasts/reject", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = ForecastKey,
    responses((status = 204), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "Not proposed, or already decided"),
              (status = 409, body = ErrorBody, description = "Just decided"))
)]
pub async fn reject(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<ForecastKey>,
) -> ApiResult<StatusCode> {
    decide(&mut *state.db.acquire().await?, garden_id, &body, false).await?;
    Ok(StatusCode::NO_CONTENT)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn expected(days: &[&str]) -> Option<(String, usize)> {
        let past: Vec<_> = days
            .iter()
            .enumerate()
            .map(|(i, d)| PastOccurrence { occurrence_id: Uuid::from_u128(i as u128), noticed_on: d.parse().unwrap() })
            .collect();
        next_return(&past).map(|(day, based_on)| (day.to_string(), based_on.len()))
    }

    #[test]
    fn problems_that_come_back() {
        let day = |d: &str, n| Some((d.to_owned(), n));
        assert_eq!(expected(&["2025-05-10"]), None);
        // The earlier of the two times of the year.
        assert_eq!(expected(&["2024-05-20", "2025-05-10"]), day("2026-05-10", 2));
        assert_eq!(expected(&["2024-05-10", "2025-05-20"]), day("2026-05-10", 2));
        // Another time of the year, or a season without it.
        assert_eq!(expected(&["2024-05-10", "2025-07-20"]), None);
        assert_eq!(expected(&["2023-05-10", "2025-05-10"]), None);
        // The last two seasons count, also when one had it twice or it is around the New Year.
        assert_eq!(expected(&["2023-04-20", "2024-05-05", "2025-05-15"]), day("2026-05-05", 2));
        assert_eq!(expected(&["2024-05-10", "2025-05-12", "2025-05-30"]), day("2026-05-10", 3));
        assert_eq!(expected(&["2023-12-28", "2025-01-05"]), day("2025-12-28", 2));
        // It was back early in the next season.
        assert_eq!(expected(&["2024-07-10", "2025-07-12", "2026-03-01"]), None);
    }
}
