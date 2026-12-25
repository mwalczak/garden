//! Ideas and bugs concerning the app itself, kept in PMO. Anyone signed in can report and see what others reported.
use std::sync::Arc;

use axum::{
    extract::{Multipart, State, multipart::Field},
    http::StatusCode,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use crate::{
    AppState,
    auth::Principal,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path, Query},
    models::{non_blank, text},
    pmo::{Choice, NewReport, Pmo, Report, ReportPage},
};

const MAX_FILES: usize = 3;
const MAX_FILE_BYTES: usize = 50 * 1024 * 1024;
/// The files and some room for the texts.
pub const MAX_BODY: usize = 160 * 1024 * 1024;
/// The largest text field: a description of 5000 characters fits.
const MAX_FIELD_BYTES: usize = 32 * 1024;

fn pmo(state: &AppState) -> ApiResult<&Arc<Pmo>> {
    state.pmo.as_ref().ok_or(ApiError::ReportsUnavailable)
}

/// What the report form offers.
#[derive(Serialize, ToSchema)]
pub struct ReportOptions {
    pub issue_types: Vec<Choice>,
    pub platforms: Vec<Choice>,
}

/// What can be reported, and for which platforms, as set in the issue tracker.
#[utoipa::path(
    get, operation_id = "getReportOptions", path = "/v1/reports/options", tag = "reports",
    responses((status = 200, body = ReportOptions), (status = 503, body = ErrorBody))
)]
pub async fn options(State(state): State<AppState>, _user: Principal) -> ApiResult<Json<ReportOptions>> {
    let project = pmo(&state)?.project().await?;
    Ok(Json(ReportOptions { issue_types: project.issue_types, platforms: project.platforms }))
}

#[derive(Clone, Copy, Deserialize, ToSchema)]
#[serde(rename_all = "snake_case")]
pub enum ReportStatus {
    Open,
    /// Done, rejected or a duplicate.
    Closed,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct ListReports {
    #[param(inline)]
    pub status: Option<ReportStatus>,
    /// Search in titles and descriptions, tolerant of typos and sorted by relevance.
    pub q: Option<String>,
    /// 1 to 50, default 20.
    pub limit: Option<i64>,
    pub offset: Option<i64>,
}

/// What users have reported in the current milestone, newest first; a search covers everything. A page can hold fewer reports than `limit`.
#[utoipa::path(
    get, operation_id = "listReports", path = "/v1/reports", tag = "reports", params(ListReports),
    responses((status = 200, body = ReportPage), (status = 400, body = ErrorBody), (status = 503, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    _user: Principal,
    Query(query): Query<ListReports>,
) -> ApiResult<Json<ReportPage>> {
    let status = query.status.map(|s| match s {
        ReportStatus::Open => "open",
        ReportStatus::Closed => "closed",
    });
    let q = non_blank(query.q).map(|q| text("q", &q, 200)).transpose()?;
    let (limit, offset) = (query.limit.unwrap_or(20).clamp(1, 50), query.offset.unwrap_or(0).max(0));
    Ok(Json(pmo(&state)?.list(status, q.as_deref(), limit, offset).await?))
}

#[derive(Serialize, ToSchema)]
pub struct ReportComment {
    pub id: Uuid,
    pub author: Option<String>,
    pub body: String,
    pub created_at: DateTime<Utc>,
}

/// Comments on a report, oldest first, e.g. why it won't be done.
#[utoipa::path(
    get, operation_id = "listReportComments", path = "/v1/reports/{key}/comments", tag = "reports",
    params(("key" = String, Path, example = "GARDEN-12")),
    responses((status = 200, body = Vec<ReportComment>), (status = 404, body = ErrorBody),
              (status = 503, body = ErrorBody))
)]
pub async fn comments(
    State(state): State<AppState>,
    _user: Principal,
    Path(key): Path<String>,
) -> ApiResult<Json<Vec<ReportComment>>> {
    let comments = pmo(&state)?.comments(&key).await?;
    let comments = comments.into_iter().map(|c| ReportComment {
        id: c.id,
        author: c.author.name,
        body: c.body,
        created_at: c.created_at,
    });
    Ok(Json(comments.collect()))
}

/// The form of `POST /v1/reports`, for the OpenAPI document.
#[derive(ToSchema)]
#[allow(dead_code)]
pub struct ReportForm {
    /// One of the `issue_types`.
    #[schema(example = "bug")]
    r#type: String,
    /// 3 to 200 characters.
    title: String,
    /// At most 5000 characters.
    description: Option<String>,
    /// One of the `platforms`.
    #[schema(example = "web")]
    platform: Option<String>,
    /// Up to 3 images or videos, at most 50 MB each. They must come after the other fields.
    #[schema(value_type = Option<Vec<String>>, format = Binary)]
    files: Option<Vec<u8>>,
}

#[derive(Serialize, ToSchema)]
pub struct CreatedReport {
    #[serde(flatten)]
    pub report: Report,
    /// Names of the files that could not be attached. The report was made anyway.
    pub failed_files: Vec<String>,
}

