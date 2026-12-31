//! Access for chats such as ChatGPT and Claude, which work on gardens over MCP (`routes/mcp.rs`): OAuth 2.1 with PKCE,
//! where the user signs in with Google (`routes/oauth.rs`).
//!
//! A chat introduces itself with the address of its own description (a Client ID Metadata Document), so there is nothing to
//! register. Only descriptions from `HOSTS` are read, so nobody else can ask a user for access, or make the server call an
//! address of their choice.
use std::{
    collections::HashMap,
    time::{Duration, Instant},
};

use anyhow::{anyhow, ensure};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use chrono::{DateTime, TimeDelta, Utc};
use reqwest::Url;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use sqlx::PgConnection;
use tokio::sync::Mutex;
use uuid::Uuid;

use crate::{
    auth::{hash_token, random_token},
    http,
};

/// Whose chats may ask for access.
const HOSTS: [&str; 3] = ["chatgpt.com", "claude.ai", "claude.com"];
/// Descriptions have about 1 KB.
const MAX_DESCRIPTION: usize = 64 * 1024;
const DESCRIPTION_TTL: Duration = Duration::from_secs(60 * 60);

const CODE_MINUTES: i64 = 5;
pub const ACCESS_SECONDS: i64 = 60 * 60;
/// Counted anew each time a chat renews its access, so only one that is not used is forgotten.
const REFRESH_DAYS: i64 = 90;
/// How long a used refresh token still works, for an answer that got lost or a chat that renews twice at once.
const REUSE_SECONDS: i64 = 60;

/// What a chat says about itself.
#[derive(Clone, Debug, Deserialize)]
pub struct Client {
    pub client_id: String,
    pub client_name: String,
    redirect_uris: Vec<String>,
}

impl Client {
    /// Whether the user may be sent back there: exactly one of the chat's own addresses, on a known host or, for a program on
    /// the user's computer, on any port of that computer (RFC 8252).
    pub fn may_get(&self, redirect_uri: &str) -> bool {
        let Ok(asked) = Url::parse(redirect_uri) else { return false };
        if is_local(&asked) {
            return self
                .redirect_uris
                .iter()
                .filter_map(|u| Url::parse(u).ok())
                .any(|mut known| is_local(&known) && known.set_port(asked.port()).is_ok() && known == asked);
        }
        is_known(&asked) && self.redirect_uris.iter().any(|u| u == redirect_uri)
    }
}

/// An address on the user's own computer.
pub fn is_local(url: &Url) -> bool {
    url.scheme() == "http"
        && matches!(url.host_str(), Some("localhost" | "127.0.0.1"))
        && url.username().is_empty()
        && url.password().is_none()
}

fn is_known(url: &Url) -> bool {
    url.scheme() == "https"
        && url.host_str().is_some_and(|h| HOSTS.contains(&h))
        && url.port().is_none()
        && url.username().is_empty()
        && url.password().is_none()
        && url.fragment().is_none()
}

/// Where the descriptions of chats come from.
pub enum Clients {
    Remote {
        http: reqwest::Client,
        cache: Mutex<HashMap<String, (Client, Instant)>>,
    },
    /// Given ones, for tests.
    Fixed(Vec<Client>),
}

impl Clients {
    pub fn new() -> anyhow::Result<Self> {
        Ok(Self::Remote { http: http::client_without_redirects()?, cache: Mutex::default() })
    }

    /// The chat with this id; `None` when it is not one that may ask.
    pub async fn find(&self, client_id: &str) -> anyhow::Result<Option<Client>> {
        let known =
            Url::parse(client_id).is_ok_and(|u| is_known(&u) && u.path().starts_with("/oauth/") && u.query().is_none());
        if !known || client_id.len() > 500 {
            return Ok(None);
        }
        let (http, cache) = match self {
            Self::Fixed(clients) => return Ok(clients.iter().find(|c| c.client_id == client_id).cloned()),
            Self::Remote { http, cache } => (http, cache),
        };
        let before = cache.lock().await.get(client_id).cloned();
        if let Some((client, at)) = &before
            && at.elapsed() < DESCRIPTION_TTL
        {
            return Ok(Some(client.clone()));
        }
        match describe(http, client_id).await {
            Ok(client) => {
                let mut cache = cache.lock().await;
                // Made-up paths have no description, so this stays small; still, it never grows without end.
                if cache.len() >= 100 {
                    cache.clear();
                }
                cache.insert(client_id.to_owned(), (client.clone(), Instant::now()));
                Ok(Some(client))
            }
            // An old one is better than none.
            Err(e) => before.map(|(client, _)| Some(client)).ok_or(e),
        }
    }
}

