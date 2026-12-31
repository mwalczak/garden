mod areas;
mod auth;
mod beds;
mod calendar;
mod checks;
mod equipment;
mod events;
mod expenses;
mod export;
mod forecasts;
mod gardens;
mod harvests;
mod health;
mod icons;
mod marks;
mod mcp;
mod months;
mod oauth;
mod occurrences;
mod photos;
mod places;
mod plan_versions;
mod plants;
mod problems;
mod products;
mod reports;
mod season_notes;
mod sections;
mod seeds;
mod sharing;
mod shopping;
mod sightings;
mod species;
mod tasks;
mod trash;
mod treatments;
mod utilities;
mod weather;
mod yearly_dates;

use axum::{
    Router,
    body::Bytes,
    extract::DefaultBodyLimit,
    http::{HeaderValue, Method, StatusCode, header},
    response::{Html, IntoResponse, Redirect},
    routing::get,
};
use tower_http::{
    cors::{AllowOrigin, CorsLayer},
    set_header::SetResponseHeaderLayer,
    trace::TraceLayer,
};
use utoipa::{
    Modify, OpenApi,
    openapi::security::{HttpAuthScheme, HttpBuilder, SecurityScheme},
    openapi::{Content, Ref, RefOr, ResponseBuilder},
};
use utoipa_axum::{
    router::{OpenApiRouter, UtoipaMethodRouterExt},
    routes,
};

pub use areas::set_zone;
pub use plan_versions::save_changed as save_changed_plans;
pub use trash::purge as purge_trash;
pub use yearly_dates::insert_default as insert_default_dates;

use crate::AppState;

/// The guide AI agents follow, served with this server's URL filled in.
const AGENT_GUIDE: &str = include_str!("../../skills/garden/SKILL.md");
const AGENT_GUIDE_PATH: &str = "/skills/garden/SKILL.md";

#[derive(OpenApi)]
#[openapi(
    info(
        title = "Garden API",
        description = "Plan a garden and keep its care calendar.\n\n\
People sign in with Google (`POST /v1/auth/google`) and get a session token, sent as `Authorization: Bearer <token>` \
with every other `/v1` request. A user has **gardens**, visible to them and the **members** they invite by e-mail; with its public link, anyone can view a garden. A garden has **areas** (rectangles \
measured in metres, whose square metres are painted with zones), its own list of **species**, **plants** placed on \
the areas, and **tasks**: care work that is planned, done and optionally repeated. The **calendar** brings together \
what was planted, the tasks and the user's own **events** in a range of dates; **yearly dates** are what it reminds of every year. **Season notes** are conclusions for the next season. **Sections** are its numbered parts, of any shape, such as a vegetable garden. **Beds** are places on the areas with the history of their **crops**, for crop rotation. **Utilities** are water and power on the plan, with drip **circuits**. **Photos** show how plants grow over the years. Deleted plants and photos stay in the **trash** for 30 days. **Plan versions** are what the plan looked like before. **Occurrences** \
of pests and diseases (**problems**) on plants or in sections have their **treatments**, with the user's own **products**, and **checks**. The **shopping list** is what to buy for the garden, and **expenses** are small purchases. **Seeds** are the packets the user has. **Harvests** say what was picked and how it tasted. **Equipment** is the tools and machines with their service and papers. **Sightings** are animals seen in the garden. **Tags** can be put on most of it, and each user has their own **favourites**.\n\n\
**AI agents:** chats such as Claude and ChatGPT connect to `/mcp` over the Model Context Protocol and sign the user in with Google. \
Each user also has an agent key (`GET /v1/me/agent-key`), sent the same way as a session token. Read the \
guide at `/skills/garden/SKILL.md`. Species, plants and tasks have `batch` operations for many changes at once.\n\n\
**Reports** are ideas and bugs concerning the app itself; they are kept in PMO, the issue tracker.",
    ),
    modifiers(&BearerAuth),
    security(("session" = [])),
    tags(
        (name = "auth", description = "Signing in and out, and access for AI agents"),
        (name = "gardens", description = "The caller's gardens"),
        (name = "areas", description = "Rectangles of ground and what covers them"),
        (name = "sections", description = "Numbered parts of the garden, of any shape, for its plants and photos"),
        (name = "species", description = "The garden's list of plants to choose from"),
        (name = "plants", description = "Plants placed on the plan"),
        (name = "plan versions", description = "What the plan looked like, to compare years"),
        (name = "trash", description = "Plants and photos deleted in the last 30 days, to bring them back"),
        (name = "icons", description = "Pictures that stand for species: shared ones, and those the garden adds"),
        (name = "utilities", description = "Water and power on the plan: taps, tanks, sprinklers, sockets, and drip circuits"),
        (name = "beds", description = "Places where crops change from year to year, and what grew there"),
        (name = "photos", description = "Photos of plants by the day they were taken, to see how they grow"),
        (name = "health", description = "Pests and diseases of plants, what was done about them, and the user's products"),
        (name = "marks", description = "The caller's favourites, and tags shared by all who manage the garden"),
        (name = "shopping", description = "What to buy for the garden"),
        (name = "seeds", description = "Packets of seeds the user has, and what is left in them"),
        (name = "harvests", description = "What was picked, how it tasted, and whether to grow it again"),
        (name = "expenses", description = "Small purchases for the garden with their receipts"),
        (name = "equipment", description = "Tools and machines, their service, warranties and papers"),
        (name = "sightings", description = "Animals seen in the garden"),
        (name = "sharing", description = "Managing a garden together, and showing it through a public link"),
        (name = "calendar", description = "Plantings and care tasks by date"),
        (name = "reports", description = "Ideas and bugs concerning the app"),
    )
)]
struct ApiDoc;

