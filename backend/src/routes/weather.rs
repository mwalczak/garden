use axum::extract::State;
use chrono::{Months, NaiveDate};
use serde::{Deserialize, Serialize};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::calendar::Range;
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Query},
    forecast,
    weather::{FIRST_DAY, SOURCE, WeatherDay, WeatherPeriod, yesterday},
};

const MAX_DAYS: i64 = 400;
const MAX_PERIOD_DAYS: i64 = 62;
const MAX_YEARS: u32 = 10;

/// What the weather was.
#[derive(Serialize, ToSchema)]
pub struct WeatherHistory {
    /// Where the data comes from; show it with them. It is worked out by weather models, not measured in the garden.
    pub source: &'static str,
    /// The past days of the range that have data, in order. Empty when the garden has no `location`.
    pub days: Vec<WeatherDay>,
}

/// The same dates in several years.
#[derive(Serialize, ToSchema)]
pub struct WeatherYears {
    /// Where the data comes from; show it with them.
    pub source: &'static str,
    /// The period asked for and the same one in the years before, the latest first. Empty when the garden has no `location`.
    pub periods: Vec<WeatherPeriod>,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct Period {
    /// First day.
    pub from: NaiveDate,
    /// Last day, at most 62 days later.
    pub to: NaiveDate,
    /// How many years to compare, from 1 to 10; 5 when absent.
    pub years: Option<u32>,
}

#[derive(sqlx::FromRow)]
struct Place {
    latitude: f64,
    longitude: f64,
    time_zone: String,
}

/// Where the garden is, if that is known.
async fn place(state: &AppState, garden_id: Uuid) -> ApiResult<Option<Place>> {
    Ok(sqlx::query_as("SELECT latitude, longitude, time_zone FROM gardens WHERE id = $1 AND latitude IS NOT NULL")
        .bind(garden_id)
        .fetch_optional(&state.db)
        .await?)
}

fn checked(from: NaiveDate, to: NaiveDate, most: i64) -> ApiResult<()> {
    if !(0..=most).contains(&(to - from).num_days()) {
        return Err(ApiError::bad_request(format!("`to` must be from 0 to {most} days after `from`")));
    }
    Ok(())
}

async fn days(state: &AppState, place: &Place, from: NaiveDate, to: NaiveDate) -> ApiResult<Vec<WeatherDay>> {
    state
        .weather
        .days(&state.db, (place.latitude, place.longitude), &place.time_zone, from, to)
        .await
        .map_err(unavailable)
}

#[allow(clippy::needless_pass_by_value)]
fn unavailable(e: anyhow::Error) -> ApiError {
    tracing::warn!(error = ?e, "fetching the weather failed");
    ApiError::Unavailable("the weather is not available right now".to_owned())
}

/// The weather on past days where the garden is: temperatures, rain and snow. A day without data is left out, and a value
/// that isn't known is `null`.
#[utoipa::path(
    get, operation_id = "getWeather", path = "/v1/gardens/{garden_id}/weather", tag = "calendar",
    params(("garden_id" = Uuid, Path), Range),
    responses((status = 200, body = WeatherHistory), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 503, body = ErrorBody, description = "The weather service doesn't work right now"))
)]
pub async fn get(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(Range { from, to }): Query<Range>,
) -> ApiResult<Json<WeatherHistory>> {
    checked(from, to, MAX_DAYS)?;
    let mut found = Vec::new();
    if let Some(place) = place(&state, garden_id).await? {
        let to = to.min(yesterday(&place.time_zone));
        if from <= to && to >= FIRST_DAY {
            found = days(&state, &place, from, to).await?;
        }
    }
    Ok(Json(WeatherHistory { source: SOURCE, days: found }))
}

/// The weather now and in the coming days.
#[derive(Serialize, ToSchema)]
pub struct WeatherForecast {
    /// Where the data comes from; show it with them.
    pub source: &'static str,
    /// `null` when the garden has no `location`.
    pub forecast: Option<forecast::Forecast>,
}

/// The weather where the garden is now, and what it will be today and in the next two days.
#[utoipa::path(
    get, operation_id = "getWeatherForecast", path = "/v1/gardens/{garden_id}/weather/forecast", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = WeatherForecast), (status = 404, body = ErrorBody),
              (status = 503, body = ErrorBody, description = "The weather service doesn't work right now"))
)]
pub async fn forecast(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<WeatherForecast>> {
    let forecast = match place(&state, garden_id).await? {
        Some(place) => {
            Some(state.forecasts.at((place.latitude, place.longitude), &place.time_zone).await.map_err(unavailable)?)
        }
        None => None,
    };
    Ok(Json(WeatherForecast { source: forecast::SOURCE, forecast }))
}

/// Compare the weather of the same dates in several years.
#[utoipa::path(
    get, operation_id = "compareWeather", path = "/v1/gardens/{garden_id}/weather/years", tag = "calendar",
    params(("garden_id" = Uuid, Path), Period),
    responses((status = 200, body = WeatherYears), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 503, body = ErrorBody, description = "The weather service doesn't work right now"))
)]
pub async fn years(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(Period { from, to, years }): Query<Period>,
) -> ApiResult<Json<WeatherYears>> {
    checked(from, to, MAX_PERIOD_DAYS)?;
    let years = years.unwrap_or(5);
    if !(1..=MAX_YEARS).contains(&years) {
        return Err(ApiError::bad_request(format!("years must be from 1 to {MAX_YEARS}")));
    }
    let mut periods = Vec::new();
    if let Some(place) = place(&state, garden_id).await? {
        let last = yesterday(&place.time_zone);
        for back in 0..years {
            let (Some(from), Some(to)) =
                (from.checked_sub_months(Months::new(12 * back)), to.checked_sub_months(Months::new(12 * back)))
            else {
                break;
            };
            let to = to.min(last);
            if from <= to && from >= FIRST_DAY {
                periods.push(WeatherPeriod::of(from, to, &days(&state, &place, from, to).await?));
            }
        }
    }
    Ok(Json(WeatherYears { source: SOURCE, periods }))
}
