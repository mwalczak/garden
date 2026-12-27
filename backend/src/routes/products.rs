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
    models::{ProductCategory, check_room, delete_from, double_option, notes, optional, text},
};

/// A fertilizer, a plant protection product or another one the user has, or had, bought or homemade. Its label is in the
/// photos with its `product_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Product {
    pub id: Uuid,
    pub name: String,
    pub category: ProductCategory,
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
    /// When the package was opened.
    pub opened_on: Option<NaiveDate>,
    /// Made by the user. Its recipe stays when it is used up.
    pub homemade: bool,
    /// What it is made of, with amounts and proportions.
    #[schema(example = "1 kg pokrzywy, 10 l wody")]
    pub ingredients: Option<String>,
    /// How it is made, step by step.
    pub recipe: Option<String>,
    #[schema(example = "2 tygodnie")]
    pub preparation_time: Option<String>,
    /// When it was made, oldest first.
    #[sqlx(skip)]
    pub batches: Vec<ProductBatch>,
    /// Since when there is none left. The product stays for the history.
    pub used_up_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

/// One making of a homemade product.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct ProductBatch {
    pub id: Uuid,
    pub product_id: Uuid,
    pub made_on: NaiveDate,
    pub amount: Option<f64>,
    pub unit: Option<String>,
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
    let mut products: Vec<Product> = sqlx::query_as(
        "SELECT * FROM products WHERE garden_id = $1 AND ($2::bool IS NULL
           OR (used_up_on IS NULL AND COALESCE(expires_on >= CURRENT_DATE, true)) = $2) ORDER BY lower(name), id",
    )
    .bind(garden_id)
    .bind(available)
    .fetch_all(&mut *db)
    .await?;
    let batches: Vec<ProductBatch> =
        sqlx::query_as("SELECT * FROM product_batches WHERE garden_id = $1 ORDER BY made_on, created_at, id")
            .bind(garden_id)
            .fetch_all(db)
            .await?;
    for batch in batches {
        if let Some(product) = products.iter_mut().find(|p| p.id == batch.product_id) {
            product.batches.push(batch);
        }
    }
    Ok(products)
}