struct BearerAuth;

impl Modify for BearerAuth {
    fn modify(&self, openapi: &mut utoipa::openapi::OpenApi) {
        openapi.components.get_or_insert_default().add_security_scheme(
            "session",
            SecurityScheme::Http(HttpBuilder::new().scheme(HttpAuthScheme::Bearer).build()),
        );
    }
}

fn api_router() -> OpenApiRouter<AppState> {
    OpenApiRouter::with_openapi(ApiDoc::openapi())
        .routes(routes!(auth::config))
        .routes(routes!(auth::google).layer(DefaultBodyLimit::max(auth::MAX_SIGN_IN)))
        .routes(routes!(auth::sign_out))
        .routes(routes!(auth::me))
        .routes(routes!(auth::agent_key, auth::reset_agent_key))
        .routes(routes!(oauth::connections))
        .routes(routes!(oauth::disconnect))
        .routes(routes!(gardens::list, gardens::create))
        .routes(routes!(gardens::get, gardens::update, gardens::delete))
        .routes(routes!(export::get))
        .routes(routes!(places::find))
        .routes(routes!(weather::get))
        .routes(routes!(weather::years))
        .routes(routes!(weather::forecast))
        .routes(routes!(weather::elsewhere))
        .routes(routes!(weather::forecast_elsewhere))
        .routes(routes!(areas::create))
        .routes(routes!(areas::update, areas::delete))
        .routes(routes!(areas::paint))
        .routes(routes!(sections::mark))
        .routes(routes!(sections::list, sections::create))
        .routes(routes!(sections::update, sections::delete))
        .routes(routes!(species::list, species::create))
        .routes(routes!(species::batch))
        .routes(routes!(species::update, species::delete))
        .routes(routes!(icons::list, icons::create).layer(DefaultBodyLimit::max(icons::MAX_BODY)))
        .routes(routes!(icons::update, icons::delete).layer(DefaultBodyLimit::max(icons::MAX_BODY)))
        .routes(routes!(icons::preview).layer(DefaultBodyLimit::max(icons::MAX_BODY)))
        .routes(routes!(icons::image))
        .routes(routes!(plants::list, plants::create))
        .routes(routes!(plants::batch))
        .routes(routes!(plants::update, plants::delete))
        .routes(routes!(plan_versions::list, plan_versions::create))
        .routes(routes!(plan_versions::get, plan_versions::delete))
        .routes(routes!(trash::list, trash::empty))
        .routes(routes!(trash::restore))
        .routes(routes!(trash::delete))
        .routes(routes!(utilities::get, utilities::save))
        .routes(routes!(beds::list, beds::create))
        .routes(routes!(beds::update, beds::delete))
        .routes(routes!(beds::create_crop))
        .routes(routes!(beds::update_crop, beds::delete_crop))
        .routes(routes!(photos::list, photos::create).layer(DefaultBodyLimit::max(photos::MAX_BODY)))
        .routes(routes!(photos::batch))
        .routes(routes!(photos::update, photos::delete))
        .routes(routes!(photos::image))
        .routes(routes!(health::get))
        .routes(routes!(products::list, products::create))
        .routes(routes!(products::update, products::delete))
        .routes(routes!(products::create_batch))
        .routes(routes!(products::delete_batch))
        .routes(routes!(problems::list, problems::create))
        .routes(routes!(problems::update, problems::delete))
        .routes(routes!(occurrences::list, occurrences::create))
        .routes(routes!(occurrences::get, occurrences::update, occurrences::delete))
        .routes(routes!(treatments::create))
        .routes(routes!(treatments::update, treatments::delete))
        .routes(routes!(checks::list, checks::create))
        .routes(routes!(checks::update, checks::delete))
        .routes(routes!(forecasts::list))
        .routes(routes!(forecasts::accept))
        .routes(routes!(forecasts::reject))
        .routes(routes!(marks::favourites, marks::put_favourite))
        .routes(routes!(marks::tags))
        .routes(routes!(marks::rename_tag, marks::delete_tag))
        .routes(routes!(marks::put_tagged))
        .routes(routes!(shopping::list, shopping::create))
        .routes(routes!(shopping::update, shopping::delete))
        .routes(routes!(seeds::list, seeds::create))
        .routes(routes!(seeds::update, seeds::delete))
        .routes(routes!(harvests::list, harvests::create))
        .routes(routes!(harvests::update, harvests::delete))
        .routes(routes!(expenses::list, expenses::create))
        .routes(routes!(expenses::update, expenses::delete))
        .routes(routes!(equipment::list, equipment::create))
        .routes(routes!(equipment::update, equipment::delete))
        .routes(routes!(equipment::create_entry))
        .routes(routes!(equipment::update_entry, equipment::delete_entry))
        .routes(routes!(equipment::create_document).layer(DefaultBodyLimit::max(photos::MAX_BODY)))
        .routes(routes!(equipment::delete_document))
        .routes(routes!(equipment::document_file))
        .routes(routes!(sightings::list, sightings::create).layer(DefaultBodyLimit::max(photos::MAX_BODY)))
        .routes(routes!(sightings::update, sightings::delete))
        .routes(routes!(sightings::put_photo, sightings::delete_photo).layer(DefaultBodyLimit::max(photos::MAX_BODY)))
        .routes(routes!(sharing::get))
        .routes(routes!(sharing::open_link, sharing::close_link))
        .routes(routes!(sharing::invite))
        .routes(routes!(sharing::remove))
        .routes(routes!(sharing::leave))
        .routes(routes!(sharing::public_garden))
        .routes(routes!(sharing::public_calendar))
        .routes(routes!(calendar::get))
        .routes(routes!(events::list, events::create))
        .routes(routes!(events::update, events::delete))
        .routes(routes!(yearly_dates::list, yearly_dates::create))
        .routes(routes!(yearly_dates::update, yearly_dates::delete))
        .routes(routes!(season_notes::list, season_notes::create))
        .routes(routes!(season_notes::update, season_notes::delete))
        .routes(routes!(months::list))
        .routes(routes!(months::add))
        .routes(routes!(months::update, months::delete))
        .routes(routes!(months::tick))
        .routes(routes!(tasks::list, tasks::create))
        .routes(routes!(tasks::batch))
        .routes(routes!(tasks::update, tasks::delete))
        .routes(routes!(tasks::complete))
        .routes(routes!(tasks::reopen))
        .routes(routes!(reports::options))
        .routes(routes!(reports::list, reports::create).layer(DefaultBodyLimit::max(reports::MAX_BODY)))
        .routes(routes!(reports::comments))
}

