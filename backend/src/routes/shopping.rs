use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use super::products::check_amount;
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{ShoppingKind, check_room, delete_from, double_option, notes, optional, text},
};

/// Something to buy for the garden, or bought already.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct ShoppingItem {
    pub id: Uuid,
    #[schema(example = "Lawenda wąskolistna")]
    pub name: String,
    pub kind: ShoppingKind,
    pub amount: Option<f64>,
    #[schema(example = "szt.")]
    pub unit: Option<String>,
    pub notes: Option<String>,
    /// `null` while it is still to buy.
    pub bought_on: Option<NaiveDate>,
}

/// The shopping list: what is still to buy in the order it was added, then what was bought, the latest first.
#[utoipa::path(
    get, operation_id = "listShoppingItems", path = "/v1/gardens/{garden_id}/shopping-items", tag = "shopping",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<ShoppingItem>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<ShoppingItem>>> {
    let items = sqlx::query_as(
        "SELECT * FROM shopping_items WHERE garden_id = $1 ORDER BY bought_on DESC NULLS FIRST, created_at, id",
    )
    .bind(garden_id)
    .fetch_all(&state.db)
    .await?;
    Ok(Json(items))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateShoppingItem {
    pub name: String,
    pub kind: ShoppingKind,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    pub notes: Option<String>,
}

/// Put something on the shopping list.
#[utoipa::path(
    post, operation_id = "createShoppingItem", path = "/v1/gardens/{garden_id}/shopping-items", tag = "shopping",
    params(("garden_id" = Uuid, Path)), request_body = CreateShoppingItem,
    responses((status = 201, body = ShoppingItem), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many items"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateShoppingItem>,
) -> ApiResult<(StatusCode, Json<ShoppingItem>)> {
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "shopping_items").await?;
    let item = sqlx::query_as(
        "INSERT INTO shopping_items (id, garden_id, name, kind, amount, unit, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 200)?)
    .bind(body.kind)
    .bind(check_amount(body.amount)?)
    .bind(optional("unit", body.unit, 20)?)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(item)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateShoppingItem {
    pub name: Option<String>,
    pub kind: Option<ShoppingKind>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub amount: Option<Option<f64>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub unit: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// The day it was bought. `null`: puts it on the list again.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub bought_on: Option<Option<NaiveDate>>,
}

/// Change an item, mark it as bought, or put it on the list again.
#[utoipa::path(
    patch, operation_id = "updateShoppingItem", path = "/v1/gardens/{garden_id}/shopping-items/{id}", tag = "shopping",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateShoppingItem,
    responses((status = 200, body = ShoppingItem), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateShoppingItem>,
) -> ApiResult<Json<ShoppingItem>> {
    sqlx::query_as(
        "UPDATE shopping_items SET name = COALESCE($3, name), kind = COALESCE($4, kind),
           amount = CASE WHEN $5 THEN $6 ELSE amount END, unit = CASE WHEN $7 THEN $8 ELSE unit END,
           notes = CASE WHEN $9 THEN $10 ELSE notes END, bought_on = CASE WHEN $11 THEN $12 ELSE bought_on END,
           updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 200)).transpose()?)
    .bind(body.kind)
    .bind(body.amount.is_some())
    .bind(check_amount(body.amount.flatten())?)
    .bind(body.unit.is_some())
    .bind(optional("unit", body.unit.flatten(), 20)?)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .bind(body.bought_on.is_some())
    .bind(body.bought_on.flatten())
    .fetch_optional(&state.db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("item"))
}

/// Delete an item, on the list or bought.
#[utoipa::path(
    delete, operation_id = "deleteShoppingItem", path = "/v1/gardens/{garden_id}/shopping-items/{id}", tag = "shopping",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "shopping_items", "item", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