/// Report an idea or a bug.
///
/// It goes to the issue tracker with the caller's name and e-mail address. The tracker writes to them: the first time
/// with a key for following their reports, later when a report's status changes.
#[utoipa::path(
    post, operation_id = "createReport", path = "/v1/reports", tag = "reports",
    request_body(content = ReportForm, content_type = "multipart/form-data"),
    responses((status = 201, body = CreatedReport), (status = 400, body = ErrorBody),
              (status = 422, body = ErrorBody, description = "Refused by the issue tracker"), (status = 503, body = ErrorBody))
)]
pub async fn create(
    State(state): State<AppState>,
    user: Principal,
    mut form: Multipart,
) -> ApiResult<(StatusCode, Json<CreatedReport>)> {
    let pmo = pmo(&state)?;
    let mut fields = Fields::default();
    let mut created: Option<CreatedReport> = None;
    let mut files = 0;
    loop {
        let field = match form.next_field().await {
            Ok(Some(field)) => field,
            Ok(None) => break,
            // The report is made already, and saying otherwise would make the user send it again.
            Err(e) if created.is_some() => {
                tracing::warn!(error = e.body_text(), "a report's upload broke off");
                break;
            }
            Err(e) => return Err(ApiError::bad_request(e.body_text())),
        };
        if field.name() != Some("files") {
            if created.is_none() {
                fields.read(field).await?;
            }
            continue;
        }
        // Files are passed on as they arrive, so the report has to exist before the first one.
        let created = match &mut created {
            Some(created) => created,
            None => created.insert(send(&state, pmo, &user, &fields).await?),
        };
        let name = field.file_name().unwrap_or("file").to_owned();
        files += 1;
        let media = field.content_type().is_some_and(|t| t.starts_with("image/") || t.starts_with("video/"));
        if files > MAX_FILES || !media {
            created.failed_files.push(name);
            continue;
        }
        if let Err(e) = pmo.attach(&created.report.key, name.clone(), field, MAX_FILE_BYTES).await {
            tracing::warn!(error = ?e, report = created.report.key, "file not attached");
            created.failed_files.push(name);
        }
    }
    let created = match created {
        Some(created) => created,
        None => send(&state, pmo, &user, &fields).await?,
    };
    Ok((StatusCode::CREATED, Json(created)))
}

#[derive(Default)]
struct Fields {
    issue_type: Option<String>,
    title: Option<String>,
    description: Option<String>,
    platform: Option<String>,
}

impl Fields {
    async fn read(&mut self, mut field: Field<'_>) -> ApiResult<()> {
        let bad = |e: axum::extract::multipart::MultipartError| ApiError::bad_request(e.body_text());
        let name = field.name().unwrap_or_default().to_owned();
        let mut bytes = Vec::new();
        while let Some(chunk) = field.chunk().await.map_err(bad)? {
            if bytes.len() + chunk.len() > MAX_FIELD_BYTES {
                return Err(ApiError::bad_request(format!("{name} is too long")));
            }
            bytes.extend_from_slice(&chunk);
        }
        let value = non_blank(Some(
            String::from_utf8(bytes).map_err(|_| ApiError::bad_request(format!("{name} is not UTF-8")))?,
        ));
        match name.as_str() {
            "type" => self.issue_type = value,
            "title" => self.title = value,
            "description" => self.description = value,
            "platform" => self.platform = value,
            _ => {}
        }
        Ok(())
    }
}

/// Checks the fields and makes the report in the caller's name.
async fn send(state: &AppState, pmo: &Pmo, user: &Principal, fields: &Fields) -> ApiResult<CreatedReport> {
    let title = text("title", fields.title.as_deref().unwrap_or_default(), 200)?;
    if title.chars().count() < 3 {
        return Err(ApiError::bad_request("title is too short (at least 3 characters)"));
    }
    let description = fields.description.as_deref().map(|d| text("description", d, 5000)).transpose()?;
    let project = pmo.project().await?;
    let offered = |choices: &[Choice], id: &str| choices.iter().any(|c| c.id == id);
    let issue_type = fields.issue_type.as_deref().unwrap_or_default();
    if !offered(&project.issue_types, issue_type) {
        return Err(ApiError::bad_request(format!("unknown type {issue_type:?}")));
    }
    let platform = fields.platform.as_deref();
    if let Some(platform) = platform.filter(|p| !offered(&project.platforms, p)) {
        return Err(ApiError::bad_request(format!("unknown platform {platform:?}")));
    }
    pmo.limiter.check(user.id).map_err(ApiError::TooManyRequests)?;
    let name: Option<String> =
        sqlx::query_scalar("SELECT name FROM users WHERE id = $1").bind(user.id).fetch_one(&state.db).await?;
    let report = NewReport {
        issue_type,
        title: &title,
        description: description.as_deref(),
        platform,
        reporter_email: &user.email,
        reporter_name: name.as_deref(),
    };
    Ok(CreatedReport { report: pmo.report(&project, report).await?, failed_files: Vec::new() })
}
