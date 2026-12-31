//! Sessions and the authenticated caller.
//!
//! A session token is `garden_` and 32 random bytes; only its SHA-256 is stored. Web and mobile apps get one by
//! signing in with Google and send it as `Authorization: Bearer <token>`.
//!
//! A chat connected over MCP gets tokens of its own (`oauth.rs`), which work only there. It can do everything its user can,
//! except see or give access.
use axum::{
    extract::{FromRequestParts, RawPathParams},
    http::{HeaderMap, header, request::Parts},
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

pub fn random_token(prefix: &str) -> String {
    format!("{prefix}{}", hex::encode(rand::random::<[u8; 32]>()))
}

/// Starts a session, clearing away the user's expired ones.
pub async fn create_session(db: &mut PgConnection, user_id: Uuid) -> sqlx::Result<Session> {
    sqlx::query("DELETE FROM sessions WHERE user_id = $1 AND expires_at < now()")
        .bind(user_id)
        .execute(&mut *db)
        .await?;
    let token = random_token("garden_");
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

/// Who is calling: a user, from an app or through a chat.
#[derive(Clone, Debug, sqlx::FromRow)]
pub struct Principal {
    pub id: Uuid,
    pub email: String,
    /// The session, or when `is_chat` its grant.
    pub credential_id: Uuid,
    pub is_chat: bool,
}

fn bearer(headers: &HeaderMap) -> Result<&str, ApiError> {
    headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
        .map(str::trim)
        .ok_or(ApiError::Unauthorized)
}

impl Principal {
    /// The user of a chat connected over MCP, by its access token. A session does not work here.
    pub async fn of_chat(headers: &HeaderMap, state: &AppState) -> Result<Self, ApiError> {
        let user: Self = sqlx::query_as(
            "SELECT u.id, u.email, g.id AS credential_id, true AS is_chat
             FROM oauth_tokens t JOIN oauth_grants g ON g.id = t.grant_id JOIN users u ON u.id = g.user_id
             WHERE t.hash = $1 AND t.kind = 'access' AND t.expires_at > now()",
        )
        .bind(hash_token(bearer(headers)?))
        .fetch_optional(&state.db)
        .await?
        .ok_or(ApiError::Unauthorized)?;
        user.of_grant(state).await
    }

    /// The user of a chat that still has access, by its grant: for an address the chat was given to send a file to.
    pub async fn of_grant_id(grant_id: Uuid, state: &AppState) -> Result<Self, ApiError> {
        let user: Self = sqlx::query_as(
            "SELECT u.id, u.email, g.id AS credential_id, true AS is_chat
             FROM oauth_grants g JOIN users u ON u.id = g.user_id
             WHERE g.id = $1 AND EXISTS (SELECT FROM oauth_tokens WHERE grant_id = g.id AND expires_at > now())",
        )
        .bind(grant_id)
        .fetch_optional(&state.db)
        .await?
        .ok_or(ApiError::Unauthorized)?;
        user.of_grant(state).await
    }

    async fn of_grant(self, state: &AppState) -> Result<Self, ApiError> {
        state.rate_limiter.check(self.credential_id).map_err(ApiError::TooManyRequests)?;
        sqlx::query(
            "UPDATE oauth_grants SET last_used_at = now()
             WHERE id = $1 AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')",
        )
        .bind(self.credential_id)
        .execute(&state.db)
        .await?;
        Ok(self)
    }
}

impl FromRequestParts<AppState> for Principal {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        // What a chat asks for over MCP: it is known already whose it is. Nothing from outside can set this.
        if let Some(user) = parts.extensions.get::<Self>() {
            return Ok(user.clone());
        }
        let token = bearer(&parts.headers)?;
        let user: Self = sqlx::query_as(
            "SELECT u.id, u.email, s.id AS credential_id, false AS is_chat
             FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.hash = $1 AND s.expires_at > now()",
        )
        .bind(hash_token(token))
        .fetch_optional(&state.db)
        .await?
        .ok_or(ApiError::Unauthorized)?;
        state.rate_limiter.check(user.credential_id).map_err(ApiError::TooManyRequests)?;
        Ok(user)
    }
}

/// A user signed in to an app, not a chat: for signing out and for who has access.
#[derive(Clone, Debug)]
pub struct SignedInUser {
    pub id: Uuid,
    pub session_id: Uuid,
}

impl FromRequestParts<AppState> for SignedInUser {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let user = Principal::from_request_parts(parts, state).await?;
        if user.is_chat {
            return Err(ApiError::Forbidden("a chat can't do this; the user can, in the app".to_owned()));
        }
        Ok(Self { id: user.id, session_id: user.credential_id })
    }
}

