//! How a chat gets access to a user's gardens: it sends the user here, the user agrees and signs in with Google, and goes back with a
//! code. In between nothing is stored: the request travels along, sealed, and works only in the browser it began in.
use axum::{
    Form, Router,
    extract::{DefaultBodyLimit, State, rejection::FormRejection},
    http::{HeaderMap, HeaderValue, StatusCode, header},
    response::{Html, IntoResponse, Redirect, Response},
    routing::{get, post},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use chrono::{DateTime, Utc};
use reqwest::Url;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use utoipa::ToSchema;
use uuid::Uuid;

use super::auth::find_or_register;
use crate::{
    AppState,
    auth::{SignedInUser, hash_token, random_token},
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path, Query},
    google::VerifyError,
    oauth::{ACCESS_SECONDS, Client, Offer, allow, exchange, is_local, revoke},
};

/// The only thing to ask for: what the user can do, except giving access.
pub const SCOPE: &str = "garden";
const GOOGLE: &str = "https://accounts.google.com/o/oauth2/v2/auth";
const COOKIE: &str = "__Host-garden_oauth";
const MINUTES: i64 = 10;
/// Google's answer has a token of 1 to 2 KB and the sealed request.
const MAX_FORM: usize = 32 * 1024;
/// The longest text that a chat gives to get back.
const MAX_STATE: usize = 2000;

pub fn routes() -> Router<AppState> {
    Router::new()
        .route("/.well-known/oauth-protected-resource", get(resource))
        .route("/.well-known/oauth-protected-resource/mcp", get(resource))
        .route("/.well-known/oauth-authorization-server", get(server))
        .route("/oauth/authorize", get(authorize))
        .route("/oauth/consent", post(consent))
        .route("/oauth/google", post(from_google))
        .route("/oauth/token", post(token))
        .route("/oauth/revoke", post(end))
        .layer(DefaultBodyLimit::max(MAX_FORM))
}

/// The server's public address, which is also its name in OAuth.
fn issuer(state: &AppState) -> ApiResult<&str> {
    state.public_url.as_deref().ok_or_else(|| ApiError::Unavailable("PUBLIC_URL is not set on this server".to_owned()))
}

async fn resource(State(state): State<AppState>) -> ApiResult<Json<Value>> {
    let issuer = issuer(&state)?;
    Ok(Json(json!({
        "resource": format!("{issuer}/mcp"),
        "resource_name": "Ogród",
        "authorization_servers": [issuer],
        "scopes_supported": [SCOPE],
        "bearer_methods_supported": ["header"],
    })))
}

async fn server(State(state): State<AppState>) -> ApiResult<Json<Value>> {
    let issuer = issuer(&state)?;
    Ok(Json(json!({
        "issuer": issuer,
        "authorization_endpoint": format!("{issuer}/oauth/authorize"),
        "token_endpoint": format!("{issuer}/oauth/token"),
        "revocation_endpoint": format!("{issuer}/oauth/revoke"),
        "scopes_supported": [SCOPE],
        "response_types_supported": ["code"],
        "response_modes_supported": ["query"],
        "grant_types_supported": ["authorization_code", "refresh_token"],
        "code_challenge_methods_supported": ["S256"],
        "token_endpoint_auth_methods_supported": ["none"],
        "revocation_endpoint_auth_methods_supported": ["none"],
        "client_id_metadata_document_supported": true,
        "authorization_response_iss_parameter_supported": true,
    })))
}

/// A chat's request on its way: first with the page that asks the user, then with Google.
#[derive(Serialize, Deserialize)]
struct Pending {
    agreed: bool,
    client_id: String,
    client_name: String,
    redirect_uri: String,
    challenge: String,
    state: Option<String>,
    /// What Google has to repeat, so that its answer is about this request.
    nonce: String,
    /// The hash of the cookie of the browser it began in.
    browser: Vec<u8>,
    until: DateTime<Utc>,
}

impl Pending {
    fn seal(&self, state: &AppState) -> String {
        URL_SAFE_NO_PAD.encode(state.sealer.seal(&serde_json::to_string(self).expect("it serializes")))
    }

