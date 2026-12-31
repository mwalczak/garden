pub mod auth;
pub mod config;
pub mod error;
pub mod extract;
pub mod forecast;
pub mod google;
pub mod hints;
mod http;
pub mod icons;
pub mod models;
pub mod moon;
pub mod oauth;
pub mod photos;
pub mod places;
pub mod pmo;
pub mod ratelimit;
pub mod routes;
pub mod sealed;
pub mod seed;
pub mod weather;

use std::sync::Arc;

use sqlx::PgPool;

pub use routes::{app, openapi};

/// How often `housekeeping` works.
const HOUSEKEEPING: std::time::Duration = std::time::Duration::from_secs(3 * 60 * 60);

pub static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!();

#[derive(Clone)]
pub struct AppState {
    pub db: PgPool,
    /// Public base URL of the API, for the OpenAPI document.
    pub public_url: Option<String>,
    /// Origins of the web app, allowed to call the API from a browser.
    pub web_origins: Vec<String>,
    /// Requests per session or chat per minute.
    pub rate_limiter: Arc<ratelimit::RateLimiter>,
    /// Sign-in with Google; `None` when `GOOGLE_CLIENT_ID` is not set.
    pub google: Option<Arc<google::GoogleAuth>>,
    /// Encrypts what a chat carries: its request for access, and addresses for files (`KEY_SECRET`).
    pub sealer: sealed::Sealer,
    /// Where reports go; `None` when `PMO_API_URL` or `PMO_API_KEY` is not set.
    pub pmo: Option<Arc<pmo::Pmo>>,
    /// Finds places by name, to say where a garden is.
    pub places: Arc<places::Places>,
    /// What the weather was where a garden is.
    pub weather: Arc<weather::Weather>,
    /// What the weather is there now, and will be.
    pub forecasts: Arc<forecast::Forecasts>,
    /// The files of plants' photos (`PHOTOS_DIR`).
    pub photos: Arc<photos::PhotoStore>,
    /// The chats that may ask a user for access to their gardens.
    pub clients: Arc<oauth::Clients>,
}

/// Empties the trash of what has been there long enough and keeps the history of plans, as long as the server runs.
pub async fn housekeeping(state: AppState) {
    let mut times = tokio::time::interval(HOUSEKEEPING);
    loop {
        times.tick().await;
        if let Err(e) = routes::purge_trash(&state.db, &state.photos).await {
            tracing::error!(error = %e, "the trash was not purged");
        }
        if let Err(e) = routes::save_changed_plans(&state.db).await {
            tracing::error!(error = %e, "versions of plans were not saved");
        }
    }
}
