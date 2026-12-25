//! Client for PMO (https://github.com/mwalczak/pmo), the issue tracker that ideas and bugs reported in the app go to.
//!
//! PMO is called with the app's key, which never reaches the apps. What can be reported is configured in PMO.
use std::{
    io,
    time::{Duration, Instant},
};

use anyhow::anyhow;
use axum::extract::multipart::Field;
use chrono::{DateTime, Utc};
use futures_util::stream;
use reqwest::{
    Body, Method, RequestBuilder, StatusCode,
    multipart::{Form, Part},
};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use serde_json::json;
use tokio::sync::{Mutex, mpsc};
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{error::ApiError, http, ratelimit::RateLimiter};

/// How long the project's issue types and platforms are kept.
const PROJECT_TTL: Duration = Duration::from_secs(5 * 60);
/// Files are passed on as the user uploads them, so this allows for slow connections.
const UPLOAD_TIMEOUT: Duration = Duration::from_secs(15 * 60);
const REPORTS_PER_MINUTE: u32 = 5;

/// Something the report form offers.
#[derive(Clone, Debug, Serialize, Deserialize, ToSchema)]
pub struct Choice {
    #[schema(example = "bug")]
    pub id: String,
    /// To show as it is, in the users' language.
    #[schema(example = "Błąd")]
    pub label: String,
}

#[derive(Clone, Debug, Deserialize)]
pub struct Project {
    pub key: String,
    pub issue_types: Vec<Choice>,
    pub platforms: Vec<Choice>,
}

/// A report in the issue tracker. It doesn't say who reported it.
#[derive(Debug, Serialize, Deserialize, ToSchema)]
pub struct Report {
    #[schema(example = "GARDEN-12")]
    pub key: String,
    /// One of the `issue_types`.
    #[serde(rename = "type")]
    pub issue_type: String,
    /// `reported`, `accepted`, `in_progress`, `in_review`, `waiting_for_release`, `done`, `wont_fix` or `duplicate`;
    /// the tracker may add others.
    pub status: String,
    pub title: String,
    pub description: Option<String>,
    pub platform: Option<String>,
    pub comment_count: i64,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Serialize, Deserialize, ToSchema)]
pub struct ReportPage {
    pub items: Vec<Report>,
    /// The `offset` of the next page, when there is one.
    pub next_offset: Option<i64>,
}

#[derive(Deserialize)]
pub struct Comment {
    pub id: Uuid,
    pub body: String,
    pub author: CommentAuthor,
    pub created_at: DateTime<Utc>,
}

#[derive(Deserialize)]
pub struct CommentAuthor {
    pub name: Option<String>,
}

pub struct NewReport<'a> {
    pub issue_type: &'a str,
    pub title: &'a str,
    pub description: Option<&'a str>,
    pub platform: Option<&'a str>,
    /// Verified by Google. PMO makes an account for the address and writes to it.
    pub reporter_email: &'a str,
    pub reporter_name: Option<&'a str>,
}

#[derive(Debug)]
pub enum PmoError {
    /// PMO refused what was sent.
    Rejected(String),
    NotFound,
    /// PMO can't be reached, refused the key, or answered with something unexpected.
    Unavailable(anyhow::Error),
}

impl From<PmoError> for ApiError {
    fn from(e: PmoError) -> Self {
        match e {
            PmoError::Rejected(m) => Self::ReportRejected(m),
            PmoError::NotFound => Self::not_found("report"),
            PmoError::Unavailable(e) => {
                tracing::error!(error = ?e, "PMO request failed");
                Self::ReportsUnavailable
            }
        }
    }
}

type PmoResult<T> = Result<T, PmoError>;

pub struct Pmo {
    http: reqwest::Client,
    url: String,
    key: String,
    project: String,
    cached: Mutex<Option<(Project, Instant)>>,
    /// Reports per user, since each one lands on a person's desk.
    pub limiter: RateLimiter,
}

impl Pmo {
    pub fn new(url: String, key: String, project: String) -> anyhow::Result<Self> {
        Ok(Self {
            http: http::client()?,
            url: url.trim_end_matches('/').to_owned(),
            key,
            project,
            cached: Mutex::new(None),
            limiter: RateLimiter::new(REPORTS_PER_MINUTE),
        })
    }

    pub async fn log_connection(&self) {
        match self.project().await {
            Ok(p) => tracing::info!(project = p.key, types = p.issue_types.len(), "reports go to PMO"),
            Err(e) => tracing::error!(error = ?e, "PMO is configured but does not work"),
        }
    }

    /// The project reports go to, with what its form offers.
    pub async fn project(&self) -> PmoResult<Project> {
        let mut cached = self.cached.lock().await;
        if let Some((project, at)) = cached.as_ref()
            && at.elapsed() < PROJECT_TTL
        {
            return Ok(project.clone());
        }
        let path = format!("/v1/projects/{}", self.project);
        let project: Project = self.send(self.request(Method::GET, &path)).await.map_err(|e| match e {
            PmoError::Unavailable(e) => PmoError::Unavailable(e),
            e => PmoError::Unavailable(anyhow!("project {}: {e:?}", self.project)),
        })?;
        *cached = Some((project.clone(), Instant::now()));
        Ok(project)
    }

