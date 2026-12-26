//! Axum extractors whose rejections use the API's JSON error format.
use std::time::Duration;

use axum::extract::{FromRequest, FromRequestParts, Request};
use serde::de::DeserializeOwned;

use crate::error::ApiError;

/// How long a JSON body may take to arrive, so that unfinished requests don't stay in memory.
const MAX_JSON_TIME: Duration = Duration::from_secs(30);

pub struct Json<T>(pub T);

impl<T: DeserializeOwned, S: Send + Sync> FromRequest<S> for Json<T> {
    type Rejection = ApiError;

    async fn from_request(request: Request, state: &S) -> Result<Self, Self::Rejection> {
        let axum::Json(body) =
            tokio::time::timeout(MAX_JSON_TIME, axum::Json::from_request(request, state))
                .await
                .map_err(|_| ApiError::Unavailable("the request took too long to arrive; try again".to_owned()))??;
        Ok(Self(body))
    }
}

#[derive(FromRequestParts)]
#[from_request(via(axum::extract::Query), rejection(ApiError))]
pub struct Query<T>(pub T);

#[derive(FromRequestParts)]
#[from_request(via(axum::extract::Path), rejection(ApiError))]
pub struct Path<T>(pub T);

impl<T: serde::Serialize> axum::response::IntoResponse for Json<T> {
    fn into_response(self) -> axum::response::Response {
        axum::Json(self.0).into_response()
    }
}

/// The `{id}` in the path of a record that belongs to a garden.
pub struct ItemId(pub uuid::Uuid);

#[derive(serde::Deserialize)]
struct ItemPath {
    id: uuid::Uuid,
}

impl<S: Send + Sync> FromRequestParts<S> for ItemId {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut axum::http::request::Parts, state: &S) -> Result<Self, Self::Rejection> {
        let Path(ItemPath { id }) = Path::from_request_parts(parts, state).await?;
        Ok(Self(id))
    }
}
