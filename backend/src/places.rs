//! Finds towns and villages by name, with their position and time zone, in the free geocoding service of Open-Meteo
//! (data from GeoNames). It gets only the text typed, not who typed it.
use anyhow::Context;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;

use crate::http;

pub const OPEN_METEO: &str = "https://geocoding-api.open-meteo.com";

pub struct Places {
    http: reqwest::Client,
    url: String,
}

/// A town or village.
#[derive(Serialize, ToSchema)]
pub struct Place {
    #[schema(example = "Piaseczno")]
    pub name: String,
    /// What tells apart places of the same name, e.g. "Województwo mazowieckie, Powiat piaseczyński".
    pub region: Option<String>,
    pub country: Option<String>,
    pub latitude: f64,
    pub longitude: f64,
    #[schema(example = "Europe/Warsaw")]
    pub time_zone: String,
}

#[derive(Deserialize)]
struct Answer {
    /// Absent when nothing was found.
    #[serde(default)]
    results: Vec<Found>,
}

#[derive(Deserialize)]
struct Found {
    name: String,
    latitude: f64,
    longitude: f64,
    timezone: Option<String>,
    country: Option<String>,
    admin1: Option<String>,
    admin2: Option<String>,
}

impl Places {
    pub fn new(url: impl Into<String>) -> anyhow::Result<Self> {
        Ok(Self { http: http::client()?, url: url.into() })
    }

    /// Places whose name starts with `name`, the largest first.
    pub async fn search(&self, name: &str) -> anyhow::Result<Vec<Place>> {
        let answer: Answer = self
            .http
            .get(format!("{}/v1/search", self.url))
            .query(&[("name", name), ("count", "10"), ("language", "pl"), ("format", "json")])
            .send()
            .await?
            .error_for_status()?
            .json()
            .await
            .context("reading the places found")?;
        let place = |f: Found| {
            let region: Vec<String> = [f.admin1, f.admin2].into_iter().flatten().collect();
            Some(Place {
                name: f.name,
                region: (!region.is_empty()).then(|| region.join(", ")),
                country: f.country,
                latitude: f.latitude,
                longitude: f.longitude,
                time_zone: f.timezone?,
            })
        };
        Ok(answer.results.into_iter().filter_map(place).collect())
    }
}