    /// The one from `sealed`, if it is ours, still valid, at this step and from this browser.
    fn open(state: &AppState, sealed: &str, agreed: bool, headers: &HeaderMap) -> Option<Self> {
        let pending: Self = serde_json::from_str(&state.sealer.open(&URL_SAFE_NO_PAD.decode(sealed).ok()?)?).ok()?;
        let same_browser = cookie(headers).is_some_and(|c| hash_token(c) == pending.browser);
        (pending.agreed == agreed && pending.until > Utc::now() && same_browser).then_some(pending)
    }

    /// The chat's address with an answer.
    fn back(&self, issuer: &str, answer: &[(&str, &str)]) -> String {
        back(&self.redirect_uri, self.state.as_deref(), issuer, answer)
    }
}

fn back(redirect_uri: &str, state: Option<&str>, issuer: &str, answer: &[(&str, &str)]) -> String {
    let mut url = Url::parse(redirect_uri).expect("it was checked");
    url.query_pairs_mut().extend_pairs(answer).extend_pairs(state.map(|s| ("state", s))).append_pair("iss", issuer);
    url.into()
}

fn cookie(headers: &HeaderMap) -> Option<&str> {
    headers
        .get_all(header::COOKIE)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .flat_map(|v| v.split(';'))
        .find_map(|c| c.trim().strip_prefix(COOKIE)?.strip_prefix('='))
}

#[derive(Deserialize)]
struct Authorize {
    client_id: Option<String>,
    redirect_uri: Option<String>,
    response_type: Option<String>,
    code_challenge: Option<String>,
    code_challenge_method: Option<String>,
    state: Option<String>,
    resource: Option<String>,
}

/// Asks the user whether the chat may have access.
async fn authorize(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(asked): Query<Authorize>,
) -> ApiResult<Response> {
    let issuer = issuer(&state)?;
    if state.google.is_none() {
        return Ok(sorry(StatusCode::SERVICE_UNAVAILABLE, "Logowanie jest teraz niedostępne. Spróbuj później."));
    }
    // Until the chat and its address are known, nobody is sent anywhere.
    let client = match state.clients.find(asked.client_id.as_deref().unwrap_or_default()).await {
        Ok(client) => client,
        Err(e) => {
            tracing::warn!("{e:#}");
            let words = "Nie udało się sprawdzić, który czat prosi o dostęp. Spróbuj ponownie za chwilę.";
            return Ok(sorry(StatusCode::BAD_GATEWAY, words));
        }
    };
    let redirect_uri = asked.redirect_uri.unwrap_or_default();
    let Some(client) = client.filter(|c| c.may_get(&redirect_uri)) else {
        let words = "O dostęp prosi program, którego Ogród nie zna. Połączyć można tylko ChatGPT i Claude.";
        return Ok(sorry(StatusCode::BAD_REQUEST, words));
    };
    let chat_state = asked.state.filter(|s| s.len() <= MAX_STATE);
    let refused = |error, why| {
        let answer = [("error", error), ("error_description", why)];
        Ok(Redirect::to(&back(&redirect_uri, chat_state.as_deref(), issuer, &answer)).into_response())
    };
    if asked.response_type.as_deref() != Some("code") {
        return refused("unsupported_response_type", "only `code` is supported");
    }
    let challenge = asked.code_challenge.unwrap_or_default();
    if asked.code_challenge_method.as_deref() != Some("S256") || challenge.len() != 43 {
        return refused("invalid_request", "PKCE with S256 is required");
    }
    if asked.resource.is_some_and(|r| !is_ours(&r, issuer)) {
        return refused("invalid_target", "this server gives access only to its own /mcp");
    }
    // The same browser keeps its cookie, so that two tabs don't get in each other's way.
    let browser = cookie(&headers).filter(|c| c.len() == 64).map_or_else(|| random_token(""), str::to_owned);
    let pending = Pending {
        agreed: false,
        client_id: client.client_id.clone(),
        client_name: client.client_name.clone(),
        redirect_uri,
        challenge,
        state: chat_state,
        nonce: random_token(""),
        browser: hash_token(&browser),
        until: Utc::now() + chrono::TimeDelta::minutes(MINUTES),
    };
    let mut response = page(StatusCode::OK, "Połączyć z ogrodem?", &question(&state, issuer, &client, &pending));
    // Google's answer comes from its own site, and a stricter cookie would be left out then.
    let set = format!("{COOKIE}={browser}; Path=/; Max-Age={}; Secure; HttpOnly; SameSite=None", MINUTES * 60);
    response.headers_mut().insert(header::SET_COOKIE, HeaderValue::from_str(&set).expect("a cookie of hex"));
    Ok(response)
}

