//! The gardens for chats (Claude, ChatGPT), over the Model Context Protocol. There are too many operations for a tool each, so
//! the tools take the path of one, as the guide for agents gives it, and pass it on to the same router that everyone uses. What
//! the API can do, a chat can do at once, with the same checks. Reading, changing and deleting are separate tools, so that a
//! user can let a chat do one of them without asking.
use std::{fmt::Write, sync::Arc};

use axum::{
    Router,
    body::{Body, Bytes, to_bytes},
    extract::{Request, State},
    http::{HeaderMap, HeaderValue, Method, StatusCode, header, request::Parts},
    middleware::{Next, from_fn_with_state},
    response::{IntoResponse, Response},
    routing::post,
};
use base64::{
    Engine,
    engine::general_purpose::{STANDARD, URL_SAFE_NO_PAD},
};
use chrono::{DateTime, TimeDelta, Utc};
use reqwest::Url;
use rmcp::{
    ErrorData, RoleServer, ServerHandler,
    model::{
        CallToolRequestParams, CallToolResponse, CallToolResult, ContentBlock, Implementation, JsonObject,
        ListToolsResult, MetaObject, PaginatedRequestParams, ServerCapabilities, ServerConfig, Tool, ToolAnnotations,
    },
    service::RequestContext,
    transport::streamable_http_server::{
        StreamableHttpServerConfig, StreamableHttpService, session::local::LocalSessionManager,
    },
};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use serde_json::{Map, Value, json};
use tower::ServiceExt;
use uuid::Uuid;

use super::{AGENT_GUIDE, icons, oauth::SCOPE, openapi};
use crate::{
    AppState,
    auth::Principal,
    error::{ApiError, ApiResult},
    extract::Path,
};

/// The rules a chat gets with the tools.
const RULES: &str = include_str!("../../skills/garden/MCP.md");
/// The longest answer in characters: chats take little more, and it is a lot of reading for them already.
const MAX_ANSWER: usize = 60_000;
/// The largest picture shown to a chat; the app's own have about 0.5 MB.
const MAX_PICTURE: usize = 3 * 1024 * 1024;
/// More than any answer of the API.
const MAX_BODY: usize = 64 * 1024 * 1024;
/// The API itself takes no longer JSON, but for icons.
const MAX_REQUEST: usize = if icons::MAX_BODY > 2 << 20 { icons::MAX_BODY } else { 2 << 20 };
/// How long files can be sent to an address given to a chat.
const UPLOAD_MINUTES: i64 = 15;
const FORM: &str = "multipart/form-data";

/// `api` has the operations.
pub fn routes(state: &AppState, api: Router) -> Router<AppState> {
    let server = Server { state: state.clone(), api: api.clone(), operations: Arc::new(Operations::new()) };
    // Each request stands alone, so a new version of the API can take over at any moment. The names of hosts are checked by
    // Traefik, and a request without a token gets nowhere.
    let config = StreamableHttpServerConfig::default()
        .with_legacy_session_mode(false)
        .with_json_response(true)
        .with_max_request_body_bytes(MAX_REQUEST)
        .disable_allowed_hosts();
    let service =
        StreamableHttpService::new(move || Ok(server.clone()), Arc::new(LocalSessionManager::default()), config);
    let upload = move |State(state): State<AppState>, Path(ticket): Path<String>, request: Request| async move {
        upload(&state, api, &ticket, request).await
    };
    Router::new()
        .route_service("/mcp", service)
        .route_layer(from_fn_with_state(state.clone(), only_chats))
        .route("/uploads/{ticket}", post(upload))
}

