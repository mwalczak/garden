use anyhow::{Context, Result};

#[derive(Clone, Debug)]
pub struct Config {
    pub database_url: String,
    pub port: u16,
    /// Public base URL of the API, e.g. `https://garden-api.example.com`, used in the OpenAPI document.
    pub public_url: Option<String>,
    /// Origins of the web app, for CORS.
    pub web_origins: Vec<String>,
    /// Requests per session or chat per minute; 0 turns limiting off.
    pub rate_limit_per_minute: u32,
    /// OAuth client ID for sign-in with Google; without it, nobody can sign in.
    pub google_client_id: Option<String>,
    /// Who gets the "Veggie Palace" starting garden.
    pub seed_owner_email: Option<String>,
    /// 64 hex characters for encrypting what a chat carries: its request for access, and addresses for files. Without it a
    /// random one is used, and those made before a restart stop working.
    pub key_secret: Option<String>,
    /// PMO, the issue tracker that ideas and bugs go to; without its URL and key, reporting is unavailable.
    pub pmo_api_url: Option<String>,
    pub pmo_api_key: Option<String>,
    /// The project's key in PMO.
    pub pmo_project: String,
    /// Where the files of photos are kept.
    pub photos_dir: String,
}

impl Config {
    pub fn from_env() -> Result<Self> {
        Ok(Self {
            database_url: var("DATABASE_URL").context("DATABASE_URL is not set")?,
            port: var("PORT").map(|p| p.parse()).transpose().context("PORT")?.unwrap_or(8080),
            public_url: var("PUBLIC_URL").map(|u| u.trim_end_matches('/').to_owned()),
            web_origins: var("WEB_ORIGINS")
                .unwrap_or_else(|| "http://localhost:5173".to_owned())
                .split(',')
                .map(|o| o.trim().trim_end_matches('/').to_owned())
                .filter(|o| !o.is_empty())
                .collect(),
            rate_limit_per_minute: var("RATE_LIMIT_PER_MINUTE")
                .map(|v| v.parse())
                .transpose()
                .context("RATE_LIMIT_PER_MINUTE")?
                .unwrap_or(600),
            google_client_id: var("GOOGLE_CLIENT_ID"),
            seed_owner_email: var("SEED_OWNER_EMAIL"),
            key_secret: var("KEY_SECRET"),
            pmo_api_url: var("PMO_API_URL"),
            pmo_api_key: var("PMO_API_KEY"),
            pmo_project: var("PMO_PROJECT").unwrap_or_else(|| "GARDEN".to_owned()),
            photos_dir: var("PHOTOS_DIR").unwrap_or_else(|| "data/photos".to_owned()),
        })
    }
}

/// An environment variable, trimmed, treating empty values as unset.
fn var(name: &str) -> Option<String> {
    std::env::var(name).ok().map(|v| v.trim().to_owned()).filter(|v| !v.is_empty())
}