fn is_ours(resource: &str, issuer: &str) -> bool {
    match (Url::parse(resource), Url::parse(&format!("{issuer}/mcp"))) {
        (Ok(asked), Ok(ours)) => asked.as_str().trim_end_matches('/') == ours.as_str(),
        _ => false,
    }
}

fn question(state: &AppState, issuer: &str, client: &Client, pending: &Pending) -> String {
    let name = escape(&client.client_name);
    let url = Url::parse(&pending.redirect_uri).expect("it was checked");
    let host = escape(url.host_str().unwrap_or_default());
    let place = if is_local(&url) {
        "Po zalogowaniu wrócisz do <strong>programu na tym komputerze</strong>. Zezwól tylko wtedy, gdy łączysz go właśnie teraz."
            .to_owned()
    } else {
        format!("Po zalogowaniu wrócisz na <strong>{host}</strong>.")
    };
    let cancel = escape(&pending.back(issuer, &[("error", "access_denied")]));
    let request = pending.seal(state);
    format!(
        r#"<h1>Połączyć {name} z&nbsp;Twoimi ogrodami?</h1>
<ul>
<li><strong>Przeczyta wszystko, co widzisz w&nbsp;aplikacji:</strong> plan, rośliny, kalendarz, zdjęcia, koszty i&nbsp;notatki, także w&nbsp;ogrodach, które prowadzisz z&nbsp;kimś. To, co przeczyta, trafi do dostawcy tego czatu, na zasadach Twojego konta u&nbsp;niego.</li>
<li><strong>Może zmieniać i&nbsp;usuwać</strong> to samo, co Ty, a&nbsp;także udostępniać Twoje ogrody. Poproś go, żeby przed większą zmianą pokazał, co zrobi.</li>
<li><strong>Może zgłosić pomysł lub błąd aplikacji</strong> w&nbsp;Twoim imieniu.</li>
</ul>
<p>{place}</p>
<form method="post" action="/oauth/consent"><input type="hidden" name="request" value="{request}">
<button>Zezwól i&nbsp;zaloguj się przez Google</button></form>
<p><a href="{cancel}">Nie zezwalaj</a></p>"#
    )
}

#[derive(Deserialize)]
struct Consent {
    request: String,
}

/// The user agreed: on to Google, to learn who they are.
async fn consent(State(state): State<AppState>, headers: HeaderMap, Form(form): Form<Consent>) -> ApiResult<Response> {
    let issuer = issuer(&state)?;
    let Some(mut pending) = Pending::open(&state, &form.request, false, &headers) else { return Ok(too_late()) };
    let Some(google) = &state.google else { return Ok(too_late()) };
    pending.agreed = true;
    let mut url = Url::parse(GOOGLE).expect("an address");
    url.query_pairs_mut().extend_pairs([
        ("client_id", google.client_id()),
        ("redirect_uri", &format!("{issuer}/oauth/google")),
        // Only who it is, signed by Google; there is nothing to exchange, so no secret is needed.
        ("response_type", "id_token"),
        ("response_mode", "form_post"),
        ("scope", "openid email profile"),
        ("prompt", "select_account"),
        ("nonce", &pending.nonce),
        ("state", &pending.seal(&state)),
    ]);
    Ok(Redirect::to(url.as_str()).into_response())
}

#[derive(Deserialize)]
struct FromGoogle {
    state: Option<String>,
    id_token: Option<String>,
}