/// Finds out whose gardens they are before anything is read, and tells a chat without access where to get it.
async fn only_chats(State(state): State<AppState>, mut request: Request, next: Next) -> Response {
    match Principal::of_chat(request.headers(), &state).await {
        Ok(user) => {
            request.extensions_mut().insert(user);
            next.run(request).await
        }
        Err(e) => {
            let mut response = e.into_response();
            if response.status() == StatusCode::UNAUTHORIZED
                && let Some(url) = &state.public_url
                && let Ok(value) = HeaderValue::from_str(&format!(
                    r#"Bearer resource_metadata="{url}/.well-known/oauth-protected-resource/mcp", scope="{SCOPE}""#
                ))
            {
                response.headers_mut().insert(header::WWW_AUTHENTICATE, value);
            }
            response
        }
    }
}

/// Asks the API as this user.
async fn ask(
    api: Router,
    user: Principal,
    method: Method,
    url: &str,
    headers: HeaderMap,
    body: Body,
) -> ApiResult<Response> {
    let mut request =
        Request::builder().method(method).uri(url).body(body).map_err(|e| ApiError::bad_request(e.to_string()))?;
    *request.headers_mut() = headers;
    request.extensions_mut().insert(user);
    let Ok(response) = api.oneshot(request).await;
    Ok(response)
}

/// An address to send files to for one operation, given to a chat because it can't put them in a tool.
#[derive(Serialize, Deserialize)]
struct Upload {
    grant_id: Uuid,
    put: bool,
    path: String,
    until: DateTime<Utc>,
}

async fn upload(state: &AppState, api: Router, ticket: &str, request: Request) -> ApiResult<Response> {
    let gone = || ApiError::Forbidden("this address has expired or is wrong; ask for a new one".to_owned());
    let sealed = URL_SAFE_NO_PAD.decode(ticket).map_err(|_| gone())?;
    let upload: Upload =
        state.sealer.open(&sealed).and_then(|text| serde_json::from_str(&text).ok()).ok_or_else(gone)?;
    if upload.until < Utc::now() {
        return Err(gone());
    }
    let user = Principal::of_grant_id(upload.grant_id, state).await.map_err(|e| match e {
        ApiError::Unauthorized => gone(),
        e => e,
    })?;
    let method = if upload.put { Method::PUT } else { Method::POST };
    let mut headers = HeaderMap::new();
    if let Some(form) = request.headers().get(header::CONTENT_TYPE) {
        headers.insert(header::CONTENT_TYPE, form.clone());
    }
    ask(api, user, method, &upload.path, headers, request.into_body()).await
}

/// What the API can do, from its own description.
struct Operations {
    paths: Map<String, Value>,
    schemas: Map<String, Value>,
}

const METHODS: [&str; 5] = ["get", "post", "put", "patch", "delete"];

impl Operations {
    fn new() -> Self {
        let mut doc = serde_json::to_value(openapi(None)).expect("OpenAPI document serializes");
        let mut take = |at: &str| match doc.pointer_mut(at).map(Value::take) {
            Some(Value::Object(map)) => map,
            _ => Map::new(),
        };
        let (mut paths, schemas) = (take("/paths"), take("/components/schemas"));
        // Signing in, and access itself, are the user's.
        paths.retain(|path, _| !path.starts_with("/v1/auth/") && (path == "/v1/me" || !path.starts_with("/v1/me/")));
        Self { paths, schemas }
    }

    /// The operations at a real path or one with `{names}`; of several, the one that is most literally the same.
    fn at(&self, path: &str) -> Option<(&str, &Value)> {
        let asked: Vec<&str> = path.split('/').collect();
        self.paths
            .iter()
            .filter_map(|(template, item)| {
                let parts: Vec<&str> = template.split('/').collect();
                let fits = parts.len() == asked.len()
                    && parts.iter().zip(&asked).all(|(p, a)| p == a || (p.starts_with('{') && !a.is_empty()));
                fits.then(|| (parts.iter().zip(&asked).filter(|(p, a)| p == a).count(), &**template, item))
            })
            .max_by_key(|(same, ..)| *same)
            .map(|(_, template, item)| (template, item))
    }

