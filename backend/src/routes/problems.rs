use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{ProblemKind, check_room, delete_from, double_option, notes, text},
};

/// A pest or a disease in the garden's own list. Each time it was seen on a plant is an occurrence.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Problem {
    pub id: Uuid,
    #[schema(example = "Mszyce")]
    pub name: String,
    pub kind: ProblemKind,
    /// How to recognise and deal with it.
    pub notes: Option<String>,
}

/// List the garden's pests and diseases, by name.
#[utoipa::path(
    get, operation_id = "listProblems", path = "/v1/gardens/{garden_id}/problems", tag = "health",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Problem>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Problem>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id).await?))
}

pub async fn load(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<Problem>> {
    sqlx::query_as("SELECT * FROM problems WHERE garden_id = $1 ORDER BY lower(name)")
        .bind(garden_id)
        .fetch_all(db)
        .await
}

#[derive(Deserialize, ToSchema)]
pub struct CreateProblem {
    pub name: String,
    pub kind: ProblemKind,
    pub notes: Option<String>,
}

/// Add a pest or a disease to the garden's list.
#[utoipa::path(
    post, operation_id = "createProblem", path = "/v1/gardens/{garden_id}/problems", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateProblem,
    responses((status = 201, body = Problem), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken, or too many problems"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateProblem>,
) -> ApiResult<(StatusCode, Json<Problem>)> {
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "problems").await?;
    let problem = sqlx::query_as(
        "INSERT INTO problems (id, garden_id, name, kind, notes) VALUES ($1, $2, $3, $4, $5) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 100)?)
    .bind(body.kind)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(problem)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateProblem {
    pub name: Option<String>,
    pub kind: Option<ProblemKind>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a pest or a disease in the list.
#[utoipa::path(
    patch, operation_id = "updateProblem", path = "/v1/gardens/{garden_id}/problems/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateProblem,
    responses((status = 200, body = Problem), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Name taken"))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateProblem>,
) -> ApiResult<Json<Problem>> {
    sqlx::query_as(
        "UPDATE problems SET name = COALESCE($3, name), kind = COALESCE($4, kind),
           notes = CASE WHEN $5 THEN $6 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 100)).transpose()?)
    .bind(body.kind)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .fetch_optional(&state.db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("problem"))
}

/// Remove a pest or a disease from the list. Refused while there are occurrences or checks of it.
#[utoipa::path(
    delete, operation_id = "deleteProblem", path = "/v1/gardens/{garden_id}/problems/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "It is in the history of a plant"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut db = state.db.acquire().await?;
    delete_from(&mut db, "problems", "problem", garden_id, id).await.map_err(|e| match e {
        ApiError::BadRequest(_) => ApiError::conflict("this problem is in the history of a plant"),
        other => other,
    })?;
    Ok(StatusCode::NO_CONTENT)
}