async fn from_google(
    State(state): State<AppState>,
    headers: HeaderMap,
    Form(form): Form<FromGoogle>,
) -> ApiResult<Response> {
    let issuer = issuer(&state)?;
    let sealed = form.state.unwrap_or_default();
    let Some(pending) = Pending::open(&state, &sealed, true, &headers) else { return Ok(too_late()) };
    let Some(google) = &state.google else { return Ok(too_late()) };
    let Some(id_token) = form.id_token else {
        return Ok(go_on(&pending.back(issuer, &[("error", "access_denied")])));
    };
    let account = match google.verify(id_token.trim()).await {
        Ok(account) if account.nonce.as_deref() == Some(&*pending.nonce) => account,
        Ok(_) | Err(VerifyError::Invalid(_)) => return Ok(too_late()),
        Err(VerifyError::Keys(e)) => {
            tracing::error!("{e:#}");
            return Ok(sorry(StatusCode::BAD_GATEWAY, "Google teraz nie odpowiada. Spróbuj ponownie za chwilę."));
        }
    };
    let mut tx = state.db.begin().await?;
    let user = match find_or_register(&mut tx, account).await {
        Ok(user) => user,
        Err(ApiError::Conflict(_)) => {
            return Ok(sorry(StatusCode::CONFLICT, "Ten adres należy już do innego konta Google."));
        }
        Err(e) => return Err(e),
    };
    let code =
        allow(&mut tx, user.id, &pending.client_id, &pending.client_name, &pending.redirect_uri, &pending.challenge)
            .await?;
    tx.commit().await?;
    Ok(go_on(&pending.back(issuer, &[("code", &code)])))
}

#[derive(Deserialize)]
struct Exchange {
    grant_type: Option<String>,
    client_id: Option<String>,
    code: Option<String>,
    redirect_uri: Option<String>,
    code_verifier: Option<String>,
    refresh_token: Option<String>,
    resource: Option<String>,
}

fn wrong(error: &str, why: &str) -> Response {
    (StatusCode::BAD_REQUEST, Json(json!({ "error": error, "error_description": why }))).into_response()
}

async fn token(State(state): State<AppState>, form: Result<Form<Exchange>, FormRejection>) -> ApiResult<Response> {
    let issuer = issuer(&state)?;
    let Ok(Form(form)) = form else { return Ok(wrong("invalid_request", "send a form")) };
    if form.resource.is_some_and(|r| !is_ours(&r, issuer)) {
        return Ok(wrong("invalid_target", "this server gives access only to its own /mcp"));
    }
    let Some(client_id) = form.client_id else { return Ok(wrong("invalid_request", "client_id is missing")) };
    let (token, offer) = match form.grant_type.as_deref() {
        Some("authorization_code") => match (&form.code, &form.redirect_uri, &form.code_verifier) {
            (Some(code), Some(redirect_uri), Some(verifier)) => (code, Offer::Code { redirect_uri, verifier }),
            _ => return Ok(wrong("invalid_request", "code, redirect_uri and code_verifier are needed")),
        },
        Some("refresh_token") => match &form.refresh_token {
            Some(token) => (token, Offer::Refresh),
            None => return Ok(wrong("invalid_request", "refresh_token is missing")),
        },
        _ => return Ok(wrong("unsupported_grant_type", "only authorization_code and refresh_token are supported")),
    };
    let mut tx = state.db.begin().await?;
    let tokens = exchange(&mut tx, &client_id, token, offer).await?;
    // Also when there are none: a token that came back has ended the access.
    tx.commit().await?;
    let Some(tokens) = tokens else { return Ok(wrong("invalid_grant", "it is wrong, used or expired")) };
    Ok(Json(json!({
        "access_token": tokens.access,
        "token_type": "Bearer",
        "expires_in": ACCESS_SECONDS,
        "refresh_token": tokens.refresh,
        "scope": SCOPE,
    }))
    .into_response())
}

#[derive(Deserialize)]
struct End {
    token: String,
}

/// The chat gives its access back. The answer is the same for a token that is not there (RFC 7009).
async fn end(State(state): State<AppState>, Form(form): Form<End>) -> ApiResult<StatusCode> {
    revoke(&mut *state.db.acquire().await?, &form.token).await?;
    Ok(StatusCode::OK)
}

/// A chat, such as Claude or ChatGPT, that works on the user's gardens.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Connection {
    id: Uuid,
    name: String,
    connected_at: DateTime<Utc>,
    /// To the minute.
    last_used_at: Option<DateTime<Utc>>,
}

