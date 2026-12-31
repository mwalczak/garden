use std::time::Duration;

use anyhow::Context;

/// A client for calling other services: 10 seconds per request unless the request says otherwise.
pub fn client() -> anyhow::Result<reqwest::Client> {
    builder().timeout(Duration::from_secs(10)).build().context("building the HTTP client")
}

/// A client that stays at the address it was given, and gives up sooner, as someone waits for the page.
pub fn client_without_redirects() -> anyhow::Result<reqwest::Client> {
    builder()
        .timeout(Duration::from_secs(5))
        .redirect(reqwest::redirect::Policy::none())
        .build()
        .context("building the HTTP client")
}

fn builder() -> reqwest::ClientBuilder {
    // The same TLS stack as the database: rustls with ring, no OpenSSL.
    // Deprecated because it lacks post-quantum key exchange, but it is what sqlx uses too, so one provider is built.
    #[allow(deprecated)]
    let _ = rustls::crypto::ring::default_provider().install_default();
    reqwest::Client::builder().user_agent(concat!("garden-api/", env!("CARGO_PKG_VERSION")))
}
