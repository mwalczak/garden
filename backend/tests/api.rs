use std::sync::{Arc, Mutex};

use axum::{
    Json, Router,
    body::Body,
    extract::{DefaultBodyLimit, Request as AxumRequest, State},
    http::{Method, Request, StatusCode, header},
    response::{IntoResponse, Response},
};
use base64::Engine;
use chrono::NaiveDate;
use garden_api::{
    AppState, auth, forecast::Forecasts, google::GoogleAuth, oauth::Clients, places::Places, pmo::Pmo, weather::Weather,
};
use http_body_util::BodyExt;
use jsonwebtoken::{
    Algorithm, EncodingKey, Header, encode,
    jwk::{Jwk, JwkSet},
};
use serde_json::{Value, json};
use sqlx::PgPool;
use tower::ServiceExt;

const CLIENT_ID: &str = "test-client.apps.googleusercontent.com";
const CHAT: &str = "https://chatgpt.com/oauth/client.json";
const CHAT_BACK: &str = "https://chatgpt.com/connector_platform_oauth_redirect";
/// The PKCE pair of RFC 7636.
const VERIFIER: &str = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
const CHALLENGE: &str = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
/// Stands in for Google's signing key.
const TEST_KEY: &[u8] = include_bytes!("fixtures/test-google-key.pem");

struct TestApp {
    router: Router,
    db: PgPool,
    /// Removed with the test.
    photos: tempfile::TempDir,
}

impl TestApp {
    fn new(db: PgPool) -> Self {
        Self::with(db, None, "http://127.0.0.1:9")
    }

    fn with_pmo(db: PgPool, pmo: Option<Pmo>) -> Self {
        Self::with(db, pmo, "http://127.0.0.1:9")
    }

    fn with(db: PgPool, pmo: Option<Pmo>, places_url: &str) -> Self {
        let mut jwk = Jwk::from_encoding_key(&EncodingKey::from_rsa_pem(TEST_KEY).unwrap(), Algorithm::RS256).unwrap();
        jwk.common.key_id = Some("test-kid".to_owned());
        let google = GoogleAuth::with_keys(CLIENT_ID.to_owned(), JwkSet { keys: vec![jwk] });
        let photos = tempfile::tempdir().unwrap();
        let router = garden_api::app(AppState {
            db: db.clone(),
            public_url: Some("https://garden.test".to_owned()),
            web_origins: vec!["https://garden.test".to_owned()],
            rate_limiter: Arc::new(garden_api::ratelimit::RateLimiter::new(0)),
            google: Some(Arc::new(google)),
            sealer: garden_api::sealed::Sealer::new([7; 32]),
            pmo: pmo.map(Arc::new),
            places: Arc::new(Places::new(places_url).unwrap()),
            weather: Arc::new(Weather::new(places_url).unwrap()),
            forecasts: Arc::new(Forecasts::new(places_url).unwrap()),
            photos: Arc::new(garden_api::photos::PhotoStore::new(photos.path()).unwrap()),
            clients: Arc::new(Clients::Fixed(vec![
                serde_json::from_value(json!({
                    "client_id": CHAT, "client_name": "Chat <Test>", "redirect_uris": [CHAT_BACK],
                }))
                .unwrap(),
            ])),
        });
        Self { router, db, photos }
    }

    /// A session token of a new or existing user.
    async fn user(&self, email: &str) -> String {
        let mut db = self.db.acquire().await.unwrap();
        let id = auth::ensure_user(&mut db, email).await.unwrap();
        auth::create_session(&mut db, id).await.unwrap().token
    }

    async fn call(&self, method: Method, path: &str, token: &str, body: Value) -> (StatusCode, Value) {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(if body.is_null() { Body::empty() } else { Body::from(body.to_string()) })
            .unwrap();
        let response = self.router.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap_or(Value::Null))
    }

    async fn get(&self, path: &str, token: &str) -> Value {
        let (status, body) = self.call(Method::GET, path, token, Value::Null).await;
        assert_eq!(status, StatusCode::OK, "{path}: {body}");
        body
    }

    /// What is there as it is, and not JSON.
    async fn file(&self, path: &str, token: &str) -> Vec<u8> {
        let request = Request::get(path).header(header::AUTHORIZATION, format!("Bearer {token}"));
        let response = self.router.clone().oneshot(request.body(Body::empty()).unwrap()).await.unwrap();
        assert_eq!(response.status(), StatusCode::OK, "{path}");
        response.into_body().collect().await.unwrap().to_bytes().to_vec()
    }

    async fn post(&self, path: &str, token: &str, body: Value) -> Value {
        let (status, body) = self.call(Method::POST, path, token, body).await;
        assert!(status.is_success(), "{path}: {status} {body}");
        body
    }

    /// A garden with one 10 × 5 area: its path, its area's id and a species' id.
    async fn garden(&self, token: &str) -> (String, String, String) {
        let areas = json!([{ "name": "Przód", "width": 10, "height": 5 }]);
        let garden = self.post("/v1/gardens", token, json!({ "name": " Mój ogród ", "areas": areas })).await;
        assert_eq!(garden["name"], "Mój ogród");
        let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
        (format!("/v1/gardens/{}", id(&garden)), id(&garden["areas"][0]), id(&garden["species"][0]))
    }
}

/// A Google ID token for `email`, signed with the test key; `changes` overrides claims.
fn id_token(email: &str, changes: Value) -> String {
    let now = chrono::Utc::now().timestamp();
    let mut claims = json!({
        "iss": "https://accounts.google.com", "aud": CLIENT_ID, "sub": format!("google-{email}"),
        "email": email, "email_verified": true, "name": "Ola Nowak", "iat": now, "exp": now + 3600,
    });
    for (k, v) in changes.as_object().unwrap() {
        claims[k] = v.clone();
    }
    let mut header = Header::new(Algorithm::RS256);
    header.kid = Some("test-kid".to_owned());
    encode(&header, &claims, &EncodingKey::from_rsa_pem(TEST_KEY).unwrap()).unwrap()
}

#[sqlx::test]
async fn sign_in_with_google(db: PgPool) {
    let app = TestApp::new(db);
    let sign_in = |token: String| app.call(Method::POST, "/v1/auth/google", "", json!({ "id_token": token }));

    let (status, first) = sign_in(id_token("ola@example.com", json!({}))).await;
    assert_eq!(status, StatusCode::OK, "{first}");
    let token = first["session"]["token"].as_str().unwrap();
    let me = app.get("/v1/me", token).await;
    assert_eq!((me["email"].as_str(), me["name"].as_str()), (Some("ola@example.com"), Some("Ola Nowak")));

    // Again, with the e-mail changed at Google: the same user.
    let (_, again) = sign_in(id_token("new@example.com", json!({ "sub": "google-ola@example.com" }))).await;
    assert_eq!(again["user"]["id"], me["id"]);
    // Another Google account with the e-mail of a user who has signed in does not get their account.
    let (status, _) = sign_in(id_token("OLA@example.com", json!({ "sub": "someone-else" }))).await;
    assert_eq!(status, StatusCode::CONFLICT);

    for bad in
        [json!({ "aud": "other" }), json!({ "exp": 1000 }), json!({ "email_verified": false }), json!({ "iss": "x" })]
    {
        let (status, _) = sign_in(id_token("ola@example.com", bad.clone())).await;
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{bad}");
    }
    // A token whose payload was swapped.
    let (real, wanted) = (id_token("a@example.com", json!({})), id_token("ola@example.com", json!({})));
    let forged = format!("{}.{}", wanted.rsplit_once('.').unwrap().0, real.rsplit_once('.').unwrap().1);
    assert_eq!(sign_in(forged).await.0, StatusCode::UNAUTHORIZED);

    let (status, _) = app.call(Method::POST, "/v1/auth/sign-out", token, Value::Null).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(app.call(Method::GET, "/v1/me", token, Value::Null).await.0, StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn expired_sessions_are_refused(db: PgPool) {
    let app = TestApp::new(db);
    let token = app.user("ola@example.com").await;
    app.get("/v1/me", &token).await;
    sqlx::query("UPDATE sessions SET expires_at = now() - interval '1 second'").execute(&app.db).await.unwrap();
    assert_eq!(app.call(Method::GET, "/v1/me", &token, Value::Null).await.0, StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn gardens_are_private(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, jans_area, jans_species) = app.garden(&jan).await;
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let plant_id = app.post(&format!("{garden}/plants"), &ola, plant.clone()).await["id"].as_str().unwrap().to_owned();
    let task = json!({ "kind": "watering", "due_on": "2026-05-01" });
    let task_id = app.post(&format!("{garden}/tasks"), &ola, task.clone()).await["id"].as_str().unwrap().to_owned();

    assert_eq!(app.get("/v1/gardens", &jan).await.as_array().unwrap().len(), 1);
    let calendar = "calendar?from=2026-05-01&to=2026-05-31";
    // Jan can do nothing in Ola's garden, nor reach her records through his own.
    for (method, path, body) in [
        (Method::GET, garden.clone(), Value::Null),
        (Method::PATCH, garden.clone(), json!({ "name": "x" })),
        (Method::DELETE, garden.clone(), Value::Null),
        (Method::GET, format!("{garden}/{calendar}"), Value::Null),
        (Method::POST, format!("{garden}/areas"), json!({ "name": "x", "width": 1, "height": 1 })),
        (Method::POST, format!("{garden}/species"), json!({ "name": "x", "emoji": "x", "kind": "tree" })),
        (Method::POST, format!("{garden}/plants"), plant.clone()),
        (Method::POST, format!("{garden}/tasks"), task.clone()),
        (Method::PATCH, format!("{jans}/areas/{area}"), json!({ "name": "x" })),
        (
            Method::PUT,
            format!("{jans}/areas/{area}/zones"),
            json!({ "zone": "grass", "cells": [{ "row": 0, "col": 0 }] }),
        ),
        (Method::DELETE, format!("{jans}/areas/{area}"), Value::Null),
        (Method::PATCH, format!("{jans}/species/{species}"), json!({ "name": "x" })),
        (Method::DELETE, format!("{jans}/species/{species}"), Value::Null),
        (Method::PATCH, format!("{jans}/plants/{plant_id}"), json!({ "x": 2 })),
        (Method::DELETE, format!("{jans}/plants/{plant_id}"), Value::Null),
        (Method::PATCH, format!("{jans}/tasks/{task_id}"), json!({ "notes": "x" })),
        (Method::POST, format!("{jans}/tasks/{task_id}/complete"), json!({ "done_on": "2026-05-01" })),
        (Method::POST, format!("{jans}/tasks/{task_id}/reopen"), Value::Null),
        (Method::DELETE, format!("{jans}/tasks/{task_id}"), Value::Null),
        (Method::POST, format!("{jans}/plants"), plant.clone()),
    ] {
        let (status, body) = app.call(method.clone(), &path, &jan, body).await;
        assert_eq!(status, StatusCode::NOT_FOUND, "{method} {path}: {body}");
    }
    // His own records can't refer to hers.
    let mixed = json!({ "area_id": jans_area, "species_id": species, "x": 1, "y": 1 });
    assert_eq!(app.call(Method::POST, &format!("{jans}/plants"), &jan, mixed).await.0, StatusCode::BAD_REQUEST);
    for (field, id) in [("area_id", &area), ("species_id", &species), ("plant_id", &plant_id)] {
        let mut task = task.clone();
        task[field] = json!(id);
        let (status, _) = app.call(Method::POST, &format!("{jans}/tasks"), &jan, task).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{field}");
    }
    app.post(
        &format!("{jans}/plants"),
        &jan,
        json!({ "area_id": jans_area, "species_id": jans_species, "x": 1, "y": 1 }),
    )
    .await;
    let hers = app.get(&garden, &ola).await;
    assert_eq!((hers["plants"].as_array().unwrap().len(), hers["name"].as_str()), (1, Some("Mój ogród")));
}

#[sqlx::test]
async fn where_the_garden_is(db: PgPool) {
    // Stands in for the geocoding service.
    let found = json!({ "results": [
        { "name": "Piaseczno", "latitude": 52.0814, "longitude": 21.02397, "timezone": "Europe/Warsaw", "country": "Polska",
          "admin1": "Województwo mazowieckie", "admin2": "Powiat piaseczyński", "population": 36278 },
        { "name": "No time zone", "latitude": 1, "longitude": 2 },
    ] });
    let service = Router::new().route(
        "/v1/search",
        axum::routing::get(move |request: AxumRequest| async move {
            Json(if request.uri().query().unwrap().starts_with("name=Piasec&") { found } else { json!({}) })
        }),
    );
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(listener, service).await.unwrap() });
    let app = TestApp::with(db.clone(), None, &url);
    let token = app.user("ola@example.com").await;
    let (garden, ..) = app.garden(&token).await;

    let places = app.get("/v1/places?q=Piasec", &token).await;
    assert_eq!(places.as_array().unwrap().len(), 1);
    assert_eq!(places[0]["region"], "Województwo mazowieckie, Powiat piaseczyński");
    assert_eq!(app.get("/v1/places?q=Xyz", &token).await, json!([]));
    assert_eq!(app.call(Method::GET, "/v1/places?q=%20a", &token, Value::Null).await.0, StatusCode::BAD_REQUEST);
    assert_eq!(app.call(Method::GET, "/v1/places?q=Piasec", "", Value::Null).await.0, StatusCode::UNAUTHORIZED);
    let offline = TestApp::new(db);
    let (status, _) = offline.call(Method::GET, "/v1/places?q=Piasec", &token, Value::Null).await;
    assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE);

    let new = app.get(&garden, &token).await;
    assert_eq!((&new["location"], &new["rest_phases"]), (&Value::Null, &json!(["new_moon", "full_moon"])));
    let change = async |body: Value| app.call(Method::PATCH, &garden, &token, body).await.0;
    let place =
        json!({ "place": "Piaseczno", "latitude": 52.0814, "longitude": 21.02397, "time_zone": "Europe/Warsaw" });
    assert_eq!(change(json!({ "location": place })).await, StatusCode::NO_CONTENT);
    let phases = json!(["last_quarter", "new_moon", "new_moon"]);
    assert_eq!(change(json!({ "rest_phases": phases })).await, StatusCode::NO_CONTENT);
    let changed = app.get(&garden, &token).await;
    assert_eq!(changed["name"], "Mój ogród");
    assert_eq!(
        changed["location"],
        json!({ "place": "Piaseczno", "latitude": 52.08, "longitude": 21.02, "time_zone": "Europe/Warsaw" })
    );
    assert_eq!(changed["rest_phases"], json!(["new_moon", "last_quarter"]));

    for (field, value) in [("time_zone", json!("Mars/Base")), ("latitude", json!(91)), ("place", json!(" "))] {
        let mut wrong = place.clone();
        wrong[field] = value;
        assert_eq!(change(json!({ "location": wrong })).await, StatusCode::BAD_REQUEST, "{field}");
    }
    assert_eq!(change(json!({ "rest_phases": ["half_moon"] })).await, StatusCode::BAD_REQUEST);

    // Not for strangers.
    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &token, Value::Null).await.1;
    let public = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert_eq!((&public["location"], &public["rest_phases"]), (&Value::Null, &changed["rest_phases"]));
    assert_eq!(change(json!({ "location": null })).await, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&garden, &token).await["location"], Value::Null);
}

