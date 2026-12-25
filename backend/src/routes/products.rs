use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Query},
    models::{check_room, delete_from, double_option, notes, optional, text},
};

/// A plant protection product the user has, or had. Its label is in the photos with its `product_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Product {
    pub id: Uuid,
    pub name: String,
    #[schema(example = "acetamipryd")]
    pub active_substance: Option<String>,
    /// What it is for.
    #[schema(example = "mszyce na różach")]
    pub purpose: Option<String>,
    /// How much is left, in `unit`.
    pub amount: Option<f64>,
    #[schema(example = "ml")]
    pub unit: Option<String>,
    pub expires_on: Option<NaiveDate>,
    /// Since when there is none left. The product stays for the history.
    pub used_up_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct ProductFilter {
    /// `true`: only those neither used up nor expired. `false`: only the others.
    pub available: Option<bool>,
}

/// List products, by name.
#[utoipa::path(
    get, operation_id = "listProducts", path = "/v1/gardens/{garden_id}/products", tag = "health",
    params(("garden_id" = Uuid, Path), ProductFilter),
    responses((status = 200, body = Vec<Product>), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(filter): Query<ProductFilter>,
) -> ApiResult<Json<Vec<Product>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, filter.available).await?))
}

pub async fn load(db: &mut PgConnection, garden_id: Uuid, available: Option<bool>) -> sqlx::Result<Vec<Product>> {
    sqlx::query_as(
        "SELECT * FROM products WHERE garden_id = $1 AND ($2::bool IS NULL
           OR (used_up_on IS NULL AND COALESCE(expires_on >= CURRENT_DATE, true)) = $2) ORDER BY lower(name), id",
    )
    .bind(garden_id)
    .bind(available)
    .fetch_all(db)
    .await
}

fn check_amount(amount: Option<f64>) -> ApiResult<Option<f64>> {
    match amount {
        Some(a) if !(0.0..=1e9).contains(&a) => Err(ApiError::bad_request("amount must be from 0 to 1000000000")),
        _ => Ok(amount),
    }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateProduct {
    pub name: String,
    pub active_substance: Option<String>,
    pub purpose: Option<String>,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    pub expires_on: Option<NaiveDate>,
    pub used_up_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

/// Add a product.
#[utoipa::path(
    post, operation_id = "createProduct", path = "/v1/gardens/{garden_id}/products", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateProduct,
    responses((status = 201, body = Product), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many products"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateProduct>,
) -> ApiResult<(StatusCode, Json<Product>)> {
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "products").await?;
    let product = sqlx::query_as(
        "INSERT INTO products (id, garden_id, name, active_substance, purpose, amount, unit, expires_on, used_up_on, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 200)?)
    .bind(optional("active_substance", body.active_substance, 300)?)
    .bind(optional("purpose", body.purpose, 1000)?)
    .bind(check_amount(body.amount)?)
    .bind(optional("unit", body.unit, 20)?)
    .bind(body.expires_on)
    .bind(body.used_up_on)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(product)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateProduct {
    pub name: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub active_substance: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub purpose: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub amount: Option<Option<f64>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub unit: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub expires_on: Option<Option<NaiveDate>>,
    /// The day the last of it was used. `null`: there is some again.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub used_up_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a product, or mark it as used up.
#[utoipa::path(
    patch, operation_id = "updateProduct", path = "/v1/gardens/{garden_id}/products/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateProduct,
    responses((status = 200, body = Product), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateProduct>,
) -> ApiResult<Json<Product>> {
    sqlx::query_as(
        "UPDATE products SET name = COALESCE($3, name),
           active_substance = CASE WHEN $4 THEN $5 ELSE active_substance END,
           purpose = CASE WHEN $6 THEN $7 ELSE purpose END,
           amount = CASE WHEN $8 THEN $9 ELSE amount END,
           unit = CASE WHEN $10 THEN $11 ELSE unit END,
           expires_on = CASE WHEN $12 THEN $13 ELSE expires_on END,
           used_up_on = CASE WHEN $14 THEN $15 ELSE used_up_on END,
           notes = CASE WHEN $16 THEN $17 ELSE notes END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 200)).transpose()?)
    .bind(body.active_substance.is_some())
    .bind(optional("active_substance", body.active_substance.flatten(), 300)?)
    .bind(body.purpose.is_some())
    .bind(optional("purpose", body.purpose.flatten(), 1000)?)
    .bind(body.amount.is_some())
    .bind(check_amount(body.amount.flatten())?)
    .bind(body.unit.is_some())
    .bind(optional("unit", body.unit.flatten(), 20)?)
    .bind(body.expires_on.is_some())
    .bind(body.expires_on.flatten())
    .bind(body.used_up_on.is_some())
    .bind(body.used_up_on.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .fetch_optional(&state.db)
    .await?
    .map(Json)
    .ok_or_else(|| ApiError::not_found("product"))
}

/// Delete a product added by mistake, with the photos of its label.
///
/// Refused when it was used in a treatment: set `used_up_on` instead, so the history stays.
#[utoipa::path(
    delete, operation_id = "deleteProduct", path = "/v1/gardens/{garden_id}/products/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "It was used in a treatment"))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let photos: Vec<Uuid> =
        sqlx::query_scalar("DELETE FROM photos WHERE garden_id = $1 AND product_id = $2 RETURNING id")
            .bind(garden_id)
            .bind(id)
            .fetch_all(&mut *tx)
            .await?;
    delete_from(&mut tx, "products", "product", garden_id, id).await.map_err(|e| match e {
        ApiError::BadRequest(_) => ApiError::conflict("this product was used in a treatment; mark it as used up"),
        other => other,
    })?;
    tx.commit().await?;
    for photo in photos {
        state.photos.remove(garden_id, photo).await;
    }
    Ok(StatusCode::NO_CONTENT)
}
