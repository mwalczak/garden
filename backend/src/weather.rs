//! What the weather was on past days, from the free archive of Open-Meteo: worked out by weather models from measurements
//! nearby (ECMWF IFS, ERA5 of Copernicus), so it isn't measured in the garden. It gets only the position, rounded to about
//! 1 km. Answers are kept in the database.
use anyhow::{Context, ensure};
use chrono::{DateTime, Days, NaiveDate, TimeDelta, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use utoipa::ToSchema;

use crate::http;

pub const OPEN_METEO: &str = "https://archive-api.open-meteo.com";
/// Shown with the data, as its licence (CC BY 4.0) asks.
pub const SOURCE: &str = "Open-Meteo.com (ECMWF IFS, Copernicus ERA5)";
/// The first day of the archive.
pub const FIRST_DAY: NaiveDate = NaiveDate::from_ymd_opt(1940, 1, 1).unwrap();

/// The latest days are filled in and corrected for some time.
const SETTLED_AFTER_DAYS: i64 = 7;
const REFRESH_AFTER: TimeDelta = TimeDelta::hours(6);

pub struct Weather {
    http: reqwest::Client,
    url: String,
}

/// The weather of a past day where the garden is. A value is `null` when there is none, which is not the same as 0.
#[derive(Clone, Debug, PartialEq, Serialize, ToSchema, sqlx::FromRow)]
pub struct WeatherDay {
    pub day: NaiveDate,
    /// The lowest temperature, °C, 2 m above the ground. Below 0 there was frost.
    pub temp_min: Option<f32>,
    /// The highest temperature, °C.
    pub temp_max: Option<f32>,
    /// Rain and melted snow, mm.
    pub precipitation: Option<f32>,
    /// The deepest snow on the ground, cm.
    pub snow_depth: Option<f32>,
}

#[derive(Deserialize)]
struct Answer {
    daily: Daily,
}

#[derive(Deserialize)]
struct Daily {
    time: Vec<NaiveDate>,
    temperature_2m_min: Vec<Option<f32>>,
    temperature_2m_max: Vec<Option<f32>>,
    precipitation_sum: Vec<Option<f32>>,
    /// Metres.
    snow_depth_max: Vec<Option<f32>>,
}

#[derive(sqlx::FromRow)]
struct Kept {
    #[sqlx(flatten)]
    weather: WeatherDay,
    fetched_at: DateTime<Utc>,
}

impl Kept {
    fn fresh(&self, now: DateTime<Utc>) -> bool {
        (self.fetched_at.date_naive() - self.weather.day).num_days() > SETTLED_AFTER_DAYS
            || now - self.fetched_at < REFRESH_AFTER
    }
}

pub fn rounded(degrees: f64) -> f64 {
    (degrees * 100.0).round() / 100.0
}

impl Weather {
    pub fn new(url: impl Into<String>) -> anyhow::Result<Self> {
        Ok(Self { http: http::client()?, url: url.into() })
    }

    /// The days from `from` to `to`, both past. When the service doesn't answer, those kept from before, if there are any.
    pub async fn days(
        &self,
        db: &PgPool,
        (latitude, longitude): (f64, f64),
        time_zone: &str,
        from: NaiveDate,
        to: NaiveDate,
    ) -> anyhow::Result<Vec<WeatherDay>> {
        let from = from.max(FIRST_DAY);
        let place = (rounded(latitude), rounded(longitude));
        let kept = kept(db, place, from, to).await?;
        let now = Utc::now();
        let fresh: Vec<NaiveDate> = kept.iter().filter(|k| k.fresh(now)).map(|k| k.weather.day).collect();
        let mut needed = from.iter_days().take_while(|d| *d <= to).filter(|d| fresh.binary_search(d).is_err());
        let Some(first) = needed.next() else { return Ok(kept.into_iter().map(|k| k.weather).collect()) };
        let last = needed.last().unwrap_or(first);
        match self.fetch(place, time_zone, first, last).await {
            Ok(days) => save(db, place, &days).await?,
            Err(e) if kept.is_empty() => return Err(e),
            Err(e) => tracing::warn!(error = ?e, "fetching the weather failed"),
        }
        Ok(self::kept(db, place, from, to).await?.into_iter().map(|k| k.weather).collect())
    }

    async fn fetch(
        &self,
        (latitude, longitude): (f64, f64),
        time_zone: &str,
        from: NaiveDate,
        to: NaiveDate,
    ) -> anyhow::Result<Vec<WeatherDay>> {
        let Answer { daily } = self
            .http
            .get(format!("{}/v1/archive", self.url))
            .query(&[
                ("latitude", latitude.to_string().as_str()),
                ("longitude", &longitude.to_string()),
                ("start_date", &from.to_string()),
                ("end_date", &to.to_string()),
                ("daily", "temperature_2m_min,temperature_2m_max,precipitation_sum,snow_depth_max"),
                ("timezone", time_zone),
            ])
            .send()
            .await?
            .error_for_status()?
            .json()
            .await
            .context("reading the weather")?;
        let lengths =
            [&daily.temperature_2m_min, &daily.temperature_2m_max, &daily.precipitation_sum, &daily.snow_depth_max];
        ensure!(lengths.iter().all(|values| values.len() == daily.time.len()), "the weather has gaps");
        let day = |(i, day): (usize, &NaiveDate)| WeatherDay {
            day: *day,
            temp_min: daily.temperature_2m_min[i],
            temp_max: daily.temperature_2m_max[i],
            precipitation: daily.precipitation_sum[i],
            snow_depth: daily.snow_depth_max[i].map(|metres| (metres * 100.0).round()),
        };
        Ok(daily.time.iter().enumerate().map(day).collect())
    }
}

async fn kept(
    db: &PgPool,
    (latitude, longitude): (f64, f64),
    from: NaiveDate,
    to: NaiveDate,
) -> sqlx::Result<Vec<Kept>> {
    sqlx::query_as(
        "SELECT day, temp_min, temp_max, precipitation, snow_depth, fetched_at FROM weather
         WHERE latitude = $1::float8::numeric(4, 2) AND longitude = $2::float8::numeric(5, 2) AND day BETWEEN $3 AND $4 ORDER BY day",
    )
    .bind(latitude)
    .bind(longitude)
    .bind(from)
    .bind(to)
    .fetch_all(db)
    .await
}

async fn save(db: &PgPool, (latitude, longitude): (f64, f64), days: &[WeatherDay]) -> sqlx::Result<()> {
    sqlx::query(
        "INSERT INTO weather (latitude, longitude, day, temp_min, temp_max, precipitation, snow_depth)
         SELECT $1::float8, $2::float8, * FROM unnest($3::date[], $4::real[], $5::real[], $6::real[], $7::real[])
         ON CONFLICT (latitude, longitude, day) DO UPDATE SET temp_min = excluded.temp_min, temp_max = excluded.temp_max,
           precipitation = excluded.precipitation, snow_depth = excluded.snow_depth, fetched_at = now()",
    )
    .bind(latitude)
    .bind(longitude)
    .bind(days.iter().map(|d| d.day).collect::<Vec<_>>())
    .bind(days.iter().map(|d| d.temp_min).collect::<Vec<_>>())
    .bind(days.iter().map(|d| d.temp_max).collect::<Vec<_>>())
    .bind(days.iter().map(|d| d.precipitation).collect::<Vec<_>>())
    .bind(days.iter().map(|d| d.snow_depth).collect::<Vec<_>>())
    .execute(db)
    .await?;
    Ok(())
}

/// The weather of the same dates in one year. A value is `null` when no day has it.
#[derive(Debug, PartialEq, Serialize, ToSchema)]
pub struct WeatherPeriod {
    pub from: NaiveDate,
    /// The last day, or yesterday when the period isn't over.
    pub to: NaiveDate,
    /// How many of its days have temperatures.
    pub days: usize,
    /// The lowest temperature, °C.
    pub temp_min: Option<f32>,
    /// The highest temperature, °C.
    pub temp_max: Option<f32>,
    /// The mean of the days' lowest and highest temperatures, °C.
    pub temp_mean: Option<f32>,
    /// All rain and melted snow, mm.
    pub precipitation: Option<f32>,
    /// Days with a temperature below 0 °C.
    pub frost_days: Option<usize>,
    /// Days with at least 1 cm of snow on the ground.
    pub snow_days: Option<usize>,
}

impl WeatherPeriod {
    pub fn of(from: NaiveDate, to: NaiveDate, days: &[WeatherDay]) -> Self {
        let all = |value: fn(&WeatherDay) -> Option<f32>| -> Option<Vec<f32>> {
            Some(days.iter().filter_map(value).collect::<Vec<_>>()).filter(|v| !v.is_empty())
        };
        let tenth = |n: f32| (n * 10.0).round() / 10.0;
        let (lows, highs) = (all(|d| d.temp_min), all(|d| d.temp_max));
        let means = all(|d| Some((d.temp_min? + d.temp_max?) / 2.0));
        Self {
            from,
            to,
            days: means.as_ref().map_or(0, Vec::len),
            temp_min: lows.as_ref().and_then(|v| v.iter().copied().reduce(f32::min)),
            temp_max: highs.and_then(|v| v.into_iter().reduce(f32::max)),
            #[allow(clippy::cast_precision_loss)]
            temp_mean: means.map(|v| tenth(v.iter().sum::<f32>() / v.len() as f32)),
            precipitation: all(|d| d.precipitation).map(|v| tenth(v.iter().sum())),
            frost_days: lows.map(|v| v.iter().filter(|t| **t < 0.0).count()),
            snow_days: all(|d| d.snow_depth).map(|v| v.iter().filter(|cm| **cm >= 1.0).count()),
        }
    }
}

/// The last day that is over somewhere with this time zone.
pub fn yesterday(time_zone: &str) -> NaiveDate {
    let zone: chrono_tz::Tz = time_zone.parse().unwrap_or(chrono_tz::UTC);
    Utc::now().with_timezone(&zone).date_naive() - Days::new(1)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_period_without_values_is_not_zero() {
        let day = |d: &str, temp_min, precipitation, snow_depth| WeatherDay {
            day: d.parse().unwrap(),
            temp_min,
            temp_max: temp_min.map(|t: f32| t + 5.0),
            precipitation,
            snow_depth,
        };
        let (from, to) = ("2026-01-01".parse().unwrap(), "2026-01-03".parse().unwrap());
        let period = WeatherPeriod::of(
            from,
            to,
            &[
                day("2026-01-01", Some(-4.0), Some(0.0), None),
                day("2026-01-02", Some(1.0), Some(2.45), None),
                day("2026-01-03", None, None, None),
            ],
        );
        assert_eq!(
            (period.days, period.temp_min, period.temp_max, period.temp_mean),
            (2, Some(-4.0), Some(6.0), Some(1.0))
        );
        assert_eq!((period.frost_days, period.snow_days), (Some(1), None));
        assert!((period.precipitation.unwrap() - 2.5).abs() < 0.11);
        let none = WeatherPeriod::of(from, to, &[]);
        assert_eq!((none.days, none.precipitation, none.frost_days), (0, None, None));
    }
}