    fn find(&self, method: &Method, path: &str) -> ApiResult<&Value> {
        let none = || ApiError::bad_request(format!("there is no {path}; `describe_api` lists what there is"));
        let (template, item) = self.at(path).ok_or_else(none)?;
        item.get(method.as_str().to_lowercase()).ok_or_else(|| {
            let there: Vec<String> =
                METHODS.iter().filter(|m| item.get(**m).is_some()).map(|m| m.to_uppercase()).collect();
            ApiError::bad_request(format!("{template} has no {method}, only {}", there.join(", ")))
        })
    }

    /// One line for each operation.
    fn list(&self) -> String {
        let mut list = String::new();
        for (path, item) in &self.paths {
            for method in METHODS {
                if let Some(operation) = item.get(method) {
                    let about = operation["summary"].as_str().unwrap_or_default();
                    let _ = writeln!(list, "{} {path}: {about}", method.to_uppercase());
                }
            }
        }
        list
    }

    /// The operations of one path with their fields and all the schemas they name.
    fn describe(&self, path: &str) -> ApiResult<String> {
        let (template, item) = self.at(path).ok_or_else(|| {
            ApiError::bad_request(format!("there is no {path}; without a path `describe_api` lists what there is"))
        })?;
        let mut operations = Map::new();
        for method in METHODS {
            let Some(operation) = item.get(method) else { continue };
            let mut told = Map::new();
            for field in ["summary", "description", "parameters", "requestBody"] {
                if let Some(value) = operation.get(field) {
                    told.insert(field.to_owned(), value.clone());
                }
            }
            let good = operation["responses"].as_object().into_iter().flatten().find(|(s, _)| s.starts_with('2'));
            if let Some(answer) = good.and_then(|(_, response)| response.get("content")) {
                told.insert("answer".to_owned(), answer.clone());
            }
            operations.insert(format!("{} {template}", method.to_uppercase()), told.into());
        }
        let operations = Value::Object(operations);
        let mut schemas = Map::new();
        let mut look = vec![&operations];
        while let Some(value) = look.pop() {
            match value {
                Value::Object(map) => {
                    let named = map.get("$ref").and_then(Value::as_str).and_then(|r| r.rsplit('/').next());
                    if let Some((name, schema)) = named.and_then(|n| self.schemas.get_key_value(n))
                        && schemas.insert(name.clone(), schema.clone()).is_none()
                    {
                        look.push(schema);
                    }
                    look.extend(map.values());
                }
                Value::Array(items) => look.extend(items),
                _ => {}
            }
        }
        Ok(json!({ "operations": operations, "schemas": schemas }).to_string())
    }
}

/// Whether an operation takes a form rather than JSON.
fn takes_form(operation: &Value) -> bool {
    operation["requestBody"]["content"].get(FORM).is_some()
}

