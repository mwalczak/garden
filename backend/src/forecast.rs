//! The weather now and in the coming days, from the free forecast of Open-Meteo. Like the archive (`weather`), it gets only
//! the position, rounded to about 1 km. It is old within the hour, so it is kept only in memory.
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use anyhow::{Context, ensure};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;

use crate::{http, weather::rounded};

pub const OPEN_METEO: &str = "https://api.open-meteo.com";
/// Shown with the data, as its licence (CC BY 4.0) asks.
pub const SOURCE: &str = "Open-Meteo.com";

const FRESH_FOR: Duration = Duration::from_secs(10 * 60);
/// Better than nothing when the service doesn't answer.
const USABLE_FOR: Duration = Duration::from_secs(6 * 60 * 60);
const DAYS: &str = "7";

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, ToSchema)]
#[serde(rename_all = "snake_case")]
pub enum Conditions {
    Clear,
    PartlyCloudy,
    Overcast,
    Fog,
    Drizzle,
    Rain,
    Snow,
    Thunderstorm,
}

impl Conditions {
    /// Of a WMO weather code.
    fn of(code: u8) -> Option<Self> {
        Some(match code {
            0 => Self::Clear,
            1 | 2 => Self::PartlyCloudy,
            3 => Self::Overcast,
            45 | 48 => Self::Fog,
            51..=57 => Self::Drizzle,
            61..=67 | 80..=82 => Self::Rain,
            71..=77 | 85 | 86 => Self::Snow,
            95..=99 => Self::Thunderstorm,
            _ => return None,
        })
    }
}

#[derive(Clone, Debug, Serialize, ToSchema)]
pub struct WeatherNow {
    /// °C, 2 m above the ground.
    pub temperature: Option<f32>,
    pub conditions: Option<Conditions>,
}

#[derive(Clone, Debug, Serialize, ToSchema)]
pub struct ForecastDay {
    pub day: NaiveDate,
    /// The lowest temperature, °C. Below 0 there will be frost.
    pub temp_min: Option<f32>,
    /// The highest temperature, °C.
    pub temp_max: Option<f32>,
    /// Rain and melted snow, mm.
    pub precipitation: Option<f32>,
    /// How likely rain or snow is, in %.
    pub precipitation_chance: Option<f32>,
    /// The strongest wind of the day, km/h, 10 m above the ground.
    pub wind: Option<f32>,
    /// The strongest gust, km/h.
    pub gusts: Option<f32>,
    pub conditions: Option<Conditions>,
    /// Whether a thunderstorm of that day may bring hail. The service tells hail only in Central Europe.
    pub hail: Option<bool>,
}

#[derive(Clone, Debug, Serialize, ToSchema)]
pub struct Forecast {
    pub now: WeatherNow,
    /// A week, from today.
    pub days: Vec<ForecastDay>,
}

#[derive(Deserialize)]
struct Answer {
    current: Current,
    daily: Daily,
}

#[derive(Deserialize)]
struct Current {
    temperature_2m: Option<f32>,
    weather_code: Option<u8>,
}

#[derive(Deserialize)]
struct Daily {
    time: Vec<NaiveDate>,
    temperature_2m_min: Vec<Option<f32>>,
    temperature_2m_max: Vec<Option<f32>>,
    precipitation_sum: Vec<Option<f32>>,
    precipitation_probability_max: Vec<Option<f32>>,
    wind_speed_10m_max: Vec<Option<f32>>,
    wind_gusts_10m_max: Vec<Option<f32>>,
    weather_code: Vec<Option<u8>>,
}

pub struct Forecasts {
    http: reqwest::Client,
    url: String,
    /// By position, in hundredths of a degree, and time zone.
    kept: Mutex<HashMap<(String, String), (Instant, Forecast)>>,
}

impl Forecasts {
    pub fn new(url: impl Into<String>) -> anyhow::Result<Self> {
        Ok(Self { http: http::client()?, url: url.into(), kept: Mutex::default() })
    }

    pub async fn at(&self, (latitude, longitude): (f64, f64), time_zone: &str) -> anyhow::Result<Forecast> {
        let place = (rounded(latitude), rounded(longitude));
        let key = (format!("{:.2} {:.2}", place.0, place.1), time_zone.to_owned());
        let kept = self.kept.lock().expect("no panics while locked").get(&key).cloned();
        if let Some((at, forecast)) = &kept
            && at.elapsed() < FRESH_FOR
        {
            return Ok(forecast.clone());
        }
        match (self.fetch(place, time_zone).await, kept) {
            (Ok(forecast), _) => {
                let mut kept = self.kept.lock().expect("no panics while locked");
                kept.retain(|_, (at, _)| at.elapsed() < USABLE_FOR);
                kept.insert(key, (Instant::now(), forecast.clone()));
                Ok(forecast)
            }
            (Err(e), Some((at, forecast))) if at.elapsed() < USABLE_FOR => {
                tracing::warn!(error = ?e, "fetching the forecast failed");
                Ok(forecast)
            }
            (Err(e), _) => Err(e),
        }
    }

    async fn fetch(&self, (latitude, longitude): (f64, f64), time_zone: &str) -> anyhow::Result<Forecast> {
        let Answer { current, daily } = self
            .http
            .get(format!("{}/v1/forecast", self.url))
            .query(&[
                ("latitude", latitude.to_string().as_str()),
                ("longitude", &longitude.to_string()),
                ("current", "temperature_2m,weather_code"),
                (
                    "daily",
                    "weather_code,temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,\
                     wind_speed_10m_max,wind_gusts_10m_max",
                ),
                ("forecast_days", DAYS),
                ("timezone", time_zone),
            ])
            .send()
            .await?
            .error_for_status()?
            .json()
            .await
            .context("reading the forecast")?;
        let numbers = [
            &daily.temperature_2m_min,
            &daily.temperature_2m_max,
            &daily.precipitation_sum,
            &daily.precipitation_probability_max,
            &daily.wind_speed_10m_max,
            &daily.wind_gusts_10m_max,
        ];
        let days = daily.time.len();
        ensure!(
            numbers.iter().all(|values| values.len() == days) && daily.weather_code.len() == days,
            "the forecast has gaps"
        );
        let day = |(i, day): (usize, &NaiveDate)| ForecastDay {
            day: *day,
            temp_min: daily.temperature_2m_min[i],
            temp_max: daily.temperature_2m_max[i],
            precipitation: daily.precipitation_sum[i],
            precipitation_chance: daily.precipitation_probability_max[i],
            wind: daily.wind_speed_10m_max[i],
            gusts: daily.wind_gusts_10m_max[i],
            conditions: daily.weather_code[i].and_then(Conditions::of),
            hail: daily.weather_code[i].map(|code| matches!(code, 96 | 99)),
        };
        Ok(Forecast {
            now: WeatherNow {
                temperature: current.temperature_2m,
                conditions: current.weather_code.and_then(Conditions::of),
            },
            days: daily.time.iter().enumerate().map(day).collect(),
        })
    }
}
