use axum::{
    Json,
    extract::rejection::{JsonRejection, PathRejection, QueryRejection},
    http::{StatusCode, header},
    response::{IntoResponse, Response},
};
use serde::Serialize;
use utoipa::ToSchema;

pub type ApiResult<T> = Result<T, ApiError>;

#[derive(Debug)]
pub enum ApiError {
    BadRequest(String),
    Unauthorized,
    /// A Google ID token was refused.
    InvalidCredential(String),
    Forbidden(String),
    NotFound(String),
    Conflict(String),
    /// Seconds until the caller may call again.
    TooManyRequests(u64),
    /// A feature that is not configured on this server.
    Unavailable(String),
    /// The issue tracker refused a report.
    ReportRejected(String),
    /// The issue tracker is not configured or doesn't work.
    ReportsUnavailable,
    Internal(anyhow::Error),
}

/// Every error response has this shape.
#[derive(Serialize, ToSchema)]
pub struct ErrorBody {
    /// Machine-readable code: `bad_request`, `unauthorized`, `forbidden`, `not_found`, `conflict`, `rate_limited`,
    /// `unavailable`, `report_rejected`, `reports_unavailable` or `internal`.
    pub error: &'static str,
    pub message: String,
}

impl ApiError {
    pub fn bad_request(msg: impl Into<String>) -> Self {
        Self::BadRequest(msg.into())
    }
    pub fn not_found(what: &str) -> Self {
        Self::NotFound(format!("{what} not found"))
    }
    pub fn conflict(msg: impl Into<String>) -> Self {
        Self::Conflict(msg.into())
    }

    /// Says which item of a batch the error is about, e.g. `update[3]`.
    pub fn at(self, list: &str, index: usize) -> Self {
        let at = |m| format!("{list}[{index}]: {m}");
        match self {
            Self::BadRequest(m) => Self::BadRequest(at(m)),
            Self::NotFound(m) => Self::NotFound(at(m)),
            Self::Conflict(m) => Self::Conflict(at(m)),
            other => other,
        }
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, error, message) = match self {
            Self::BadRequest(m) => (StatusCode::BAD_REQUEST, "bad_request", m),
            Self::Unauthorized => (
                StatusCode::UNAUTHORIZED,
                "unauthorized",
                "missing, invalid or expired session or agent key; send `Authorization: Bearer <token>`".to_owned(),
            ),
            Self::InvalidCredential(m) => (StatusCode::UNAUTHORIZED, "unauthorized", m),
            Self::Forbidden(m) => (StatusCode::FORBIDDEN, "forbidden", m),
            Self::NotFound(m) => (StatusCode::NOT_FOUND, "not_found", m),
            Self::Conflict(m) => (StatusCode::CONFLICT, "conflict", m),
            Self::TooManyRequests(secs) => {
                let body =
                    ErrorBody { error: "rate_limited", message: format!("too many requests; retry in {secs} s") };
                return (StatusCode::TOO_MANY_REQUESTS, [(header::RETRY_AFTER, secs.to_string())], Json(body))
                    .into_response();
            }
            Self::Unavailable(m) => (StatusCode::SERVICE_UNAVAILABLE, "unavailable", m),
            Self::ReportRejected(m) => (StatusCode::UNPROCESSABLE_ENTITY, "report_rejected", m),
            Self::ReportsUnavailable => (
                StatusCode::SERVICE_UNAVAILABLE,
                "reports_unavailable",
                "reports are not available right now".to_owned(),
            ),
            Self::Internal(e) => {
                tracing::error!(error = ?e, "internal error");
                (StatusCode::INTERNAL_SERVER_ERROR, "internal", "internal error".to_owned())
            }
        };
        (status, Json(ErrorBody { error, message })).into_response()
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(e: sqlx::Error) -> Self {
        if let sqlx::Error::Database(db) = &e {
            match db.code().as_deref() {
                Some("23505") => return Self::conflict("already exists"),
                Some("23503") => return Self::bad_request("refers to something that is not in this garden"),
                Some("23514") => return Self::bad_request(format!("invalid value ({})", db.message())),
                _ => {}
            }
        }
        Self::Internal(e.into())
    }
}

impl From<anyhow::Error> for ApiError {
    fn from(e: anyhow::Error) -> Self {
        Self::Internal(e)
    }
}

impl From<JsonRejection> for ApiError {
    fn from(r: JsonRejection) -> Self {
        Self::BadRequest(r.body_text())
    }
}

impl From<QueryRejection> for ApiError {
    fn from(r: QueryRejection) -> Self {
        Self::BadRequest(r.body_text())
    }
}

impl From<PathRejection> for ApiError {
    fn from(r: PathRejection) -> Self {
        Self::BadRequest(r.body_text())
    }
}