/// Keeps only the fields at these paths (`name`, `tasks.due_on`), going through lists.
fn keep(value: &mut Value, fields: &[&str]) {
    match value {
        Value::Array(items) => items.iter_mut().for_each(|item| keep(item, fields)),
        Value::Object(map) => map.retain(|name, value| {
            let mut inside = Vec::new();
            for field in fields {
                match field.split_once('.') {
                    None if field == name => return true,
                    Some((first, rest)) if first == name => inside.push(rest),
                    _ => {}
                }
            }
            keep(value, &inside);
            !inside.is_empty()
        }),
        _ => {}
    }
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Read {
    path: String,
    #[serde(default)]
    fields: Vec<String>,
    offset: Option<usize>,
    limit: Option<usize>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Change {
    method: String,
    path: String,
    #[serde(default)]
    body: Value,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Delete {
    path: String,
    #[serde(default)]
    ids: Vec<Uuid>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct OnePath {
    path: String,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Describe {
    path: Option<String>,
}

fn given<T: DeserializeOwned>(given: Value) -> ApiResult<T> {
    serde_json::from_value(given).map_err(|e| ApiError::bad_request(e.to_string()))
}

#[derive(Clone)]
struct Server {
    state: AppState,
    api: Router,
    operations: Arc<Operations>,
}

/// An answer of the API.
struct Answer {
    status: StatusCode,
    kind: String,
    body: Bytes,
}

impl Answer {
    /// The JSON in it, or `None` when there is nothing; what went wrong as an error.
    fn json(&self) -> ApiResult<Option<Value>> {
        let value = serde_json::from_slice(&self.body).ok();
        if self.status.is_success() {
            return Ok(value);
        }
        let why = value.as_ref().and_then(|v| v["message"].as_str()).unwrap_or("it did not work").to_owned();
        Err(ApiError::BadRequest(format!("{}: {why}", self.status.as_u16())))
    }
}

/// The path and query of an operation; anything a URL can't have, such as a space, is written as it should be.
fn address(path: &str) -> ApiResult<Url> {
    let mut url = Url::parse("http://api").and_then(|base| base.join(path)).ok();
    if let Some(url) = &mut url {
        url.set_fragment(None);
    }
    url.filter(|u| {
        path.starts_with('/') && u.host_str() == Some("api") && u.port().is_none() && u.path().starts_with("/v1/")
    })
    .ok_or_else(|| ApiError::bad_request("path: give one that starts with /v1/, such as /v1/gardens"))
}

/// What `address` gave, without the made-up host.
fn of(url: &Url) -> &str {
    url.as_str().strip_prefix("http://api").unwrap_or_default()
}

impl Server {
    /// The answer of a tool, or `None` when there is no such tool.
    async fn call(&self, name: &str, user: Principal, arguments: Value) -> Option<ApiResult<ContentBlock>> {
        Some(match name {
            "garden_guide" => Ok(ContentBlock::text(guide())),
            "describe_api" => self.describe(arguments).map(ContentBlock::text),
            "read_garden" => self.read(user, arguments).await,
            "change_garden" => self.change(user, arguments).await.map(ContentBlock::text),
            "delete_from_garden" => self.delete(user, arguments).await.map(ContentBlock::text),
            "file_upload_address" => self.upload(&user, arguments).map(ContentBlock::text),
            _ => return None,
        })
    }

    fn describe(&self, arguments: Value) -> ApiResult<String> {
        match given::<Describe>(arguments)?.path {
            Some(path) => self.operations.describe(path.split('?').next().unwrap_or_default()),
            None => Ok(self.operations.list()),
        }
    }

    async fn ask(&self, user: Principal, method: Method, url: &Url, kind: &str, body: Vec<u8>) -> ApiResult<Answer> {
        let mut headers = HeaderMap::new();
        if !body.is_empty() {
            headers.insert(header::CONTENT_TYPE, HeaderValue::from_str(kind).expect("a type of content"));
        }
        let response = ask(self.api.clone(), user, method, of(url), headers, body.into()).await?;
        let status = response.status();
        let kind = response.headers().get(header::CONTENT_TYPE).and_then(|v| v.to_str().ok()).unwrap_or_default();
        let kind = kind.split(';').next().unwrap_or_default().to_owned();
        let body = to_bytes(response.into_body(), MAX_BODY).await.map_err(|e| ApiError::Internal(e.into()))?;
        Ok(Answer { status, kind, body })
    }

    async fn read(&self, user: Principal, arguments: Value) -> ApiResult<ContentBlock> {
        let read: Read = given(arguments)?;
        let url = address(&read.path)?;
        self.operations.find(&Method::GET, url.path())?;
        let answer = self.ask(user, Method::GET, &url, "", Vec::new()).await?;
        if answer.status.is_success() && answer.kind != "application/json" {
            if !answer.kind.starts_with("image/") {
                return Err(ApiError::bad_request(format!(
                    "it is a file ({}), which can't be shown here",
                    answer.kind
                )));
            }
            if answer.body.len() > MAX_PICTURE {
                return Err(ApiError::bad_request("the picture is too large to show here"));
            }
            return Ok(ContentBlock::image(STANDARD.encode(&answer.body), answer.kind));
        }
        let mut value = answer.json()?.unwrap_or(Value::Null);
        let all = value.as_array().map(Vec::len);
        if let Value::Array(items) = &mut value {
            let from = read.offset.unwrap_or(0).min(items.len());
            let to = from.saturating_add(read.limit.unwrap_or(usize::MAX)).min(items.len());
            *items = items.drain(from..to).collect();
        } else if read.offset.is_some() || read.limit.is_some() {
            return Err(ApiError::bad_request("offset and limit work only for a list, and this is one record"));
        }
        if !read.fields.is_empty() {
            keep(&mut value, &read.fields.iter().map(String::as_str).collect::<Vec<_>>());
        }
        let text = value.to_string();
        let long = text.chars().count();
        if long > MAX_ANSWER {
            let one = if let Value::Array(items) = &value { items.first() } else { Some(&value) };
            let names: Vec<&str> =
                one.and_then(Value::as_object).into_iter().flatten().map(|(name, _)| &**name).collect();
            return Err(ApiError::bad_request(format!(
                "the answer is too long ({long} characters, at most {MAX_ANSWER}). Ask for less: with the filters of this operation, with `fields` (there are: {}){}",
                names.join(", "),
                all.map(|n| format!(", or with `limit` and `offset` (there are {n} records)")).unwrap_or_default(),
            )));
        }
        Ok(ContentBlock::text(match all {
            // So that a part isn't taken for the whole.
            Some(all) if read.offset.is_some() || read.limit.is_some() => {
                format!(r#"{{"total":{all},"items":{text}}}"#)
            }
            _ => text,
        }))
    }

    async fn change(&self, user: Principal, arguments: Value) -> ApiResult<String> {
        let change: Change = given(arguments)?;
        let method = match change.method.to_uppercase().as_str() {
            "POST" => Method::POST,
            "PUT" => Method::PUT,
            "PATCH" => Method::PATCH,
            _ => return Err(ApiError::bad_request("method: POST, PUT or PATCH")),
        };
        let url = address(&change.path)?;
        let operation = self.operations.find(&method, url.path())?;
        // Some chats send an object as text.
        let body = match change.body {
            Value::String(text) => {
                serde_json::from_str(&text).map_err(|e| ApiError::bad_request(format!("body: {e}")))?
            }
            body => body,
        };
        if body.get("delete").is_some_and(|ids| !ids.is_null() && ids.as_array().is_none_or(|ids| !ids.is_empty())) {
            return Err(ApiError::bad_request("nothing was changed: delete with `delete_from_garden` and its `ids`"));
        }
        let (kind, body) = if takes_form(operation) {
            form(&body)?
        } else if body.is_null() {
            (String::new(), Vec::new())
        } else {
            ("application/json".to_owned(), body.to_string().into_bytes())
        };
        done(&self.ask(user, method, &url, &kind, body).await?)
    }

    async fn delete(&self, user: Principal, arguments: Value) -> ApiResult<String> {
        let delete: Delete = given(arguments)?;
        let url = address(&delete.path)?;
        if delete.ids.is_empty() {
            self.operations.find(&Method::DELETE, url.path())?;
            return done(&self.ask(user, Method::DELETE, &url, "", Vec::new()).await?);
        }
        // Many at once are a change with a list of what to delete.
        let method = if url.path().ends_with("/batch") {
            Method::POST
        } else if url.path().ends_with("/utilities") {
            Method::PATCH
        } else {
            return Err(ApiError::bad_request("ids: only for a path that ends with /batch or /utilities"));
        };
        self.operations.find(&method, url.path())?;
        let body = json!({ "delete": delete.ids }).to_string().into_bytes();
        done(&self.ask(user, method, &url, "application/json", body).await?)
    }

    fn upload(&self, user: &Principal, arguments: Value) -> ApiResult<String> {
        let OnePath { path } = given(arguments)?;
        let url = address(&path)?;
        let (_, item) = self.operations.at(url.path()).unwrap_or(("", &Value::Null));
        let method = ["post", "put"].into_iter().find(|m| item.get(m).is_some_and(takes_form));
        let method = method.ok_or_else(|| {
            ApiError::bad_request(
                "no files can be sent there; one can to a path such as /v1/gardens/{garden_id}/photos",
            )
        })?;
        let public = self.state.public_url.as_deref();
        let public = public.ok_or_else(|| ApiError::Unavailable("PUBLIC_URL is not set on this server".to_owned()))?;
        let until = Utc::now() + TimeDelta::minutes(UPLOAD_MINUTES);
        let upload = Upload { grant_id: user.credential_id, put: method == "put", path: of(&url).to_owned(), until };
        let ticket = self.state.sealer.seal(&serde_json::to_string(&upload).expect("it serializes"));
        Ok(json!({
            "url": format!("{public}/uploads/{}", URL_SAFE_NO_PAD.encode(ticket)),
            "until": until,
            "how": "POST a form (multipart/form-data) there for each file, e.g. curl -F file=@photo.jpg -F taken_on=2026-05-01 -F plant_id=… '<url>'. It needs no other sign-in, so don't show the address to anyone else.",
        })
        .to_string())
    }
}

/// What came of a change. It can't be refused for its length any more, so a long one has only ids.
fn done(answer: &Answer) -> ApiResult<String> {
    let Some(mut value) = answer.json()? else { return Ok("done".to_owned()) };
    let text = value.to_string();
    if text.chars().count() <= MAX_ANSWER {
        return Ok(text);
    }
    if let Value::Object(map) = &mut value {
        map.values_mut().filter(|v| v.is_array()).for_each(|items| keep(items, &["id"]));
        map.retain(|name, value| name == "id" || value.is_array());
    } else {
        keep(&mut value, &["id"]);
    }
    let text = value.to_string();
    let ids = if text.chars().count() <= MAX_ANSWER { &*text } else { "" };
    Ok(format!("done; the answer is too long to show, so read what you need with read_garden. The ids: {ids}"))
}

/// The fields of a JSON object as a form, without files.
fn form(body: &Value) -> ApiResult<(String, Vec<u8>)> {
    let fields = body.as_object().ok_or_else(|| ApiError::bad_request("body: give an object with the fields"))?;
    let end = hex::encode(rand::random::<[u8; 16]>());
    let mut form = String::new();
    for (name, value) in fields {
        let value = match value {
            Value::Null => continue,
            Value::String(text) => text.clone(),
            Value::Array(_) | Value::Object(_) => {
                return Err(ApiError::bad_request(format!("{name}: a form takes only simple values")));
            }
            value => value.to_string(),
        };
        if !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
            return Err(ApiError::bad_request(format!("{name}: there is no such field")));
        }
        let _ = write!(form, "--{end}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n");
    }
    let _ = write!(form, "--{end}--\r\n");
    Ok((format!("{FORM}; boundary={end}"), form.into_bytes()))
}

/// The guide for agents without how to connect with a key, which a chat doesn't need.
fn guide() -> String {
    let rest = AGENT_GUIDE.find("## Ground rules").map_or(AGENT_GUIDE, |at| &AGENT_GUIDE[at..]);
    format!(
        "# Garden: a guide for AI agents

The guide gives operations as `METHOD /path` with a body. Do them with the tools:

- `GET`: `read_garden` with the `path` and its query. It shows pictures too. Lists can be long: narrow them with the filters, with
  `fields` and with `limit`.
- `POST`, `PUT`, `PATCH`: `change_garden` with `method`, `path` and `body`. For operations that take a form, give its fields in
  `body` in the same way, without the file.
- `DELETE`: `delete_from_garden`. In place of `\"delete\": […]` in a batch, give it the path of the batch and the `ids`.
- Sending a file (a photo, a document): `file_upload_address` gives an address for a program that can send it. When you can't run
  one, ask the user to add the photo in the app.
- `<API_URL>` and keys are not needed here. All fields of an operation: `describe_api` with its path.

{rest}"
    )
}

impl ServerHandler for Server {
    fn get_info(&self) -> ServerConfig {
        ServerConfig::new(ServerCapabilities::builder().enable_tools().build())
            .with_server_info(Implementation::new("garden", env!("CARGO_PKG_VERSION")).with_title("Ogród"))
            .with_instructions(RULES)
    }

    async fn list_tools(
        &self,
        _: Option<PaginatedRequestParams>,
        _: RequestContext<RoleServer>,
    ) -> Result<ListToolsResult, ErrorData> {
        Ok(ListToolsResult::with_all_items(tools()))
    }

    async fn call_tool(
        &self,
        call: CallToolRequestParams,
        context: RequestContext<RoleServer>,
    ) -> Result<CallToolResponse, ErrorData> {
        let user = context.extensions.get::<Parts>().and_then(|p| p.extensions.get::<Principal>()).cloned();
        let user = user.ok_or_else(|| ErrorData::internal_error("nobody is signed in", None))?;
        let arguments = Value::Object(call.arguments.unwrap_or_default());
        let Some(answer) = self.call(&call.name, user, arguments).await else {
            return Err(ErrorData::invalid_params("there is no such tool", None));
        };
        Ok(match answer {
            Ok(content) => CallToolResult::success(vec![content]),
            Err(e) => CallToolResult::error(vec![ContentBlock::text(e.message())]),
        }
        .into())
    }
}

/// What a tool does, for the chat to decide whether to ask the user first.
#[derive(Clone, Copy, PartialEq)]
enum Does {
    Read,
    /// Also writes over what there was, and can share a garden or report a bug.
    Change,
    Delete,
}

fn tool(name: &'static str, title: &str, does: Does, description: &'static str, fields: Value, needed: Value) -> Tool {
    let object = |value: Value| -> JsonObject { serde_json::from_value(value).expect("an object") };
    let schema = json!({ "type": "object", "properties": fields, "required": needed, "additionalProperties": false });
    let access = json!({ "securitySchemes": [{ "type": "oauth2", "scopes": [SCOPE] }] });
    let hints = ToolAnnotations::with_title(title)
        .read_only(does == Does::Read)
        .destructive(does != Does::Read)
        .idempotent(does != Does::Change)
        .open_world(does == Does::Change);
    Tool::new(name, description, object(schema))
        .with_title(title)
        .with_annotations(hints)
        .with_meta(MetaObject(object(access)))
}

fn tools() -> Vec<Tool> {
    let text = |about: &str| json!({ "type": "string", "description": about });
    vec![
        tool(
            "garden_guide",
            "Instrukcja",
            Does::Read,
            "What a garden in the app consists of, the paths of its operations, and how to do common work: translating names, adding plants, planning care, pests and diseases, harvests, crop rotation. Read it once before the first other tool.",
            json!({}),
            json!([]),
        ),
        tool(
            "describe_api",
            "Opis operacji",
            Does::Read,
            "Without a path: every operation in one line each. With a path: its operations with all parameters, fields and answers.",
            json!({ "path": text("Such as /v1/gardens/{garden_id}/plants/batch, with names in braces or real ids") }),
            json!([]),
        ),
        tool(
            "read_garden",
            "Czytaj ogród",
            Does::Read,
            "Reads from the user's gardens (GET): plants, the plan, tasks, the calendar, health, harvests, weather and the rest. Shows photos too, from a path that ends with /image. `/v1/gardens` lists the gardens with their ids.",
            json!({
                "path": text("With its query, such as /v1/gardens/{garden_id}/tasks?open=true"),
                "fields": { "type": "array", "items": { "type": "string" }, "description": "Only these fields of each record, to make a long answer short: `name`, or `tasks.due_on` for one inside another" },
                "limit": { "type": "integer", "minimum": 1, "description": "At most so many records of a list. The answer then says how many there are in `total`" },
                "offset": { "type": "integer", "minimum": 0, "description": "How many records of a list to skip" },
            }),
            json!(["path"]),
        ),
        tool(
            "change_garden",
            "Zmień ogród",
            Does::Change,
            "Adds and changes records in the user's gardens (POST, PUT, PATCH), one or, with a path that ends with /batch, up to 1000 at once, all or none. Before a big change, and before sharing a garden or reporting a bug of the app, show the user what you will do and wait for their yes. Deletes nothing.",
            json!({
                "method": { "type": "string", "enum": ["POST", "PUT", "PATCH"] },
                "path": text("Such as /v1/gardens/{garden_id}/species/batch"),
                "body": { "type": "object", "description": "The fields, as in the guide or describe_api. Leave it out when the operation has none" },
            }),
            json!(["method", "path"]),
        ),
        tool(
            "delete_from_garden",
            "Usuń z ogrodu",
            Does::Delete,
            "Deletes one record by its path (DELETE), or many by their `ids` with a path that ends with /batch. Plants and photos stay in the trash for 30 days; the rest can't be brought back. Ask the user first, unless they named what to delete.",
            json!({
                "path": text("Such as /v1/gardens/{garden_id}/tasks/{id}, or /v1/gardens/{garden_id}/tasks/batch with `ids`"),
                "ids": { "type": "array", "items": { "type": "string", "format": "uuid" }, "description": "What to delete, for a path that ends with /batch or /utilities" },
            }),
            json!(["path"]),
        ),
        tool(
            "file_upload_address",
            "Adres do wysłania pliku",
            Does::Change,
            "An address where a program you can run, such as curl, can send files for 15 minutes: photos, documents of tools, a report with a screenshot. Useless in a chat that can't run programs.",
            json!({ "path": text("The operation that takes the files, such as /v1/gardens/{garden_id}/photos") }),
            json!(["path"]),
        ),
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_only_the_asked_fields() {
        let mut value = json!([{ "id": 1, "name": "a", "tasks": [{ "id": 2, "due_on": "x" }], "n": { "a": 1 } }]);
        keep(&mut value, &["name", "tasks.due_on"]);
        assert_eq!(value, json!([{ "name": "a", "tasks": [{ "due_on": "x" }] }]));
    }

    #[test]
    fn finds_operations() {
        let operations = Operations::new();
        let id = "00000000-0000-4000-8000-000000000001";
        let at = |path: String| operations.at(&path).map(|(template, _)| template.to_owned());
        assert_eq!(at(format!("/v1/gardens/{id}/plants/batch")).unwrap(), "/v1/gardens/{garden_id}/plants/batch");
        assert_eq!(at(format!("/v1/gardens/{id}/plants/{id}")).unwrap(), "/v1/gardens/{garden_id}/plants/{id}");
        for hidden in ["/v1/me/agent-key", "/v1/me/connections", "/v1/auth/google", "/v1/nothing"] {
            assert_eq!(at(hidden.to_owned()), None);
        }
        assert!(operations.describe("/v1/gardens/{garden_id}/plants").unwrap().contains("planted_on"));
    }

    #[test]
    fn only_paths_of_the_api() {
        for wrong in ["v1/gardens", "//evil.example/v1/x", "https://evil.example/v1/x", "/healthz", "/v1/../healthz"] {
            assert!(address(wrong).is_err(), "{wrong}");
        }
        assert_eq!(of(&address("/v1/places?q=Góra Kalwaria").unwrap()), "/v1/places?q=G%C3%B3ra%20Kalwaria");
    }

    #[test]
    fn the_guide_has_no_keys() {
        let guide = guide();
        assert!(guide.contains("## Ground rules") && !guide.contains("garden_agent_"));
    }
}