async fn describe(http: &reqwest::Client, client_id: &str) -> anyhow::Result<Client> {
    let failed = |e: reqwest::Error| anyhow!("reading a chat's description: {e}");
    let mut response = http.get(client_id).send().await.map_err(failed)?;
    ensure!(response.status() == 200, "a chat's description at {client_id} gives {}", response.status());
    let mut text = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(failed)? {
        ensure!(text.len() + chunk.len() <= MAX_DESCRIPTION, "a chat's description is too long");
        text.extend_from_slice(&chunk);
    }
    let client: Client = serde_json::from_slice(&text).map_err(|e| anyhow!("a chat's description: {e}"))?;
    ensure!(client.client_id == client_id, "a chat's description is about another one");
    Ok(client)
}

/// Whether `verifier` is what the PKCE `challenge` (S256) was made from.
fn proves(verifier: &str, challenge: &str) -> bool {
    URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes())) == challenge
}

/// Lets a chat in: a grant with a code that the chat exchanges for tokens.
pub async fn allow(
    db: &mut PgConnection,
    user_id: Uuid,
    client_id: &str,
    client_name: &str,
    redirect_uri: &str,
    challenge: &str,
) -> sqlx::Result<String> {
    sqlx::query("DELETE FROM oauth_tokens WHERE expires_at < now()").execute(&mut *db).await?;
    // Those that can't be used any more.
    sqlx::query(
        "DELETE FROM oauth_grants g WHERE user_id = $1 AND NOT EXISTS (SELECT FROM oauth_tokens WHERE grant_id = g.id)",
    )
    .bind(user_id)
    .execute(&mut *db)
    .await?;
    let grant_id = Uuid::now_v7();
    sqlx::query("INSERT INTO oauth_grants (id, user_id, client_id, client_name) VALUES ($1, $2, $3, $4)")
        .bind(grant_id)
        .bind(user_id)
        .bind(client_id)
        .bind(client_name)
        .execute(&mut *db)
        .await?;
    let code = random_token("garden_code_");
    sqlx::query(
        "INSERT INTO oauth_tokens (hash, grant_id, kind, redirect_uri, challenge, expires_at)
         VALUES ($1, $2, 'code', $3, $4, $5)",
    )
    .bind(hash_token(&code))
    .bind(grant_id)
    .bind(redirect_uri)
    .bind(challenge)
    .bind(Utc::now() + TimeDelta::minutes(CODE_MINUTES))
    .execute(db)
    .await?;
    Ok(code)
}

pub struct Tokens {
    pub access: String,
    pub refresh: String,
}

/// What a chat exchanges for tokens.
pub enum Offer<'a> {
    Code { redirect_uri: &'a str, verifier: &'a str },
    Refresh,
}

#[derive(sqlx::FromRow)]
struct Held {
    grant_id: Uuid,
    client_id: String,
    redirect_uri: Option<String>,
    challenge: Option<String>,
    used_at: Option<DateTime<Utc>>,
}