/// The OpenAPI document, with `public_url` as its server when given.
pub fn openapi(public_url: Option<&str>) -> utoipa::openapi::OpenApi {
    let (_, mut doc) = api_router().split_for_parts();
    doc.servers = Some(vec![utoipa::openapi::Server::new(public_url.unwrap_or("/"))]);
    // Every operation needs a session or an agent key, except those declared with `security(())`. Responses declared without a
    // description get the standard one for their status.
    let error = |description: &str| {
        ResponseBuilder::new()
            .description(description)
            .content("application/json", Content::new(Some(Ref::from_schema_name("ErrorBody"))))
            .build()
    };
    for item in doc.paths.paths.values_mut() {
        let operations = [&mut item.get, &mut item.post, &mut item.put, &mut item.patch, &mut item.delete];
        for operation in operations.into_iter().flatten() {
            let public = operation.security.as_ref().is_some_and(|s| s.iter().all(|r| r == &Default::default()));
            let responses = &mut operation.responses.responses;
            if !public {
                responses
                    .entry("401".to_owned())
                    .or_insert_with(|| error("Missing, invalid or expired session or agent key").into());
                responses
                    .entry("429".to_owned())
                    .or_insert_with(|| error("Too many requests; see `Retry-After`").into());
            }
            for (status, response) in responses.iter_mut() {
                if let RefOr::T(response) = response
                    && response.description.is_empty()
                {
                    let reason = status.parse().ok().and_then(|s| StatusCode::from_u16(s).ok());
                    response.description = reason.and_then(|s| s.canonical_reason()).unwrap_or("").to_owned();
                }
            }
        }
    }
    doc
}

