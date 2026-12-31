use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::{self, AgentKey, Principal, Session, SignedInUser},
    error::{ApiError, ApiResult, ErrorBody},
    extract::Json,
    google::{GoogleUser, VerifyError},
    models::non_blank,
};

/// How clients can sign in.
#[derive(Serialize, ToSchema)]
pub struct AuthConfig {
    /// The OAuth client ID to give Google Identity Services, or `null` when sign-in with Google is off.
    pub google_client_id: Option<String>,
}

/// How to sign in.
#[utoipa::path(
    get, operation_id = "getAuthConfig", path = "/v1/auth/config", tag = "auth", security(()),
    responses((status = 200, body = AuthConfig))
)]
pub async fn config(State(state): State<AppState>) -> Json<AuthConfig> {
    Json(AuthConfig { google_client_id: state.google.as_ref().map(|g| g.client_id().to_owned()) })
}

/// Anyone can send this, so it is kept small; Google's tokens have 1 to 2 KB.
pub const MAX_SIGN_IN: usize = 16 * 1024;

#[derive(Deserialize, ToSchema)]
pub struct GoogleSignIn {
    /// The ID token (JWT) Google returns as `credential`.
    pub id_token: String,
}

#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct User {
    pub id: Uuid,
    pub email: String,
    pub name: Option<String>,
}

#[derive(Serialize, ToSchema)]
pub struct SignIn {
    pub session: Session,
    pub user: User,
}

/// Sign in with Google.
///
/// Exchanges a Google ID token, issued for this server's OAuth client to an account with a verified e-mail address,
/// for a session of 90 days. Someone new is registered.
#[utoipa::path(
    post, operation_id = "signInWithGoogle", path = "/v1/auth/google", tag = "auth", security(()),
    request_body = GoogleSignIn,
    responses(
        (status = 200, body = SignIn),
        (status = 401, body = ErrorBody, description = "Invalid, expired or unverified ID token"),
        (status = 409, body = ErrorBody, description = "The e-mail address belongs to another Google account's user"),
        (status = 503, body = ErrorBody, description = "Sign-in with Google is not configured on this server"),
    )
)]
pub async fn google(State(state): State<AppState>, Json(body): Json<GoogleSignIn>) -> ApiResult<Json<SignIn>> {
    let google = state
        .google
        .as_ref()
        .ok_or_else(|| ApiError::Unavailable("sign-in with Google is not configured on this server".to_owned()))?;
    let account = google.verify(body.id_token.trim()).await.map_err(|e| match e {
        VerifyError::Invalid(m) => ApiError::InvalidCredential(m),
        VerifyError::Keys(e) => ApiError::Internal(e),
    })?;
    let mut tx = state.db.begin().await?;
    let user = find_or_register(&mut tx, account).await?;
    let session = auth::create_session(&mut tx, user.id).await?;
    tx.commit().await?;
    Ok(Json(SignIn { session, user }))
}

/// The user of a Google account: by its stable id, or else by e-mail for a user who has never signed in.
pub async fn find_or_register(db: &mut sqlx::PgConnection, account: GoogleUser) -> ApiResult<User> {
    let name = non_blank(account.name);
    let known = sqlx::query_as("SELECT id, email, name FROM users WHERE google_sub = $1")
        .bind(&account.sub)
        .fetch_optional(&mut *db)
        .await?;
    if let Some(user) = known {
        return Ok(user);
    }
    // Two first sign-ins at once both get here; the second finds the first one's user with the same `google_sub`.
    sqlx::query_as(
        "INSERT INTO users (id, email, name, google_sub) VALUES ($1, $2, $3, $4)
         ON CONFLICT (lower(email)) DO UPDATE
           SET google_sub = excluded.google_sub, name = COALESCE(users.name, excluded.name), updated_at = now()
           WHERE users.google_sub IS NULL OR users.google_sub = excluded.google_sub
         RETURNING id, email, name",
    )
    .bind(Uuid::now_v7())
    .bind(&account.email)
    .bind(name)
    .bind(&account.sub)
    .fetch_optional(db)
    .await?
    .ok_or_else(|| ApiError::conflict("this e-mail address already belongs to another Google account"))
}

/// Sign out: ends the current session.
#[utoipa::path(
    post, operation_id = "signOut", path = "/v1/auth/sign-out", tag = "auth",
    responses((status = 204), (status = 403, body = ErrorBody, description = "Called with an agent key"))
)]
pub async fn sign_out(State(state): State<AppState>, user: SignedInUser) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM sessions WHERE id = $1").bind(user.session_id).execute(&state.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The signed-in user.
#[utoipa::path(get, operation_id = "getMe", path = "/v1/me", tag = "auth", responses((status = 200, body = User)))]
pub async fn me(State(state): State<AppState>, user: Principal) -> ApiResult<Json<User>> {
    let me = sqlx::query_as("SELECT id, email, name FROM users WHERE id = $1").bind(user.id).fetch_one(&state.db);
    Ok(Json(me.await?))
}

/// Your key for AI agents.
///
/// Each user has one, made the first time it is asked for. With it, an agent can do everything the user can, except
/// see or reset the key. The guide for agents is at `/skills/garden/SKILL.md`.
#[utoipa::path(
    get, operation_id = "getAgentKey", path = "/v1/me/agent-key", tag = "auth",
    responses((status = 200, body = AgentKey),
              (status = 403, body = ErrorBody, description = "Called with an agent key"))
)]
pub async fn agent_key(State(state): State<AppState>, user: SignedInUser) -> ApiResult<Json<AgentKey>> {
    Ok(Json(auth::agent_key(&mut *state.db.acquire().await?, &state.sealer, user.id).await?))
}

/// Replace your key for AI agents. The old one stops working at once.
#[utoipa::path(
    post, operation_id = "resetAgentKey", path = "/v1/me/agent-key", tag = "auth",
    responses((status = 200, body = AgentKey),
              (status = 403, body = ErrorBody, description = "Called with an agent key"))
)]
pub async fn reset_agent_key(State(state): State<AppState>, user: SignedInUser) -> ApiResult<Json<AgentKey>> {
    let mut tx = state.db.begin().await?;
    let key = auth::reset_agent_key(&mut tx, &state.sealer, user.id).await?;
    tx.commit().await?;
    Ok(Json(key))
}