/// New tokens for a code or a refresh token, or `None` when it is not good.
pub async fn exchange(
    db: &mut PgConnection,
    client_id: &str,
    token: &str,
    offer: Offer<'_>,
) -> sqlx::Result<Option<Tokens>> {
    let kind = if matches!(offer, Offer::Code { .. }) { "code" } else { "refresh" };
    let held: Option<Held> = sqlx::query_as(
        "SELECT t.grant_id, g.client_id, t.redirect_uri, t.challenge, t.used_at
         FROM oauth_tokens t JOIN oauth_grants g ON g.id = t.grant_id
         WHERE t.hash = $1 AND t.kind = $2 AND t.expires_at > now() FOR UPDATE OF t",
    )
    .bind(hash_token(token))
    .bind(kind)
    .fetch_optional(&mut *db)
    .await?;
    let Some(held) = held.filter(|h| h.client_id == client_id) else { return Ok(None) };
    if let Offer::Code { redirect_uri, verifier } = offer {
        let right = held.redirect_uri.as_deref() == Some(redirect_uri)
            && held.challenge.as_deref().is_some_and(|challenge| proves(verifier, challenge));
        if !right {
            return Ok(None);
        }
    }
    let grace = if kind == "code" { TimeDelta::zero() } else { TimeDelta::seconds(REUSE_SECONDS) };
    if held.used_at.is_some_and(|at| Utc::now() - at >= grace) {
        sqlx::query("DELETE FROM oauth_grants WHERE id = $1").bind(held.grant_id).execute(db).await?;
        return Ok(None);
    }
    sqlx::query("UPDATE oauth_tokens SET used_at = COALESCE(used_at, now()) WHERE hash = $1")
        .bind(hash_token(token))
        .execute(&mut *db)
        .await?;
    let tokens = Tokens { access: random_token("garden_mcp_"), refresh: random_token("garden_mcp_refresh_") };
    for (kind, token, lasts) in [
        ("access", &tokens.access, TimeDelta::seconds(ACCESS_SECONDS)),
        ("refresh", &tokens.refresh, TimeDelta::days(REFRESH_DAYS)),
    ] {
        sqlx::query("INSERT INTO oauth_tokens (hash, grant_id, kind, expires_at) VALUES ($1, $2, $3, $4)")
            .bind(hash_token(token))
            .bind(held.grant_id)
            .bind(kind)
            .bind(Utc::now() + lasts)
            .execute(&mut *db)
            .await?;
    }
    Ok(Some(tokens))
}

/// Ends the access that a token belongs to.
pub async fn revoke(db: &mut PgConnection, token: &str) -> sqlx::Result<()> {
    sqlx::query("DELETE FROM oauth_grants WHERE id = (SELECT grant_id FROM oauth_tokens WHERE hash = $1)")
        .bind(hash_token(token))
        .execute(db)
        .await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn where_a_chat_may_send_the_user() {
        let client = |uris: &[&str]| Client {
            client_id: String::new(),
            client_name: String::new(),
            redirect_uris: uris.iter().map(|u| (*u).to_owned()).collect(),
        };
        let web = client(&["https://claude.ai/api/mcp/auth_callback", "https://evil.example/cb"]);
        assert!(web.may_get("https://claude.ai/api/mcp/auth_callback"));
        for wrong in [
            "https://claude.ai/api/mcp/auth_callback/",
            "https://claude.ai/other",
            "https://evil.example/cb",
            "http://localhost/callback",
            "javascript:alert(1)",
            "",
        ] {
            assert!(!web.may_get(wrong), "{wrong}");
        }
        let local = client(&["http://localhost/callback", "http://127.0.0.1/callback"]);
        assert!(local.may_get("http://localhost:3118/callback") && local.may_get("http://127.0.0.1:9/callback"));
        for wrong in
            ["http://localhost:3118/other", "http://localhost.evil.example/callback", "http://a@localhost/callback"]
        {
            assert!(!local.may_get(wrong), "{wrong}");
        }
    }

    #[tokio::test]
    async fn descriptions_are_read_only_from_known_hosts() {
        let clients = Clients::new().unwrap();
        for wrong in [
            "https://evil.example/oauth/client.json",
            "http://chatgpt.com/oauth/client.json",
            "https://chatgpt.com:8443/oauth/client.json",
            "https://chatgpt.com/share/client.json",
            "https://chatgpt.com/oauth/../share/client.json",
            "https://chatgpt.com@evil.example/oauth/client.json",
            "https://chatgpt.com/oauth/client.json?x=1",
            "something",
        ] {
            assert!(clients.find(wrong).await.unwrap().is_none(), "{wrong}");
        }
    }

    /// The example of RFC 7636.
    #[test]
    fn pkce() {
        let challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        assert!(proves("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", challenge));
        assert!(!proves("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXK", challenge));
    }
}