/// The chats that have access to your gardens, the newest first.
#[utoipa::path(
    get, operation_id = "listConnections", path = "/v1/me/connections", tag = "auth",
    responses((status = 200, body = [Connection]),
              (status = 403, body = ErrorBody, description = "Called by a chat"))
)]
pub async fn connections(State(state): State<AppState>, user: SignedInUser) -> ApiResult<Json<Vec<Connection>>> {
    let all = sqlx::query_as(
        "SELECT id, client_name AS name, created_at AS connected_at, last_used_at FROM oauth_grants g
         WHERE user_id = $1 AND EXISTS (SELECT FROM oauth_tokens WHERE grant_id = g.id AND expires_at > now())
         ORDER BY id DESC",
    )
    .bind(user.id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(all))
}

/// End a chat's access at once.
#[utoipa::path(
    delete, operation_id = "disconnect", path = "/v1/me/connections/{id}", tag = "auth", params(("id" = Uuid, Path)),
    responses((status = 204), (status = 403, body = ErrorBody, description = "Called by a chat"))
)]
pub async fn disconnect(
    State(state): State<AppState>,
    user: SignedInUser,
    Path(id): Path<Uuid>,
) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM oauth_grants WHERE user_id = $1 AND id = $2")
        .bind(user.id)
        .bind(id)
        .execute(&state.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

fn escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;").replace('\'', "&#39;")
}

/// The palette of the app, by day and by night.
const STYLE: &str = "
:root{color-scheme:light dark;--back:#f5f1e9;--text:#293231;--button:#4a5f50;--on:#fcfaf5}
@media(prefers-color-scheme:dark){:root{--back:#1a201f;--text:#e6e0d4;--button:#afc2b2;--on:#223027}}
body{margin:0;background:var(--back);color:var(--text);font:1.0625rem/1.55 system-ui,sans-serif}
main{max-width:34rem;margin:0 auto;padding:2.5rem 1.25rem}
h1{font:600 1.6rem/1.3 Georgia,serif}ul{padding-left:1.2rem}li{margin:.7rem 0}a{color:inherit}
button{width:100%;min-height:3.25rem;border:0;border-radius:1rem;background:var(--button);color:var(--on);font:inherit;font-weight:600;cursor:pointer}
form+p{text-align:center}";

fn page(status: StatusCode, title: &str, body: &str) -> Response {
    let html = format!(
        r#"<!doctype html><html lang="pl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"><meta name="robots" content="noindex"><title>{title} · Ogród</title><style>{STYLE}</style></head><body><main>{body}</main></body></html>"#
    );
    let mut response = (status, Html(html)).into_response();
    for (name, value) in [
        // No scripts, and no other site can show the page inside its own and lead the user to the button.
        (
            header::CONTENT_SECURITY_POLICY,
            "default-src 'none'; style-src 'unsafe-inline'; form-action 'self' https://accounts.google.com; frame-ancestors 'none'; base-uri 'none'",
        ),
        (header::X_FRAME_OPTIONS, "DENY"),
        (header::REFERRER_POLICY, "no-referrer"),
    ] {
        response.headers_mut().insert(name, HeaderValue::from_static(value));
    }
    response
}

fn sorry(status: StatusCode, words: &str) -> Response {
    page(status, "Nie udało się połączyć", &format!("<h1>Nie udało się połączyć</h1><p>{words}</p>"))
}

fn too_late() -> Response {
    let words = "Ta prośba wygasła albo zaczęła się w innej przeglądarce. Wróć do czatu i połącz się ponownie.";
    sorry(StatusCode::BAD_REQUEST, words)
}

/// Sends the user back to the chat. A page and not a redirect, because a browser may stop a form, here Google's, from being
/// redirected to a site that its page didn't name.
fn go_on(url: &str) -> Response {
    let url = escape(url);
    page(
        StatusCode::OK,
        "Wracasz do czatu",
        &format!(
            r#"<meta http-equiv="refresh" content="0;url={url}"><h1>Wracasz do czatu…</h1><p><a href="{url}">Przejdź, jeśli nic się nie dzieje</a></p>"#
        ),
    )
}