#[sqlx::test]
async fn plan(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;

    let zones = format!("{garden}/areas/{area}/zones");
    let paint =
        |zone: Value, cells: Value| app.call(Method::PUT, &zones, &ola, json!({ "zone": zone, "cells": cells }));
    let cells = json!([{ "row": 0, "col": 0 }, { "row": 0, "col": 0 }, { "row": 4, "col": 9 }]);
    assert_eq!(paint(json!("grass"), cells).await.0, StatusCode::NO_CONTENT);
    assert_eq!(paint(json!("water"), json!([{ "row": 0, "col": 0 }])).await.0, StatusCode::NO_CONTENT);
    assert_eq!(paint(json!("grass"), json!([{ "row": 5, "col": 0 }])).await.0, StatusCode::BAD_REQUEST);
    assert_eq!(paint(json!("lava"), json!([])).await.0, StatusCode::BAD_REQUEST);
    let plan = app.get(&garden, &ola).await;
    assert_eq!(
        plan["areas"][0]["zones"],
        json!([{ "row": 0, "col": 0, "zone": "water" }, { "row": 4, "col": 9, "zone": "grass" }])
    );
    assert_eq!(paint(Value::Null, json!([{ "row": 0, "col": 0 }])).await.0, StatusCode::NO_CONTENT);

    let plants = format!("{garden}/plants");
    let at = |x: f64, y: f64| json!({ "area_id": area, "species_id": species, "x": x, "y": y });
    assert_eq!(app.call(Method::POST, &plants, &ola, at(10.5, 1.0)).await.0, StatusCode::BAD_REQUEST);
    let plant = app.post(&plants, &ola, at(8.5, 1.5)).await;
    let path = format!("{plants}/{}", plant["id"].as_str().unwrap());
    let (_, moved) = app.call(Method::PATCH, &path, &ola, json!({ "x": 9, "planted_on": "2026-04-01" })).await;
    assert_eq!((&moved["x"], &moved["y"], &moved["planted_on"]), (&json!(9.0), &json!(1.5), &json!("2026-04-01")));
    let (status, _) = app.call(Method::PATCH, &path, &ola, json!({ "y": 6 })).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    let (_, cleared) = app.call(Method::PATCH, &path, &ola, json!({ "planted_on": null })).await;
    assert_eq!((&cleared["y"], &cleared["planted_on"]), (&json!(1.5), &Value::Null));

    // An area can't shrink past its plants, and a species in use stays.
    let area_path = format!("{garden}/areas/{area}");
    let shrink = || app.call(Method::PATCH, &area_path, &ola, json!({ "width": 5, "height": 3 }));
    assert_eq!(shrink().await.0, StatusCode::CONFLICT);
    let species_path = format!("{garden}/species/{species}");
    assert_eq!(app.call(Method::DELETE, &species_path, &ola, Value::Null).await.0, StatusCode::CONFLICT);
    assert_eq!(app.call(Method::DELETE, &path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(shrink().await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.call(Method::DELETE, &species_path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    let plan = app.get(&garden, &ola).await;
    assert_eq!((&plan["areas"][0]["width"], &plan["areas"][0]["zones"]), (&json!(5), &json!([])));

    app.post(&plants, &ola, json!({ "area_id": area, "species_id": plan["species"][0]["id"], "x": 1, "y": 1 })).await;
    assert_eq!(app.call(Method::DELETE, &garden, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get("/v1/gardens", &ola).await, json!([]));
}

#[sqlx::test]
async fn care_calendar(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let may = format!("{garden}/calendar?from=2026-05-01&to=2026-05-31");
    let planted = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1, "planted_on": "2026-05-03" });
    let plant = app.post(&format!("{garden}/plants"), &ola, planted.clone()).await;
    app.post(&format!("{garden}/plants"), &ola, planted).await;
    let tasks = format!("{garden}/tasks");
    let task = json!({ "kind": "watering", "due_on": "2026-05-04", "repeat_days": 10, "plant_id": plant["id"] });
    let id = app.post(&tasks, &ola, task).await["id"].as_str().unwrap().to_owned();
    app.post(&tasks, &ola, json!({ "kind": "pruning", "due_on": "2026-04-20" })).await;

    let calendar = app.get(&may, &ola).await;
    assert_eq!(calendar["plantings"].as_array().unwrap().len(), 1);
    assert_eq!(calendar["plantings"][0]["plant_ids"].as_array().unwrap().len(), 2);
    assert_eq!(calendar["overdue"][0]["kind"], "pruning");
    let upcoming = |c: &Value| -> Vec<String> {
        c["upcoming"].as_array().unwrap().iter().map(|u| u["date"].as_str().unwrap().to_owned()).collect()
    };
    assert_eq!(upcoming(&calendar), ["2026-05-14", "2026-05-24"]);

    // Done two days late: the next one counts from that day.
    let done = json!({ "done_on": "2026-05-06" });
    let completed = app.post(&format!("{tasks}/{id}/complete"), &ola, done.clone()).await;
    assert_eq!((&completed["next"]["due_on"], &completed["next"]["plant_id"]), (&json!("2026-05-16"), &plant["id"]));
    let (status, _) = app.call(Method::POST, &format!("{tasks}/{id}/complete"), &ola, done).await;
    assert_eq!(status, StatusCode::CONFLICT);
    assert_eq!(app.get(&may, &ola).await["tasks"].as_array().unwrap().len(), 2);
    // What is done stays on its day.
    let day = app.get(&format!("{garden}/calendar?from=2026-05-04&to=2026-05-04"), &ola).await;
    assert_eq!(day["tasks"][0]["done_on"], "2026-05-06");
    app.post(&format!("{tasks}/{id}/reopen"), &ola, Value::Null).await;
    let calendar = app.get(&may, &ola).await;
    assert_eq!(calendar["tasks"].as_array().unwrap().len(), 1);
    assert_eq!(calendar["tasks"][0]["done_on"], Value::Null);

    // The plant goes, its task stays.
    let path = format!("{garden}/plants/{}", plant["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&may, &ola).await["tasks"][0]["plant_id"], Value::Null);
    let long = format!("{garden}/calendar?from=2026-05-01&to=2028-05-31");
    assert_eq!(app.call(Method::GET, &long, &ola, Value::Null).await.0, StatusCode::BAD_REQUEST);
}

#[sqlx::test]
async fn veggie_palace_seed(db: PgPool) {
    let app = TestApp::new(db);
    assert!(garden_api::seed::veggie_palace(&app.db, "Owner@example.com").await.unwrap());
    // The owner's first sign-in with Google finds the prepared account.
    let token = json!({ "id_token": id_token("owner@example.com", json!({})) });
    let signed_in = app.post("/v1/auth/google", "", token).await;
    let token = signed_in["session"]["token"].as_str().unwrap();
    let gardens = app.get("/v1/gardens", token).await;
    assert_eq!(
        (&gardens[0]["name"], &gardens[0]["areas"], &gardens[0]["plants"]),
        (&json!("Veggie Palace"), &json!(2), &json!(149))
    );
    let garden = app.get(&format!("/v1/gardens/{}", gardens[0]["id"].as_str().unwrap()), token).await;
    assert_eq!(garden["areas"][0]["zones"].as_array().unwrap().len(), 35 * 20);
    assert_eq!(garden["yearly_dates"].as_array().unwrap().len(), 4);

    // Loaded once only, even after the garden is deleted.
    let path = format!("/v1/gardens/{}", gardens[0]["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &path, token, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert!(!garden_api::seed::veggie_palace(&app.db, "owner@example.com").await.unwrap());
    assert_eq!(app.get("/v1/gardens", token).await, json!([]));
}

#[sqlx::test]
async fn cors_allows_only_the_web_app(db: PgPool) {
    let app = TestApp::new(db);
    for (origin, allowed) in [("https://garden.test", true), ("https://evil.test", false)] {
        let request = Request::builder().uri("/v1/auth/config").header(header::ORIGIN, origin).body(Body::empty());
        let response = app.router.clone().oneshot(request.unwrap()).await.unwrap();
        assert_eq!(response.headers().contains_key(header::ACCESS_CONTROL_ALLOW_ORIGIN), allowed, "{origin}");
    }
}

#[sqlx::test]
async fn managing_together(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let members = format!("{garden}/members");
    let invite = |token: &str, email: &str| {
        let (token, body) = (token.to_owned(), json!({ "email": email }));
        let (app, members) = (&app, &members);
        async move { app.call(Method::POST, members, &token, body).await }
    };
    let (status, member) = invite(&ola, "Jan.Kowalski@gmail.com").await;
    assert_eq!(status, StatusCode::CREATED, "{member}");
    assert_eq!(invite(&ola, "jankowalski@gmail.com").await.0, StatusCode::CONFLICT);
    assert_eq!(invite(&ola, "OLA@example.com").await.0, StatusCode::CONFLICT);
    for bad in ["", "jan", "jan@", "@gmail.com", "jan@gmail", "a b@gmail.com"] {
        assert_eq!(invite(&ola, bad).await.0, StatusCode::BAD_REQUEST, "{bad}");
    }

    // Jan was invited before his first sign-in.
    let signed_in =
        app.post("/v1/auth/google", "", json!({ "id_token": id_token("jankowalski@gmail.com", json!({})) })).await;
    let jan = signed_in["session"]["token"].as_str().unwrap();
    assert_eq!(app.get("/v1/gardens", jan).await[0]["role"], "member");
    assert_eq!(app.get(&garden, jan).await["role"], "member");
    assert_eq!(app.get(&garden, &ola).await["role"], "owner");
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    app.post(&format!("{garden}/plants"), jan, plant).await;
    app.post(&format!("{garden}/tasks"), jan, json!({ "kind": "watering", "due_on": "2026-05-01" })).await;

    // Sharing and deleting are the owner's.
    let member_path = format!("{members}/{}", member["id"].as_str().unwrap());
    for (method, path, body) in [
        (Method::DELETE, garden.clone(), Value::Null),
        (Method::GET, format!("{garden}/sharing"), Value::Null),
        (Method::PUT, format!("{garden}/public-link"), Value::Null),
        (Method::DELETE, format!("{garden}/public-link"), Value::Null),
        (Method::POST, members.clone(), json!({ "email": "ewa@example.com" })),
        (Method::DELETE, member_path.clone(), Value::Null),
    ] {
        assert_eq!(app.call(method.clone(), &path, jan, body).await.0, StatusCode::FORBIDDEN, "{method} {path}");
    }
    let stranger = app.user("kot@example.com").await;
    assert_eq!(app.call(Method::GET, &garden, &stranger, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(
        app.call(Method::GET, &format!("{garden}/sharing"), &stranger, Value::Null).await.0,
        StatusCode::NOT_FOUND
    );
    // The owner of another garden can't remove this garden's member.
    let (other, ..) = app.garden(&stranger).await;
    let foreign = format!("{other}/members/{}", member["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &foreign, &stranger, Value::Null).await.0, StatusCode::NOT_FOUND);

    let leave = format!("{garden}/leave");
    assert_eq!(app.call(Method::POST, &leave, &ola, Value::Null).await.0, StatusCode::CONFLICT);
    assert_eq!(app.call(Method::POST, &leave, jan, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.call(Method::GET, &garden, jan, Value::Null).await.0, StatusCode::NOT_FOUND);

    let (_, member) = invite(&ola, "jankowalski@gmail.com").await;
    app.get(&garden, jan).await;
    let member_path = format!("{members}/{}", member["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &member_path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.call(Method::GET, &garden, jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.get(&format!("{garden}/sharing"), &ola).await, json!({ "public_token": null, "members": [] }));
}

#[sqlx::test]
async fn public_link(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let secret = "klucz pod doniczką";
    app.post(
        &format!("{garden}/plants"),
        &ola,
        json!({ "area_id": area, "species_id": species, "x": 1, "y": 1, "notes": secret }),
    )
    .await;
    for due in ["2026-04-01", "2026-05-01"] {
        app.post(&format!("{garden}/tasks"), &ola, json!({ "kind": "other", "due_on": due, "notes": secret })).await;
    }
    let (_, species) =
        app.call(Method::PATCH, &format!("{garden}/species/{species}"), &ola, json!({ "notes": secret })).await;
    assert_eq!(species["notes"], secret);

    let link = format!("{garden}/public-link");
    let open = || app.call(Method::PUT, &link, &ola, Value::Null);
    let token = open().await.1["public_token"].as_str().unwrap().to_owned();
    assert_eq!(open().await.1["public_token"], token.as_str());
    let public = format!("/v1/public/{token}");
    let calendar = format!("{public}/calendar?from=2026-05-01&to=2026-05-31");

    let seen = app.get(&public, "").await;
    assert_eq!((&seen["role"], &seen["plants"].as_array().unwrap().len()), (&json!("viewer"), &1));
    let days = app.get(&calendar, "").await;
    assert_eq!((days["tasks"].as_array().unwrap().len(), days["overdue"].as_array().unwrap().len()), (1, 1));
    for body in [&seen, &days] {
        assert!(!body.to_string().contains(secret) && !body.to_string().contains("example.com"), "{body}");
    }
    // The link's secret is no session, and gives no way to change anything.
    assert_eq!(app.call(Method::GET, &garden, &token, Value::Null).await.0, StatusCode::UNAUTHORIZED);
    let (status, _) = app.call(Method::PATCH, &public, "", json!({ "name": "x" })).await;
    assert_eq!(status, StatusCode::METHOD_NOT_ALLOWED);

    assert_eq!(app.call(Method::DELETE, &link, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    for path in [&public, &calendar] {
        assert_eq!(app.call(Method::GET, path, "", Value::Null).await.0, StatusCode::NOT_FOUND);
    }
    assert_ne!(open().await.1["public_token"], token.as_str(), "a new link is a new secret");
    assert_eq!(app.call(Method::GET, &public, "", Value::Null).await.0, StatusCode::NOT_FOUND);
}

#[sqlx::test]
async fn agent_keys(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, ..) = app.garden(&ola).await;
    let path = "/v1/me/agent-key";
    let key_of = |v: &Value| v["key"].as_str().unwrap().to_owned();

    let first = app.get(path, &ola).await;
    let key = key_of(&first);
    assert!(key.starts_with("garden_agent_") && first["last_used_at"].is_null(), "{first}");
    assert_eq!(key_of(&app.get(path, &ola).await), key, "it can be shown again");
    let jans_key = key_of(&app.get(path, &jan).await);
    assert_ne!(jans_key, key);

    // It acts as its user, and only in their gardens.
    assert_eq!(app.get("/v1/me", &key).await["email"], "ola@example.com");
    app.post(&format!("{garden}/tasks"), &key, json!({ "kind": "watering", "due_on": "2026-05-01" })).await;
    assert_eq!(app.call(Method::GET, &garden, &jans_key, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert!(app.get(path, &ola).await["last_used_at"].is_string());

    // The key itself is the user's business.
    for (method, path) in [(Method::GET, path), (Method::POST, path), (Method::POST, "/v1/auth/sign-out")] {
        let (status, _) = app.call(method.clone(), path, &key, Value::Null).await;
        assert_eq!(status, StatusCode::FORBIDDEN, "{method} {path}");
    }

    let new_key = key_of(&app.post(path, &ola, Value::Null).await);
    assert_ne!(new_key, key);
    assert_eq!(app.call(Method::GET, "/v1/me", &key, Value::Null).await.0, StatusCode::UNAUTHORIZED);
    app.get("/v1/me", &new_key).await;
    app.get("/v1/me", &jans_key).await;
    app.get("/v1/me", &ola).await;
}

#[sqlx::test]
async fn agent_guide(db: PgPool) {
    let app = TestApp::new(db);
    let request = Request::builder().uri("/skills/garden/SKILL.md").body(Body::empty()).unwrap();
    let response = app.router.clone().oneshot(request).await.unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let guide = response.into_body().collect().await.unwrap().to_bytes();
    let guide = std::str::from_utf8(&guide).unwrap();
    assert!(guide.starts_with("---\nname: garden\n") && !guide.contains("<API_URL>"));
}

#[sqlx::test]
async fn species_batch(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, used) = app.garden(&ola).await;
    let (_, _, foreign) = app.garden(&jan).await;
    let batch = format!("{garden}/species/batch");
    let send = |body: Value| app.call(Method::POST, &batch, &ola, body);
    let before = app.get(&format!("{garden}/species"), &ola).await;
    let (a, b, c) = (&before[1], &before[2], &before[3]);

    // Two swap names, one goes, and its name is free for a new one.
    let (status, done) = send(json!({
        "delete": [c["id"]],
        "update": [{ "id": a["id"], "name": b["name"] }, { "id": b["id"], "name": a["name"], "notes": "Podlewaj" }],
        "create": [{ "name": c["name"], "emoji": "🌱", "kind": "herb" }],
    }))
    .await;
    assert_eq!(status, StatusCode::OK, "{done}");
    assert_eq!((&done["updated"][0]["name"], &done["updated"][0]["kind"]), (&b["name"], &a["kind"]));
    assert_eq!((&done["updated"][1]["name"], &done["updated"][1]["notes"]), (&a["name"], &json!("Podlewaj")));
    let (_, cleared) = send(json!({ "update": [{ "id": b["id"], "notes": null }] })).await;
    assert_eq!((&cleared["updated"][0]["notes"], &cleared["updated"][0]["name"]), (&Value::Null, &a["name"]));

    // Anything wrong undoes all of it.
    app.post(&format!("{garden}/plants"), &ola, json!({ "area_id": area, "species_id": used, "x": 1, "y": 1 })).await;
    let after = app.get(&format!("{garden}/species"), &ola).await;
    let new = json!({ "name": "Malina", "emoji": "🍓", "kind": "fruit" });
    let ok = json!({ "id": a["id"], "name": "Inna" });
    for (body, status, message) in [
        (json!({ "create": [new, new] }), StatusCode::CONFLICT, "create[1]: already exists"),
        (
            json!({ "update": [ok, { "id": b["id"], "name": "inna" }] }),
            StatusCode::CONFLICT,
            "update[1]: already exists",
        ),
        (
            json!({ "update": [ok, { "id": foreign, "name": "x" }] }),
            StatusCode::NOT_FOUND,
            "update[1]: species not found",
        ),
        (
            json!({ "update": [ok, { "id": b["id"], "name": " " }] }),
            StatusCode::BAD_REQUEST,
            "update[1]: name must not",
        ),
        (json!({ "delete": [a["id"], used] }), StatusCode::CONFLICT, "delete[1]: plants of this species"),
        (json!({ "delete": vec![used.clone(); 1001] }), StatusCode::BAD_REQUEST, "at most 1000"),
    ] {
        let (got, error) = send(body).await;
        assert_eq!(got, status, "{error}");
        assert!(error["message"].as_str().unwrap().contains(message), "{error}");
    }
    assert_eq!(app.get(&format!("{garden}/species"), &ola).await, after);
    assert_eq!(app.call(Method::POST, &batch, &jan, json!({})).await.0, StatusCode::NOT_FOUND);
}

#[sqlx::test]
async fn plant_batch(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let small = app.post(&format!("{garden}/areas"), &ola, json!({ "name": "Tył", "width": 2, "height": 2 })).await;
    let other = app.get(&format!("{garden}/species"), &ola).await[5]["id"].clone();
    let plants = format!("{garden}/plants");
    let batch = format!("{plants}/batch");
    let at = |x: f64| json!({ "area_id": area, "species_id": species, "x": x, "y": 1 });

    let created = app.post(&batch, &ola, json!({ "create": [at(1.0), at(2.0), at(8.0)] })).await["created"].clone();
    let id = |i: usize| created[i]["id"].clone();
    // To another species, to another area, and away.
    let changes = json!({
        "update": [{ "id": id(0), "species_id": other }, { "id": id(1), "area_id": small["id"], "x": 1.5 }],
        "delete": [id(2)],
    });
    let done = app.post(&batch, &ola, changes).await;
    assert_eq!((&done["updated"][0]["species_id"], &done["updated"][0]["x"]), (&other, &json!(1.0)));
    assert_eq!(done["updated"][1]["area_id"], small["id"]);
    let listed = |query: String| {
        let (app, plants, ola) = (&app, &plants, &ola);
        async move { app.get(&format!("{plants}{query}"), ola).await.as_array().unwrap().len() }
    };
    assert_eq!(listed(String::new()).await, 2);
    assert_eq!(listed(format!("?species_id={}", other.as_str().unwrap())).await, 1);
    assert_eq!(listed(format!("?area_id={area}&species_id={species}")).await, 0);

    // The place is checked on the area it moves to, and a failed batch changes nothing.
    let bad = json!({ "create": [at(1.0)], "update": [{ "id": id(0), "area_id": small["id"], "x": 5 }] });
    let (status, error) = app.call(Method::POST, &batch, &ola, bad).await;
    assert_eq!(
        (status, &error["message"]),
        (StatusCode::BAD_REQUEST, &json!("update[0]: the plant is outside the area"))
    );
    assert_eq!(listed(format!("?area_id={area}")).await, 1);
}

#[sqlx::test]
async fn task_batch(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let tasks = format!("{garden}/tasks");
    let batch = format!("{tasks}/batch");
    let task = |kind: &str, due: &str| json!({ "kind": kind, "due_on": due, "repeat_days": 10, "species_id": species });
    let new = json!({ "create": [task("watering", "2026-05-01"), task("pruning", "2026-05-02"), task("other", "2026-05-03")] });
    let created = app.post(&batch, &ola, new).await["created"].clone();
    let id = |i: usize| created[i]["id"].clone();

    let done = app
        .post(
            &batch,
            &ola,
            json!({
                "complete": [{ "id": id(0), "done_on": "2026-05-04" }],
                "update": [{ "id": id(1), "species_id": null, "area_id": area, "notes": "Nisko" }],
                "delete": [id(2)],
            }),
        )
        .await;
    assert_eq!(done["completed"][0]["next"]["due_on"], "2026-05-14");
    let updated = &done["updated"][0];
    assert_eq!((&updated["species_id"], &updated["area_id"]), (&Value::Null, &json!(area)));
    assert_eq!((&updated["due_on"], &updated["repeat_days"]), (&json!("2026-05-02"), &json!(10)));

    for (query, count) in [
        ("", 3),
        ("?open=true", 2),
        ("?open=false", 1),
        ("?kind=watering", 2),
        ("?from=2026-05-03&to=2026-05-10", 1),
        (&format!("?area_id={area}"), 1),
    ] {
        assert_eq!(app.get(&format!("{tasks}{query}"), &ola).await.as_array().unwrap().len(), count, "{query}");
    }
    let again =
        json!({ "create": [task("other", "2026-05-03")], "complete": [{ "id": id(0), "done_on": "2026-05-05" }] });
    let (status, error) = app.call(Method::POST, &batch, &ola, again).await;
    assert_eq!((status, &error["message"]), (StatusCode::CONFLICT, &json!("complete[0]: the task is already done")));
    assert_eq!(app.get(&tasks, &ola).await.as_array().unwrap().len(), 3);
}

#[sqlx::test]
async fn paint_rectangles(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, _) = app.garden(&ola).await;
    let path = format!("{garden}/areas/{area}/zones");
    let paint = |rects: Value| app.call(Method::PUT, &path, &ola, json!({ "zone": "grass", "rects": rects }));
    let rect = |row: i64, col: i64, rows: i64, cols: i64| json!({ "row": row, "col": col, "rows": rows, "cols": cols });
    assert_eq!(paint(json!([rect(0, 0, 5, 10)])).await.0, StatusCode::NO_CONTENT);
    let water =
        json!({ "zone": "water", "cells": [{ "row": 4, "col": 9 }], "rects": [rect(1, 2, 2, 3), rect(2, 2, 1, 1)] });
    assert_eq!(app.call(Method::PUT, &path, &ola, water).await.0, StatusCode::NO_CONTENT);
    let max = i64::from(i32::MAX);
    for bad in [
        rect(0, 0, 6, 1),
        rect(4, 0, 2, 1),
        rect(0, 9, 1, 2),
        rect(-1, 0, 1, 1),
        rect(0, 0, 0, 1),
        rect(max, max, max, max),
    ] {
        assert_eq!(paint(json!([bad])).await.0, StatusCode::BAD_REQUEST, "{bad}");
    }
    let plan = app.get(&garden, &ola).await;
    let zones = plan["areas"][0]["zones"].as_array().unwrap();
    assert_eq!((zones.len(), zones.iter().filter(|z| z["zone"] == "water").count()), (50, 7));
}

/// Stands in for PMO, recording what it receives as (method and path, body).
#[derive(Clone, Default)]
struct FakePmo {
    calls: Arc<Mutex<Vec<(String, String)>>>,
    /// Answers everything but the project with this status.
    failing: Arc<Mutex<Option<StatusCode>>>,
}

impl FakePmo {
    async fn start(&self) -> Pmo {
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/", listener.local_addr().unwrap());
        let router = Router::new().fallback(Self::answer).layer(DefaultBodyLimit::disable()).with_state(self.clone());
        tokio::spawn(async move { axum::serve(listener, router).await });
        Pmo::new(url, "pmo_a_test".to_owned(), "GARDEN".to_owned()).unwrap()
    }

    async fn answer(State(pmo): State<Self>, request: AxumRequest) -> Response {
        assert_eq!(request.headers()[header::AUTHORIZATION], "Bearer pmo_a_test");
        assert!(!request.headers().contains_key(header::ORIGIN));
        let call = format!("{} {}", request.method(), request.uri());
        let Ok(body) = request.into_body().collect().await else {
            pmo.calls.lock().unwrap().push((call, "broken off".to_owned()));
            return StatusCode::BAD_REQUEST.into_response();
        };
        let body = String::from_utf8_lossy(&body.to_bytes()).into_owned();
        pmo.calls.lock().unwrap().push((call.clone(), body.clone()));
        if call == "GET /v1/projects/GARDEN" {
            let project = json!({
                "key": "GARDEN", "name": "Garden",
                "issue_types": [{ "id": "bug", "label": "Błąd" }, { "id": "idea", "label": "Pomysł" }],
                "platforms": [{ "id": "web", "label": "Web" }, { "id": "android", "label": "Android" }],
            });
            return Json(project).into_response();
        }
        if let Some(status) = *pmo.failing.lock().unwrap() {
            return (status, Json(json!({ "error": "x", "message": "PMO says no" }))).into_response();
        }
        let issue = |number: i32, issue_type: &str| {
            json!({
                "key": format!("GARDEN-{number}"), "type": issue_type, "status": "brand_new_status", "priority": "P3",
                "title": "Title", "description": null, "platform": "web", "private": false, "comment_count": 1,
                "reporter": { "id": "x", "name": "Jan Sekret", "email": "jan@example.com" },
                "created_at": "2026-12-01T10:00:00Z", "updated_at": "2026-12-01T10:00:00Z",
            })
        };
        if call.starts_with("GET /v1/projects/GARDEN/issues") {
            let items = [issue(3, "bug"), issue(2, "todo"), issue(1, "idea")];
            return Json(json!({ "items": items, "next_offset": 3 })).into_response();
        }
        if call.ends_with("/comments") {
            let comment = json!({
                "id": "0193f0a0-0000-7000-8000-000000000000", "body": "Już wkrótce", "internal": false,
                "author": { "kind": "user", "name": "Mat" }, "created_at": "2026-12-02T10:00:00Z",
            });
            return Json(json!([comment])).into_response();
        }
        if call.ends_with("/attachments") && body.contains("not really an image") {
            let error = json!({ "error": "unsupported", "message": "not an image" });
            return (StatusCode::UNSUPPORTED_MEDIA_TYPE, Json(error)).into_response();
        }
        (StatusCode::CREATED, Json(issue(12, "idea"))).into_response()
    }

    fn take_calls(&self) -> Vec<(String, String)> {
        std::mem::take(&mut self.calls.lock().unwrap())
    }
}

impl TestApp {
    /// Sends the report form: texts as (name, value), files as (name, content type, content).
    async fn report(&self, token: &str, texts: &[(&str, &str)], files: &[(&str, &str, &str)]) -> (StatusCode, Value) {
        let mut body = String::new();
        for (name, value) in texts {
            body += &format!("--XX\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n");
        }
        for (name, content_type, content) in files {
            body += &format!(
                "--XX\r\nContent-Disposition: form-data; name=\"files\"; filename=\"{name}\"\r\n\
                 Content-Type: {content_type}\r\n\r\n{content}\r\n"
            );
        }
        body += "--XX--\r\n";
        let request = Request::post("/v1/reports")
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "multipart/form-data; boundary=XX")
            .body(Body::from(body))
            .unwrap();
        let response = self.router.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap_or(Value::Null))
    }
}

#[sqlx::test]
async fn reports_are_read_from_pmo(db: PgPool) {
    let pmo = FakePmo::default();
    let app = TestApp::with_pmo(db, Some(pmo.start().await));
    let ola = app.user("ola@example.com").await;

    let options = app.get("/v1/reports/options", &ola).await;
    assert_eq!(options["issue_types"][1], json!({ "id": "idea", "label": "Pomysł" }));
    assert_eq!(options["platforms"][1]["id"], "android");

    pmo.take_calls();
    let page = app.get("/v1/reports?status=open&limit=5&offset=10", &ola).await;
    let keys: Vec<_> = page["items"].as_array().unwrap().iter().map(|r| r["key"].as_str().unwrap()).collect();
    assert_eq!(keys, ["GARDEN-3", "GARDEN-1"], "the admins' to-dos are left out");
    assert_eq!((&page["next_offset"], &page["items"][0]["status"]), (&json!(3), &json!("brand_new_status")));
    assert!(!page.to_string().contains("Sekret") && !page.to_string().contains("jan@"), "{page}");
    app.get("/v1/reports?q=mapa%20%26%20plan", &ola).await;
    let calls: Vec<String> = pmo.take_calls().into_iter().map(|(call, _)| call).collect();
    assert_eq!(
        calls,
        [
            "GET /v1/projects/GARDEN/issues?limit=5&offset=10&status=open",
            "GET /v1/projects/GARDEN/issues?limit=20&offset=0&q=mapa+%26+plan&milestone=all",
        ]
    );

    let comments = app.get("/v1/reports/garden-3/comments", &ola).await;
    assert_eq!((&comments[0]["author"], &comments[0]["body"]), (&json!("Mat"), &json!("Już wkrótce")));
    pmo.take_calls();
    for key in ["DM-3", "GARDEN-x", "GARDEN", "GARDEN-3%2F..%2F4"] {
        let (status, _) = app.call(Method::GET, &format!("/v1/reports/{key}/comments"), &ola, Value::Null).await;
        assert_eq!(status, StatusCode::NOT_FOUND, "{key}");
    }
    assert!(pmo.take_calls().is_empty(), "PMO is not asked about other projects");
}

#[sqlx::test]
async fn reports_are_sent_as_the_signed_in_user(db: PgPool) {
    let pmo = FakePmo::default();
    let app = TestApp::with_pmo(db, Some(pmo.start().await));
    let (_, signed_in) = app
        .call(Method::POST, "/v1/auth/google", "", json!({ "id_token": id_token("ola@example.com", json!({})) }))
        .await;
    let ola = signed_in["session"]["token"].as_str().unwrap();

    let texts = [
        ("type", "idea"),
        ("title", " Tryb ciemny "),
        ("description", ""),
        ("platform", "android"),
        ("reporter", "{\"email\":\"jan@example.com\"}"),
        ("email", "jan@example.com"),
    ];
    let files = [
        ("a.png", "image/png", "first image"),
        ("b.png", "image/png", "not really an image"),
        ("c.pdf", "application/pdf", "a document"),
        ("d.mp4", "video/mp4", "one too many"),
    ];
    let (status, created) = app.report(ola, &texts, &files).await;
    assert_eq!(status, StatusCode::CREATED, "{created}");
    assert_eq!((&created["key"], &created["failed_files"]), (&json!("GARDEN-12"), &json!(["b.png", "c.pdf", "d.mp4"])));
    assert!(created.get("reporter").is_none() && !created.to_string().contains("Sekret"));

    let calls = pmo.take_calls();
    let paths: Vec<&str> = calls.iter().map(|(call, _)| call.as_str()).collect();
    assert_eq!(
        paths,
        [
            "GET /v1/projects/GARDEN",
            "POST /v1/projects/GARDEN/issues",
            "POST /v1/issues/GARDEN-12/attachments",
            "POST /v1/issues/GARDEN-12/attachments",
        ]
    );
    assert_eq!(
        serde_json::from_str::<Value>(&calls[1].1).unwrap(),
        json!({
            "type": "idea", "title": "Tryb ciemny", "description": null, "platform": "android",
            "reporter": { "email": "ola@example.com", "name": "Ola Nowak" },
        })
    );
    assert!(calls[2].1.contains("name=\"file\"") && calls[2].1.contains("a.png") && calls[2].1.contains("first image"));

    // A file over the limit is broken off, and the report stays.
    let big = "x".repeat(50 * 1024 * 1024 + 1);
    let (status, created) = app.report(ola, &texts[..2], &[("big.png", "image/png", &big)]).await;
    assert_eq!((status, &created["failed_files"]), (StatusCode::CREATED, &json!(["big.png"])));

    pmo.take_calls();
    let long = "x".repeat(5001);
    for bad in [
        vec![("type", "todo"), ("title", "Tytuł")],
        vec![("title", "Tytuł")],
        vec![("type", "bug"), ("title", " ab ")],
        vec![("type", "bug"), ("title", "Tytuł"), ("platform", "ios")],
        vec![("type", "bug"), ("title", "Tytuł"), ("description", &long)],
    ] {
        let (status, body) = app.report(ola, &bad, &[("a.png", "image/png", "image")]).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{body}");
    }
    assert!(pmo.take_calls().is_empty(), "nothing invalid reaches PMO");
}

#[sqlx::test]
async fn reports_fail_softly(db: PgPool) {
    let pmo = FakePmo::default();
    let app = TestApp::with_pmo(db.clone(), Some(pmo.start().await));
    let ola = app.user("ola@example.com").await;
    let valid = [("type", "bug"), ("title", "Plan się nie wczytuje")];

    let (status, _) = app.report("wrong", &valid, &[]).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    for path in ["/v1/reports", "/v1/reports/options", "/v1/reports/GARDEN-1/comments"] {
        assert_eq!(app.call(Method::GET, path, "wrong", Value::Null).await.0, StatusCode::UNAUTHORIZED);
    }
    assert!(pmo.take_calls().is_empty());

    for (answer, status, error) in [
        (StatusCode::BAD_REQUEST, StatusCode::UNPROCESSABLE_ENTITY, "report_rejected"),
        (StatusCode::TOO_MANY_REQUESTS, StatusCode::SERVICE_UNAVAILABLE, "reports_unavailable"),
        (StatusCode::FORBIDDEN, StatusCode::SERVICE_UNAVAILABLE, "reports_unavailable"),
        (StatusCode::INTERNAL_SERVER_ERROR, StatusCode::SERVICE_UNAVAILABLE, "reports_unavailable"),
    ] {
        *pmo.failing.lock().unwrap() = Some(answer);
        let (got, body) = app.report(&ola, &valid, &[]).await;
        assert_eq!((got, body["error"].as_str()), (status, Some(error)), "{answer}: {body}");
    }

    // Without configuration, and with PMO down.
    let down = Pmo::new("http://127.0.0.1:1".to_owned(), "x".to_owned(), "GARDEN".to_owned()).unwrap();
    for app in [TestApp::new(db.clone()), TestApp::with_pmo(db, Some(down))] {
        for path in ["/v1/reports", "/v1/reports/options", "/v1/reports/GARDEN-1/comments"] {
            let (status, body) = app.call(Method::GET, path, &ola, Value::Null).await;
            assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE);
            assert_eq!(body["error"], "reports_unavailable");
        }
        assert_eq!(app.report(&ola, &valid, &[]).await.0, StatusCode::SERVICE_UNAVAILABLE);
    }
}

/// A photo with EXIF saying it is turned: `width` × `height` as stored, shown the other way round.
fn turned_jpeg(width: u32, height: u32) -> Vec<u8> {
    use image::ImageEncoder;
    let mut file = Vec::new();
    let mut encoder = image::codecs::jpeg::JpegEncoder::new(&mut file);
    // A TIFF header and one entry: orientation (0x0112) = 6, turn right.
    let exif = b"MM\0*\0\0\0\x08\0\x01\x01\x12\0\x03\0\0\0\x01\0\x06\0\0\0\0\0\0";
    encoder.set_exif_metadata(exif.to_vec()).unwrap();
    let pixels = vec![120; (width * height * 3) as usize];
    encoder.write_image(&pixels, width, height, image::ExtendedColorType::Rgb8).unwrap();
    file
}

impl TestApp {
    async fn send_photo(
        &self,
        garden: &str,
        token: &str,
        texts: &[(&str, &str)],
        file: Option<&[u8]>,
    ) -> (StatusCode, Value) {
        self.send_form(Method::POST, &format!("{garden}/photos"), token, texts, file).await
    }

    async fn send_form(
        &self,
        method: Method,
        path: &str,
        token: &str,
        texts: &[(&str, &str)],
        file: Option<&[u8]>,
    ) -> (StatusCode, Value) {
        let mut body = Vec::new();
        for (name, value) in texts {
            body.extend(
                format!("--b\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n").into_bytes(),
            );
        }
        if let Some(file) = file {
            body.extend(
                b"--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.jpg\"\r\n\r\n".iter().chain(file),
            );
            body.extend(b"\r\n");
        }
        body.extend(b"--b--\r\n");
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "multipart/form-data; boundary=b")
            .body(Body::from(body))
            .unwrap();
        let response = self.router.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap_or(Value::Null))
    }

    /// The picture's status, width and height.
    async fn picture(&self, path: &str, token: &str) -> (StatusCode, u32, u32) {
        let request =
            Request::get(path).header(header::AUTHORIZATION, format!("Bearer {token}")).body(Body::empty()).unwrap();
        let response = self.router.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        let picture = image::load_from_memory(&bytes).ok();
        (status, picture.as_ref().map_or(0, |p| p.width()), picture.as_ref().map_or(0, |p| p.height()))
    }

    fn photo_files(&self) -> usize {
        let gardens = std::fs::read_dir(self.photos.path()).unwrap();
        gardens.map(|g| std::fs::read_dir(g.unwrap().path()).unwrap().count()).sum()
    }
}

#[sqlx::test]
async fn photos(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, _, jans_species) = app.garden(&jan).await;
    let plants = format!("{garden}/plants");
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let plant = app.post(&plants, &ola, plant).await["id"].as_str().unwrap().to_owned();
    let other = app.get(&garden, &ola).await["species"][1]["id"].as_str().unwrap().to_owned();
    let file = turned_jpeg(3000, 1500);

    // Turned upright and scaled down; sending it again changes nothing.
    let id = "018f0000-0000-7000-8000-000000000001";
    let texts = [("id", id), ("plant_id", plant.as_str()), ("taken_on", "2024-05-02"), ("notes", " Pierwsze kwiaty ")];
    let (status, photo) = app.send_photo(&garden, &ola, &texts, Some(&file)).await;
    assert_eq!(status, StatusCode::CREATED, "{photo}");
    assert_eq!((&photo["width"], &photo["height"]), (&json!(960), &json!(1920)));
    assert_eq!((&photo["species_id"], &photo["notes"]), (&json!(species), &json!("Pierwsze kwiaty")));
    let (status, again) = app.send_photo(&garden, &ola, &texts, Some(&file)).await;
    assert_eq!((status, &again), (StatusCode::OK, &photo));
    let path = format!("{garden}/photos/{id}");
    assert_eq!(app.picture(&format!("{path}/image"), &ola).await, (StatusCode::OK, 960, 1920));
    assert_eq!(app.picture(&format!("{path}/image?size=small"), &ola).await, (StatusCode::OK, 240, 480));

    // Refused, leaving no files behind.
    let day = ("taken_on", "2025-05-02");
    for (texts, file, expected) in [
        (vec![("plant_id", plant.as_str())], Some(file.as_slice()), StatusCode::BAD_REQUEST),
        (vec![day], None, StatusCode::BAD_REQUEST),
        (vec![day, ("plant_id", plant.as_str())], None, StatusCode::BAD_REQUEST),
        (vec![day, ("plant_id", plant.as_str())], Some(b"not a photo"), StatusCode::BAD_REQUEST),
        (vec![day, ("species_id", jans_species.as_str())], Some(&file), StatusCode::NOT_FOUND),
    ] {
        let (status, body) = app.send_photo(&garden, &ola, &texts, file).await;
        assert_eq!(status, expected, "{texts:?}: {body}");
    }
    // Jan sees nothing of it and can't take its id.
    assert_eq!(app.picture(&format!("{path}/image"), &jan).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.picture(&format!("{jans}/photos/{id}/image"), &jan).await.0, StatusCode::NOT_FOUND);
    let (status, _) = app.send_photo(&jans, &jan, &[("id", id), day, ("species_id", &jans_species)], Some(&file)).await;
    assert_eq!(status, StatusCode::CONFLICT);
    let (status, _) = app.call(Method::DELETE, &format!("{jans}/photos/{id}"), &jan, Value::Null).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    assert_eq!(app.photo_files(), 2);

    let (_, older) =
        app.send_photo(&garden, &ola, &[("taken_on", "2022-05-02"), ("species_id", &species)], Some(&file)).await;
    let days = |v: &Value| v.as_array().unwrap().iter().map(|p| p["taken_on"].clone()).collect::<Vec<_>>();
    assert_eq!(days(&app.get(&format!("{garden}/photos"), &ola).await), [json!("2022-05-02"), json!("2024-05-02")]);
    assert_eq!(days(&app.get(&format!("{garden}/photos?plant_id={plant}"), &ola).await), [json!("2024-05-02")]);
    assert_eq!(days(&app.get(&format!("{garden}/photos?to=2023-01-01"), &ola).await), [json!("2022-05-02")]);

    // The photo follows its plant to another species, and stays with it when the plant is gone.
    app.call(Method::PATCH, &format!("{plants}/{plant}"), &ola, json!({ "species_id": other })).await;
    let of_other_path = format!("{garden}/photos?species_id={other}");
    let of_other = || app.get(&of_other_path, &ola);
    assert_eq!(of_other().await[0]["plant_id"], json!(plant));
    app.call(Method::DELETE, &format!("{plants}/{plant}"), &ola, Value::Null).await;
    assert_eq!(of_other().await[0]["plant_id"], Value::Null);
    let (status, body) = app.call(Method::DELETE, &format!("{garden}/species/{other}"), &ola, Value::Null).await;
    assert_eq!((status, &body["message"]), (StatusCode::CONFLICT, &json!("there are photos of this species")));

    // Changes, and many at once.
    let (_, changed) = app.call(Method::PATCH, &path, &ola, json!({ "species_id": species, "notes": null })).await;
    assert_eq!((&changed["species_id"], &changed["notes"]), (&json!(species), &Value::Null));
    assert_eq!(changed["general"], json!(false));
    let batch = json!({ "delete": [older["id"]], "update": [{ "id": id, "taken_on": "2023-06-01", "general": true }] });
    let done = app.post(&format!("{garden}/photos/batch"), &ola, batch).await;
    assert_eq!((&done["updated"][0]["taken_on"], &done["updated"][0]["general"]), (&json!("2023-06-01"), &json!(true)));
    let (_, changed) = app.call(Method::PATCH, &path, &ola, json!({ "notes": "płot" })).await;
    assert_eq!(changed["general"], json!(true));
    // Back from the trash, also when it went there before there was `general`.
    app.call(Method::DELETE, &path, &ola, Value::Null).await;
    sqlx::query("UPDATE trash SET content = content - 'general' WHERE id = $1::text::uuid")
        .bind(id)
        .execute(&app.db)
        .await
        .unwrap();
    app.call(Method::POST, &format!("{garden}/trash/{id}/restore"), &ola, Value::Null).await;
    let back = app.get(&format!("{garden}/photos?all=true"), &ola).await;
    assert_eq!((&back[0]["id"], &back[0]["general"]), (&json!(id), &json!(false)));
    // The deleted one waits in the trash.
    assert_eq!(app.photo_files(), 4);
    app.call(Method::DELETE, &format!("{garden}/trash"), &ola, Value::Null).await;
    assert_eq!(app.photo_files(), 2);

    assert_eq!(app.call(Method::DELETE, &garden, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.photo_files(), 0);
}

#[sqlx::test]
async fn animals_seen(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, ..) = app.garden(&ola).await;
    let path = format!("{garden}/sightings");
    let file = turned_jpeg(600, 300);
    let send = |texts: Vec<(&'static str, &'static str)>, file: Option<Vec<u8>>| {
        let (app, path, ola) = (&app, &path, &ola);
        async move { app.send_form(Method::POST, path, ola, &texts, file.as_deref()).await }
    };

    // A name or a photo is enough, and the date can be a day, a period or missing.
    let summer = vec![("name", " Jeż "), ("seen_from", "2026-06-01"), ("seen_to", "2026-08-31")];
    let (status, hedgehog) = send(summer, None).await;
    assert_eq!(status, StatusCode::CREATED, "{hedgehog}");
    assert_eq!((&hedgehog["name"], &hedgehog["photo_id"]), (&json!("Jeż"), &Value::Null));
    let (_, unknown) = send(vec![("name", ""), ("seen_from", "2026-09-05")], Some(file.clone())).await;
    assert_eq!((&unknown["name"], &unknown["seen_to"]), (&Value::Null, &json!("2026-09-05")));
    let (_, undated) = send(vec![("name", "Sójka")], None).await;
    assert_eq!(undated["seen_from"], Value::Null);
    let ids = |v: &Value| v.as_array().unwrap().iter().map(|s| s["id"].clone()).collect::<Vec<_>>();
    assert_eq!(ids(&app.get(&path, &ola).await), [&unknown, &hedgehog, &undated].map(|s| s["id"].clone()));

    for texts in [
        vec![],
        vec![("name", " "), ("seen_from", "2026-09-05")],
        vec![("name", "Lis"), ("seen_from", "lato")],
        vec![("name", "Lis"), ("seen_to", "2026-09-05")],
        vec![("name", "Lis"), ("seasons", "lato")],
        vec![("name", "Lis"), ("seasons", "summer"), ("seen_from", "2026-09-05")],
        vec![("name", "Lis"), ("seen_from", "2026-09-05"), ("seen_to", "2026-09-04")],
    ] {
        assert_eq!(send(texts.clone(), None).await.0, StatusCode::BAD_REQUEST, "{texts:?}");
    }
    assert_eq!(send(vec![("name", "Lis")], Some(b"not a photo".to_vec())).await.0, StatusCode::BAD_REQUEST);

    // The picture is private, and not one of the plants' photos.
    let image = |s: &Value| format!("{garden}/photos/{}/image", s["photo_id"].as_str().unwrap());
    assert_eq!(app.picture(&image(&unknown), &ola).await, (StatusCode::OK, 300, 600));
    assert_eq!(app.picture(&image(&unknown), &jan).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.call(Method::GET, &path, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.get(&format!("{garden}/photos"), &ola).await, json!([]));

    // Without a name the photo has to stay; a new one takes the place of the old.
    let one = format!("{path}/{}", unknown["id"].as_str().unwrap());
    let photo = format!("{one}/photo");
    let (status, body) = app.call(Method::DELETE, &photo, &ola, Value::Null).await;
    assert_eq!((status, &body["message"]), (StatusCode::BAD_REQUEST, &json!("a sighting needs a name or a photo")));
    let (status, changed) = app.send_form(Method::PUT, &photo, &ola, &[], Some(&file)).await;
    assert_eq!(status, StatusCode::OK, "{changed}");
    assert_eq!(app.picture(&image(&unknown), &ola).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.picture(&image(&changed), &ola).await.0, StatusCode::OK);
    assert_eq!(app.photo_files(), 2);
    let (_, named) = app.call(Method::PATCH, &one, &ola, json!({ "name": "Ropucha" })).await;
    assert_eq!((&named["name"], &named["seen_from"]), (&json!("Ropucha"), &json!("2026-09-05")));
    let (_, undone) = app.call(Method::PATCH, &one, &ola, json!({ "seen_from": null })).await;
    assert_eq!((&undone["seen_from"], &undone["seen_to"]), (&Value::Null, &Value::Null));

    // Seasons of any year take the place of days, and the other way round.
    let when = |s: &Value| (s["seen_from"].clone(), s["seasons"].clone());
    app.call(Method::PATCH, &one, &ola, json!({ "seen_from": "2026-09-05" })).await;
    let (_, warm) = app.call(Method::PATCH, &one, &ola, json!({ "seasons": ["summer", "spring", "summer"] })).await;
    assert_eq!(when(&warm), (Value::Null, json!(["spring", "summer"])));
    let (_, renamed) = app.call(Method::PATCH, &one, &ola, json!({ "name": "Ropucha szara" })).await;
    assert_eq!(when(&renamed), when(&warm));
    let (_, dated) = app.call(Method::PATCH, &one, &ola, json!({ "seen_from": "2026-09-05" })).await;
    assert_eq!(when(&dated), (json!("2026-09-05"), json!([])));
    let both = json!({ "seen_from": "2026-09-05", "seasons": ["winter"] });
    assert_eq!(app.call(Method::PATCH, &one, &ola, both).await.0, StatusCode::BAD_REQUEST);
    let (_, sparrow) = send(vec![("name", "Wróbel"), ("seasons", "winter, spring,summer,autumn")], None).await;
    assert_eq!(when(&sparrow), (Value::Null, json!(["spring", "summer", "autumn", "winter"])));

    assert_eq!(app.call(Method::DELETE, &photo, &ola, Value::Null).await.0, StatusCode::OK);
    assert_eq!(app.photo_files(), 0);
    let (status, _) = app.call(Method::PATCH, &one, &ola, json!({ "name": null })).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);

    let (_, frog) = send(vec![], Some(file)).await;
    let frog = format!("{path}/{}", frog["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &frog, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.call(Method::DELETE, &frog, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.photo_files(), 0);
}

#[sqlx::test]
async fn photos_of_tasks(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, _, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let tasks = format!("{garden}/tasks");
    let file = turned_jpeg(600, 300);
    let add = async |task: &str| {
        app.send_photo(&garden, &ola, &[("task_id", task), ("taken_on", "2024-05-02")], Some(&file)).await
    };
    let done = json!({ "kind": "other", "due_on": "2024-05-02", "done_on": "2024-05-02", "repeat_days": 365 });
    let fence = id(&app.post(&tasks, &ola, done).await);
    let (status, photo) = add(&fence).await;
    assert_eq!(status, StatusCode::CREATED, "{photo}");
    assert_eq!((&photo["task_id"], &photo["species_id"]), (&json!(fence), &Value::Null));
    add(&fence).await;

    // They come with the calendar and with a filter, and not among the plants' photos.
    let calendar = app.get(&format!("{garden}/calendar?from=2024-05-01&to=2024-05-31"), &ola).await;
    assert_eq!(calendar["photos"].as_array().unwrap().len(), 2);
    let count = async |query: &str| app.get(&format!("{garden}/photos{query}"), &ola).await.as_array().unwrap().len();
    assert_eq!((count("").await, count("?of_tasks=true").await, count("?of_tasks=false").await), (0, 2, 0));
    assert_eq!(count(&format!("?task_id={fence}")).await, 2);
    let token =
        app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1["public_token"].clone();
    let public = format!("/v1/public/{}/calendar?from=2024-05-01&to=2024-05-31", token.as_str().unwrap());
    let public = app.get(&public, "").await;
    assert_eq!((public["tasks"].as_array().unwrap().len(), &public["photos"]), (1, &json!([])));

    // It can show a plant too, and is then also among the plant's photos.
    let one = format!("{garden}/photos/{}", id(&photo));
    let patch = async |body: Value| app.call(Method::PATCH, &one, &ola, body).await;
    let of_species = format!("?species_id={species}");
    let (status, moved) = patch(json!({ "species_id": species, "notes": "Nowy płot" })).await;
    assert_eq!((status, &moved["task_id"], &moved["species_id"]), (StatusCode::OK, &json!(fence), &json!(species)));
    assert_eq!((count(&of_species).await, count("").await, count("?all=true").await), (1, 0, 2));
    let (_, cleared) = patch(json!({ "species_id": null })).await;
    assert_eq!((&cleared["task_id"], &cleared["species_id"]), (&json!(fence), &Value::Null));
    let both = [("task_id", fence.as_str()), ("species_id", species.as_str()), ("taken_on", "2024-05-03")];
    let (status, shown) = app.send_photo(&garden, &ola, &both, Some(&file)).await;
    assert_eq!((status, &shown["species_id"]), (StatusCode::CREATED, &json!(species)));
    // Out of the task and back, it is a photo of the garden in between.
    let (_, general) = patch(json!({ "task_id": null })).await;
    assert_eq!((&general["task_id"], &general["species_id"]), (&Value::Null, &Value::Null));
    assert_eq!((count("?of_tasks=true").await, count("").await, count("?all=true").await), (2, 0, 3));
    assert_eq!(patch(json!({ "task_id": fence })).await.1["task_id"], json!(fence));
    assert_eq!(patch(json!({ "task_id": species })).await.0, StatusCode::NOT_FOUND);
    let theirs = [("task_id", fence.as_str()), ("taken_on", "2024-05-02")];
    assert_eq!(app.send_photo(&jans, &jan, &theirs, Some(&file)).await.0, StatusCode::NOT_FOUND);

    // The next repeat goes when the task is reopened, unless it has photos already.
    let open = app.get(&format!("{tasks}?open=true"), &ola).await;
    let next = id(&open[0]);
    add(&next).await;
    app.call(Method::POST, &format!("{tasks}/{fence}/reopen"), &ola, Value::Null).await;
    assert_eq!(app.get(&format!("{tasks}?open=true"), &ola).await.as_array().unwrap().len(), 2);

    // The photos go with their task, but for those of plants.
    assert_eq!(app.photo_files(), 8);
    let (status, _) = app.call(Method::DELETE, &format!("{tasks}/{fence}"), &ola, Value::Null).await;
    assert_eq!((status, app.photo_files()), (StatusCode::NO_CONTENT, 8));
    app.call(Method::DELETE, &format!("{garden}/trash"), &ola, Value::Null).await;
    assert_eq!(app.photo_files(), 4);
    app.post(&format!("{tasks}/batch"), &ola, json!({ "delete": [next] })).await;
    assert_eq!((count("?of_tasks=true").await, count("").await, app.photo_files()), (0, 1, 4));
    assert_eq!(app.get(&format!("{garden}/trash"), &ola).await.as_array().unwrap().len(), 1);
}

#[sqlx::test]
async fn events(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, _, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let path = format!("{garden}/events");
    let id = "0197f3a4-0000-7000-8000-000000000001";
    let first = json!({ "id": id, "name": " Pierwszy śnieg ", "day": "2024-12-02", "notes": "Do kolan" });
    let snow = app.post(&path, &ola, first.clone()).await;
    assert_eq!(
        snow,
        json!({ "id": id, "name": "Pierwszy śnieg", "day": "2024-12-02", "notes": "Do kolan", "species_id": null, "plant_id": null, "first_sign": false })
    );
    // Sent again, it is the same one; another garden can't have it.
    assert_eq!(app.call(Method::POST, &path, &ola, first.clone()).await, (StatusCode::OK, snow.clone()));
    assert_eq!(app.call(Method::POST, &format!("{jans}/events"), &jan, first).await.0, StatusCode::CONFLICT);
    let nameless = json!({ "name": " ", "day": "2024-12-02" });
    assert_eq!(app.call(Method::POST, &path, &ola, nameless).await.0, StatusCode::BAD_REQUEST);

    // Photos are in it whatever the day they were taken on.
    let file = turned_jpeg(600, 300);
    let add = async |fields: &[(&str, &str)]| app.send_photo(&garden, &ola, fields, Some(&file)).await;
    let (status, photo) = add(&[("event_id", id), ("taken_on", "2024-12-03")]).await;
    assert_eq!((status, &photo["event_id"]), (StatusCode::CREATED, &json!(id)));
    let (_, loose) = add(&[("taken_on", "2024-12-02")]).await;
    let calendar = async || app.get(&format!("{garden}/calendar?from=2024-12-02&to=2024-12-02"), &ola).await;
    let day = calendar().await;
    assert_eq!((&day["events"], &day["tasks"]), (&json!([snow]), &json!([])));
    assert_eq!(day["photos"], json!([loose, photo]));
    assert_eq!(app.get(&format!("{garden}/photos?event_id={id}"), &ola).await, json!([photo]));
    let token =
        app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1["public_token"].clone();
    let public = format!("/v1/public/{}/calendar?from=2024-12-01&to=2024-12-31", token.as_str().unwrap());
    let public = app.get(&public, "").await;
    assert_eq!((&public["events"], &public["photos"]), (&json!([]), &json!([])));

    // A photo is in one entry at most.
    let task = app.post(&format!("{garden}/tasks"), &ola, json!({ "kind": "other", "due_on": "2024-12-02" })).await;
    let task = task["id"].as_str().unwrap();
    let both = [("event_id", id), ("task_id", task), ("taken_on", "2024-12-02")];
    assert_eq!(add(&both).await.0, StatusCode::BAD_REQUEST);
    let one = format!("{garden}/photos/{}", loose["id"].as_str().unwrap());
    let patch = async |body: Value| app.call(Method::PATCH, &one, &ola, body).await.1;
    let moved = patch(json!({ "task_id": task })).await;
    assert_eq!((&moved["task_id"], &moved["event_id"]), (&json!(task), &Value::Null));
    let moved = patch(json!({ "event_id": id, "species_id": species })).await;
    assert_eq!(
        (&moved["task_id"], &moved["event_id"], &moved["species_id"]),
        (&Value::Null, &json!(id), &json!(species))
    );
    assert_eq!(app.call(Method::PATCH, &one, &ola, json!({ "event_id": species })).await.0, StatusCode::NOT_FOUND);

    let one = format!("{path}/{id}");
    let change =
        json!({ "name": "Śnieg", "day": "2024-12-01", "notes": null, "species_id": species, "first_sign": true });
    let (status, changed) = app.call(Method::PATCH, &one, &ola, change).await;
    assert_eq!(
        (status, &changed),
        (
            StatusCode::OK,
            &json!({ "id": id, "name": "Śnieg", "day": "2024-12-01", "notes": null, "species_id": species, "plant_id": null, "first_sign": true })
        )
    );
    assert_eq!(app.call(Method::PATCH, &one, &ola, json!({})).await.1, changed);
    assert_eq!(app.call(Method::PATCH, &format!("{jans}/events/{id}"), &jan, json!({})).await.0, StatusCode::NOT_FOUND);

    // The photos stay without it.
    assert_eq!(app.call(Method::DELETE, &one, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&path, &ola).await, json!([]));
    let left = app.get(&format!("{garden}/photos?all=true"), &ola).await;
    assert_eq!(
        left.as_array().unwrap().iter().map(|p| p["event_id"].clone()).collect::<Vec<_>>(),
        [Value::Null, Value::Null]
    );
}

#[sqlx::test]
async fn dates_of_every_year(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, ..) = app.garden(&ola).await;
    let path = format!("{garden}/yearly-dates");
    let names = |garden: &Value| -> Vec<String> {
        let dates = garden["yearly_dates"].as_array().unwrap().iter();
        dates.map(|d| format!("{}.{} {}", d["day"], d["month"], d["name"].as_str().unwrap())).collect()
    };
    let saints = ["12.5 Pankracy", "13.5 Serwacy", "14.5 Bonifacy", "15.5 Zimna Zośka"];
    let new = app.get(&garden, &ola).await;
    assert_eq!(names(&new), saints);
    assert_eq!(app.get(&path, &ola).await, new["yearly_dates"]);

    let leap = json!({ "month": 2, "day": 29, "name": " Rocznica ", "icon": "🎂", "notes": " " });
    let added = app.post(&path, &ola, leap).await;
    assert_eq!((&added["name"], &added["notes"]), (&json!("Rocznica"), &Value::Null));
    let one = format!("{path}/{}", added["id"].as_str().unwrap());
    let change = async |body: Value| app.call(Method::PATCH, &one, &ola, body).await;
    // The day has to be in the month it ends up in.
    assert_eq!(change(json!({ "month": 6, "day": 31 })).await.0, StatusCode::BAD_REQUEST);
    assert_eq!(change(json!({ "month": 0 })).await.0, StatusCode::BAD_REQUEST);
    assert_eq!(change(json!({ "icon": "" })).await.0, StatusCode::BAD_REQUEST);
    let (status, changed) = change(json!({ "month": 6, "notes": "Ogród ma urodziny" })).await;
    assert_eq!((status, &changed["day"], &changed["icon"]), (StatusCode::OK, &json!(29), &json!("🎂")));
    assert_eq!(names(&app.get(&garden, &ola).await).last().unwrap(), "29.6 Rocznica");

    // Neither for strangers nor through the public link.
    assert_eq!(app.call(Method::GET, &path, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    let (jans, ..) = app.garden(&jan).await;
    let through = one.replace(&garden, &jans);
    assert_eq!(app.call(Method::DELETE, &through, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1;
    let public = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert_eq!((&public["yearly_dates"], &public["moon_advice"]), (&json!([]), &new["moon_advice"]));

    assert_eq!(app.call(Method::DELETE, &one, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(change(json!({ "name": "x" })).await.0, StatusCode::NOT_FOUND);
    assert_eq!(names(&app.get(&garden, &ola).await), saints);
}

#[sqlx::test(migrations = false)]
async fn older_gardens_get_the_dates_the_apps_had_built_in(db: PgPool) {
    let before = |m: &&sqlx::migrate::Migration| m.version < 18;
    for migration in garden_api::MIGRATOR.iter().filter(before) {
        sqlx::raw_sql(migration.sql.clone()).execute(&db).await.unwrap();
    }
    let owner = auth::ensure_user(&mut db.acquire().await.unwrap(), "ola@example.com").await.unwrap();
    let id = uuid::Uuid::now_v7();
    let insert = "INSERT INTO gardens (id, owner_id, name) VALUES ($1, $2, 'Ogród')";
    sqlx::query(insert).bind(id).bind(owner).execute(&db).await.unwrap();
    for migration in garden_api::MIGRATOR.iter().skip_while(before) {
        sqlx::raw_sql(migration.sql.clone()).execute(&db).await.unwrap();
    }

    let app = TestApp::new(db);
    let token = app.user("ola@example.com").await;
    let dates = |garden: Value| {
        let mut dates = garden["yearly_dates"].clone();
        dates.as_array_mut().unwrap().iter_mut().for_each(|d| d["id"] = Value::Null);
        dates
    };
    // The same as a new garden has.
    let (new, ..) = app.garden(&token).await;
    let old = dates(app.get(&format!("/v1/gardens/{id}"), &token).await);
    assert_eq!((old.as_array().unwrap().len(), &old), (4, &dates(app.get(&new, &token).await)));
}

#[sqlx::test]
async fn what_grew_in_a_bed(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    assert_eq!(app.get(&garden, &ola).await["crop_rest_years"], 3);
    let rest = async |years: i32| app.call(Method::PATCH, &garden, &ola, json!({ "crop_rest_years": years })).await.0;
    assert_eq!((rest(11).await, rest(4).await), (StatusCode::BAD_REQUEST, StatusCode::NO_CONTENT));
    assert_eq!(app.get(&garden, &ola).await["crop_rest_years"], 4);
    let beds = format!("{garden}/beds");
    let place = json!({ "x": 0.5, "y": 0.5, "width": 1.2, "height": 0.8 });
    let bed = app.post(&beds, &ola, json!({ "area_id": area, "name": " Skrzynia ", "place": place })).await;
    assert_eq!((&bed["name"], &bed["place"], &bed["crops"]), (&json!("Skrzynia"), &place, &json!([])));
    let status = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await.0;
    let far = json!({ "area_id": area, "name": "x", "place": { "x": 199.9, "y": 0, "width": 1, "height": 1 } });
    assert_eq!(status(Method::POST, &beds, far).await, StatusCode::BAD_REQUEST);

    // A few at once, with what comes before and after, and linked with the calendar.
    let one = format!("{beds}/{}", bed["id"].as_str().unwrap());
    let task = app.post(&format!("{garden}/tasks"), &ola, json!({ "kind": "sowing", "due_on": "2026-03-10" })).await;
    let event = app.post(&format!("{garden}/events"), &ola, json!({ "name": "Zbiór", "day": "2026-08-01" })).await;
    let grow = async |body: Value| {
        let mut crop = json!({ "species_id": species, "year": 2026, "stage": "main" });
        crop.as_object_mut().unwrap().extend(body.as_object().unwrap().clone());
        app.post(&format!("{one}/crops"), &ola, crop).await
    };
    let after = grow(json!({ "stage": "after", "grown_from": "2026-09-01" })).await;
    let main = grow(json!({ "event_ids": [event["id"]], "notes": "Obok siebie", "companion": true })).await;
    let before = grow(
        json!({ "stage": "before", "task_ids": [task["id"]], "grown_from": "2026-03-10", "grown_to": "2026-05-10" }),
    )
    .await;
    let old = grow(json!({ "year": 2025 })).await;
    assert_eq!((&main["companion"], &before["companion"]), (&json!(true), &json!(false)));
    assert_eq!((&before["task_ids"], &main["event_ids"]), (&json!([task["id"]]), &json!([event["id"]])));
    let listed = async || app.get(&beds, &ola).await[0]["crops"].clone();
    assert_eq!(listed().await, json!([before, main, after, old]));
    let mixed = json!({ "species_id": species, "year": 2026, "stage": "main", "grown_from": "2026-05-02", "grown_to": "2026-05-01" });
    assert_eq!(status(Method::POST, &format!("{one}/crops"), mixed).await, StatusCode::BAD_REQUEST);
    let stranger = json!({ "species_id": species, "year": 2026, "stage": "main", "task_ids": [event["id"]] });
    assert_eq!(status(Method::POST, &format!("{one}/crops"), stranger).await, StatusCode::NOT_FOUND);

    let crop = format!("{garden}/crops/{}", before["id"].as_str().unwrap());
    let (_, changed) = app.call(Method::PATCH, &crop, &ola, json!({ "grown_to": null, "task_ids": [] })).await;
    assert_eq!(
        (&changed["grown_from"], &changed["grown_to"], &changed["task_ids"]),
        (&json!("2026-03-10"), &Value::Null, &json!([]))
    );
    assert_eq!(status(Method::PATCH, &crop, json!({ "grown_to": "2026-01-01" })).await, StatusCode::BAD_REQUEST);
    app.call(Method::DELETE, &format!("{garden}/events/{}", event["id"].as_str().unwrap()), &ola, Value::Null).await;
    assert_eq!(listed().await[1]["event_ids"], json!([]));

    // The history keeps its area and species.
    let area = format!("{garden}/areas/{}", area.as_str());
    assert_eq!(status(Method::DELETE, &area, Value::Null).await, StatusCode::CONFLICT);
    assert_eq!(status(Method::PATCH, &area, json!({ "width": 1 })).await, StatusCode::CONFLICT);
    let species = format!("{garden}/species/{}", species.as_str());
    assert_eq!(status(Method::DELETE, &species, Value::Null).await, StatusCode::CONFLICT);
    let (_, unmarked) = app.call(Method::PATCH, &one, &ola, json!({ "place": null })).await;
    assert_eq!((&unmarked["place"], &unmarked["name"]), (&Value::Null, &json!("Skrzynia")));
    assert_eq!(status(Method::DELETE, &one, Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&beds, &ola).await, json!([]));
}

#[sqlx::test]
async fn numbered_sections_and_their_photos(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let sections = format!("{garden}/sections");
    let status = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await.0;
    let id = "0197f3a4-0000-7000-8000-000000000003";
    let sent = json!({ "id": id, "name": " Warzywnik " });
    let first = app.post(&sections, &ola, sent.clone()).await;
    assert_eq!(first, json!({ "id": id, "number": 1, "name": "Warzywnik", "places": [] }));
    assert_eq!(app.call(Method::POST, &sections, &ola, sent).await, (StatusCode::OK, first.clone()));
    let third = app.post(&sections, &ola, json!({ "number": 3, "name": " " })).await;
    let second = app.post(&sections, &ola, json!({})).await;
    assert_eq!((&second["number"], &third["name"]), (&json!(2), &Value::Null));
    for (number, expected) in [(3, StatusCode::CONFLICT), (0, StatusCode::BAD_REQUEST), (1000, StatusCode::BAD_REQUEST)]
    {
        assert_eq!(status(Method::POST, &sections, json!({ "number": number })).await, expected);
    }
    let one = format!("{sections}/{id}");
    assert_eq!(status(Method::PATCH, &one, json!({ "number": 2 })).await, StatusCode::CONFLICT);
    let (_, renamed) = app.call(Method::PATCH, &one, &ola, json!({ "number": 4, "name": null })).await;
    assert_eq!((&renamed["number"], &renamed["name"]), (&json!(4), &Value::Null));
    let (_, renamed) = app.call(Method::PATCH, &one, &ola, json!({ "number": 1 })).await;
    assert_eq!((&renamed["number"], &renamed["name"]), (&json!(1), &Value::Null));

    // Any shape; a square metre is in one section at most, and what covers it stays.
    let marks = format!("{garden}/areas/{area}/sections");
    let zones = async || app.get(&garden, &ola).await["areas"][0]["zones"].clone();
    let covered = zones().await;
    let mark = json!({ "section_id": id, "rects": [{ "row": 0, "col": 0, "rows": 1, "cols": 2 }], "cells": [{ "row": 1, "col": 1 }, { "row": 0, "col": 0 }] });
    assert_eq!(status(Method::PUT, &marks, mark).await, StatusCode::NO_CONTENT);
    let take = json!({ "section_id": second["id"], "cells": [{ "row": 0, "col": 1 }] });
    assert_eq!(status(Method::PUT, &marks, take).await, StatusCode::NO_CONTENT);
    let places = |cells: Value| json!([{ "area_id": area, "cells": cells }]);
    let listed = app.get(&sections, &ola).await;
    assert_eq!(listed[0]["places"], places(json!([{ "row": 0, "col": 0 }, { "row": 1, "col": 1 }])));
    assert_eq!(listed[1]["places"], places(json!([{ "row": 0, "col": 1 }])));
    assert_eq!(app.get(&garden, &ola).await["sections"], listed);
    assert_eq!(zones().await, covered);
    assert_eq!(status(Method::PUT, &marks, json!({ "cells": [{ "row": 0, "col": 1 }] })).await, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&sections, &ola).await[1]["places"], json!([]));
    let out = json!({ "section_id": id, "cells": [{ "row": 0, "col": 999 }] });
    assert_eq!(status(Method::PUT, &marks, out).await, StatusCode::BAD_REQUEST);
    let unknown = json!({ "section_id": area, "cells": [{ "row": 0, "col": 0 }] });
    assert_eq!(status(Method::PUT, &marks, unknown).await, StatusCode::NOT_FOUND);
    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1;
    let public = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert_eq!(public["sections"], json!([]));

    // Another garden's section is out of reach.
    let jan = app.user("jan@example.com").await;
    let (jans, ..) = app.garden(&jan).await;
    let jans = app.post(&format!("{jans}/sections"), &jan, json!({})).await["id"].clone();
    assert_eq!(status(Method::PUT, &marks, json!({ "section_id": jans, "cells": [] })).await, StatusCode::NOT_FOUND);

    // A photo is in a section on its own, or next to its plant; many are put there at once.
    let photos = format!("{garden}/photos");
    let send = async |fields: &[(&str, &str)]| app.send_photo(&garden, &ola, fields, Some(&turned_jpeg(40, 30))).await;
    let (created, general) = send(&[("taken_on", "2025-06-01"), ("section_id", id)]).await;
    assert_eq!(
        (created, &general["section_id"], &general["species_id"]),
        (StatusCode::CREATED, &json!(id), &Value::Null)
    );
    let (_, plain) = send(&[("taken_on", "2025-06-02"), ("species_id", &species)]).await;
    assert_eq!(plain["section_id"], Value::Null);
    let filtered = async || app.get(&format!("{photos}?section_id={id}"), &ola).await.as_array().unwrap().len();
    assert_eq!(filtered().await, 1);
    let batch = |section: Value| json!({ "update": [{ "id": general["id"], "section_id": section }, { "id": plain["id"], "section_id": section }] });
    let (_, changed) = app.call(Method::POST, &format!("{photos}/batch"), &ola, batch(json!(id))).await;
    assert_eq!(
        (&changed["updated"][1]["section_id"], &changed["updated"][1]["species_id"]),
        (&json!(id), &json!(species))
    );
    assert_eq!(filtered().await, 2);
    assert_eq!(status(Method::POST, &format!("{photos}/batch"), batch(jans)).await, StatusCode::NOT_FOUND);
    let photo = format!("{photos}/{}", plain["id"].as_str().unwrap());
    let (_, noted) = app.call(Method::PATCH, &photo, &ola, json!({ "notes": "x" })).await;
    assert_eq!(noted["section_id"], json!(id));

    // Smaller, the area loses what is outside; without its section, a photo stays.
    assert_eq!(
        status(Method::PATCH, &format!("{garden}/areas/{area}"), json!({ "height": 1 })).await,
        StatusCode::NO_CONTENT
    );
    assert_eq!(app.get(&sections, &ola).await[0]["places"], places(json!([{ "row": 0, "col": 0 }])));
    assert_eq!(status(Method::DELETE, &one, Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&photos, &ola).await[0]["section_id"], Value::Null);
}

#[sqlx::test]
async fn species_in_sections_without_a_place_on_the_plan(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let status = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await.0;
    let mut ids = Vec::new();
    for _ in 0..3 {
        ids.push(app.post(&format!("{garden}/sections"), &ola, json!({})).await["id"].clone());
    }
    let [first, second, third] = ids.try_into().unwrap();
    let one = format!("{garden}/species/{species}");
    let kept = async || {
        let all = app.get(&format!("{garden}/species"), &ola).await;
        all.as_array().unwrap().iter().find(|s| s["id"] == json!(species)).unwrap()["section_ids"].clone()
    };
    assert_eq!(kept().await, json!([]));

    // By number, each once; other changes leave them.
    let (_, put) = app.call(Method::PATCH, &one, &ola, json!({ "section_ids": [&second, &first, &second] })).await;
    assert_eq!(put["section_ids"], json!([first, second]));
    let (_, noted) = app.call(Method::PATCH, &one, &ola, json!({ "notes": "x" })).await;
    assert_eq!(noted["section_ids"], json!([first, second]));
    let (_, less) = app.call(Method::PATCH, &one, &ola, json!({ "section_ids": [&second] })).await;
    assert_eq!((&less["section_ids"], kept().await), (&json!([second]), json!([second])));
    let mint = json!({ "name": "Mięta polna", "emoji": "🌿", "kind": "herb", "section_ids": [&first] });
    assert_eq!(app.post(&format!("{garden}/species"), &ola, mint).await["section_ids"], json!([first]));

    // Nothing is saved with a section that isn't there, or is in another garden.
    let jan = app.user("jan@example.com").await;
    let (jans, ..) = app.garden(&jan).await;
    let jans = app.post(&format!("{jans}/sections"), &jan, json!({})).await["id"].clone();
    for wrong in [jans, json!(area)] {
        let body = json!({ "notes": "y", "section_ids": [&first, wrong] });
        assert_eq!(status(Method::PATCH, &one, body).await, StatusCode::NOT_FOUND);
    }
    let rose = json!({ "name": "Róża zwykła", "emoji": "🌹", "kind": "flower", "section_ids": [area] });
    assert_eq!(status(Method::POST, &format!("{garden}/species"), rose).await, StatusCode::NOT_FOUND);
    let all = app.get(&garden, &ola).await["species"].clone();
    assert!(all.as_array().unwrap().iter().all(|s| s["notes"] != "y" && s["name"] != "Róża zwykła"));

    // Without its place on the plan, the species stays in the section; only in the archive a plant takes it along.
    let marks = json!({ "section_id": third, "cells": [{ "row": 1, "col": 2 }] });
    assert_eq!(status(Method::PUT, &format!("{garden}/areas/{area}/sections"), marks).await, StatusCode::NO_CONTENT);
    let plant = json!({ "area_id": area, "species_id": species, "x": 2.5, "y": 1.5, "spread": 0.5 });
    let archived = app.post(&format!("{garden}/plants"), &ola, plant.clone()).await["id"].clone();
    let archived = format!("{garden}/plants/{}", archived.as_str().unwrap());
    assert_eq!(status(Method::PATCH, &archived, json!({ "archived": true })).await, StatusCode::OK);
    assert_eq!(status(Method::DELETE, &archived, Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(kept().await, json!([second]));
    let removed = app.post(&format!("{garden}/plants"), &ola, plant).await["id"].clone();
    assert_eq!(kept().await, json!([second]));
    let removed = format!("{garden}/plants/{}", removed.as_str().unwrap());
    assert_eq!(status(Method::DELETE, &removed, Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(kept().await, json!([second, third]));

    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1;
    let public = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert!(public["species"].as_array().unwrap().iter().all(|s| s["section_ids"] == json!([])));
    let gone = format!("{garden}/sections/{}", second.as_str().unwrap());
    assert_eq!(status(Method::DELETE, &gone, Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(kept().await, json!([third]));
}

#[sqlx::test]
async fn the_number_of_plants_in_a_section_is_said_by_the_user(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let first = app.post(&format!("{garden}/sections"), &ola, json!({})).await["id"].clone();
    let second = app.post(&format!("{garden}/sections"), &ola, json!({})).await["id"].clone();
    let one = format!("{garden}/species/{species}");
    let change = async |body: Value| app.call(Method::PATCH, &one, &ola, body).await;
    let kept = async || {
        let all = app.get(&garden, &ola).await["species"].clone();
        let one = all.as_array().unwrap().iter().find(|s| s["id"] == json!(species)).unwrap();
        (one["section_ids"].clone(), one["plant_counts"].clone())
    };
    assert_eq!(kept().await, (json!([]), json!([])));

    // It is then in the section, and the other sections are left alone.
    let (_, put) = change(json!({ "plant_counts": [{ "section_id": second, "count": 50 }] })).await;
    assert_eq!(put["plant_counts"], json!([{ "section_id": second, "count": 50 }]));
    change(json!({ "plant_counts": [{ "section_id": first, "count": 3 }] })).await;
    let both = json!([{ "section_id": first, "count": 3 }, { "section_id": second, "count": 50 }]);
    assert_eq!(kept().await, (json!([first, second]), both.clone()));

    // Plants on the plan don't change it, nor does saying again where it grows.
    let marks = json!({ "section_id": first, "cells": [{ "row": 1, "col": 2 }] });
    app.call(Method::PUT, &format!("{garden}/areas/{area}/sections"), &ola, marks).await;
    let plant = json!({ "area_id": area, "species_id": species, "x": 2.5, "y": 1.5, "spread": 0.5 });
    let plant = app.post(&format!("{garden}/plants"), &ola, plant).await["id"].clone();
    let plant = format!("{garden}/plants/{}", plant.as_str().unwrap());
    app.call(Method::PATCH, &plant, &ola, json!({ "x": 3.5 })).await;
    app.call(Method::PATCH, &plant, &ola, json!({ "x": 2.5 })).await;
    assert_eq!(app.call(Method::DELETE, &plant, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    change(json!({ "section_ids": [&first, &second] })).await;
    assert_eq!(kept().await.1, both);

    for wrong in [json!({ "section_id": first, "count": 0 }), json!({ "section_id": first, "count": 100001 })] {
        assert_eq!(change(json!({ "plant_counts": [wrong] })).await.0, StatusCode::BAD_REQUEST);
    }
    let unknown = json!({ "plant_counts": [{ "section_id": first, "count": 7 }, { "section_id": area, "count": 7 }] });
    assert_eq!(change(unknown).await.0, StatusCode::NOT_FOUND);
    assert_eq!(kept().await.1, both);

    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1;
    let public = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert!(public["species"].as_array().unwrap().iter().all(|s| s["plant_counts"] == json!([])));

    // Not known any more, but it still grows there; out of the section, the number is gone too.
    change(json!({ "plant_counts": [{ "section_id": first, "count": null }] })).await;
    assert_eq!(kept().await, (json!([first, second]), json!([{ "section_id": second, "count": 50 }])));
    change(json!({ "section_ids": [&first] })).await;
    assert_eq!(kept().await, (json!([first]), json!([])));
}

#[sqlx::test]
async fn conclusions_for_the_next_season(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, _, species) = app.garden(&ola).await;
    let path = format!("{garden}/season-notes");
    let event = app.post(&format!("{garden}/events"), &ola, json!({ "name": "Zbiór", "day": "2025-08-02" })).await;
    let event = event["id"].as_str().unwrap();
    let id = "0197f3a4-0000-7000-8000-000000000002";
    let sent = json!({ "id": id, "year": 2025, "text": " Większe odstępy ", "species_id": species });
    let note = app.post(&path, &ola, sent.clone()).await;
    let kept = json!({ "id": id, "year": 2025, "text": "Większe odstępy", "species_id": species, "plant_id": null, "event_id": null, "pinned": false });
    assert_eq!(note, kept);
    assert_eq!(app.call(Method::POST, &path, &ola, sent).await, (StatusCode::OK, note.clone()));
    let later = app.post(&path, &ola, json!({ "year": 2026, "text": "Siać wcześniej", "event_id": event })).await;
    assert_eq!(app.get(&path, &ola).await, json!([later, note]));

    let status = async |body: Value| app.call(Method::POST, &path, &ola, body).await.0;
    assert_eq!(status(json!({ "year": 2026, "text": " " })).await, StatusCode::BAD_REQUEST);
    assert_eq!(status(json!({ "year": 26, "text": "x" })).await, StatusCode::BAD_REQUEST);
    let both = json!({ "year": 2026, "text": "x", "event_id": event, "species_id": species });
    assert_eq!(status(both).await, StatusCode::BAD_REQUEST);
    assert_eq!(status(json!({ "year": 2026, "text": "x", "event_id": species })).await, StatusCode::NOT_FOUND);

    // Pinning changes nothing else.
    let first = format!("{path}/{id}");
    let (_, pinned) = app.call(Method::PATCH, &first, &ola, json!({ "pinned": true })).await;
    assert_eq!(
        (&pinned["pinned"], &pinned["species_id"], &pinned["text"]),
        (&json!(true), &note["species_id"], &note["text"])
    );
    assert_eq!(app.call(Method::PATCH, &first, &ola, json!({ "pinned": false })).await.1, note);

    // It outlives its event.
    let one = format!("{path}/{}", later["id"].as_str().unwrap());
    let (_, changed) = app.call(Method::PATCH, &one, &ola, json!({ "text": "Siać w marcu" })).await;
    assert_eq!((&changed["text"], &changed["event_id"]), (&json!("Siać w marcu"), &json!(event)));
    app.call(Method::DELETE, &format!("{garden}/events/{event}"), &ola, Value::Null).await;
    let left = app.get(&path, &ola).await;
    assert_eq!((&left[0]["text"], &left[0]["event_id"]), (&json!("Siać w marcu"), &Value::Null));
    assert_eq!(app.call(Method::DELETE, &one, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&path, &ola).await, json!([note]));
}

#[sqlx::test]
async fn works_of_months(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, ..) = app.garden(&ola).await;
    let path = format!("{garden}/months");
    let call =
        async |method: Method, at: &str, body: Value| app.call(method, &format!("{path}/{at}"), &ola, body).await;
    let add = async |month: &str, work: &str, year: i32, yearly: bool| {
        call(Method::POST, &format!("{month}/works"), json!({ "work": work, "year": year, "yearly": yearly })).await
    };
    // The works a month has in a year, those done with a tick.
    let of = |month: &Value, year: i64| {
        let years = |v: &Value| v.as_array().unwrap().iter().map(|y| y.as_i64().unwrap()).collect::<Vec<_>>();
        let there = month["entries"].as_array().unwrap().iter().filter(|e| {
            e["from_year"].as_i64().unwrap() <= year
                && e["until_year"].as_i64().is_none_or(|last| year <= last)
                && !years(&e["skipped"]).contains(&year)
        });
        there
            .map(|e| {
                format!("{}{}", e["work"].as_str().unwrap(), if years(&e["done"]).contains(&year) { " ✓" } else { "" })
            })
            .collect::<Vec<_>>()
    };
    let id = |month: &Value, at: usize| month["entries"][at]["id"].as_str().unwrap().to_owned();
    assert_eq!(app.get(&path, &ola).await, json!([]));

    // Once: only in its year. Yearly: from its year on.
    assert_eq!(add("5", " Kup korę ", 2099, false).await.0, StatusCode::CREATED);
    let (_, may) = add("5", "Oprysk", 2098, true).await;
    assert_eq!((of(&may, 2097), of(&may, 2098)), (vec![], vec!["Oprysk".to_owned()]));
    assert_eq!((of(&may, 2099), of(&may, 2100)), (vec!["Kup korę".into(), "Oprysk".into()], vec!["Oprysk".into()]));
    assert_eq!((&may["works"], &may["done"]), (&json!(["Kup korę", "Oprysk"]), &json!([])));
    let (once, yearly) = (id(&may, 0), id(&may, 1));

    let tick = async |year: i32, id: &str, done: bool| {
        call(Method::PUT, "5/done", json!({ "year": year, "id": id, "done": done })).await
    };
    for year in [2098, 2099, 2099, 2101] {
        assert_eq!(tick(year, &yearly, true).await.0, StatusCode::OK);
    }
    assert_eq!(tick(2097, &yearly, true).await.0, StatusCode::NOT_FOUND);
    assert_eq!(tick(2098, &once, true).await.0, StatusCode::NOT_FOUND);
    // As older apps do it, by the text.
    let (_, may) = call(Method::PUT, "5/done", json!({ "year": 2099, "work": "Kup korę", "done": true })).await;
    assert_eq!(of(&may, 2099), ["Kup korę ✓", "Oprysk ✓"]);
    assert_eq!(may["done"][0], json!({ "year": 2099, "work": "Kup korę" }));
    let (_, may) = tick(2099, &once, false).await;
    assert_eq!(of(&may, 2099), ["Kup korę", "Oprysk ✓"]);

    // One year goes, and the others stay with their ticks.
    let delete =
        async |id: &str, query: &str| call(Method::DELETE, &format!("5/works/{id}?{query}"), Value::Null).await;
    let (status, may) = delete(&yearly, "years=one&year=2099").await;
    assert_eq!((status, of(&may, 2099)), (StatusCode::OK, vec!["Kup korę".into()]));
    assert_eq!(
        (of(&may, 2098), of(&may, 2100), of(&may, 2101)),
        (vec!["Oprysk ✓".into()], vec!["Oprysk".into()], vec!["Oprysk ✓".into()])
    );
    assert_eq!(delete(&yearly, "years=one&year=2099").await.0, StatusCode::NOT_FOUND);
    // It and all after it.
    let (_, may) = delete(&yearly, "years=following&year=2101").await;
    assert_eq!(
        (of(&may, 2098), of(&may, 2100), of(&may, 2101)),
        (vec!["Oprysk ✓".into()], vec!["Oprysk".into()], vec![])
    );
    // Nothing is left of what is deleted year by year.
    let (_, may) = delete(&once, "years=one&year=2099").await;
    assert_eq!(may["entries"].as_array().unwrap().len(), 1);
    let (_, may) = delete(&yearly, "years=following&year=2098").await;
    assert_eq!(may["entries"], json!([]));

    // Another text in all years, and once becomes yearly.
    let (_, may) = add("5", "Kora", 2099, false).await;
    let bark = id(&may, 0);
    tick(2099, &bark, true).await;
    let at = format!("5/works/{bark}");
    let (_, may) = call(Method::PATCH, &at, json!({ "work": "Ściółka", "yearly": true })).await;
    assert_eq!((of(&may, 2099), of(&may, 2105)), (vec!["Ściółka ✓".into()], vec!["Ściółka".into()]));
    assert_eq!(call(Method::PATCH, &at, json!({ "work": " " })).await.0, StatusCode::BAD_REQUEST);
    assert_eq!(delete(&bark, "years=one").await.0, StatusCode::BAD_REQUEST);
    assert_eq!(delete(&bark, "years=some&year=2099").await.0, StatusCode::BAD_REQUEST);
    assert_eq!(call(Method::PATCH, &format!("6/works/{bark}"), json!({})).await.0, StatusCode::NOT_FOUND);
    assert_eq!(delete(&bark, "years=all").await.1["entries"], json!([]));
    assert_eq!(app.get(&path, &ola).await, json!([]));

    for (month, work, year) in
        [("0", "x", 2099), ("13", "x", 2099), ("maj", "x", 2099), ("3", "", 2099), ("3", "x", 20990)]
    {
        assert_eq!(add(month, work, year, true).await.0, StatusCode::BAD_REQUEST, "{month} {work} {year}");
    }
    assert_eq!(add("3", &"x".repeat(201), 2099, true).await.0, StatusCode::BAD_REQUEST);
    let march = json!({ "work": "x", "year": 2099 });
    assert_eq!(app.call(Method::POST, &format!("{path}/3/works"), &jan, march).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.call(Method::GET, &path, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
}

#[sqlx::test]
async fn plants_of_a_mark(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let put = async |x: i32, count: Value| {
        let body = json!({ "area_id": area, "species_id": species, "x": x, "y": 1, "plant_count": count });
        app.call(Method::POST, &format!("{garden}/plants"), &ola, body).await
    };
    let (three, seven) = (put(1, json!(3)).await.1, put(2, json!(7)).await.1);
    assert_eq!((&three["plant_count"], &seven["plant_count"]), (&json!(3), &json!(7)));
    assert_eq!(put(3, Value::Null).await.1["plant_count"], Value::Null);
    for wrong in [0, 10_001] {
        assert_eq!(put(3, json!(wrong)).await.0, StatusCode::BAD_REQUEST);
    }
    let change = async |plant: &Value, body: Value| {
        app.call(Method::PATCH, &format!("{garden}/plants/{}", plant["id"].as_str().unwrap()), &ola, body).await.1
    };
    // Moving it doesn't change the number, and one mark doesn't change another.
    assert_eq!(change(&three, json!({ "x": 2.5 })).await["plant_count"], 3);
    assert_eq!(change(&three, json!({ "plant_count": 4 })).await["plant_count"], 4);
    let all = app.get(&format!("{garden}/plants"), &ola).await;
    assert_eq!(
        all.as_array().unwrap().iter().map(|p| p["plant_count"].clone()).collect::<Vec<_>>(),
        [json!(4), json!(7), Value::Null]
    );
    assert_eq!(change(&three, json!({ "plant_count": null })).await["plant_count"], Value::Null);
}

#[sqlx::test]
async fn plant_health(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let rose = id(&app.post(&at("plants"), &ola, plant.clone()).await);
    let refused = async |method, path: &str, body, expected, message: &str| {
        let (status, body) = app.call(method, &at(path), &ola, body).await;
        assert_eq!(status, expected, "{path}: {body}");
        assert!(body["message"].as_str().unwrap().contains(message), "{path}: {body}");
    };
    const BAD: StatusCode = StatusCode::BAD_REQUEST;

    // Products: one at hand, one expired, one used up.
    let soap =
        json!({ "name": " Szare mydło ", "purpose": "mszyce", "amount": 500, "unit": "g", "expires_on": "2099-01-01" });
    let soap = app.post(&at("products"), &ola, soap).await;
    assert_eq!((&soap["name"], &soap["amount"]), (&json!("Szare mydło"), &json!(500.0)));
    let soap = id(&soap);
    app.post(&at("products"), &ola, json!({ "name": "Stary", "expires_on": "2020-01-01" })).await;
    let spare = id(&app.post(&at("products"), &ola, json!({ "name": "Zużyty" })).await);
    app.call(Method::PATCH, &at(&format!("products/{spare}")), &ola, json!({ "used_up_on": "2026-01-01" })).await;
    let names = |v: &Value| v.as_array().unwrap().iter().map(|p| p["name"].clone()).collect::<Vec<_>>();
    assert_eq!(names(&app.get(&at("products?available=true"), &ola).await), [json!("Szare mydło")]);
    assert_eq!(names(&app.get(&at("products?available=false"), &ola).await), [json!("Stary"), json!("Zużyty")]);
    refused(Method::POST, "products", json!({ "name": "x", "amount": -1 }), BAD, "amount").await;

    // A problem without a diagnosis, which is then suspected, corrected and confirmed.
    let aphids = id(&app.post(&at("problems"), &ola, json!({ "name": "Mszyce", "kind": "pest" })).await);
    refused(Method::POST, "problems", json!({ "name": "mszyce", "kind": "pest" }), StatusCode::CONFLICT, "exists")
        .await;
    let seen =
        json!({ "plant_id": rose, "diagnosis": "undetermined", "noticed_on": "2026-05-10", "severity": "moderate" });
    let seen = app.post(&at("occurrences"), &ola, seen).await;
    assert_eq!((&seen["species_id"], &seen["problem_id"]), (&json!(species), &Value::Null));
    let occurrence = format!("occurrences/{}", id(&seen));
    refused(Method::PATCH, &occurrence, json!({ "problem_id": aphids }), BAD, "undetermined").await;
    refused(Method::PATCH, &occurrence, json!({ "diagnosis": "confirmed" }), BAD, "needs a problem_id").await;
    let confirmed = json!({ "problem_id": aphids, "diagnosis": "confirmed", "symptoms": "Zwinięte liście" });
    let (_, seen) = app.call(Method::PATCH, &at(&occurrence), &ola, confirmed).await;
    assert_eq!((&seen["problem_id"], &seen["severity"]), (&json!(aphids), &json!("moderate")));

    // Treatments and checks. A check can answer a reminder.
    let treatment = |body: Value| {
        let mut all = json!({ "occurrence_id": seen["id"], "done_on": "2026-05-11" });
        all.as_object_mut().unwrap().extend(body.as_object().unwrap().clone());
        all
    };
    refused(Method::POST, "treatments", treatment(json!({ "notes": "x" })), BAD, "method or a product_id").await;
    let sprayed =
        app.post(&at("treatments"), &ola, treatment(json!({ "product_id": soap, "dose": "20 g na 1 l" }))).await;
    app.post(&at("treatments"), &ola, treatment(json!({ "method": "Spłukanie wodą", "done_on": "2026-05-10" }))).await;
    let sprayed = format!("treatments/{}", id(&sprayed));
    refused(Method::PATCH, &sprayed, json!({ "product_id": null }), BAD, "method or a product_id").await;
    refused(Method::DELETE, &format!("products/{soap}"), Value::Null, StatusCode::CONFLICT, "used up").await;
    refused(Method::DELETE, &format!("problems/{aphids}"), Value::Null, StatusCode::CONFLICT, "history").await;
    let reminder = json!({ "kind": "other", "notes": "Kontrola", "due_on": "2026-05-18", "occurrence_id": seen["id"] });
    let reminder = app.post(&at("tasks"), &ola, reminder).await;
    assert_eq!(reminder["plant_id"], json!(rose));
    let check = |day: &str, result: &str| json!({ "occurrence_id": seen["id"], "checked_on": day, "result": result });
    refused(Method::POST, "checks", check("2026-05-18", "no_symptoms"), BAD, "`improved`").await;
    let mut first = check("2026-05-17", "improved");
    first["task_id"] = reminder["id"].clone();
    let first = app.post(&at("checks"), &ola, first).await;
    assert_eq!(app.get(&at("tasks"), &ola).await[0]["done_on"], json!("2026-05-17"));
    app.post(&at("checks"), &ola, check("2026-05-25", "resolved")).await;
    let seen = app.get(&at(&occurrence), &ola).await;
    assert_eq!(seen["resolved_on"], json!("2026-05-25"));
    assert_eq!(seen["treatments"][1]["dose"], json!("20 g na 1 l"));

    // Photos of the problem, of a check and of a label, which is not among the plants' photos.
    let file = turned_jpeg(40, 20);
    let day = ("taken_on", "2026-05-10");
    let send = async |field: &str, value: &Value| {
        let (status, photo) =
            app.send_photo(&garden, &ola, &[day, (field, value.as_str().unwrap())], Some(&file)).await;
        assert_eq!(status, StatusCode::CREATED, "{photo}");
        photo
    };
    let of_pest = send("occurrence_id", &seen["id"]).await;
    assert_eq!((&of_pest["plant_id"], &of_pest["species_id"]), (&json!(rose), &json!(species)));
    let at_check = send("check_id", &first["id"]).await;
    assert_eq!((&at_check["occurrence_id"], &at_check["plant_id"]), (&seen["id"], &json!(rose)));
    let label = send("product_id", &json!(spare)).await;
    assert_eq!(label["species_id"], Value::Null);
    let label = format!("photos/{}", id(&label));
    refused(Method::PATCH, &label, json!({ "plant_id": rose }), BAD, "label").await;
    let (status, _) =
        app.send_photo(&garden, &ola, &[day, ("plant_id", &rose), ("product_id", &spare)], Some(&file)).await;
    assert_eq!(status, BAD);
    let count = |v: Value| v.as_array().unwrap().len();
    assert_eq!(count(app.get(&at("photos"), &ola).await), 2);
    assert_eq!(count(app.get(&at(&format!("photos?product_id={spare}")), &ola).await), 1);
    // An older photo of the plant can be linked, and the link taken away.
    let plain = format!("photos/{}", id(&send("plant_id", &json!(rose)).await));
    let link = json!({ "occurrence_id": seen["id"], "notes": "Od spodu" });
    let (_, linked) = app.call(Method::PATCH, &at(&plain), &ola, link).await;
    assert_eq!((&linked["occurrence_id"], &linked["plant_id"]), (&seen["id"], &json!(rose)));
    let (_, cut) = app.call(Method::PATCH, &at(&plain), &ola, json!({ "occurrence_id": null })).await;
    assert_eq!((&cut["occurrence_id"], &cut["plant_id"]), (&Value::Null, &json!(rose)));

    // The history by plant, problem, product and season, and in the calendar.
    for (filter, found) in [
        (format!("plant_id={rose}&problem_id={aphids}"), 1),
        (format!("product_id={soap}"), 1),
        (format!("product_id={spare}"), 0),
        ("from=2026-01-01&to=2026-12-31&open=false".to_owned(), 1),
        ("from=2025-01-01&to=2025-12-31".to_owned(), 0),
        ("open=true".to_owned(), 0),
    ] {
        assert_eq!(count(app.get(&at(&format!("occurrences?{filter}")), &ola).await), found, "{filter}");
    }
    let calendar = "calendar?from=2026-05-01&to=2026-05-31";
    let events = app.get(&at(calendar), &ola).await["health"].clone();
    let kinds: Vec<_> = events.as_array().unwrap().iter().map(|e| e["kind"].as_str().unwrap()).collect();
    assert_eq!(kinds, ["noticed", "treatment", "treatment", "check", "check"]);
    assert_eq!((&events[2]["treatment"], &events[2]["problem"]), (&json!("Szare mydło"), &json!("Mszyce")));
    let link = app.call(Method::PUT, &at("public-link"), &ola, Value::Null).await.1;
    let public = format!("/v1/public/{}/{calendar}", link["public_token"].as_str().unwrap());
    let public = app.get(&public, "").await;
    assert_eq!((&public["health"], &public["tasks"][0]["occurrence_id"]), (&json!([]), &Value::Null));

    // Jan can't reach any of it, also through his own garden.
    for path in ["health", "products", "problems", "occurrences", "checks", "forecasts"] {
        assert_eq!(app.call(Method::GET, &at(path), &jan, Value::Null).await.0, StatusCode::NOT_FOUND, "{path}");
    }
    for path in [&occurrence, &sprayed, &format!("products/{soap}"), &format!("problems/{aphids}")] {
        let (status, _) = app.call(Method::DELETE, &format!("{jans}/{path}"), &jan, Value::Null).await;
        assert_eq!(status, StatusCode::NOT_FOUND, "{path}");
    }
    let (status, _) = app.call(Method::POST, &format!("{jans}/checks"), &jan, check("2026-05-18", "worse")).await;
    assert_eq!(status, BAD);

    // Without its plant, the history stays with the species. Deleting it leaves the photos.
    app.call(Method::DELETE, &at(&format!("plants/{rose}")), &ola, Value::Null).await;
    let left = app.get(&at("health"), &ola).await;
    assert_eq!((&left["occurrences"][0]["plant_id"], left["photos"].as_array().unwrap().len()), (&Value::Null, 3));
    refused(Method::DELETE, &format!("species/{species}"), Value::Null, StatusCode::CONFLICT, "").await;
    for path in [&occurrence, &format!("products/{spare}")] {
        let (status, body) = app.call(Method::DELETE, &at(path), &ola, Value::Null).await;
        assert_eq!(status, StatusCode::NO_CONTENT, "{path}: {body}");
    }
    assert_eq!(app.photo_files(), 6);
    assert_eq!(app.call(Method::DELETE, &garden, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
}

#[sqlx::test]
async fn homemade_products_and_their_use(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let at = |path: &str| format!("{garden}/{path}");
    let refused = async |path: &str, body: Value, message: &str| {
        let (status, body) = app.call(Method::POST, &at(path), &ola, body).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{path}: {body}");
        assert!(body["message"].as_str().unwrap().contains(message), "{path}: {body}");
    };
    let brew = json!({ "name": "Gnojówka z pokrzywy", "category": "fertilizer", "homemade": true, "amount": 2, "unit": "l",
        "ingredients": "1 kg pokrzywy, 10 l wody", "recipe": "Zalać i mieszać co dzień.", "preparation_time": "2 tygodnie" });
    let brew = app.post(&at("products"), &ola, brew).await;
    assert_eq!((&brew["homemade"], &brew["batches"]), (&json!(true), &json!([])));
    let bought = app.post(&at("products"), &ola, json!({ "name": "Kupiony", "opened_on": "2026-05-01" })).await;
    assert_eq!((&bought["category"], &bought["opened_on"]), (&json!("protection"), &json!("2026-05-01")));

    // What was left counts, but only while it is still there.
    let batch = |amount: f64, on: &str| json!({ "product_id": brew["id"], "made_on": on, "amount": amount, "unit": "l", "expires_on": "2099-01-01" });
    refused("product-batches", json!({ "product_id": bought["id"], "made_on": "2026-05-01" }), "homemade").await;
    app.post(&at("product-batches"), &ola, batch(10.0, "2026-05-01")).await;
    let shown = async || app.get(&at("health"), &ola).await["products"][0].clone();
    assert_eq!(shown().await["amount"], json!(12.0));
    let path = format!("products/{}", brew["id"].as_str().unwrap());
    let (_, used) = app.call(Method::PATCH, &at(&path), &ola, json!({ "used_up_on": "2026-06-01" })).await;
    assert_eq!((&used["recipe"], used["batches"].as_array().unwrap().len()), (&brew["recipe"], 1));
    let second = app.post(&at("product-batches"), &ola, batch(8.0, "2026-07-01")).await;
    let product = shown().await;
    assert_eq!((&product["amount"], &product["used_up_on"]), (&json!(8.0), &Value::Null));
    assert_eq!(product["batches"][1]["made_on"], json!("2026-07-01"));
    let second = format!("product-batches/{}", second["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &at(&second), &ola, Value::Null).await.0, StatusCode::NO_CONTENT);

    // Used without any problem: on a plant, in a section, or in the whole garden.
    let plant = app.post(&at("plants"), &ola, json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 })).await;
    let section = app.post(&at("sections"), &ola, json!({ "number": 1, "name": "Warzywnik" })).await;
    let done = |more: Value| {
        let mut all = json!({ "done_on": "2026-05-20" });
        all.as_object_mut().unwrap().extend(more.as_object().unwrap().clone());
        all
    };
    refused("treatments", done(json!({ "method": "Podlanie" })), "occurrence_id or a product_id").await;
    let both = json!({ "product_id": brew["id"], "plant_id": plant["id"], "section_id": section["id"] });
    refused("treatments", done(both), "section_id").await;
    let on_plant =
        app.post(&at("treatments"), &ola, done(json!({ "product_id": brew["id"], "plant_id": plant["id"] }))).await;
    assert_eq!((&on_plant["species_id"], &on_plant["occurrence_id"]), (&json!(species), &Value::Null));
    let in_section = done(json!({ "product_id": brew["id"], "section_id": section["id"], "effect": "helped" }));
    assert_eq!(app.post(&at("treatments"), &ola, in_section).await["effect"], json!("helped"));
    app.post(&at("treatments"), &ola, done(json!({ "product_id": brew["id"] }))).await;
    let health = app.get(&at("health"), &ola).await;
    assert_eq!((health["uses"].as_array().unwrap().len(), &health["occurrences"]), (3, &json!([])));
    let events = app.get(&at("calendar?from=2026-05-01&to=2026-05-31"), &ola).await["health"].clone();
    assert_eq!((&events[0]["treatment"], &events[0]["problem"]), (&json!("Gnojówka z pokrzywy"), &Value::Null));
    assert_eq!((&events[1]["section_id"], &events[2]["species_id"]), (&section["id"], &Value::Null));
    assert_eq!(app.call(Method::DELETE, &at(&path), &ola, Value::Null).await.0, StatusCode::CONFLICT);
    assert_eq!(app.call(Method::DELETE, &garden, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
}

#[sqlx::test]
async fn problems_of_a_section_and_without_a_day(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let at = |path: &str| format!("{garden}/{path}");
    let section = app.post(&at("sections"), &ola, json!({ "number": 1 })).await;
    let plant = app.post(&at("plants"), &ola, json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 })).await;
    let seen = |more: Value| {
        let mut all = json!({ "section_id": section["id"], "diagnosis": "undetermined" });
        all.as_object_mut().unwrap().extend(more.as_object().unwrap().clone());
        all
    };
    for (body, message) in [
        (seen(json!({ "plant_id": plant["id"] })), "plant_id or a section_id"),
        (seen(json!({ "noticed_on": "2025-05-01", "noticed_year": 2025 })), "or else"),
        (seen(json!({ "noticed_month": 5 })), "needs a noticed_year"),
        (seen(json!({ "noticed_month": 13, "noticed_year": 2025 })), "from 1 to 12"),
    ] {
        let (status, body) = app.call(Method::POST, &at("occurrences"), &ola, body).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{body}");
        assert!(body["message"].as_str().unwrap().contains(message), "{body}");
    }
    app.post(&at("occurrences"), &ola, seen(json!({ "noticed_on": "2025-03-01" }))).await;
    app.post(&at("occurrences"), &ola, seen(json!({ "noticed_year": 2025, "noticed_month": 5, "status": "watched" })))
        .await;
    app.post(&at("occurrences"), &ola, seen(json!({ "noticed_year": 2025 }))).await;
    let unknown = app.post(&at("occurrences"), &ola, seen(json!({}))).await;
    assert_eq!(
        (&unknown["species_id"], &unknown["noticed_on"], &unknown["status"]),
        (&Value::Null, &Value::Null, &json!("active"))
    );
    let months = |v: Value| {
        v.as_array()
            .unwrap()
            .iter()
            .map(|o| (o["noticed_year"].clone(), o["noticed_month"].clone()))
            .collect::<Vec<_>>()
    };
    let (no, year) = (Value::Null, json!(2025));
    let all = months(app.get(&at("occurrences"), &ola).await);
    assert_eq!(
        all,
        [(no.clone(), no.clone()), (year.clone(), no.clone()), (no.clone(), no.clone()), (year.clone(), json!(5))]
    );
    assert_eq!(months(app.get(&at("occurrences?from=2025-04-01&to=2025-12-31"), &ola).await), [(year, json!(5))]);

    // The status is the user's, and follows the checks.
    let path = format!("occurrences/{}", unknown["id"].as_str().unwrap());
    let change = async |body: Value| {
        let (status, body) = app.call(Method::PATCH, &at(&path), &ola, body).await;
        assert_eq!(status, StatusCode::OK, "{body}");
        body
    };
    let status = async || app.get(&at(&path), &ola).await["status"].clone();
    let check = async |day: &str, result: &str| {
        let body = json!({ "occurrence_id": unknown["id"], "checked_on": day, "result": result });
        format!("checks/{}", app.post(&at("checks"), &ola, body).await["id"].as_str().unwrap())
    };
    change(json!({ "status": "watched" })).await;
    check("2026-05-01", "improved").await;
    assert_eq!(status().await, json!("watched"));
    let last = check("2026-05-20", "resolved").await;
    assert_eq!(app.get(&at(&path), &ola).await["resolved_on"], json!("2026-05-20"));
    // An older one says nothing about today.
    check("2026-05-10", "worse").await;
    assert_eq!(status().await, json!("resolved"));
    assert_eq!(app.get(&at("occurrences?open=true"), &ola).await.as_array().unwrap().len(), 3);
    app.call(Method::DELETE, &at(&last), &ola, Value::Null).await;
    assert_eq!(status().await, json!("active"));
    let ended = change(json!({ "status": "resolved" })).await;
    assert_eq!((&ended["status"], &ended["resolved_on"]), (&json!("resolved"), &Value::Null));

    // Its photos are of the section. It can turn out to be about one plant, seen on a day that is known after all.
    let file = turned_jpeg(40, 20);
    let form = [("taken_on", "2026-05-10"), ("occurrence_id", unknown["id"].as_str().unwrap())];
    let (sent, photo) = app.send_photo(&garden, &ola, &form, Some(&file)).await;
    assert_eq!((sent, &photo["section_id"], &photo["species_id"]), (StatusCode::CREATED, &section["id"], &Value::Null));
    let moved = change(json!({ "plant_id": plant["id"], "noticed_on": "2026-04-30" })).await;
    assert_eq!((&moved["section_id"], &moved["species_id"]), (&Value::Null, &json!(species)));
    assert_eq!(app.get(&at("photos?all=true"), &ola).await[0]["plant_id"], plant["id"]);
    let back = change(json!({ "section_id": section["id"], "noticed_year": 2024 })).await;
    assert_eq!(
        (&back["plant_id"], &back["noticed_on"], &back["noticed_year"]),
        (&Value::Null, &Value::Null, &json!(2024))
    );
    // The history outlives the section.
    let section = format!("sections/{}", section["id"].as_str().unwrap());
    assert_eq!(app.call(Method::DELETE, &at(&section), &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&at("occurrences"), &ola).await.as_array().unwrap().len(), 4);
}

#[sqlx::test]
async fn shopping_list(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, ..) = app.garden(&ola).await;
    let list = format!("{garden}/shopping-items");
    let soil = json!({ "name": " Ziemia ", "kind": "accessory", "amount": 2.5, "unit": "worki", "notes": "Kwaśna" });
    let soil = app.post(&list, &ola, soil).await;
    assert_eq!((&soil["name"], &soil["amount"], &soil["bought_on"]), (&json!("Ziemia"), &json!(2.5), &Value::Null));
    app.post(&list, &ola, json!({ "name": "Lawenda", "kind": "plant" })).await;
    let (status, _) = app.call(Method::POST, &list, &ola, json!({ "name": "x", "kind": "plant", "amount": -1 })).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    let item = format!("{list}/{}", soil["id"].as_str().unwrap());
    let names =
        async || app.get(&list, &ola).await.as_array().unwrap().iter().map(|i| i["name"].clone()).collect::<Vec<_>>();
    app.call(Method::PATCH, &item, &ola, json!({ "bought_on": "2026-05-01" })).await;
    assert_eq!(names().await, ["Lawenda", "Ziemia"]);
    let (_, again) = app.call(Method::PATCH, &item, &ola, json!({ "bought_on": null, "amount": 1 })).await;
    assert_eq!((&again["bought_on"], &again["amount"], &again["notes"]), (&Value::Null, &json!(1.0), &json!("Kwaśna")));
    assert_eq!(names().await, ["Ziemia", "Lawenda"]);
    assert_eq!(app.call(Method::GET, &list, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.call(Method::DELETE, &item, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(names().await, ["Lawenda"]);
}

/// What the issue asked for: an agent adds an icon, gives it to a plant, and a new name of the plant leaves it as it is.
#[sqlx::test]
async fn icons(db: PgPool) {
    let app = TestApp::new(db.clone());
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, _, species) = app.garden(&ola).await;
    let (jans, _, jans_species) = app.garden(&jan).await;
    let key = app.get("/v1/me/agent-key", &ola).await["key"].as_str().unwrap().to_owned();
    let icons = format!("{garden}/icons");
    let empty = app.get(&icons, &ola).await;
    assert_eq!(empty["icons"], json!([]));

    let svg = |color: &str| {
        format!(
            r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8"><circle cx="4" cy="4" r="3" fill="{color}"/></svg>"#
        )
    };
    let artichoke =
        json!({ "name": "Karczoch żółty", "kind": "vegetable", "keywords": ["artichoke"], "svg": svg("green") });
    let (status, icon) = app.call(Method::POST, &icons, &key, artichoke.clone()).await;
    assert_eq!(status, StatusCode::CREATED, "{icon}");
    assert_eq!((&icon["key"], &icon["own"]), (&json!("own-karczoch-zolty"), &json!(true)));
    // The same picture is not added twice, also as a PNG.
    let (status, same) = app.call(Method::POST, &icons, &key, artichoke).await;
    assert_eq!((status, &same), (StatusCode::OK, &icon));
    let image = format!("{icons}/own-karczoch-zolty/image");
    let png = app.file(&image, &ola).await;
    let sent = json!({ "name": "Inna", "kind": "herb", "png": base64::engine::general_purpose::STANDARD.encode(&png) });
    assert_eq!(app.call(Method::POST, &icons, &ola, sent).await, (StatusCode::OK, icon.clone()));
    // Another picture under the same name has a key of its own.
    let other = app.post(&icons, &ola, json!({ "name": "Karczoch żółty", "kind": "herb", "svg": svg("red") })).await;
    assert_eq!(other["key"], "own-karczoch-zolty-2");

    // Seen before it is added.
    let preview = format!("{icons}/preview");
    assert_eq!(app.call(Method::POST, &preview, &ola, json!({ "svg": svg("pink") })).await.0, StatusCode::OK);
    for body in [json!({}), json!({ "svg": "<svg xmlns='http://www.w3.org/2000/svg'><script/></svg>" })] {
        assert_eq!(app.call(Method::POST, &preview, &ola, body).await.0, StatusCode::BAD_REQUEST);
    }
    assert_eq!(app.call(Method::POST, &preview, &jan, json!({ "svg": svg("pink") })).await.0, StatusCode::NOT_FOUND);

    // Found by any of its names; the version is that of all icons.
    let all = app.get(&icons, &ola).await;
    assert_ne!(all["version"], empty["version"]);
    for (query, count) in [("q=zolty%20KARCZ", 2), ("q=artich", 1), ("q=karczoch&kind=herb", 1), ("q=rose", 0)] {
        let found = app.get(&format!("{icons}?{query}"), &ola).await;
        assert_eq!((found["icons"].as_array().unwrap().len(), &found["version"]), (count, &all["version"]), "{query}");
    }

    let one = format!("{garden}/species/{species}");
    let (status, given) = app.call(Method::PATCH, &one, &key, json!({ "icon_key": icon["key"] })).await;
    assert_eq!((status, &given["icon_key"]), (StatusCode::OK, &icon["key"]));
    let (_, renamed) = app.call(Method::PATCH, &one, &ola, json!({ "name": "Coś innego", "kind": "tree" })).await;
    assert_eq!((&renamed["icon_key"], &renamed["emoji"]), (&icon["key"], &given["emoji"]));
    let new = json!({ "name": "Karczoch", "emoji": "🥬", "kind": "vegetable", "icon_key": icon["key"] });
    assert_eq!(app.post(&format!("{garden}/species"), &ola, new.clone()).await["icon_key"], icon["key"]);
    // Another picture under the same key reaches all that have it.
    let (_, changed) = app
        .call(
            Method::PATCH,
            &format!("{icons}/own-karczoch-zolty"),
            &key,
            json!({ "name": "Karczoch", "svg": svg("blue") }),
        )
        .await;
    assert_eq!(
        (&changed["key"], &changed["name"], &changed["keywords"]),
        (&icon["key"], &json!("Karczoch"), &icon["keywords"])
    );
    assert_ne!(changed["hash"], icon["hash"]);

    // Of this garden only.
    assert_eq!(app.get(&format!("{jans}/icons"), &jan).await["icons"], json!([]));
    for (method, path, body) in [
        (Method::GET, image.clone(), Value::Null),
        (Method::GET, format!("{jans}/icons/own-karczoch-zolty/image"), Value::Null),
        (Method::DELETE, format!("{jans}/icons/own-karczoch-zolty"), Value::Null),
        (Method::PATCH, format!("{jans}/species/{jans_species}"), json!({ "icon_key": icon["key"] })),
        (Method::POST, format!("{jans}/species"), new),
    ] {
        assert_eq!(app.call(method, &path, &jan, body).await.0, StatusCode::NOT_FOUND, "{path}");
    }
    // A shared one is seen by all and changed by none.
    sqlx::query("INSERT INTO icons (id, key, name, kind, hash, picture) VALUES (gen_random_uuid(), 'mieta', 'Mięta', 'herb', 'x', '')")
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(app.get(&format!("{jans}/icons"), &jan).await["icons"][0]["own"], false);
    assert_eq!(
        app.call(Method::DELETE, &format!("{jans}/icons/mieta"), &jan, Value::Null).await.0,
        StatusCode::NOT_FOUND
    );

    for (body, message) in [
        (json!({ "name": "x", "kind": "herb" }), "either svg or png"),
        (json!({ "name": "x", "kind": "herb", "png": "?" }), "base64"),
        (json!({ "name": " ", "kind": "herb", "svg": svg("red") }), "name must not"),
        (
            json!({ "name": "x", "kind": "herb", "svg": "<svg xmlns='http://www.w3.org/2000/svg'><script/></svg>" }),
            "<script>",
        ),
    ] {
        let (status, error) = app.call(Method::POST, &icons, &ola, body).await;
        assert_eq!(status, StatusCode::BAD_REQUEST);
        assert!(error["message"].as_str().unwrap().contains(message), "{error}");
    }

    // Without its icon a species has its emoji.
    assert_eq!(
        app.call(Method::DELETE, &format!("{icons}/own-karczoch-zolty"), &key, Value::Null).await.0,
        StatusCode::NO_CONTENT
    );
    let left = app.get(&format!("{garden}/species"), &ola).await;
    assert!(left.as_array().unwrap().iter().all(|s| s["icon_key"].is_null()));
}

#[sqlx::test]
async fn favourites_and_tags(db: PgPool) {
    let app = TestApp::new(db);
    let [ola, jan, ewa] =
        [app.user("ola@example.com").await, app.user("jan@example.com").await, app.user("ewa@example.com").await];
    let (garden, area, species) = app.garden(&ola).await;
    app.post(&format!("{garden}/members"), &ola, json!({ "email": "jan@example.com" })).await;
    let at = |path: &str| format!("{garden}/{path}");
    let put = async |path: &str, who: &str, body: Value| app.call(Method::PUT, &at(path), who, body).await;
    let plant = app.post(&at("plants"), &ola, json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 })).await;

    // A star is of one user only.
    let star = |on: bool| json!({ "kind": "species", "id": species, "favourite": on });
    for on in [true, true] {
        assert_eq!(put("favourites", &ola, star(on)).await.0, StatusCode::NO_CONTENT);
    }
    assert_eq!(app.get(&at("favourites"), &ola).await, json!([{ "kind": "species", "id": species }]));
    assert_eq!(app.get(&at("favourites"), &jan).await, json!([]));
    assert_eq!(put("favourites", &ola, star(false)).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&at("favourites"), &ola).await, json!([]));
    assert!(app.get(&garden, &ola).await["species"].as_array().unwrap().iter().any(|s| s["id"] == json!(species)));
    let wrong = json!({ "kind": "plant", "id": plant["id"], "favourite": true });
    assert_eq!(put("favourites", &ola, wrong).await.0, StatusCode::BAD_REQUEST);
    let unknown = json!({ "kind": "photo", "id": species, "favourite": true });
    assert_eq!(put("favourites", &ola, unknown).await.0, StatusCode::NOT_FOUND);

    // Tags are of the garden; upper and lower case are the same.
    let tagged = |kind: &str, id: &Value, tags: &[&str]| json!({ "kind": kind, "id": id, "tags": tags });
    let species = json!(species);
    let (status, _) = put("tagged", &ola, tagged("species", &species, &["Obserwować", " do przycięcia "])).await;
    assert_eq!(status, StatusCode::OK);
    let (_, all) = put("tagged", &jan, tagged("plant", &plant["id"], &["obserwować", "obserwować"])).await;
    let names = |all: &Value| all.as_array().unwrap().iter().map(|t| t["name"].clone()).collect::<Vec<_>>();
    assert_eq!(names(&all), ["do przycięcia", "Obserwować"]);
    assert_eq!(all[1]["on"].as_array().unwrap().len(), 2);
    let (_, all) = put("tagged", &ola, tagged("species", &species, &["Obserwować"])).await;
    assert_eq!(all[0]["on"], json!([]));
    for (body, status) in [
        (tagged("species", &species, &[" "]), StatusCode::BAD_REQUEST),
        (tagged("photo", &species, &["x"]), StatusCode::NOT_FOUND),
        (tagged("bed", &species, &["x"]), StatusCode::BAD_REQUEST),
    ] {
        assert_eq!(put("tagged", &ola, body).await.0, status);
    }

    let tag = at(&format!("tags/{}", all[1]["id"].as_str().unwrap()));
    let rename = async |name: &str| app.call(Method::PATCH, &tag, &ola, json!({ "name": name })).await.0;
    assert_eq!(rename("Do przycięcia").await, StatusCode::CONFLICT);
    assert_eq!(rename("pilnować").await, StatusCode::NO_CONTENT);
    let all = app.get(&at("tags"), &jan).await;
    assert_eq!(
        (names(&all).len(), &all[1]["name"], all[1]["on"].as_array().unwrap().len()),
        (2, &json!("pilnować"), 2)
    );

    // Back from the trash, a plant has its tags again.
    let mark = plant["id"].as_str().unwrap();
    app.call(Method::DELETE, &at(&format!("plants/{mark}")), &ola, Value::Null).await;
    app.call(Method::POST, &at(&format!("trash/{mark}/restore")), &ola, Value::Null).await;
    assert_eq!(app.get(&at("tags"), &ola).await[1]["on"].as_array().unwrap().len(), 2);

    assert_eq!(app.call(Method::DELETE, &tag, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(names(&app.get(&at("tags"), &ola).await), ["do przycięcia"]);
    assert_eq!(app.get(&garden, &ola).await["plants"].as_array().unwrap().len(), 1);
    for path in ["tags", "favourites"] {
        assert_eq!(app.call(Method::GET, &at(path), &ewa, Value::Null).await.0, StatusCode::NOT_FOUND);
    }
    assert_eq!(put("tagged", &ewa, tagged("species", &species, &["x"])).await.0, StatusCode::NOT_FOUND);
    assert_eq!(
        put("favourites", &ewa, json!({ "kind": "species", "id": species, "favourite": true })).await.0,
        StatusCode::NOT_FOUND
    );
}

#[sqlx::test]
async fn problems_expected_back(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let (rose, other) =
        (id(&app.post(&at("plants"), &ola, plant.clone()).await), id(&app.post(&at("plants"), &ola, plant).await));
    let aphids = id(&app.post(&at("problems"), &ola, json!({ "name": "Mszyce", "kind": "pest" })).await);
    let mildew = id(&app.post(&at("problems"), &ola, json!({ "name": "Mączniak", "kind": "disease" })).await);

    // Noticed about two years and one year before a day three months from now.
    let expected = chrono::Utc::now().date_naive() + chrono::Days::new(90);
    let years_before = |n: u32, days: u64| expected - chrono::Months::new(12 * n) + chrono::Days::new(days);
    let seen = async |plant: &str, problem: &str, day: chrono::NaiveDate, diagnosis: &str| {
        let body = json!({ "plant_id": plant, "problem_id": problem, "noticed_on": day, "diagnosis": diagnosis });
        app.post(&at("occurrences"), &ola, body).await
    };
    seen(&rose, &aphids, years_before(2, 4), "confirmed").await;
    let last = seen(&rose, &aphids, years_before(1, 0), "confirmed").await;
    seen(&rose, &mildew, years_before(2, 0), "confirmed").await;
    seen(&rose, &mildew, years_before(1, 0), "suspected").await;
    seen(&other, &mildew, years_before(1, 0), "confirmed").await;

    let forecasts = app.get(&at("forecasts"), &ola).await;
    assert_eq!(forecasts.as_array().unwrap().len(), 1, "{forecasts}");
    let forecast = &forecasts[0];
    assert_eq!((&forecast["plant_id"], &forecast["problem_id"]), (&json!(rose), &json!(aphids)));
    assert_eq!(forecast["based_on"][1]["occurrence_id"], last["id"]);
    let days = |field: &str| forecast[field].as_str().unwrap().parse::<chrono::NaiveDate>().unwrap();
    assert_eq!((days("expected_on") - days("check_on")).num_days(), 14);

    // Accepted for another day: one reminder, and it isn't proposed again.
    let day = days("check_on") + chrono::Days::new(1);
    let accept =
        json!({ "plant_id": rose, "problem_id": aphids, "season": forecast["season"], "check_on": day.to_string() });
    let task = app.post(&at("forecasts/accept"), &ola, accept.clone()).await;
    assert_eq!((&task["due_on"], &task["problem_id"]), (&json!(day.to_string()), &json!(aphids)));
    assert_eq!(app.call(Method::POST, &at("forecasts/accept"), &ola, accept).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.get(&at("forecasts"), &ola).await, json!([]));
    assert_eq!(app.get(&at("tasks"), &ola).await.as_array().unwrap().len(), 1);

    assert_eq!(app.get(&at("health"), &ola).await["reminders"][0]["id"], task["id"]);

    // The check found nothing.
    let check = json!({ "plant_id": rose, "problem_id": aphids, "checked_on": day.to_string(), "result": "no_symptoms",
        "task_id": task["id"] });
    app.post(&at("checks"), &ola, check).await;
    assert_eq!(app.get(&at(&format!("checks?plant_id={rose}")), &ola).await[0]["result"], json!("no_symptoms"));
    assert_eq!(app.get(&at("tasks?open=true"), &ola).await, json!([]));

    // Once the second mildew is confirmed, that one is proposed; it can be rejected.
    let suspected = app.get(&at("occurrences?diagnosis=suspected"), &ola).await;
    let path = at(&format!("occurrences/{}", id(&suspected[0])));
    app.call(Method::PATCH, &path, &ola, json!({ "diagnosis": "confirmed" })).await;
    let forecast = app.get(&at("health"), &ola).await["forecasts"][0].clone();
    assert_eq!(forecast["problem_id"], json!(mildew));
    let reject = json!({ "plant_id": rose, "problem_id": mildew, "season": forecast["season"] });
    let (status, _) = app.call(Method::POST, &at("forecasts/reject"), &ola, reject).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&at("forecasts"), &ola).await, json!([]));
}

#[sqlx::test]
async fn archive(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let count = |v: &Value| v.as_array().unwrap().len();
    let patch = async |path: String, body: Value| app.call(Method::PATCH, &path, &ola, body).await;
    let plant = json!({ "area_id": area, "species_id": species, "x": 9, "y": 4, "planted_on": "2026-04-01" });
    let rose = id(&app.post(&at("plants"), &ola, plant.clone()).await);
    let other = id(&app.post(&at("plants"), &ola, plant.clone()).await);
    let (rose_path, other_path) = (at(&format!("plants/{rose}")), at(&format!("plants/{other}")));
    let species_path = at(&format!("species/{species}"));
    for body in [
        json!({ "kind": "pruning", "plant_id": rose, "due_on": "2026-03-01", "done_on": "2026-03-02" }),
        json!({ "kind": "pruning", "plant_id": rose, "due_on": "2027-03-01" }),
        json!({ "kind": "watering", "species_id": species, "due_on": "2027-03-01" }),
    ] {
        app.post(&at("tasks"), &ola, body).await;
    }
    let seen =
        json!({ "plant_id": rose, "noticed_on": "2026-06-01", "symptoms": "plamy", "diagnosis": "undetermined" });
    app.post(&at("occurrences"), &ola, seen).await;

    // One plant leaves the plan, with its history; the other one stays.
    let (status, archived) = patch(rose_path.clone(), json!({ "archived": true })).await;
    assert!(status == StatusCode::OK && archived["archived_at"].is_string(), "{archived}");
    let (_, again) = patch(rose_path.clone(), json!({ "archived": true, "notes": "przemarzła" })).await;
    assert_eq!((&again["archived_at"], &again["notes"]), (&archived["archived_at"], &json!("przemarzła")));
    let plan = app.get(&garden, &ola).await;
    assert_eq!((count(&plan["plants"]), &plan["archived_plants"][0]["id"]), (1, &json!(rose)));
    assert_eq!(app.get("/v1/gardens", &ola).await[0]["plants"], json!(1));
    assert_eq!(app.get(&at("plants"), &ola).await[0]["id"], json!(other));
    assert_eq!(app.get(&at("plants?archived=true"), &ola).await[0]["id"], json!(rose));
    assert_eq!(count(&app.get(&at(&format!("tasks?plant_id={rose}")), &ola).await), 1, "only the work done");
    assert_eq!(count(&app.get(&at("tasks?open=true"), &ola).await), 1);
    assert_eq!(count(&app.get(&at(&format!("occurrences?plant_id={rose}")), &ola).await), 1);
    let days = app.get(&at("calendar?from=2026-03-01&to=2026-04-30"), &ola).await;
    assert_eq!((count(&days["tasks"]), count(&days["plantings"][0]["plant_ids"])), (1, 2));

    // The species follows once none of its plants are on the plan.
    assert_eq!(patch(species_path.clone(), json!({ "archived": true })).await.0, StatusCode::CONFLICT);
    let update = json!({ "update": [{ "id": other, "archived": true }] });
    let (status, body) = app.call(Method::POST, &at("plants/batch"), &ola, update).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    let (status, kept) = patch(species_path.clone(), json!({ "archived": true })).await;
    assert!(status == StatusCode::OK && kept["archived_at"].is_string(), "{kept}");
    assert_eq!(app.get(&at("tasks?open=true"), &ola).await, json!([]));
    assert_eq!(app.call(Method::DELETE, &species_path, &ola, Value::Null).await.0, StatusCode::CONFLICT);

    // The public link shows nothing of the archive.
    let (_, link) = app.call(Method::PUT, &at("public-link"), &ola, Value::Null).await;
    let public = format!("/v1/public/{}", link["public_token"].as_str().unwrap());
    let shown = app.get(&public, "").await;
    assert!(!shown.to_string().contains(&species) && !shown.to_string().contains(&rose), "{shown}");
    let days = app.get(&format!("{public}/calendar?from=2026-03-01&to=2026-04-30"), "").await;
    assert!(!days.to_string().contains(&species) && !days.to_string().contains(&rose), "{days}");

    // The area can get smaller, but not go with the archived plants' place. A plant comes back inside it.
    let area_path = at(&format!("areas/{area}"));
    let (status, _) = patch(area_path.clone(), json!({ "width": 5, "height": 3 })).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(app.call(Method::DELETE, &area_path, &ola, Value::Null).await.0, StatusCode::CONFLICT);
    let (status, back) = patch(rose_path.clone(), json!({ "archived": false })).await;
    assert_eq!(status, StatusCode::OK, "{back}");
    assert_eq!((&back["x"], &back["y"], &back["archived_at"]), (&json!(5.0), &json!(3.0), &Value::Null));
    let plan = app.get(&garden, &ola).await;
    let back = plan["species"].as_array().unwrap().iter().find(|s| s["id"] == json!(species)).unwrap();
    assert_eq!((&back["archived_at"], count(&plan["archived_plants"])), (&Value::Null, 1));
    assert_eq!(count(&app.get(&at("tasks?open=true"), &ola).await), 2);

    // An archived plant can be deleted for good; a new plant brings its species back.
    assert_eq!(app.call(Method::DELETE, &other_path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    patch(rose_path, json!({ "archived": true })).await;
    patch(species_path, json!({ "archived": true })).await;
    let mut plant = plant;
    (plant["x"], plant["y"]) = (json!(1), json!(1));
    app.post(&at("plants"), &ola, plant).await;
    let kept = app.get(&at("species"), &ola).await;
    assert!(kept.as_array().unwrap().iter().all(|s| s["archived_at"].is_null()), "{kept}");
}

#[sqlx::test]
async fn weather_of_past_days(db: PgPool) {
    // Stands in for the weather service: frost only on the first day of a month, and it doesn't know about snow.
    let asked = Arc::new(Mutex::new(Vec::new()));
    let log = asked.clone();
    let service = Router::new().route(
        "/v1/archive",
        axum::routing::get(
            move |axum::extract::Query(q): axum::extract::Query<std::collections::HashMap<String, String>>| async move {
                assert_eq!((q["latitude"].as_str(), q["timezone"].as_str()), ("52.08", "Europe/Warsaw"));
                log.lock().unwrap().push(format!("{} {}", q["start_date"], q["end_date"]));
                let (from, to): (NaiveDate, NaiveDate) =
                    (q["start_date"].parse().unwrap(), q["end_date"].parse().unwrap());
                let days: Vec<NaiveDate> = from.iter_days().take_while(|d| *d <= to).collect();
                let low = |d: &NaiveDate| if d.to_string().ends_with("-01") { -2.5 } else { 1.0 };
                Json(json!({ "daily": {
                    "time": days,
                    "temperature_2m_min": days.iter().map(low).collect::<Vec<_>>(),
                    "temperature_2m_max": vec![6.0; days.len()],
                    "precipitation_sum": vec![0.0; days.len()],
                    "snow_depth_max": vec![Value::Null; days.len()],
                } }))
            },
        ),
    );
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(listener, service).await.unwrap() });
    let app = TestApp::with(db.clone(), None, &url);
    let token = app.user("ola@example.com").await;
    let (garden, ..) = app.garden(&token).await;
    let weather = format!("{garden}/weather?from=2025-01-01&to=2025-01-03");

    // Nobody said where the garden is.
    assert_eq!(app.get(&weather, &token).await["days"], json!([]));
    let place =
        json!({ "place": "Piaseczno", "latitude": 52.0814, "longitude": 21.02397, "time_zone": "Europe/Warsaw" });
    app.call(Method::PATCH, &garden, &token, json!({ "location": place })).await;
    let found = app.get(&weather, &token).await;
    assert_eq!(found["days"].as_array().unwrap().len(), 3);
    assert_eq!(
        found["days"][0],
        json!({ "day": "2025-01-01", "temp_min": -2.5, "temp_max": 6.0, "precipitation": 0.0, "snow_depth": null })
    );
    // What is known isn't asked for again, also when the service is down.
    app.get(&format!("{garden}/weather?from=2025-01-02&to=2025-01-05"), &token).await;
    assert_eq!(*asked.lock().unwrap(), ["2025-01-01 2025-01-03", "2025-01-04 2025-01-05"]);
    let offline = TestApp::new(db);
    assert_eq!(offline.get(&weather, &token).await, found);
    let unknown = format!("{garden}/weather?from=2024-01-01&to=2024-01-03");
    assert_eq!(offline.call(Method::GET, &unknown, &token, Value::Null).await.0, StatusCode::SERVICE_UNAVAILABLE);

    let years = app.get(&format!("{garden}/weather/years?from=2025-01-01&to=2025-01-31&years=3"), &token).await;
    let periods = years["periods"].as_array().unwrap();
    assert_eq!(
        periods.iter().map(|p| p["from"].as_str().unwrap()).collect::<Vec<_>>(),
        ["2025-01-01", "2024-01-01", "2023-01-01"]
    );
    assert_eq!(
        (&periods[1]["frost_days"], &periods[1]["snow_days"], &periods[1]["days"]),
        (&json!(1), &Value::Null, &json!(31))
    );
    // Another town can be looked at without moving the garden.
    let elsewhere = "/v1/places/weather?latitude=52.0814&longitude=21.02397&time_zone=Europe/Warsaw";
    let there = format!("{elsewhere}&from=2025-01-01&to=2025-01-03");
    assert_eq!(app.get(&there, &app.user("jan@example.com").await).await, found);
    assert_eq!(app.call(Method::GET, &there, "", Value::Null).await.0, StatusCode::UNAUTHORIZED);
    for wrong in [
        format!("{elsewhere}&from=2025-01-01&to=2025-06-01"),
        there.replace("52.0814", "152"),
        there.replace("Warsaw", "Nowhere"),
    ] {
        assert_eq!(app.call(Method::GET, &wrong, &token, Value::Null).await.0, StatusCode::BAD_REQUEST, "{wrong}");
    }
    // Days to come have no weather yet.
    let ahead = app.get(&format!("{garden}/weather?from=2999-01-01&to=2999-01-03"), &token).await;
    assert_eq!(ahead["days"], json!([]));

    for wrong in [
        "weather?from=2025-01-03&to=2025-01-01",
        "weather/years?from=2025-01-01&to=2025-06-01",
        "weather/years?from=2025-01-01&to=2025-01-02&years=99",
    ] {
        assert_eq!(
            app.call(Method::GET, &format!("{garden}/{wrong}"), &token, Value::Null).await.0,
            StatusCode::BAD_REQUEST,
            "{wrong}"
        );
    }
    let jan = app.user("jan@example.com").await;
    assert_eq!(app.call(Method::GET, &weather, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
}

#[sqlx::test]
async fn weather_now_and_in_the_coming_days(db: PgPool) {
    let asked = Arc::new(Mutex::new(0));
    let count = asked.clone();
    let service = Router::new().route(
        "/v1/forecast",
        axum::routing::get(
            move |axum::extract::Query(q): axum::extract::Query<std::collections::HashMap<String, String>>| async move {
                assert_eq!((q["latitude"].as_str(), q["timezone"].as_str()), ("52.08", "Europe/Warsaw"));
                *count.lock().unwrap() += 1;
                Json(json!({
                    "current": { "time": "2026-05-10T12:15", "temperature_2m": 14.2, "weather_code": 2 },
                    "daily": {
                        "time": ["2026-05-10", "2026-05-11"],
                        "weather_code": [96, 7],
                        "temperature_2m_min": [-1.0, 4.0],
                        "temperature_2m_max": [16.5, null],
                        "precipitation_sum": [2.5, 0.0],
                        "precipitation_probability_max": [80, 5],
                        "wind_speed_10m_max": [18.4, null], "wind_gusts_10m_max": [41.0, null],
                    },
                }))
            },
        ),
    );
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(listener, service).await.unwrap() });
    let app = TestApp::with(db.clone(), None, &url);
    let token = app.user("ola@example.com").await;
    let (garden, ..) = app.garden(&token).await;
    let path = format!("{garden}/weather/forecast");

    // Nobody said where the garden is.
    assert_eq!(app.get(&path, &token).await["forecast"], Value::Null);
    let place =
        json!({ "place": "Piaseczno", "latitude": 52.0814, "longitude": 21.02397, "time_zone": "Europe/Warsaw" });
    app.call(Method::PATCH, &garden, &token, json!({ "location": place })).await;
    let found = app.get(&path, &token).await["forecast"].clone();
    assert_eq!(found["now"]["conditions"], "partly_cloudy");
    assert_eq!(
        found["days"][0],
        json!({ "day": "2026-05-10", "temp_min": -1.0, "temp_max": 16.5, "precipitation": 2.5, "precipitation_chance": 80.0, "wind": 18.4, "gusts": 41.0,
                "conditions": "thunderstorm", "hail": true })
    );
    // A code nobody knows, and a value that is missing.
    assert_eq!((&found["days"][1]["conditions"], &found["days"][1]["temp_max"]), (&Value::Null, &Value::Null));
    app.get(&path, &token).await;
    let elsewhere = "/v1/places/weather/forecast?latitude=52.0814&longitude=21.02397&time_zone=Europe/Warsaw";
    assert_eq!(app.get(elsewhere, &token).await["forecast"], found);
    assert_eq!(app.call(Method::GET, elsewhere, "", Value::Null).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(*asked.lock().unwrap(), 1);
    let offline = TestApp::new(db);
    assert_eq!(offline.call(Method::GET, &path, &token, Value::Null).await.0, StatusCode::SERVICE_UNAVAILABLE);
    let jan = app.user("jan@example.com").await;
    assert_eq!(app.call(Method::GET, &path, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
}

#[sqlx::test]
async fn unfinished_and_large_requests(db: PgPool) {
    let app = TestApp::new(db);
    // Anyone can try to sign in, so what they send is kept small.
    let sign_in = |size: usize| {
        let body = json!({ "id_token": "x".repeat(size) });
        app.call(Method::POST, "/v1/auth/google", "", body)
    };
    assert_eq!(sign_in(2_000).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(sign_in(20_000).await.0, StatusCode::BAD_REQUEST);

    let response = app.router.clone().oneshot(Request::get("/healthz").body(Body::empty()).unwrap()).await.unwrap();
    assert_eq!(response.headers()[header::STRICT_TRANSPORT_SECURITY], "max-age=31536000");
}

#[tokio::test(start_paused = true)]
async fn photos_wait_for_room_in_memory() {
    let dir = tempfile::tempdir().unwrap();
    let store = garden_api::photos::PhotoStore::new(dir.path()).unwrap();
    let read = || async { Ok(()) };
    let mut places = Vec::new();
    for _ in 0..4 {
        places.push(store.receive(read()).await.unwrap().1);
    }
    assert_eq!(store.receive(read()).await.unwrap_err().into_response().status(), StatusCode::SERVICE_UNAVAILABLE);
    places.pop();
    assert!(store.receive(read()).await.is_ok());
    // One that never ends gives its place back.
    let stuck = store.receive(std::future::pending::<Result<(), _>>()).await;
    assert_eq!(stuck.unwrap_err().into_response().status(), StatusCode::SERVICE_UNAVAILABLE);
    assert!(store.receive(read()).await.is_ok());
}

#[sqlx::test]
async fn plants_to_identify(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let plants = format!("{garden}/plants");
    let place = json!({ "area_id": area, "x": 2, "y": 3, "planted_on": "2025-04-01" });
    let (status, _) = app.call(Method::POST, &plants, &ola, place.clone()).await;
    assert_eq!(status, StatusCode::BAD_REQUEST, "a species is needed");
    let mut waiting = place;
    (waiting["to_identify"], waiting["temporary_name"]) = (json!(true), json!(" Różowe przy płocie "));
    let first = app.post(&plants, &ola, waiting.clone()).await;
    let second = app.post(&plants, &ola, waiting).await;
    assert_eq!((&first["to_identify"], &first["temporary_name"]), (&json!(true), &json!("Różowe przy płocie")));
    assert_eq!(first["species_id"], second["species_id"]);
    let all = app.get(&format!("{garden}/species"), &ola).await;
    let unknown = all.as_array().unwrap().iter().find(|s| s["id"] == first["species_id"]).unwrap();
    assert_eq!(unknown["name"], "Nieznana roślina");
    let id = first["id"].as_str().unwrap();
    let texts = [("plant_id", id), ("taken_on", "2026-05-02")];
    app.send_photo(&garden, &ola, &texts, Some(&turned_jpeg(40, 30))).await;
    let task = json!({ "kind": "watering", "plant_id": id, "due_on": "2026-05-03" });
    app.post(&format!("{garden}/tasks"), &ola, task).await;

    // Only the chosen one becomes a known plant, where it stood, with what is about it.
    let known = json!({ "species_id": species, "to_identify": false, "variety": " Szampion " });
    let (status, known) = app.call(Method::PATCH, &format!("{plants}/{id}"), &ola, known).await;
    assert_eq!((status, &known["to_identify"]), (StatusCode::OK, &json!(false)), "{known}");
    for kept in ["x", "y", "area_id", "planted_on", "temporary_name", "identify_number"] {
        assert_eq!(known[kept], first[kept]);
    }
    assert_eq!(
        (&first["identify_number"], &second["identify_number"], &known["variety"]),
        (&json!(1), &json!(2), &json!("Szampion"))
    );
    let photos = app.get(&format!("{garden}/photos?plant_id={id}"), &ola).await;
    assert_eq!(photos[0]["species_id"], json!(species));
    assert_eq!(app.get(&format!("{garden}/tasks?plant_id={id}"), &ola).await.as_array().unwrap().len(), 1);
    let left = app.get(&plants, &ola).await;
    let left: Vec<_> = left.as_array().unwrap().iter().filter(|p| p["to_identify"] == json!(true)).collect();
    assert_eq!((left.len(), &left[0]["id"]), (1, &second["id"]));

    // A number stays when a plant is marked again, comes back from the trash, and isn't given to another one.
    let again = json!({ "species_id": first["species_id"], "to_identify": true, "variety": null });
    let (_, again) = app.call(Method::PATCH, &format!("{plants}/{id}"), &ola, again).await;
    assert_eq!((&again["identify_number"], &again["variety"]), (&json!(1), &Value::Null));
    let last = format!("{plants}/{}", second["id"].as_str().unwrap());
    app.call(Method::DELETE, &last, &ola, Value::Null).await;
    let place = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let ordinary = app.post(&plants, &ola, place).await;
    assert_eq!(ordinary["identify_number"], Value::Null);
    let marked = format!("{plants}/{}", ordinary["id"].as_str().unwrap());
    let (_, third) = app.call(Method::PATCH, &marked, &ola, json!({ "to_identify": true })).await;
    assert_eq!(third["identify_number"], 3);

    // What it was called for now isn't on the public link.
    let (_, link) = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await;
    let shown = app.get(&format!("/v1/public/{}", link["public_token"].as_str().unwrap()), "").await;
    assert!(!shown.to_string().contains("Różowe"), "{shown}");
}

#[sqlx::test]
async fn deleted_plants_and_photos_come_back(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let count = |v: Value| v.as_array().unwrap().len();
    let call = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await.0;
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1, "notes": "od sąsiadki" });
    let rose = id(&app.post(&at("plants"), &ola, plant.clone()).await);
    let other = id(&app.post(&at("plants"), &ola, plant).await);
    let section = id(&app.post(&at("sections"), &ola, json!({})).await);
    let mark = json!({ "section_id": section, "cells": [{ "row": 1, "col": 1 }] });
    assert_eq!(call(Method::PUT, &at(&format!("areas/{area}/sections")), mark).await, StatusCode::NO_CONTENT);
    let file = turned_jpeg(40, 30);
    let photo = |day| [("plant_id", rose.clone()), ("section_id", section.clone()), ("taken_on", day)];
    let send = async |texts: &[(&str, &str)]| id(&app.send_photo(&garden, &ola, texts, Some(&file)).await.1);
    let of_rose = photo("2026-05-01".to_owned());
    let of_rose: Vec<(&str, &str)> = of_rose.iter().map(|(k, v)| (*k, v.as_str())).collect();
    let (kept, lost) = (send(&of_rose).await, send(&of_rose).await);
    let task = json!({ "kind": "pruning", "plant_id": rose, "due_on": "2027-03-01" });
    app.post(&at("tasks"), &ola, task).await;
    let seen = json!({ "plant_id": rose, "diagnosis": "undetermined", "symptoms": "plamy" });
    app.post(&at("occurrences"), &ola, seen).await;
    let plan = app.get(&garden, &ola).await;
    let about = async || {
        let of = format!("plant_id={rose}");
        let photos = count(app.get(&at(&format!("photos?{of}")), &ola).await);
        let tasks = count(app.get(&at(&format!("tasks?{of}")), &ola).await);
        (photos, tasks, count(app.get(&at(&format!("occurrences?{of}")), &ola).await))
    };
    assert_eq!(about().await, (2, 1, 1));

    // A photo and then its plant are deleted.
    assert_eq!(call(Method::DELETE, &at(&format!("photos/{lost}")), Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(call(Method::DELETE, &at(&format!("plants/{rose}")), Value::Null).await, StatusCode::NO_CONTENT);
    let trash = app.get(&at("trash"), &ola).await;
    assert_eq!(
        (&trash[0]["id"], &trash[0]["kind"], &trash[0]["area"]),
        (&json!(rose), &json!("plant"), &json!("Przód"))
    );
    assert_eq!((&trash[1]["id"], &trash[1]["taken_on"]), (&json!(lost), &json!("2026-05-01")));
    assert_eq!((&trash[0]["name"], &trash[0]["notes"]), (&trash[1]["name"], &json!("od sąsiadki")));
    let time = |v: &Value| v.as_str().unwrap().parse::<chrono::DateTime<chrono::Utc>>().unwrap();
    assert_eq!((time(&trash[0]["gone_at"]) - time(&trash[0]["deleted_at"])).num_days(), 30);
    assert_eq!(app.picture(&at(&format!("photos/{lost}/image")), &ola).await.0, StatusCode::OK);
    assert_eq!(app.get(&at(&format!("photos/{kept}/image")), &ola).await, Value::Null);
    assert_eq!(about().await, (0, 0, 0));

    // Only this garden's people can bring them back.
    assert_eq!(app.get(&format!("{jans}/trash"), &jan).await, json!([]));
    for (path, expected) in [(format!("{jans}/trash/{rose}/restore"), 404), (at(&format!("trash/{rose}/restore")), 404)]
    {
        assert_eq!(app.call(Method::POST, &path, &jan, Value::Null).await.0.as_u16(), expected);
    }
    // The photo comes back before its plant, and finds it afterwards.
    let restore = async |id: &str| call(Method::POST, &at(&format!("trash/{id}/restore")), Value::Null).await;
    assert_eq!(restore(&lost).await, StatusCode::NO_CONTENT);
    assert_eq!(about().await, (0, 0, 0));
    assert_eq!(restore(&rose).await, StatusCode::NO_CONTENT);
    assert_eq!(restore(&rose).await, StatusCode::NOT_FOUND);
    assert_eq!(about().await, (2, 1, 1));
    let again = app.get(&garden, &ola).await;
    assert_eq!((&again["plants"], &again["species"]), (&plan["plants"], &plan["species"]));
    let photos = app.get(&at(&format!("photos?section_id={section}")), &ola).await;
    assert_eq!(count(photos), 2);
    assert_eq!(app.get(&at("trash"), &ola).await, json!([]));

    // A plant comes back with its species, when that is gone too, and not to an area that is gone.
    for plant in [&rose, &other] {
        call(Method::DELETE, &at(&format!("photos/{lost}")), Value::Null).await;
        assert_eq!(call(Method::DELETE, &at(&format!("plants/{plant}")), Value::Null).await, StatusCode::NO_CONTENT);
    }
    let fresh = id(&app.post(&at("species"), &ola, json!({ "name": "Grzyb", "emoji": "🍄", "kind": "fungus" })).await);
    let bloom = json!({ "area_id": area, "species_id": fresh, "x": 4, "y": 4 });
    let bloom = id(&app.post(&at("plants"), &ola, bloom).await);
    for path in [at(&format!("plants/{bloom}")), at(&format!("species/{fresh}"))] {
        assert_eq!(call(Method::DELETE, &path, Value::Null).await, StatusCode::NO_CONTENT);
    }
    assert_eq!(app.get(&at("trash"), &ola).await[0]["name"], json!("Grzyb"));
    assert_eq!(restore(&bloom).await, StatusCode::NO_CONTENT);
    let back = app.get(&at("plants"), &ola).await;
    assert_eq!((&back[0]["id"], &back[0]["species_id"]), (&json!(bloom), &json!(fresh)));
    assert_eq!(call(Method::DELETE, &at(&format!("areas/{area}")), Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(restore(&other).await, StatusCode::CONFLICT);

    // Gone for good: by hand, and by itself after 30 days.
    assert_eq!(app.photo_files(), 4);
    assert_eq!(call(Method::DELETE, &at(&format!("trash/{lost}")), Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(app.photo_files(), 2);
    call(Method::DELETE, &at(&format!("photos/{kept}")), Value::Null).await;
    let store = garden_api::photos::PhotoStore::new(app.photos.path()).unwrap();
    garden_api::routes::purge_trash(&app.db, &store).await.unwrap();
    assert_eq!(count(app.get(&at("trash"), &ola).await), 3);
    sqlx::query("UPDATE trash SET deleted_at = now() - interval '30 days' WHERE id::text <> $1")
        .bind(&other)
        .execute(&app.db)
        .await
        .unwrap();
    assert_eq!(count(app.get(&at("trash"), &ola).await), 1);
    assert_eq!(restore(&kept).await, StatusCode::NOT_FOUND);
    garden_api::routes::purge_trash(&app.db, &store).await.unwrap();
    assert_eq!(app.photo_files(), 0);
    assert_eq!(call(Method::DELETE, &at("trash"), Value::Null).await, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&at("trash"), &ola).await, json!([]));
}

#[sqlx::test]
async fn versions_of_the_plan(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, area, species) = app.garden(&ola).await;
    let versions = format!("{garden}/plan-versions");
    let list = async || app.get(&versions, &ola).await;
    let save = async || garden_api::routes::save_changed_plans(&app.db).await.unwrap();
    save().await;
    assert_eq!(list().await, json!([]), "nothing is planted yet");

    // By itself: once a month at most, and only when something changed.
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let rose = app.post(&format!("{garden}/plants"), &ola, plant.clone()).await["id"].as_str().unwrap().to_owned();
    save().await;
    let first = list().await;
    assert_eq!((&first[0]["automatic"], &first[0]["plants"]), (&json!(true), &json!(1)));
    save().await;
    assert_eq!(list().await, first);
    app.post(&format!("{garden}/plants"), &ola, plant).await;
    save().await;
    let changed = list().await;
    assert_eq!((&changed[0]["id"], &changed[0]["plants"], &changed[1]), (&first[0]["id"], &json!(2), &Value::Null));
    sqlx::query("UPDATE plan_versions SET saved_on = saved_on - 40").execute(&app.db).await.unwrap();
    save().await;
    assert_eq!(list().await.as_array().unwrap().len(), 1, "the plan is still the same");

    // By hand, any time. A version stays as it was when the plan changes.
    let (status, saved) = app.call(Method::POST, &versions, &ola, json!({ "name": " Wiosna " })).await;
    assert_eq!((status, &saved["name"], &saved["automatic"]), (StatusCode::CREATED, &json!("Wiosna"), &json!(false)));
    let moved = json!({ "x": 5 });
    app.call(Method::PATCH, &format!("{garden}/plants/{rose}"), &ola, moved).await;
    save().await;
    let all = list().await;
    assert_eq!(all.as_array().unwrap().len(), 3);
    let one = format!("{versions}/{}", saved["id"].as_str().unwrap());
    let old = app.get(&one, &ola).await;
    let now = app.get(&garden, &ola).await;
    assert_eq!((&old["plan"]["areas"], &old["plan"]["sections"]), (&now["areas"], &now["sections"]));
    assert_eq!((old["plan"]["plants"][0]["x"].as_f64(), &now["plants"][0]["x"]), (Some(1.0), &json!(5.0)));
    assert_eq!(old["plan"]["species"][0]["id"], json!(species));
    let latest = app.get(&format!("{versions}/{}", all[0]["id"].as_str().unwrap()), &ola).await;
    assert_eq!(latest["plan"]["plants"][0]["x"].as_f64(), Some(5.0));

    let jan = app.user("jan@example.com").await;
    assert_eq!(app.call(Method::GET, &one, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    assert_eq!(app.call(Method::DELETE, &one, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&garden, &ola).await["plants"], now["plants"]);
}

#[sqlx::test]
async fn equipment_with_history_and_papers(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, _) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let call = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await;

    // A name is enough.
    let rake = app.post(&at("equipment"), &ola, json!({ "name": " Grabki " })).await;
    assert_eq!(
        (&rake["name"], &rake["category"], &rake["status"]),
        (&json!("Grabki"), &json!("other"), &json!("working"))
    );
    for wrong in [json!({ "name": " " }), json!({ "name": "Piła", "price": -1 })] {
        assert_eq!(call(Method::POST, &at("equipment"), wrong).await.0, StatusCode::BAD_REQUEST);
    }
    let mower = json!({ "name": "Kosiarka", "category": "machine", "manufacturer": "Stihl", "model": "RMA 339",
        "bought_on": "2025-04-02", "price": 1299.5, "warranty_until": "2027-04-02", "kept_in": "szopa" });
    let mower = id(&app.post(&at("equipment"), &ola, mower).await);
    let fields = json!({ "kept_in": null, "status": "to_repair" });
    let changed = call(Method::PATCH, &at(&format!("equipment/{mower}")), fields).await.1;
    assert_eq!(
        (&changed["kept_in"], &changed["status"], &changed["model"]),
        (&Value::Null, &json!("to_repair"), &json!("RMA 339"))
    );

    // The history: written down, and work done with it.
    let entry = |of: &str, day: &str| {
        json!({ "equipment_id": of, "kind": "maintenance", "done_on": day,
        "description": "Ostrzenie noża", "cost": 40 })
    };
    let first = id(&app.post(&at("equipment-entries"), &ola, entry(&mower, "2026-03-01")).await);
    app.post(&at("equipment-entries"), &ola, entry(&mower, "2026-09-01")).await;
    let fixed =
        call(Method::PATCH, &at(&format!("equipment-entries/{first}")), json!({ "cost": null, "kind": "repair" }))
            .await
            .1;
    assert_eq!(
        (&fixed["cost"], &fixed["kind"], &fixed["done_on"]),
        (&Value::Null, &json!("repair"), &json!("2026-03-01"))
    );
    let of_jans = app.call(Method::POST, &format!("{jans}/equipment-entries"), &jan, entry(&mower, "2026-03-01")).await;
    assert_eq!(of_jans.0, StatusCode::BAD_REQUEST);
    let mowing = json!({ "kind": "other", "notes": "Koszenie", "area_id": area, "equipment_id": mower, "due_on": "2026-05-01",
        "repeat_days": 7, "cost": 5 });
    let mowing = id(&app.post(&at("tasks"), &ola, mowing).await);
    let done = app.post(&at(&format!("tasks/{mowing}/complete")), &ola, json!({ "done_on": "2026-05-02" })).await;
    assert_eq!((&done["next"]["equipment_id"], &done["next"]["cost"]), (&json!(mower), &Value::Null));
    let with_it = app.get(&at(&format!("tasks?equipment_id={mower}&open=false")), &ola).await;
    assert_eq!((with_it.as_array().unwrap().len(), &with_it[0]["cost"]), (1, &json!(5.0)));

    // A photo of it is only there.
    let photo = [("equipment_id", mower.as_str()), ("taken_on", "2026-05-01")];
    let picture = turned_jpeg(40, 30);
    let (status, photo) = app.send_photo(&garden, &ola, &photo, Some(&picture)).await;
    assert_eq!(status, StatusCode::CREATED, "{photo}");
    let both = [("equipment_id", mower.as_str()), ("task_id", &mowing), ("taken_on", "2026-05-01")];
    assert_eq!(app.send_photo(&garden, &ola, &both, Some(&picture)).await.0, StatusCode::BAD_REQUEST);
    let moved = call(Method::PATCH, &at(&format!("photos/{}", id(&photo))), json!({ "task_id": mowing })).await;
    assert_eq!(moved.0, StatusCode::BAD_REQUEST);
    for list in ["photos", "photos?all=true"] {
        assert_eq!(app.get(&at(list), &ola).await, json!([]), "{list}");
    }
    let calendar = app.get(&at("calendar?from=2026-05-01&to=2026-05-31"), &ola).await;
    assert_eq!(calendar["photos"], json!([]));

    // One of the gallery shows it too and keeps all it had, also after a while in the trash.
    let of_garden = [("taken_on", "2026-04-01"), ("notes", "Przed koszeniem")];
    let (_, lawn) = app.send_photo(&garden, &ola, &of_garden, Some(&picture)).await;
    let link = async |ids: Value| {
        call(Method::PATCH, &at(&format!("equipment/{mower}")), json!({ "gallery_photo_ids": ids })).await
    };
    let shown = async || app.get(&at("equipment"), &ola).await[1]["gallery_photo_ids"].clone();
    for wrong in [&photo, &json!({ "id": mower })] {
        assert_eq!(link(json!([lawn["id"], wrong["id"]])).await.0, StatusCode::BAD_REQUEST);
    }
    assert_eq!(shown().await, json!([]));
    assert_eq!(link(json!([lawn["id"]])).await.1["gallery_photo_ids"], json!([lawn["id"]]));
    assert_eq!(app.get(&at("photos?all=true"), &ola).await, json!([lawn]));
    let of_lawn = at(&format!("photos/{}", id(&lawn)));
    call(Method::DELETE, &of_lawn, Value::Null).await;
    assert_eq!(shown().await, json!([]));
    call(Method::POST, &at(&format!("trash/{}/restore", id(&lawn))), Value::Null).await;
    assert_eq!(shown().await, json!([lawn["id"]]));
    assert_eq!(link(json!([])).await.1["gallery_photo_ids"], json!([]));
    assert_eq!(app.get(&at("photos?all=true"), &ola).await[0]["notes"], "Przed koszeniem");
    link(json!([lawn["id"]])).await;

    // Papers: a PDF stays as it is, a picture is made smaller.
    let papers = at("equipment-documents");
    let pdf = b"%PDF-1.7 paragon";
    let texts = |name: &'static str| [("equipment_id", mower.as_str()), ("kind", "receipt"), ("name", name)];
    let send = async |name, file: &[u8]| app.send_form(Method::POST, &papers, &ola, &texts(name), Some(file)).await;
    let (status, receipt) = send("Paragon", pdf).await;
    assert_eq!((status, &receipt["pdf"]), (StatusCode::CREATED, &json!(true)));
    let (_, scan) = send("Gwarancja", &picture).await;
    assert_eq!(scan["pdf"], json!(false));
    assert_eq!(send("Skrypt", b"<script>").await.0, StatusCode::BAD_REQUEST);
    assert_eq!(send(" ", pdf).await.0, StatusCode::BAD_REQUEST);
    let file = async |path: String, token: &str| {
        let request =
            Request::get(path).header(header::AUTHORIZATION, format!("Bearer {token}")).body(Body::empty()).unwrap();
        let response = app.router.clone().oneshot(request).await.unwrap();
        let kind = response.headers()[header::CONTENT_TYPE].to_str().unwrap().to_owned();
        (response.status(), kind, response.into_body().collect().await.unwrap().to_bytes())
    };
    let of = |document: &Value| format!("equipment-documents/{}/file", id(document));
    let (status, kind, bytes) = file(at(&of(&receipt)), &ola).await;
    assert_eq!((status, kind.as_str(), &bytes[..]), (StatusCode::OK, "application/pdf", &pdf[..]));
    assert_eq!(file(at(&of(&scan)), &ola).await.1, "image/jpeg");
    for (path, token) in
        [(at(&of(&receipt)), &jan), (format!("{jans}/{}", of(&receipt)), &jan), (at(&of(&receipt)), &String::new())]
    {
        assert!(file(path.clone(), token).await.0.is_client_error(), "{path}");
    }

    // Retired, it keeps everything.
    call(Method::PATCH, &at(&format!("equipment/{mower}")), json!({ "status": "retired" })).await;
    let all = app.get(&at("equipment"), &ola).await;
    let kept = &all[1];
    let count = |what: &str| kept[what].as_array().unwrap().len();
    assert_eq!((&all[0]["name"], &kept["status"]), (&json!("Grabki"), &json!("retired")));
    assert_eq!((count("entries"), count("documents"), count("photos")), (2, 2, 1));
    assert_eq!(kept["entries"][0]["done_on"], "2026-09-01");
    assert_eq!(app.get(&format!("{jans}/equipment"), &jan).await, json!([]));

    // The public link shows none of it.
    let link = call(Method::PUT, &at("public-link"), Value::Null).await.1["public_token"].as_str().unwrap().to_owned();
    let public = app.get(&format!("/v1/public/{link}/calendar?from=2026-05-01&to=2026-05-31"), "").await;
    let seen = &public["tasks"][0];
    assert_eq!((&seen["equipment_id"], &seen["cost"], &seen["notes"]), (&Value::Null, &Value::Null, &Value::Null));
    assert!(!app.get(&format!("/v1/public/{link}"), "").await.to_string().contains("Kosiarka"));

    // Deleted, it leaves no files, also of a photo in the trash; the work stays.
    assert_eq!(
        call(Method::DELETE, &at(&format!("photos/{}", id(&photo))), Value::Null).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(app.get(&at("trash"), &ola).await[0]["name"], "Kosiarka");
    assert_eq!(
        call(Method::DELETE, &at(&format!("equipment-documents/{}", id(&scan))), Value::Null).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(app.photo_files(), 5);
    assert_eq!(call(Method::DELETE, &at(&format!("equipment/{mower}")), Value::Null).await.0, StatusCode::NO_CONTENT);
    // The photo of the gallery is still there.
    assert_eq!((app.photo_files(), app.get(&at("trash"), &ola).await), (2, json!([])));
    assert_eq!(app.get(&at("photos?all=true"), &ola).await[0]["id"], lawn["id"]);
    let left = app.get(&at("tasks?open=false"), &ola).await;
    assert_eq!((&left[0]["id"], &left[0]["equipment_id"]), (&json!(mowing), &Value::Null));
}

#[sqlx::test]
async fn seeds_harvests_and_expenses(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, _, jans_species) = app.garden(&jan).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let call = async |method: Method, path: &str, body: Value| app.call(method, path, &ola, body).await;
    let picture = turned_jpeg(40, 30);
    let section = id(&app.post(&at("sections"), &ola, json!({ "number": 1, "name": "Warzywnik" })).await);
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1, "variety": "Malinowy" });
    let plant = id(&app.post(&at("plants"), &ola, plant).await);

    // Seeds need only a species; those of the own harvest have no date, and none of them plants anything.
    let own = app.post(&at("seeds"), &ola, json!({ "species_id": species, "own": true })).await;
    assert_eq!((&own["stock"], &own["own"], &own["expires_on"]), (&json!("full"), &json!(true), &Value::Null));
    let packet = json!({ "id": "018f0000-0000-7000-8000-00000000000b", "species_id": species, "variety": " Malinowy ",
        "expires_on": "2027-12-31" });
    let (status, first) = call(Method::POST, &at("seeds"), packet.clone()).await;
    assert_eq!((status, &first["variety"]), (StatusCode::CREATED, &json!("Malinowy")));
    assert_eq!(call(Method::POST, &at("seeds"), packet).await, (StatusCode::OK, first.clone()));
    let packet = id(&first);
    let changed = json!({ "stock": "low", "expires_on": null });
    let changed = call(Method::PATCH, &at(&format!("seeds/{packet}")), changed).await.1;
    assert_eq!((&changed["stock"], &changed["expires_on"]), (&json!("low"), &Value::Null));
    assert_eq!((&changed["variety"], app.get(&at("tasks"), &ola).await), (&json!("Malinowy"), json!([])));

    // An expense counts from its day, a receipt is only there, like a side of the packet.
    let soil =
        json!({ "name": "Ziemia", "spent_on": "2026-05-01", "amount": 39.9, "category": "soil", "plant_id": plant });
    let soil = app.post(&at("expenses"), &ola, soil).await;
    assert_eq!((&soil["species_id"], &soil["amount"]), (&json!(species), &json!(39.9)));
    let fixed = call(Method::PATCH, &at(&format!("expenses/{}", id(&soil))), json!({ "amount": 41 })).await.1;
    assert_eq!((&fixed["amount"], &fixed["plant_id"], &fixed["name"]), (&json!(41.0), &json!(plant), &json!("Ziemia")));
    let mut alone = Vec::new();
    for (column, of, list) in [("seed_id", packet.clone(), "seeds"), ("expense_id", id(&soil), "expenses")] {
        let texts = [(column, of.as_str()), ("taken_on", "2026-05-01")];
        let (status, photo) = app.send_photo(&garden, &ola, &texts, Some(&picture)).await;
        assert_eq!(status, StatusCode::CREATED, "{photo}");
        let both = [(column, of.as_str()), ("species_id", &species), ("taken_on", "2026-05-01")];
        assert_eq!(app.send_photo(&garden, &ola, &both, Some(&picture)).await.0, StatusCode::BAD_REQUEST);
        let moved = call(Method::PATCH, &at(&format!("photos/{}", id(&photo))), json!({ "species_id": species })).await;
        assert_eq!(moved.0, StatusCode::BAD_REQUEST);
        let all = app.get(&at(list), &ola).await;
        let one = all.as_array().unwrap().iter().find(|one| one["id"] == json!(of)).unwrap();
        assert_eq!(one["photos"], json!([photo]));
        assert_eq!(app.get(&at(&format!("photos?{column}={of}")), &ola).await, json!([photo]));
        alone.push((photo, at(&format!("{list}/{of}"))));
    }
    assert_eq!(app.get(&at("photos?all=true"), &ola).await, json!([]));

    // A harvest needs a plant or a species and a day. A photo of the gallery keeps all it had.
    let work = json!({ "kind": "harvesting", "species_id": species, "due_on": "2026-08-01" });
    let work = id(&app.post(&at("tasks"), &ola, work).await);
    let texts = [("plant_id", plant.as_str()), ("task_id", &work), ("taken_on", "2026-08-01"), ("notes", "Pierwsze")];
    let (_, ripe) = app.send_photo(&garden, &ola, &texts, Some(&picture)).await;
    assert_eq!(
        call(Method::POST, &at("harvests"), json!({ "harvested_on": "2026-08-01" })).await.0,
        StatusCode::BAD_REQUEST
    );
    let harvest = json!({ "plant_id": plant, "variety": "Malinowy", "harvested_on": "2026-08-01", "taste": 5 });
    let harvest = app.post(&at("harvests"), &ola, harvest).await;
    assert_eq!((&harvest["species_id"], &harvest["weight_kg"]), (&json!(species), &Value::Null));
    let of_harvest = at(&format!("harvests/{}", id(&harvest)));
    assert_eq!(call(Method::PATCH, &of_harvest, json!({ "taste": 6 })).await.0, StatusCode::BAD_REQUEST);
    let more = json!({ "crop_size": "abundant", "grow_again": "yes", "section_id": section, "pieces": 12 });
    let more = call(Method::PATCH, &of_harvest, more).await.1;
    assert_eq!((&more["taste"], &more["crop_size"], &more["pieces"]), (&json!(5), &json!("abundant"), &json!(12)));
    // It lasted until autumn. The same day twice is one day, and the last day is never before the first one.
    let longer = json!({ "last_on": "2026-09-30", "traits": [" słodki ", "soczysty", "słodki", ""], "cover_photo_id": ripe["id"] });
    let longer = call(Method::PATCH, &of_harvest, longer).await.1;
    assert_eq!((&longer["last_on"], &longer["traits"]), (&json!("2026-09-30"), &json!(["słodki", "soczysty"])));
    assert_eq!((&longer["cover_photo_id"], &longer["taste"]), (&ripe["id"], &json!(5)));
    let wrong = call(Method::PATCH, &of_harvest, json!({ "harvested_on": "2026-10-01" })).await;
    assert_eq!(wrong.0, StatusCode::BAD_REQUEST);
    let kept = call(Method::PATCH, &of_harvest, json!({ "taste": 4 })).await.1;
    assert_eq!((&kept["last_on"], &kept["traits"]), (&longer["last_on"], &longer["traits"]));
    let one_day =
        call(Method::PATCH, &of_harvest, json!({ "last_on": "2026-08-01", "traits": [], "cover_photo_id": null }))
            .await
            .1;
    assert_eq!(
        (&one_day["last_on"], &one_day["traits"], &one_day["cover_photo_id"]),
        (&Value::Null, &json!([]), &Value::Null)
    );
    let of_ripe = at(&format!("photos/{}", id(&ripe)));
    let linked = call(Method::PATCH, &of_ripe, json!({ "harvest_id": harvest["id"] })).await.1;
    assert_eq!(
        (&linked["harvest_id"], &linked["task_id"], &linked["plant_id"]),
        (&harvest["id"], &json!(work), &json!(plant))
    );
    let kept = call(Method::PATCH, &of_ripe, json!({ "notes": "Słodkie" })).await.1;
    assert_eq!((&kept["harvest_id"], &kept["task_id"]), (&harvest["id"], &json!(work)));
    let photos = app.get(&at(&format!("photos?harvest_id={}", id(&harvest))), &ola).await;
    assert_eq!((photos.as_array().unwrap().len(), app.get(&at("photos?all=true"), &ola).await), (1, photos));

    // The species can't go, and the harvest remembers a deleted plant, which gets it back.
    let of_species = at(&format!("species/{species}"));
    let of_plant = at(&format!("plants/{plant}"));
    assert_eq!(call(Method::DELETE, &of_plant, Value::Null).await.0, StatusCode::NO_CONTENT);
    let left = &app.get(&at("harvests"), &ola).await[0];
    assert_eq!((&left["plant_id"], &left["variety"]), (&Value::Null, &json!("Malinowy")));
    call(Method::POST, &at(&format!("trash/{plant}/restore")), Value::Null).await;
    assert_eq!(app.get(&at("harvests"), &ola).await[0]["plant_id"], json!(plant));
    assert_eq!(app.get(&at("expenses"), &ola).await[0]["plant_id"], json!(plant));
    assert_eq!(call(Method::DELETE, &of_species, Value::Null).await.0, StatusCode::CONFLICT);

    // Others see none of it, and the copy has it all.
    for list in ["seeds", "harvests", "expenses"] {
        assert_eq!(app.call(Method::GET, &at(list), &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
        assert_eq!(app.get(&format!("{jans}/{list}"), &jan).await, json!([]));
        let stolen = json!({ "species_id": species, "harvested_on": "2026-08-01", "name": "x", "spent_on": "2026-08-01", "amount": 1 });
        assert_eq!(app.call(Method::POST, &format!("{jans}/{list}"), &jan, stolen).await.0, StatusCode::NOT_FOUND);
        let mine = json!({ "id": app.get(&at(list), &ola).await[0]["id"], "species_id": jans_species,
            "harvested_on": "2026-08-01", "name": "x", "spent_on": "2026-08-01", "amount": 1 });
        assert_eq!(app.call(Method::POST, &format!("{jans}/{list}"), &jan, mine).await.0, StatusCode::CONFLICT);
    }
    let copy = app.get(&at("export"), &ola).await.to_string();
    for text in [";Malinowy;Końcówka;", ";4;;Obfity;Tak;", ";Ziemia;41;Ziemia i nawozy;"] {
        assert!(copy.contains(text), "{text}");
    }

    // Deleted, seeds and expenses leave no files, also of a photo in the trash; photos of a harvest stay.
    assert_eq!(app.photo_files(), 6);
    let (photo, _) = &alone[0];
    call(Method::DELETE, &at(&format!("photos/{}", id(photo))), Value::Null).await;
    let name = app.get(&garden, &ola).await["species"][0]["name"].clone();
    assert_eq!(app.get(&at("trash"), &ola).await[0]["name"], name);
    for (_, thing) in &alone {
        assert_eq!(call(Method::DELETE, thing, Value::Null).await.0, StatusCode::NO_CONTENT);
    }
    assert_eq!(call(Method::DELETE, &of_harvest, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!((app.photo_files(), app.get(&at("trash"), &ola).await), (2, json!([])));
    let left = &app.get(&at("photos?all=true"), &ola).await[0];
    assert_eq!((&left["id"], &left["harvest_id"], &left["notes"]), (&ripe["id"], &Value::Null, &json!("Słodkie")));
}

#[sqlx::test]
async fn water_and_power_on_the_plan(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let path = format!("{garden}/utilities");
    let save = async |body: Value| app.call(Method::PATCH, &path, &ola, body).await;
    let refused = async |body: Value| save(body).await.0;
    assert_eq!(app.get(&path, &ola).await, json!({ "circuits": [], "points": [], "lines": [] }));

    // The tap is already on the plan, and its point follows it.
    let mark = json!({ "area_id": area, "species_id": species, "x": 1.5, "y": 1, "notes": "kran" });
    let mark = app.post(&format!("{garden}/plants"), &ola, mark).await;
    let plant = format!("{garden}/plants/{}", mark["id"].as_str().unwrap());
    let id = |n: u32| format!("01a2ad16-0000-7000-8000-{n:012}");
    let circuit = |n: u32, number: i32| json!({ "id": id(n), "number": number, "name": " Szklarnia " });
    let line = json!({ "id": id(20), "area_id": area, "circuit_id": id(1), "kind": "drip",
                       "points": [{ "x": 0, "y": 0 }, { "x": 2.5, "y": 1 }] });
    let sprinkler =
        json!({ "id": id(11), "kind": "sprinkler", "area_id": area, "x": 2, "y": 2, "radius": 1.5, "name": "" });
    let (status, saved) = save(json!({
        "circuits": [circuit(1, 2), circuit(2, 1)],
        "points": [{ "id": id(10), "kind": "tap", "plant_id": mark["id"] }, sprinkler, { "kind": "power", "area_id": area, "x": 0, "y": 3 }],
        "lines": [line, { "area_id": area, "kind": "watered", "points": [{ "x": 0, "y": 0 }, { "x": 2, "y": 0 }, { "x": 2, "y": 2 }] }],
    }))
    .await;
    assert_eq!(status, StatusCode::OK, "{saved}");
    assert_eq!((&saved["circuits"][0]["id"], &saved["circuits"][0]["name"]), (&json!(id(2)), &json!("Szklarnia")));
    let (tap, points) = (&saved["points"][0], saved["points"].as_array().unwrap());
    assert_eq!((&tap["area_id"], &tap["x"], &tap["y"], points.len()), (&json!(area), &json!(1.5), &json!(1.0), 3));
    assert_eq!((&points[1]["radius"], &points[1]["name"]), (&json!(1.5), &Value::Null));
    assert_eq!((&saved["lines"][0]["points"][1]["x"], &saved["lines"][1]["circuit_id"]), (&json!(2.5), &Value::Null));
    assert_eq!(app.get(&path, &ola).await, saved);
    app.call(Method::PATCH, &plant, &ola, json!({ "x": 3 })).await;
    assert_eq!(app.get(&path, &ola).await["points"][0]["x"], 3.0);

    // Two swap their numbers at once; what isn't sent stays.
    let (_, swapped) = save(json!({ "circuits": [circuit(1, 1), circuit(2, 2)] })).await;
    assert_eq!((&swapped["circuits"][0]["id"], &swapped["lines"]), (&json!(id(1)), &saved["lines"]));

    // All together or not at all.
    let near = |x: f64| json!({ "id": id(12), "kind": "tank", "area_id": area, "x": x, "y": 1 });
    assert_eq!(
        refused(json!({ "delete": [id(1)], "points": [near(1.0), near(500.0)] })).await,
        StatusCode::BAD_REQUEST
    );
    for (body, status) in [
        (json!({ "circuits": [circuit(3, 1)] }), StatusCode::CONFLICT),
        (json!({ "circuits": [circuit(3, 0)] }), StatusCode::BAD_REQUEST),
        (json!({ "points": [{ "kind": "tap", "plant_id": mark["id"] }] }), StatusCode::CONFLICT),
        (json!({ "points": [{ "kind": "tap", "plant_id": id(99) }] }), StatusCode::NOT_FOUND),
        (json!({ "points": [{ "kind": "tap", "area_id": area }] }), StatusCode::BAD_REQUEST),
        (
            json!({ "points": [{ "kind": "tap", "area_id": area, "x": 1, "y": 1, "radius": 2 }] }),
            StatusCode::BAD_REQUEST,
        ),
        (
            json!({ "lines": [{ "area_id": area, "kind": "watered", "points": [{ "x": 0, "y": 0 }, { "x": 1, "y": 1 }] }] }),
            StatusCode::BAD_REQUEST,
        ),
        (
            json!({ "lines": [{ "area_id": area, "circuit_id": id(99), "kind": "drip", "points": line["points"] }] }),
            StatusCode::NOT_FOUND,
        ),
    ] {
        assert_eq!(refused(body.clone()).await, status, "{body}");
    }
    assert_eq!(app.get(&path, &ola).await, swapped);
    // Another garden neither sees it nor takes it over.
    let theirs = format!("{jans}/utilities");
    assert_eq!(app.call(Method::GET, &path, &jan, Value::Null).await.0, StatusCode::NOT_FOUND);
    let steal = json!({ "circuits": [circuit(1, 1)], "delete": [id(11)] });
    assert_eq!(app.call(Method::PATCH, &theirs, &jan, steal).await.0, StatusCode::CONFLICT);
    assert_eq!(app.get(&path, &ola).await, swapped);

    // Drawn too far for a smaller area.
    let area = format!("{garden}/areas/{}", area.as_str());
    let shrink = app.call(Method::PATCH, &area, &ola, json!({ "height": 2 })).await;
    assert_eq!(shrink.0, StatusCode::CONFLICT, "{}", shrink.1);

    // The mark goes to the archive or the trash with its point, and comes back with it. Deleting the point leaves the mark.
    let points = async || app.get(&path, &ola).await["points"].as_array().unwrap().len();
    app.call(Method::PATCH, &plant, &ola, json!({ "archived": true })).await;
    assert_eq!(points().await, 2);
    app.call(Method::PATCH, &plant, &ola, json!({ "archived": false })).await;
    app.call(Method::DELETE, &plant, &ola, Value::Null).await;
    assert_eq!(points().await, 2);
    let back = format!("{garden}/trash/{}/restore", mark["id"].as_str().unwrap());
    assert_eq!(app.call(Method::POST, &back, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.get(&path, &ola).await["points"][0]["plant_id"], mark["id"]);
    let (_, left) = save(json!({ "delete": [id(10), id(1), id(98)] })).await;
    assert_eq!((left["points"].as_array().unwrap().len(), &left["lines"][0]["circuit_id"]), (2, &Value::Null));
    assert_eq!(app.get(&format!("{garden}/plants"), &ola).await.as_array().unwrap().len(), 1);

    assert_eq!(app.call(Method::DELETE, &area, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    let empty = app.get(&path, &ola).await;
    assert_eq!((&empty["points"], &empty["lines"]), (&json!([]), &json!([])));
}

#[sqlx::test]
async fn a_copy_for_the_owner(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let export = format!("{garden}/export");
    app.post(&format!("{garden}/members"), &ola, json!({ "email": "jan@example.com" })).await;
    let link = app.call(Method::PUT, &format!("{garden}/public-link"), &ola, Value::Null).await.1;
    let plant = json!({ "area_id": area, "species_id": species, "x": 1.5, "y": 1, "notes": "=1+1; \"żółta\"" });
    let plant = app.post(&format!("{garden}/plants"), &ola, plant).await["id"].as_str().unwrap().to_owned();
    let task = json!({ "kind": "watering", "plant_id": plant, "due_on": "2026-05-01", "cost": 12.5 });
    app.post(&format!("{garden}/tasks"), &ola, task).await;
    let id = "018f0000-0000-7000-8000-000000000001";
    let texts = [("id", id), ("plant_id", plant.as_str()), ("taken_on", "2024-05-02")];
    app.send_photo(&garden, &ola, &texts, Some(&turned_jpeg(30, 20))).await;

    // Only the owner gets it, not everyone who manages the garden.
    assert_eq!(app.call(Method::GET, &export, &jan, Value::Null).await.0, StatusCode::FORBIDDEN);
    assert_eq!(app.call(Method::GET, &export, "", Value::Null).await.0, StatusCode::UNAUTHORIZED);
    let before = app.get(&garden, &ola).await;
    let copy = app.get(&export, &ola).await;
    assert_eq!(app.get(&garden, &ola).await, before);

    let file = |name: &str| {
        let files = copy["files"].as_array().unwrap();
        files.iter().find(|f| f["name"] == name).unwrap()["content"].as_str().unwrap()
    };
    let picture = copy["pictures"][0]["name"].as_str().unwrap();
    assert!(picture.starts_with("zdjecia/2024-05-02-") && picture.ends_with("-000000000001.jpg"), "{picture}");
    assert_eq!(app.picture(copy["pictures"][0]["path"].as_str().unwrap(), &ola).await.0, StatusCode::OK);
    assert!(file("rosliny.csv").starts_with("\u{feff}Nazwa;Gatunek;Odmiana;Rodzaj;"));
    assert!(file("rosliny.csv").contains(";1,5;1;") && file("rosliny.csv").contains(";\"'=1+1; \"\"żółta\"\"\"\r\n"));
    assert!(file("prace.csv").contains("2026-05-01;;Podlewanie;") && file("prace.csv").contains(";12,5;"));
    assert!(file("zdjecia.csv").contains(&format!("\r\n{picture};2024-05-02;")));
    let all: Value = serde_json::from_str(file("ogrod.json")).unwrap();
    assert_eq!((&all["garden"]["name"], &all["tables"]["photos"][0]["file"]), (&json!("Mój ogród"), &json!(picture)));
    assert_eq!(all["tables"]["plants"][0]["id"], json!(plant));

    // Neither keys nor other people's addresses.
    let text = copy.to_string();
    for secret in [link["public_token"].as_str().unwrap(), "jan@example.com", "ola@example.com", "public_token"] {
        assert!(!text.contains(secret), "{secret}");
    }
    let bare = app.get(&format!("{export}?photos=false"), &ola).await;
    assert_eq!(bare["pictures"], json!([]));

    // A new table with a garden's data has to be in the copy, or left out on purpose.
    let known = all["tables"].as_object().unwrap();
    let tables: Vec<String> = sqlx::query_scalar(
        "SELECT table_name::text FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'garden_id'",
    )
    .fetch_all(&app.db)
    .await
    .unwrap();
    for table in tables {
        let left_out = ["garden_members", "favourites", "trash"].contains(&table.as_str());
        assert!(left_out != known.contains_key(&table), "{table}");
    }
}

#[sqlx::test]
async fn sent_twice_after_a_lost_answer(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let plant = app.post(&format!("{garden}/plants"), &ola, plant).await["id"].clone();
    let id = "018f0000-0000-7000-8000-00000000000a";
    let task =
        json!({ "id": id, "kind": "watering", "due_on": "2026-05-01", "done_on": "2026-05-01", "repeat_days": 7 });
    let seen = json!({ "id": id, "plant_id": plant, "diagnosis": "undetermined", "noticed_on": "2026-05-01" });
    for (list, record) in [("tasks", task), ("occurrences", seen)] {
        let path = format!("{garden}/{list}");
        let (status, first) = app.call(Method::POST, &path, &ola, record.clone()).await;
        assert_eq!((status, &first["id"]), (StatusCode::CREATED, &json!(id)), "{first}");
        assert_eq!(app.call(Method::POST, &path, &ola, record.clone()).await, (StatusCode::OK, first));
        // An id of someone else's record gives nothing away.
        let mut other = record;
        other.as_object_mut().unwrap().remove("plant_id");
        let status = app.call(Method::POST, &format!("{jans}/{list}"), &jan, other).await.0;
        assert_eq!(status, if list == "tasks" { StatusCode::CONFLICT } else { StatusCode::BAD_REQUEST });
    }
    // The next one is planned once.
    let calendar = app.get(&format!("{garden}/calendar?from=2026-05-01&to=2026-05-31"), &ola).await;
    let planned = calendar["tasks"].as_array().unwrap().iter().filter(|t| t["done_on"].is_null()).count();
    assert_eq!(planned, 1);
}

#[sqlx::test]
async fn work_in_a_section_with_a_product(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let jan = app.user("jan@example.com").await;
    let (garden, ..) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let at = |path: &str| format!("{garden}/{path}");
    let id = |v: &Value| v["id"].as_str().unwrap().to_owned();
    let section = id(&app.post(&at("sections"), &ola, json!({ "number": 1, "name": "Warzywnik" })).await);
    let product = id(&app.post(&at("products"), &ola, json!({ "name": "Biohumus", "category": "fertilizer" })).await);
    let work = json!({ "kind": "fertilizing", "due_on": "2026-05-01", "repeat_days": 14, "section_id": section, "product_id": product });

    let of_jans = app.call(Method::POST, &format!("{jans}/tasks"), &jan, work.clone()).await;
    assert_eq!(of_jans.0, StatusCode::BAD_REQUEST);
    let task = id(&app.post(&at("tasks"), &ola, work).await);
    let done = app.post(&at(&format!("tasks/{task}/complete")), &ola, json!({ "done_on": "2026-05-02" })).await;
    let next = &done["next"];
    assert_eq!((&next["section_id"], &next["product_id"]), (&json!(section), &json!(product)));
    let there = app.get(&at(&format!("tasks?section_id={section}")), &ola).await;
    assert_eq!(there.as_array().unwrap().len(), 2);

    let next = at(&format!("tasks/{}", id(next)));
    let changed = app.call(Method::PATCH, &next, &ola, json!({ "product_id": null })).await.1;
    assert_eq!((&changed["section_id"], &changed["product_id"]), (&json!(section), &Value::Null));
    // The work outlives both.
    app.call(Method::DELETE, &at(&format!("sections/{section}")), &ola, json!({})).await;
    app.call(Method::DELETE, &at(&format!("products/{product}")), &ola, json!({})).await;
    let left = app.get(&at("tasks"), &ola).await;
    assert_eq!(left.as_array().unwrap().len(), 2);
    assert!(left.as_array().unwrap().iter().all(|t| t["section_id"].is_null() && t["product_id"].is_null()));
}

/// What a browser and a chat do in the sign-in of a chat.
impl TestApp {
    async fn send(&self, method: Method, path: &str, cookie: &str, form: &[(&str, &str)]) -> (Response, String) {
        let body = reqwest::Url::parse_with_params("http://x", form).unwrap().query().unwrap_or_default().to_owned();
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::COOKIE, cookie)
            .header(header::CONTENT_TYPE, "application/x-www-form-urlencoded")
            .body(Body::from(body))
            .unwrap();
        let (parts, body) = self.router.clone().oneshot(request).await.unwrap().into_parts();
        let text = String::from_utf8(body.collect().await.unwrap().to_bytes().to_vec()).unwrap();
        (Response::from_parts(parts, Body::empty()), text)
    }

    async fn ask(&self, changes: &[(&str, &str)]) -> (Response, String) {
        let mut asked = vec![
            ("client_id", CHAT),
            ("redirect_uri", CHAT_BACK),
            ("response_type", "code"),
            ("code_challenge", CHALLENGE),
            ("code_challenge_method", "S256"),
            ("state", "chat's state"),
            ("scope", "garden"),
            ("resource", "https://garden.test/mcp"),
        ];
        for (field, value) in changes {
            asked.retain(|(f, _)| f != field);
            asked.push((field, value));
        }
        let url = reqwest::Url::parse_with_params("https://garden.test/oauth/authorize", asked).unwrap();
        self.send(Method::GET, &format!("/oauth/authorize?{}", url.query().unwrap()), "", &[]).await
    }

    /// Asks and agrees: the browser's cookie, and the state and nonce that Google gets.
    async fn agree(&self) -> (String, String, String) {
        let (response, page) = self.ask(&[]).await;
        assert_eq!(response.status(), StatusCode::OK, "{page}");
        let cookie = response.headers()[header::SET_COOKIE].to_str().unwrap().split(';').next().unwrap().to_owned();
        let request = page.split("name=\"request\" value=\"").nth(1).unwrap().split('"').next().unwrap();
        let (other_browser, _) = self.send(Method::POST, "/oauth/consent", "", &[("request", request)]).await;
        assert_eq!(other_browser.status(), StatusCode::BAD_REQUEST);
        // Agreeing can't be left out.
        let skipped = [("state", request), ("id_token", "x")];
        assert_eq!(
            self.send(Method::POST, "/oauth/google", &cookie, &skipped).await.0.status(),
            StatusCode::BAD_REQUEST
        );
        let (response, _) = self.send(Method::POST, "/oauth/consent", &cookie, &[("request", request)]).await;
        let google = answer(response.headers()[header::LOCATION].to_str().unwrap());
        assert_eq!(google["client_id"], CLIENT_ID);
        assert_eq!(google["redirect_uri"], "https://garden.test/oauth/google");
        (cookie, google["state"].clone(), google["nonce"].clone())
    }

    async fn google_says(&self, cookie: &str, state: &str, id_token: &str) -> (StatusCode, String) {
        let form = [("state", state), ("id_token", id_token)];
        let (response, page) = self.send(Method::POST, "/oauth/google", cookie, &form).await;
        (response.status(), page)
    }

    async fn code(&self, email: &str) -> String {
        let (cookie, state, nonce) = self.agree().await;
        let (status, page) = self.google_says(&cookie, &state, &id_token(email, json!({ "nonce": nonce }))).await;
        assert_eq!(status, StatusCode::OK, "{page}");
        let url = page.split("content=\"0;url=").nth(1).unwrap().split('"').next().unwrap().replace("&amp;", "&");
        assert!(url.starts_with(CHAT_BACK), "{url}");
        let answer = answer(&url.replace("&#39;", "'"));
        assert_eq!((&*answer["state"], &*answer["iss"]), ("chat's state", "https://garden.test"));
        answer["code"].clone()
    }

    async fn token(&self, form: &[(&str, &str)]) -> (StatusCode, Value) {
        let (response, body) = self.send(Method::POST, "/oauth/token", "", form).await;
        (response.status(), serde_json::from_str(&body).unwrap())
    }

    async fn redeem(&self, code: &str) -> (StatusCode, Value) {
        self.token(&[
            ("grant_type", "authorization_code"),
            ("client_id", CHAT),
            ("code", code),
            ("redirect_uri", CHAT_BACK),
            ("code_verifier", VERIFIER),
            ("resource", "https://garden.test/mcp"),
        ])
        .await
    }

    async fn renew(&self, refresh: &str) -> (StatusCode, Value) {
        self.token(&[("grant_type", "refresh_token"), ("client_id", CHAT), ("refresh_token", refresh)]).await
    }

    /// Connects a chat and gives its access and refresh tokens.
    async fn connect(&self, email: &str) -> (String, String) {
        let (status, tokens) = self.redeem(&self.code(email).await).await;
        assert_eq!(status, StatusCode::OK, "{tokens}");
        (tokens["access_token"].as_str().unwrap().to_owned(), tokens["refresh_token"].as_str().unwrap().to_owned())
    }

    async fn mcp(&self, token: &str, method: &str, params: Value) -> (StatusCode, Value) {
        let request = Request::post("/mcp")
            .header(header::HOST, "garden.test")
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "application/json")
            .header(header::ACCEPT, "application/json, text/event-stream")
            .body(Body::from(json!({ "jsonrpc": "2.0", "id": 1, "method": method, "params": params }).to_string()))
            .unwrap();
        let response = self.router.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap_or(Value::Null))
    }

    /// The answer of a tool, or its error.
    async fn tool(&self, token: &str, name: &str, arguments: Value) -> Result<Value, String> {
        let (status, answer) = self.mcp(token, "tools/call", json!({ "name": name, "arguments": arguments })).await;
        assert_eq!(status, StatusCode::OK, "{answer}");
        if answer["result"]["content"][0]["type"] == "image" {
            return Ok(answer["result"]["content"][0].clone());
        }
        let text = answer["result"]["content"][0]["text"].as_str().unwrap_or_else(|| panic!("{answer}"));
        if answer["result"]["isError"] == true {
            Err(text.to_owned())
        } else {
            Ok(serde_json::from_str(text).unwrap_or_else(|_| json!(text)))
        }
    }
}

fn answer(url: &str) -> std::collections::HashMap<String, String> {
    reqwest::Url::parse(url).unwrap().query_pairs().into_owned().collect()
}

#[sqlx::test]
async fn a_chat_finds_out_how_to_get_access(db: PgPool) {
    let app = TestApp::new(db);
    let response = app.router.clone().oneshot(Request::post("/mcp").body(Body::empty()).unwrap()).await.unwrap();
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
    let told = response.headers()[header::WWW_AUTHENTICATE].to_str().unwrap();
    assert!(told.contains("resource_metadata=\"https://garden.test/.well-known/oauth-protected-resource/mcp\""));
    let resource = app.get("/.well-known/oauth-protected-resource/mcp", "").await;
    assert_eq!(resource["resource"], "https://garden.test/mcp");
    assert_eq!(resource["authorization_servers"], json!(["https://garden.test"]));
    let server = app.get("/.well-known/oauth-authorization-server", "").await;
    assert_eq!(server["issuer"], "https://garden.test");
    assert_eq!(server["code_challenge_methods_supported"], json!(["S256"]));
    assert_eq!(server["client_id_metadata_document_supported"], true);
}

#[sqlx::test]
async fn only_a_known_chat_may_ask(db: PgPool) {
    let app = TestApp::new(db);
    let (response, page) = app.ask(&[]).await;
    assert!(page.contains("Chat &lt;Test&gt;") && page.contains("chatgpt.com"), "{page}");
    assert_eq!(response.headers()[header::X_FRAME_OPTIONS], "DENY");
    // Nobody is sent to an address that isn't known.
    for unknown in [("client_id", "https://evil.example/oauth/client.json"), ("redirect_uri", "https://evil.example/")]
    {
        let (response, _) = app.ask(&[unknown]).await;
        assert_eq!(response.status(), StatusCode::BAD_REQUEST);
        assert!(!response.headers().contains_key(header::LOCATION));
    }
    for (change, error) in [
        (("code_challenge_method", "plain"), "invalid_request"),
        (("response_type", "token"), "unsupported_response_type"),
        (("resource", "https://other.test/mcp"), "invalid_target"),
    ] {
        let (response, _) = app.ask(&[change]).await;
        let back = answer(response.headers()[header::LOCATION].to_str().unwrap());
        assert_eq!((&*back["error"], &*back["iss"]), (error, "https://garden.test"));
    }
}

#[sqlx::test]
async fn a_chat_gets_in_only_through_the_users_sign_in(db: PgPool) {
    let app = TestApp::new(db.clone());
    let (cookie, state, nonce) = app.agree().await;
    let right = json!({ "nonce": nonce });
    let token = id_token("ola@example.com", right);
    assert_eq!(app.google_says("", &state, &token).await.0, StatusCode::BAD_REQUEST, "another browser");
    let old = id_token("ola@example.com", json!({}));
    assert_eq!(app.google_says(&cookie, &state, &old).await.0, StatusCode::BAD_REQUEST, "a token for the app");
    assert_eq!(app.google_says(&cookie, &format!("{state}A"), &token).await.0, StatusCode::BAD_REQUEST);
    let grants: i64 = sqlx::query_scalar("SELECT count(*) FROM oauth_grants").fetch_one(&db).await.unwrap();
    assert_eq!(grants, 0);

    let code = app.code("ola@example.com").await;
    let form =
        [("grant_type", "authorization_code"), ("client_id", CHAT), ("code", &*code), ("redirect_uri", CHAT_BACK)];
    let wrong = [form.as_slice(), &[("code_verifier", "wrong")]].concat();
    assert_eq!(app.token(&wrong).await.1["error"], "invalid_grant");
    let (status, tokens) = app.redeem(&code).await;
    assert_eq!((status, &tokens["token_type"]), (StatusCode::OK, &json!("Bearer")));
    let access = tokens["access_token"].as_str().unwrap();
    app.tool(access, "read_garden", json!({ "path": "/v1/gardens" })).await.unwrap();
    // A code that comes twice was stolen, so what it gave ends.
    assert_eq!(app.redeem(&code).await.1["error"], "invalid_grant");
    assert_eq!(app.mcp(access, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn a_chats_access_is_renewed_and_ended(db: PgPool) {
    let app = TestApp::new(db.clone());
    let ola = app.user("ola@example.com").await;
    let (access, refresh) = app.connect("ola@example.com").await;

    // It opens only /mcp, and nothing else opens /mcp.
    for path in ["/v1/gardens", "/v1/me", "/v1/me/connections"] {
        assert_eq!(app.call(Method::GET, path, &access, Value::Null).await.0, StatusCode::UNAUTHORIZED, "{path}");
    }
    let key = app.post("/v1/me/agent-key", &ola, Value::Null).await["key"].as_str().unwrap().to_owned();
    for other in [&ola, &key, &refresh] {
        assert_eq!(app.mcp(other, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);
    }

    // Twice at once is fine; much later the same token means that someone else has it.
    let renewed = app.renew(&refresh).await.1["access_token"].as_str().unwrap().to_owned();
    assert_eq!(app.renew(&refresh).await.0, StatusCode::OK);
    app.tool(&renewed, "read_garden", json!({ "path": "/v1/gardens" })).await.unwrap();
    sqlx::query("UPDATE oauth_tokens SET used_at = used_at - interval '2 minutes'").execute(&db).await.unwrap();
    assert_eq!(app.renew(&refresh).await.1["error"], "invalid_grant");
    assert_eq!(app.mcp(&renewed, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);

    let (access, refresh) = app.connect("ola@example.com").await;
    let chats = app.get("/v1/me/connections", &ola).await;
    assert_eq!((chats.as_array().unwrap().len(), &chats[0]["name"]), (1, &json!("Chat <Test>")));
    // Nobody else can end it, and the user can, at once.
    let jan = app.user("jan@example.com").await;
    let path = format!("/v1/me/connections/{}", chats[0]["id"].as_str().unwrap());
    app.call(Method::DELETE, &path, &jan, Value::Null).await;
    app.tool(&access, "read_garden", json!({ "path": "/v1/gardens" })).await.unwrap();
    assert_eq!(app.call(Method::DELETE, &path, &ola, Value::Null).await.0, StatusCode::NO_CONTENT);
    assert_eq!(app.mcp(&access, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(app.renew(&refresh).await.1["error"], "invalid_grant");

    // So does the chat itself, and time.
    let (access, refresh) = app.connect("ola@example.com").await;
    app.send(Method::POST, "/oauth/revoke", "", &[("token", &refresh)]).await;
    assert_eq!(app.mcp(&access, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);
    let (access, _) = app.connect("ola@example.com").await;
    sqlx::query("UPDATE oauth_tokens SET expires_at = now()").execute(&db).await.unwrap();
    assert_eq!(app.mcp(&access, "tools/list", json!({})).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(app.get("/v1/me/connections", &ola).await, json!([]));
}

#[sqlx::test]
async fn a_chat_sees_the_tools(db: PgPool) {
    let app = TestApp::new(db);
    let (access, _) = app.connect("ola@example.com").await;
    let hello =
        json!({ "protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": { "name": "t", "version": "1" } });
    let (_, answer) = app.mcp(&access, "initialize", hello).await;
    assert_eq!(answer["result"]["protocolVersion"], "2025-06-18");
    assert!(answer["result"]["instructions"].as_str().unwrap().contains("garden_guide"));
    let (_, answer) = app.mcp(&access, "tools/list", json!({})).await;
    let tools = answer["result"]["tools"].as_array().unwrap();
    let writing: Vec<_> =
        tools.iter().filter(|t| t["annotations"]["readOnlyHint"] != true).map(|t| &t["name"]).collect();
    assert_eq!(writing, ["change_garden", "delete_from_garden", "file_upload_address"]);
    let guide = app.tool(&access, "garden_guide", json!({})).await.unwrap();
    assert!(guide.as_str().unwrap().contains("read_garden"));
    let list = app.tool(&access, "describe_api", json!({})).await.unwrap();
    assert!(list.as_str().unwrap().contains("POST /v1/gardens/{garden_id}/plants/batch"));
    let (_, answer) = app.mcp(&access, "tools/call", json!({ "name": "nothing", "arguments": {} })).await;
    assert!(answer["error"].is_object(), "{answer}");
}

#[sqlx::test]
async fn a_chat_works_on_the_users_gardens(db: PgPool) {
    let app = TestApp::new(db);
    let (ola, jan) = (app.user("ola@example.com").await, app.user("jan@example.com").await);
    let (garden, area, species) = app.garden(&ola).await;
    let (jans, ..) = app.garden(&jan).await;
    let (chat, _) = app.connect("ola@example.com").await;
    let read = |path: String| app.tool(&chat, "read_garden", json!({ "path": path }));
    let change = |method: &str, path: String, body: Value| {
        app.tool(&chat, "change_garden", json!({ "method": method, "path": path, "body": body }))
    };
    let delete = |arguments: Value| app.tool(&chat, "delete_from_garden", arguments);

    // Only her own.
    let gardens = read("/v1/gardens".to_owned()).await.unwrap();
    assert_eq!((gardens.as_array().unwrap().len(), &gardens[0]["name"]), (1, &json!("Mój ogród")));
    assert!(read(jans.clone()).await.unwrap_err().starts_with("404"));
    assert!(change("PATCH", jans.clone(), json!({ "name": "x" })).await.unwrap_err().starts_with("404"));
    assert!(delete(json!({ "path": jans })).await.unwrap_err().starts_with("404"));
    app.get(&jans, &jan).await;
    // Her access itself isn't the chat's.
    for path in ["/v1/me/agent-key", "/v1/me/connections", "/healthz", "/openapi.json"] {
        assert!(read(path.to_owned()).await.is_err(), "{path}");
    }

    // Reading a part of a list.
    let list = json!({ "path": format!("{garden}/species"), "fields": ["name"], "limit": 2, "offset": 1 });
    let some = app.tool(&chat, "read_garden", list).await.unwrap();
    let all = app.get(&format!("{garden}/species"), &ola).await;
    assert_eq!(some["total"], all.as_array().unwrap().len());
    assert_eq!(some["items"], json!([{ "name": all[1]["name"] }, { "name": all[2]["name"] }]));

    // Many at once, and what is wrong with them.
    let batch = format!("{garden}/plants/batch");
    let plant = json!({ "area_id": area, "species_id": species, "x": 1, "y": 1 });
    let made = change("POST", batch.clone(), json!({ "create": [plant, plant, plant] })).await.unwrap();
    let ids: Vec<_> = made["created"].as_array().unwrap().iter().map(|p| p["id"].clone()).collect();
    let wrong = change("POST", batch.clone(), json!({ "create": [{ "area_id": area }] })).await.unwrap_err();
    assert!(wrong.starts_with("400") && wrong.contains("create[0]: missing field"), "{wrong}");
    assert!(change("GET", garden.clone(), Value::Null).await.is_err());
    assert!(change("PUT", batch.clone(), json!({})).await.unwrap_err().contains("only POST"));

    // Deleting has its own tool.
    let hidden = json!({ "delete": ids });
    assert!(change("POST", batch.clone(), hidden).await.unwrap_err().contains("delete_from_garden"));
    assert_eq!(app.get(&format!("{garden}/plants"), &ola).await.as_array().unwrap().len(), 3);
    delete(json!({ "path": batch, "ids": ids[..2] })).await.unwrap();
    let one = format!("{garden}/plants/{}", ids[2].as_str().unwrap());
    assert_eq!(delete(json!({ "path": one })).await.unwrap(), "done");
    assert_eq!(app.get(&format!("{garden}/plants"), &ola).await, json!([]));
    assert!(delete(json!({ "path": garden, "ids": ids })).await.is_err());
    app.get(&garden, &ola).await;

    // An answer that is too long says how to ask for less.
    let notes = "Podlewaj. ".repeat(150);
    let many: Vec<_> = (0..100)
        .map(|n| json!({ "name": format!("Roślina {n}"), "emoji": "🌱", "kind": "herb", "notes": notes }))
        .collect();
    let made = change("POST", format!("{garden}/species/batch"), json!({ "create": many })).await.unwrap();
    assert!(made.as_str().unwrap().starts_with("done; the answer is too long"), "{made}");
    let long = read(format!("{garden}/species")).await.unwrap_err();
    assert!(long.contains("too long") && long.contains("emoji"), "{long}");
}

#[sqlx::test]
async fn a_chat_sends_and_sees_photos(db: PgPool) {
    let app = TestApp::new(db);
    let ola = app.user("ola@example.com").await;
    let (garden, _, species) = app.garden(&ola).await;
    let (chat, _) = app.connect("ola@example.com").await;
    let photos = format!("{garden}/photos");
    let given = app.tool(&chat, "file_upload_address", json!({ "path": photos })).await.unwrap();
    let path = given["url"].as_str().unwrap().strip_prefix("https://garden.test").unwrap().to_owned();
    let texts = [("species_id", &*species), ("taken_on", "2026-05-01")];
    let file = turned_jpeg(40, 30);
    let (test, texts, file) = (&app, &texts, &file);
    let send = |path: String| async move { test.send_form(Method::POST, &path, "", texts, Some(file)).await.0 };
    assert_eq!(send(path.clone()).await, StatusCode::CREATED);
    let all = app.get(&photos, &ola).await;
    let image = format!("{photos}/{}/image?size=small", all[0]["id"].as_str().unwrap());
    let seen = app.tool(&chat, "read_garden", json!({ "path": image })).await.unwrap();
    assert_eq!(seen["mimeType"], "image/jpeg");

    // A form without a file goes through the usual tool.
    let sighting = json!({ "method": "POST", "path": format!("{garden}/sightings"), "body": { "name": "Jeż" } });
    app.tool(&chat, "change_garden", sighting).await.unwrap();
    assert_eq!(app.get(&format!("{garden}/sightings"), &ola).await[0]["name"], "Jeż");

    // Only where files go, and only as long as the chat has access.
    assert!(app.tool(&chat, "file_upload_address", json!({ "path": garden })).await.is_err());
    assert_eq!(send("/uploads/wrong".to_owned()).await, StatusCode::FORBIDDEN);
    sqlx::query("DELETE FROM oauth_grants").execute(&app.db).await.unwrap();
    assert_eq!(send(path).await, StatusCode::FORBIDDEN);
}