pub fn app(state: AppState) -> Router {
    // As `Bytes`, which are shared: the router is cloned for each connection.
    let doc = openapi(state.public_url.as_deref()).to_json().expect("OpenAPI document serializes");
    let doc = Bytes::from(doc);
    let guide = Bytes::from(AGENT_GUIDE.replace("<API_URL>", state.public_url.as_deref().unwrap_or("")));
    let origins: Vec<HeaderValue> = state.web_origins.iter().filter_map(|o| o.parse().ok()).collect();
    let cors = CorsLayer::new()
        .allow_origin(AllowOrigin::list(origins))
        .allow_methods([Method::GET, Method::POST, Method::PUT, Method::PATCH, Method::DELETE])
        .allow_headers([header::AUTHORIZATION, header::CONTENT_TYPE])
        .max_age(std::time::Duration::from_secs(3600));
    let (router, _) = api_router().split_for_parts();
    // Chats use the same operations as everyone, through their own copy of the router.
    let chats = mcp::routes(&state, router.clone().with_state(state.clone()));
    router
        .merge(oauth::routes())
        .merge(chats)
        .route("/healthz", get(|| async { "ok" }))
        .route("/openapi.json", get(move || async move { ([(header::CONTENT_TYPE, "application/json")], doc) }))
        .route(
            AGENT_GUIDE_PATH,
            get(move || async move { ([(header::CONTENT_TYPE, "text/markdown; charset=utf-8")], guide) }),
        )
        .route("/", get(|| async { Redirect::to("/docs") }))
        .route("/docs", get(docs))
        .layer(cors)
        .layer(TraceLayer::new_for_http())
        // Browsers and other clients that know it never send a key without encryption.
        .layer(SetResponseHeaderLayer::overriding(
            header::STRICT_TRANSPORT_SECURITY,
            HeaderValue::from_static("max-age=31536000"),
        ))
        .layer(SetResponseHeaderLayer::overriding(header::X_CONTENT_TYPE_OPTIONS, HeaderValue::from_static("nosniff")))
        .with_state(state)
}

async fn docs() -> impl IntoResponse {
    Html(
        r#"<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Garden API</title></head>
<body><redoc spec-url="/openapi.json"></redoc>
<script src="https://cdn.jsdelivr.net/npm/redoc@2.5.0/bundles/redoc.standalone.js"></script></body></html>"#,
    )
}
