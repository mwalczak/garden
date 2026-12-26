use axum::extract::State;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Path},
    models::text,
};

const MAX_WORKS: usize = 50;

/// What to do in a month of every year. These are hints, not tasks: they have no day and are never overdue or done.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Month {
    /// 1 (January) to 12.
    pub month: i32,
    #[schema(example = json!(["Usuń z drzew zaschnięte owoce (mumie)"]))]
    pub works: Vec<String>,
}

/// List the months that have any works, from January.
#[utoipa::path(
    get, operation_id = "listMonths", path = "/v1/gardens/{garden_id}/months", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Month>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Month>>> {
    let months = sqlx::query_as("SELECT month, works FROM month_works WHERE garden_id = $1 ORDER BY month")
        .bind(garden_id)
        .fetch_all(&state.db)
        .await?;
    Ok(Json(months))
}

#[derive(Deserialize)]
pub struct MonthPath {
    month: i32,
}

#[derive(Deserialize, ToSchema)]
pub struct MonthWorks {
    /// All works of the month, in the order to show them: at most 50, each up to 200 characters. Empty ones are dropped.
    pub works: Vec<String>,
}

/// Set the works of a month. They replace those it had; an empty list clears it.
#[utoipa::path(
    put, operation_id = "setMonth", path = "/v1/gardens/{garden_id}/months/{month}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("month" = i32, Path, description = "1 (January) to 12")),
    request_body = MonthWorks,
    responses((status = 200, body = Month), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn put(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Path(MonthPath { month }): Path<MonthPath>,
    Json(body): Json<MonthWorks>,
) -> ApiResult<Json<Month>> {
    if !(1..=12).contains(&month) {
        return Err(ApiError::bad_request("month must be from 1 to 12"));
    }
    let works = body.works.iter().filter(|work| !work.trim().is_empty());
    let works = works.map(|work| text("a work", work, 200)).collect::<ApiResult<Vec<_>>>()?;
    if works.len() > MAX_WORKS {
        return Err(ApiError::bad_request(format!("a month can have at most {MAX_WORKS} works")));
    }
    if works.is_empty() {
        sqlx::query("DELETE FROM month_works WHERE garden_id = $1 AND month = $2")
            .bind(garden_id)
            .bind(month)
            .execute(&state.db)
            .await?;
    } else {
        sqlx::query(
            "INSERT INTO month_works (garden_id, month, works) VALUES ($1, $2, $3)
             ON CONFLICT (garden_id, month) DO UPDATE SET works = EXCLUDED.works, updated_at = now()",
        )
        .bind(garden_id)
        .bind(month)
        .bind(&works)
        .execute(&state.db)
        .await?;
    }
    Ok(Json(Month { month, works }))
}