pub fn check_amount(amount: Option<f64>) -> ApiResult<Option<f64>> {
    match amount {
        Some(a) if !(0.0..=1e9).contains(&a) => Err(ApiError::bad_request("amount must be from 0 to 1000000000")),
        _ => Ok(amount),
    }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateProduct {
    pub name: String,
    /// `protection` when left out.
    pub category: Option<ProductCategory>,
    pub active_substance: Option<String>,
    pub purpose: Option<String>,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    pub expires_on: Option<NaiveDate>,
    pub opened_on: Option<NaiveDate>,
    #[serde(default)]
    pub homemade: bool,
    pub ingredients: Option<String>,
    pub recipe: Option<String>,
    pub preparation_time: Option<String>,
    pub used_up_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

const MAX_RECIPE: usize = 10_000;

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
        "INSERT INTO products (id, garden_id, name, active_substance, purpose, amount, unit, expires_on, used_up_on, notes,
           category, opened_on, homemade, ingredients, recipe, preparation_time)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16) RETURNING *",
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
    .bind(body.category.unwrap_or(ProductCategory::Protection))
    .bind(body.opened_on)
    .bind(body.homemade)
    .bind(optional("ingredients", body.ingredients, MAX_RECIPE)?)
    .bind(optional("recipe", body.recipe, MAX_RECIPE)?)
    .bind(optional("preparation_time", body.preparation_time, 200)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(product)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateProduct {
    pub name: Option<String>,
    pub category: Option<ProductCategory>,
    pub homemade: Option<bool>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub opened_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub ingredients: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub recipe: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub preparation_time: Option<Option<String>>,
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
    let updated = sqlx::query(
        "UPDATE products SET name = COALESCE($3, name),
           active_substance = CASE WHEN $4 THEN $5 ELSE active_substance END,
           purpose = CASE WHEN $6 THEN $7 ELSE purpose END,
           amount = CASE WHEN $8 THEN $9 ELSE amount END,
           unit = CASE WHEN $10 THEN $11 ELSE unit END,
           expires_on = CASE WHEN $12 THEN $13 ELSE expires_on END,
           used_up_on = CASE WHEN $14 THEN $15 ELSE used_up_on END,
           notes = CASE WHEN $16 THEN $17 ELSE notes END,
           category = COALESCE($18, category), homemade = COALESCE($19, homemade),
           opened_on = CASE WHEN $20 THEN $21 ELSE opened_on END,
           ingredients = CASE WHEN $22 THEN $23 ELSE ingredients END,
           recipe = CASE WHEN $24 THEN $25 ELSE recipe END,
           preparation_time = CASE WHEN $26 THEN $27 ELSE preparation_time END, updated_at = now()
         WHERE garden_id = $1 AND id = $2",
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
    .bind(body.category)
    .bind(body.homemade)
    .bind(body.opened_on.is_some())
    .bind(body.opened_on.flatten())
    .bind(body.ingredients.is_some())
    .bind(optional("ingredients", body.ingredients.flatten(), MAX_RECIPE)?)
    .bind(body.recipe.is_some())
    .bind(optional("recipe", body.recipe.flatten(), MAX_RECIPE)?)
    .bind(body.preparation_time.is_some())
    .bind(optional("preparation_time", body.preparation_time.flatten(), 200)?)
    .execute(&state.db)
    .await?;
    if updated.rows_affected() == 0 {
        return Err(ApiError::not_found("product"));
    }
    Ok(Json(find(&mut *state.db.acquire().await?, garden_id, id).await?))
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<Product> {
    let products = load(db, garden_id, None).await?;
    products.into_iter().find(|p| p.id == id).ok_or_else(|| ApiError::not_found("product"))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateBatch {
    /// A homemade product.
    pub product_id: Uuid,
    pub made_on: NaiveDate,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    /// Until when what was made is good.
    pub expires_on: Option<NaiveDate>,
    pub notes: Option<String>,
}

/// Record that a homemade product was made again.
///
/// There is some of it then: `used_up_on` and `opened_on` are cleared, `expires_on` is the new one, and the amount is added
/// to what was left when that is in the same unit and still good.
#[utoipa::path(
    post, operation_id = "createProductBatch", path = "/v1/gardens/{garden_id}/product-batches", tag = "health",
    params(("garden_id" = Uuid, Path)), request_body = CreateBatch,
    responses((status = 201, body = ProductBatch), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many batches"))
)]
pub async fn create_batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateBatch>,
) -> ApiResult<(StatusCode, Json<ProductBatch>)> {
    let amount = check_amount(body.amount)?;
    let unit = optional("unit", body.unit, 20)?;
    let mut tx = state.db.begin().await?;
    check_room(&mut tx, garden_id, "product_batches").await?;
    let homemade: bool =
        sqlx::query_scalar("SELECT homemade FROM products WHERE garden_id = $1 AND id = $2 FOR UPDATE")
            .bind(garden_id)
            .bind(body.product_id)
            .fetch_optional(&mut *tx)
            .await?
            .ok_or_else(|| ApiError::not_found("product"))?;
    if !homemade {
        return Err(ApiError::bad_request("only a homemade product is made in batches"));
    }
    let batch = sqlx::query_as(
        "INSERT INTO product_batches (id, garden_id, product_id, made_on, amount, unit, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.product_id)
    .bind(body.made_on)
    .bind(amount)
    .bind(&unit)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query(
        "UPDATE products SET
           amount = $4 + CASE WHEN used_up_on IS NULL AND unit IS NOT DISTINCT FROM $5
             AND COALESCE(expires_on >= $3, true) THEN COALESCE(amount, 0) ELSE 0 END,
           unit = $5, expires_on = $6, used_up_on = NULL, opened_on = NULL, updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(body.product_id)
    .bind(body.made_on)
    .bind(amount)
    .bind(unit)
    .bind(body.expires_on)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(batch)))
}

/// Delete a batch recorded by mistake. The product's amount stays as it is.
#[utoipa::path(
    delete, operation_id = "deleteProductBatch", path = "/v1/gardens/{garden_id}/product-batches/{id}", tag = "health",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete_batch(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "product_batches", "batch", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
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