/// What someone may do in a garden.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum GardenRole {
    /// Everything, including sharing and deleting the garden.
    Owner,
    /// Everything in the garden, but not sharing or deleting it.
    Member,
    /// Seeing it through its public link.
    Viewer,
}

/// The form in which e-mail addresses are compared: lower case and, for Gmail, without the dots and `+tag` that Gmail
/// ignores.
pub fn email_key(email: &str) -> String {
    let email = email.trim().to_lowercase();
    match email.rsplit_once('@') {
        Some((name, "gmail.com" | "googlemail.com")) => {
            let name = name.split('+').next().unwrap_or_default().replace('.', "");
            format!("{name}@gmail.com")
        }
        _ => email,
    }
}

/// The garden in the path (`{garden_id}`), when the caller owns it or manages it with the owner. Every garden route
/// takes this or one of the two below, so anyone else's garden is always "not found".
#[derive(Clone, Debug)]
pub struct GardenAccess {
    pub id: Uuid,
    /// The caller.
    pub user_id: Uuid,
    pub role: GardenRole,
    /// The caller's address, as members are compared.
    pub email_key: String,
}

impl FromRequestParts<AppState> for GardenAccess {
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
        let email_key = email_key(&user.email);
        let role = sqlx::query_scalar(
            "SELECT CASE WHEN g.owner_id = $2 THEN 'owner' ELSE 'member' END FROM gardens g
             WHERE g.id = $1 AND (g.owner_id = $2
               OR EXISTS (SELECT 1 FROM garden_members m WHERE m.garden_id = g.id AND m.email_key = $3))",
        )
        .bind(id)
        .bind(user.id)
        .bind(&email_key)
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::not_found("garden"))?;
        Ok(Self { id, user_id: user.id, role, email_key })
    }
}

/// The id of a garden the caller may change: as its owner or a member.
#[derive(Clone, Copy, Debug)]
pub struct EditableGarden(pub Uuid);

impl FromRequestParts<AppState> for EditableGarden {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let garden = GardenAccess::from_request_parts(parts, state).await?;
        match garden.role {
            GardenRole::Owner | GardenRole::Member => Ok(Self(garden.id)),
            GardenRole::Viewer => Err(ApiError::Forbidden("you can only view this garden".to_owned())),
        }
    }
}

/// The id of a garden the caller owns.
#[derive(Clone, Copy, Debug)]
pub struct OwnedGarden(pub Uuid);

impl FromRequestParts<AppState> for OwnedGarden {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let garden = GardenAccess::from_request_parts(parts, state).await?;
        match garden.role {
            GardenRole::Owner => Ok(Self(garden.id)),
            _ => Err(ApiError::Forbidden("only the garden's owner can do this".to_owned())),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::email_key;

    #[test]
    fn email_keys() {
        assert_eq!(email_key(" Jan.Kowalski+ogrod@GMail.com "), "jankowalski@gmail.com");
        assert_eq!(email_key("jan@googlemail.com"), "jan@gmail.com");
        assert_eq!(email_key("Jan.K+x@Example.com"), "jan.k+x@example.com");
    }
}
