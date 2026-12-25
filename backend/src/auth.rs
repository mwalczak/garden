//! Sessions and the authenticated caller.
//!
//! A session token is `garden_` and 32 random bytes; only its SHA-256 is stored. Web and mobile apps get one by
//! signing in with Google and send it as `Authorization: Bearer <token>`.
use axum::{
    extract::{FromRequestParts, RawPathParams},
    http::{header, request::Parts},
};
use chrono::{DateTime, TimeDelta, Utc};
use serde::Serialize;
use sha2::{Digest, Sha256};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{AppState, error::ApiError};

const SESSION_DAYS: i64 = 90;

#[derive(Serialize, ToSchema)]
pub struct Session {
    /// Send as `Authorization: Bearer <token>`.
    pub token: String,
    pub expires_at: DateTime<Utc>,
}

pub fn hash_token(token: &str) -> Vec<u8> {
    Sha256::digest(token.as_bytes()).to_vec()
}

/// Starts a session, clearing away the user's expired ones.
pub async fn create_session(db: &mut PgConnection, user_id: Uuid) -> sqlx::Result<Session> {
    sqlx::query("DELETE FROM sessions WHERE user_id = $1 AND expires_at < now()")
        .bind(user_id)
        .execute(&mut *db)
        .await?;
    let token = format!("garden_{}", hex::encode(rand::random::<[u8; 32]>()));
    let expires_at = Utc::now() + TimeDelta::days(SESSION_DAYS);
    sqlx::query("INSERT INTO sessions (id, user_id, hash, expires_at) VALUES ($1, $2, $3, $4)")
        .bind(Uuid::now_v7())
        .bind(user_id)
        .bind(hash_token(&token))
        .bind(expires_at)
        .execute(&mut *db)
        .await?;
    Ok(Session { token, expires_at })
}

/// The user with this e-mail, created if needed.
pub async fn ensure_user(db: &mut PgConnection, email: &str) -> sqlx::Result<Uuid> {
    sqlx::query_scalar(
        "INSERT INTO users (id, email) VALUES ($1, $2)
         ON CONFLICT (lower(email)) DO UPDATE SET email = users.email RETURNING id",
    )
    .bind(Uuid::now_v7())
    .bind(email)
    .fetch_one(db)
    .await
}

/// Who is calling.
#[derive(Clone, Debug, sqlx::FromRow)]
pub struct Principal {
    pub id: Uuid,
    pub session_id: Uuid,
}

impl FromRequestParts<AppState> for Principal {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let token = parts
            .headers
            .get(header::AUTHORIZATION)
            .and_then(|v| v.to_str().ok())
            .and_then(|v| v.strip_prefix("Bearer "))
            .map(str::trim)
            .ok_or(ApiError::Unauthorized)?;
        let user: Self = sqlx::query_as(
            "SELECT user_id AS id, id AS session_id FROM sessions WHERE hash = $1 AND expires_at > now()",
        )
        .bind(hash_token(token))
        .fetch_optional(&state.db)
        .await?
        .ok_or(ApiError::Unauthorized)?;
        state.rate_limiter.check(user.session_id).map_err(ApiError::TooManyRequests)?;
        Ok(user)
    }
}

/// The garden in the path (`{garden_id}`), when it is the caller's. Every garden route takes this, so another user's
/// garden is always "not found".
#[derive(Clone, Copy, Debug)]
pub struct OwnGarden(pub Uuid);

impl FromRequestParts<AppState> for OwnGarden {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let user = Principal::from_request_parts(parts, state).await?;
        let params =
            RawPathParams::from_request_parts(parts, state).await.map_err(|e| ApiError::bad_request(e.body_text()))?;
        let id = params
            .iter()
            .find(|(name, _)| *name == "garden_id")
            .and_then(|(_, id)| Uuid::parse_str(id).ok())
            .ok_or_else(|| ApiError::not_found("garden"))?;
        sqlx::query_scalar("SELECT id FROM gardens WHERE id = $1 AND owner_id = $2")
            .bind(id)
            .bind(user.id)
            .fetch_optional(&state.db)
            .await?
            .map(Self)
            .ok_or_else(|| ApiError::not_found("garden"))
    }
}
