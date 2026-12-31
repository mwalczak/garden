use std::sync::Arc;

use anyhow::{Context, Result, bail};
use garden_api::{AppState, auth, config::Config};
use sqlx::postgres::PgPoolOptions;
use tracing_subscriber::EnvFilter;

const USAGE: &str = "usage: garden-api [serve | migrate | create-session <email> | openapi]";

#[tokio::main]
async fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let args: Vec<&str> = args.iter().map(String::as_str).collect();
    match args.as_slice() {
        [] | ["serve"] => serve().await,
        ["migrate"] => {
            garden_api::MIGRATOR.run(&connect(&Config::from_env()?).await?).await?;
            println!("migrations applied");
            Ok(())
        }
        ["create-session", email] => create_session(email).await,
        ["openapi"] => {
            println!("{}", garden_api::openapi(std::env::var("PUBLIC_URL").ok().as_deref()).to_pretty_json()?);
            Ok(())
        }
        ["-h" | "--help" | "help"] => {
            println!("{USAGE}");
            Ok(())
        }
        _ => bail!(USAGE),
    }
}

async fn connect(config: &Config) -> Result<sqlx::PgPool> {
    PgPoolOptions::new().max_connections(10).connect(&config.database_url).await.context("connecting to the database")
}

async fn serve() -> Result<()> {
    let filter = EnvFilter::try_from_default_env()
        .unwrap_or_else(|_| EnvFilter::new("info,tower_http=info"))
        // Its messages can quote what a chat sent, which is from people's gardens.
        .add_directive("rmcp=off".parse()?);
    tracing_subscriber::fmt().with_env_filter(filter).init();

    let config = Config::from_env()?;
    let db = connect(&config).await?;
    garden_api::MIGRATOR.run(&db).await?;
    if let Some(email) = &config.seed_owner_email
        && garden_api::seed::veggie_palace(&db, email).await?
    {
        tracing::info!("loaded the Veggie Palace garden");
    }
    let pmo = match (config.pmo_api_url.clone(), config.pmo_api_key.clone()) {
        (Some(url), Some(key)) => Some(Arc::new(garden_api::pmo::Pmo::new(url, key, config.pmo_project.clone())?)),
        _ => {
            tracing::warn!("PMO_API_URL or PMO_API_KEY is not set; reporting ideas and bugs is unavailable");
            None
        }
    };
    if let Some(pmo) = pmo.clone() {
        // Says in the log whether the key works, without holding up the start.
        tokio::spawn(async move { pmo.log_connection().await });
    }
    let state = AppState {
        db,
        public_url: config.public_url.clone(),
        web_origins: config.web_origins.clone(),
        rate_limiter: Arc::new(garden_api::ratelimit::RateLimiter::new(config.rate_limit_per_minute)),
        google: config.google_client_id.clone().map(garden_api::google::GoogleAuth::new).transpose()?.map(Arc::new),
        sealer: match &config.key_secret {
            Some(secret) => garden_api::sealed::Sealer::from_hex(secret)?,
            None => {
                tracing::warn!("KEY_SECRET is not set; agent keys can be shown only until the next restart");
                garden_api::sealed::Sealer::new(rand::random())
            }
        },
        pmo,
        places: Arc::new(garden_api::places::Places::new(garden_api::places::OPEN_METEO)?),
        weather: Arc::new(garden_api::weather::Weather::new(garden_api::weather::OPEN_METEO)?),
        forecasts: Arc::new(garden_api::forecast::Forecasts::new(garden_api::forecast::OPEN_METEO)?),
        photos: Arc::new(garden_api::photos::PhotoStore::new(&config.photos_dir)?),
        clients: Arc::new(garden_api::oauth::Clients::new()?),
    };
    if state.google.is_none() {
        tracing::warn!("GOOGLE_CLIENT_ID is not set; nobody can sign in");
    }
    tokio::spawn(garden_api::housekeeping(state.clone()));
    let listener = tokio::net::TcpListener::bind(("0.0.0.0", config.port)).await?;
    tracing::info!(port = config.port, "listening");
    axum::serve(listener, garden_api::app(state)).with_graceful_shutdown(shutdown()).await?;
    Ok(())
}

/// Prints a session token for a user, creating them if needed: for development without Google.
async fn create_session(email: &str) -> Result<()> {
    let db = connect(&Config::from_env()?).await?;
    garden_api::MIGRATOR.run(&db).await?;
    let mut db = db.acquire().await?;
    let user = auth::ensure_user(&mut db, email).await?;
    println!("{}", auth::create_session(&mut db, user).await?.token);
    Ok(())
}

async fn shutdown() {
    let ctrl_c = async { tokio::signal::ctrl_c().await.ok() };
    #[cfg(unix)]
    let term = async {
        tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()).expect("signal handler").recv().await
    };
    #[cfg(not(unix))]
    let term = std::future::pending::<()>();
    tokio::select! {
        _ = ctrl_c => {},
        _ = term => {},
    }
}
