use axum::extract::State;
use serde::Deserialize;
use utoipa::IntoParams;

use crate::{
    AppState,
    auth::Principal,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Query},
    models::text,
    places::Place,
};

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct Search {
    /// The start of the name, at least 2 characters.
    pub q: String,
}

/// Find a town or village by name, to say where a garden is. At most 10, the largest first.
#[utoipa::path(
    get, operation_id = "findPlaces", path = "/v1/places", tag = "gardens", params(Search),
    responses((status = 200, body = Vec<Place>), (status = 400, body = ErrorBody),
              (status = 503, body = ErrorBody, description = "The search doesn't work right now"))
)]
pub async fn find(
    State(state): State<AppState>,
    _user: Principal,
    Query(search): Query<Search>,
) -> ApiResult<Json<Vec<Place>>> {
    let q = text("q", &search.q, 100)?;
    if q.chars().count() < 2 {
        return Err(ApiError::bad_request("q must have at least 2 characters"));
    }
    let places = state.places.search(&q).await.map_err(|e| {
        tracing::warn!(error = ?e, "searching for places failed");
        ApiError::Unavailable("the search for places is not available right now".to_owned())
    })?;
    Ok(Json(places))
}