    /// Reports in the current milestone, newest first; a search looks through all milestones, by relevance.
    pub async fn list(&self, status: Option<&str>, q: Option<&str>, limit: i64, offset: i64) -> PmoResult<ReportPage> {
        let project = self.project().await?;
        let mut query = vec![("limit", limit.to_string()), ("offset", offset.to_string())];
        query.extend(status.map(|s| ("status", s.to_owned())));
        if let Some(q) = q {
            query.extend([("q", q.to_owned()), ("milestone", "all".to_owned())]);
        }
        let path = format!("/v1/projects/{}/issues", project.key);
        let mut page: ReportPage = self.send(self.request(Method::GET, &path).query(&query)).await?;
        // Types that users can't report, such as the admins' to-dos, are internal.
        page.items.retain(|r| project.issue_types.iter().any(|t| t.id == r.issue_type));
        Ok(page)
    }

    /// Public comments on a report, oldest first.
    pub async fn comments(&self, key: &str) -> PmoResult<Vec<Comment>> {
        let project = self.project().await?;
        let number: u32 = key
            .rsplit_once('-')
            .filter(|(p, _)| p.eq_ignore_ascii_case(&project.key))
            .and_then(|(_, n)| n.parse().ok())
            .ok_or(PmoError::NotFound)?;
        self.send(self.request(Method::GET, &format!("/v1/issues/{}-{number}/comments", project.key))).await
    }

    pub async fn report(&self, project: &Project, report: NewReport<'_>) -> PmoResult<Report> {
        let body = json!({
            "type": report.issue_type,
            "title": report.title,
            "description": report.description,
            "platform": report.platform,
            "reporter": { "email": report.reporter_email, "name": report.reporter_name },
        });
        self.send(self.request(Method::POST, &format!("/v1/projects/{}/issues", project.key)).json(&body)).await
    }

    /// Attaches an uploaded file to a report, passing it on as it arrives, so it never has to fit in memory.
    pub async fn attach(&self, key: &str, filename: String, mut field: Field<'_>, max_bytes: usize) -> PmoResult<()> {
        let (tx, rx) = mpsc::channel::<io::Result<axum::body::Bytes>>(2);
        let body = Body::wrap_stream(stream::unfold(rx, |mut rx| async { rx.recv().await.map(|chunk| (chunk, rx)) }));
        let form = Form::new().part("file", Part::stream(body).file_name(filename));
        let request = self
            .request(Method::POST, &format!("/v1/issues/{key}/attachments"))
            .timeout(UPLOAD_TIMEOUT)
            .multipart(form);
        let upload = self.send::<serde_json::Value>(request);
        let pass_on = async move {
            let mut size = 0;
            loop {
                let chunk = match field.chunk().await {
                    Ok(Some(chunk)) => chunk,
                    Ok(None) => return Ok(()),
                    Err(e) => {
                        // Breaks the request off, so PMO doesn't keep half a file.
                        let _ = tx.send(Err(io::Error::other("the upload broke off"))).await;
                        return Err(PmoError::Rejected(e.body_text()));
                    }
                };
                size += chunk.len();
                if size > max_bytes {
                    let _ = tx.send(Err(io::Error::other("too large"))).await;
                    return Err(PmoError::Rejected("the file is too large".to_owned()));
                }
                if tx.send(Ok(chunk)).await.is_err() {
                    // PMO stopped reading; its answer says why.
                    return Ok(());
                }
            }
        };
        tokio::pin!(upload);
        // PMO may answer before it has read the whole file, e.g. when it isn't an image.
        tokio::select! {
            answer = &mut upload => answer?,
            passed = pass_on => {
                passed?;
                upload.await?
            }
        };
        Ok(())
    }

    fn request(&self, method: Method, path: &str) -> RequestBuilder {
        self.http.request(method, format!("{}{path}", self.url)).bearer_auth(&self.key)
    }

    async fn send<T: DeserializeOwned>(&self, request: RequestBuilder) -> PmoResult<T> {
        let unavailable = |e: reqwest::Error| PmoError::Unavailable(e.into());
        let response = request.send().await.map_err(unavailable)?;
        let status = response.status();
        if status.is_success() {
            return response.json().await.map_err(unavailable);
        }
        #[derive(Deserialize)]
        struct ErrorBody {
            message: String,
        }
        let message = response.json::<ErrorBody>().await.map(|e| e.message).unwrap_or_default();
        Err(match status {
            StatusCode::BAD_REQUEST | StatusCode::PAYLOAD_TOO_LARGE | StatusCode::UNSUPPORTED_MEDIA_TYPE => {
                PmoError::Rejected(message)
            }
            StatusCode::NOT_FOUND => PmoError::NotFound,
            _ => PmoError::Unavailable(anyhow!("PMO answered {status}: {message}")),
        })
    }
}
