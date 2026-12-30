//! Small purchases for the garden. The public link shows none of it.
use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    equipment::check_money,
    events::subject,
    photos::{self, Photo},
};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{ExpenseCategory, check_room, delete_from, double_option, notes, text},
};

const MAX_NAME: usize = 200;

/// Something bought for the garden, such as soil. What tools cost is in their `price`, and what their service and other work
/// cost in the `cost` of their entries and of tasks: these are not repeated here.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Expense {
    pub id: Uuid,
    #[schema(example = "Ziemia do pomidorów")]
    pub name: String,
    pub spent_on: NaiveDate,
    /// In the user's currency.
    pub amount: f64,
    pub category: ExpenseCategory,
    /// The plant's species, or the species it was for in general.
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    /// The tool it was for. An expense in `tools` of the day the tool was bought on is the purchase of the tool, which then
    /// counts once.
    pub equipment_id: Option<Uuid>,
    pub notes: Option<String>,
    /// Receipts, oldest first. They aren't among the other photos of the garden.
    #[sqlx(skip)]
    pub photos: Vec<Photo>,
}

/// List the purchases with their receipts, the latest first.
#[utoipa::path(
    get, operation_id = "listExpenses", path = "/v1/gardens/{garden_id}/expenses", tag = "expenses",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Expense>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Expense>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, None).await?))
}

async fn load(db: &mut PgConnection, garden_id: Uuid, id: Option<Uuid>) -> sqlx::Result<Vec<Expense>> {
    let mut all: Vec<Expense> = sqlx::query_as(
        "SELECT * FROM expenses WHERE garden_id = $1 AND ($2::uuid IS NULL OR id = $2)
         ORDER BY spent_on DESC, created_at DESC, id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    for photo in photos::of_things(db, garden_id, "expense_id", id).await? {
        if let Some(one) = all.iter_mut().find(|one| Some(one.id) == photo.expense_id) {
            one.photos.push(photo);
        }
    }
    Ok(all)
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> sqlx::Result<Option<Expense>> {
    Ok(load(db, garden_id, Some(id)).await?.pop())
}

async fn check_equipment(db: &mut PgConnection, garden_id: Uuid, id: Option<Uuid>) -> ApiResult<()> {
    let Some(id) = id else { return Ok(()) };
    let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM equipment WHERE garden_id = $1 AND id = $2)")
        .bind(garden_id)
        .bind(id)
        .fetch_one(db)
        .await?;
    if exists { Ok(()) } else { Err(ApiError::not_found("equipment")) }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateExpense {
    /// A new UUID chosen by the caller. Sending the same expense again then gives back the one already kept.
    pub id: Option<Uuid>,
    #[schema(example = "Ziemia do pomidorów")]
    pub name: String,
    /// The day it was bought, in the user's time zone.
    pub spent_on: NaiveDate,
    pub amount: f64,
    /// `other` when left out.
    pub category: Option<ExpenseCategory>,
    /// The plant it was for.
    pub plant_id: Option<Uuid>,
    /// The species it was for in general. Not needed with `plant_id`.
    pub species_id: Option<Uuid>,
    /// The tool it was for.
    pub equipment_id: Option<Uuid>,
    pub notes: Option<String>,
}

/// Write down a purchase.
///
/// Then send a photo of the receipt with its `expense_id`, if there is one.
#[utoipa::path(
    post, operation_id = "createExpense", path = "/v1/gardens/{garden_id}/expenses", tag = "expenses",
    params(("garden_id" = Uuid, Path)), request_body = CreateExpense,
    responses((status = 201, body = Expense), (status = 200, body = Expense, description = "Sent before, with the same `id`"),
              (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The `id` is taken, or too many expenses"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateExpense>,
) -> ApiResult<(StatusCode, Json<Expense>)> {
    let name = text("name", &body.name, MAX_NAME)?;
    let amount = check_money("amount", Some(body.amount))?;
    let notes = notes(body.notes)?;
    let id = body.id.unwrap_or_else(Uuid::now_v7);
    let mut db = state.db.acquire().await?;
    if let Some(expense) = find(&mut db, garden_id, id).await? {
        return Ok((StatusCode::OK, Json(expense)));
    }
    check_room(&mut db, garden_id, "expenses").await?;
    let (plant_id, species_id) = subject(&mut db, garden_id, body.plant_id, body.species_id).await?;
    check_equipment(&mut db, garden_id, body.equipment_id).await?;
    let created = sqlx::query(
        "INSERT INTO expenses (id, garden_id, name, spent_on, amount, category, species_id, plant_id, equipment_id, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) ON CONFLICT (id) DO NOTHING",
    )
    .bind(id)
    .bind(garden_id)
    .bind(name)
    .bind(body.spent_on)
    .bind(amount)
    .bind(body.category.unwrap_or(ExpenseCategory::Other))
    .bind(species_id)
    .bind(plant_id)
    .bind(body.equipment_id)
    .bind(notes)
    .execute(&mut *db)
    .await?;
    let expense = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::conflict("this expense id is taken"))?;
    Ok((if created.rows_affected() == 0 { StatusCode::OK } else { StatusCode::CREATED }, Json(expense)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateExpense {
    pub name: Option<String>,
    pub spent_on: Option<NaiveDate>,
    pub amount: Option<f64>,
    pub category: Option<ExpenseCategory>,
    /// Another plant, with its species. `null`: the species in general.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub plant_id: Option<Option<Uuid>>,
    /// A species in general, and no plant. `null`: neither.
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub species_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<Uuid>)]
    pub equipment_id: Option<Option<Uuid>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a purchase.
#[utoipa::path(
    patch, operation_id = "updateExpense", path = "/v1/gardens/{garden_id}/expenses/{id}", tag = "expenses",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateExpense,
    responses((status = 200, body = Expense), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateExpense>,
) -> ApiResult<Json<Expense>> {
    let mut db = state.db.acquire().await?;
    let old = find(&mut db, garden_id, id).await?.ok_or_else(|| ApiError::not_found("expense"))?;
    let (plant_id, species_id) = match (body.plant_id, body.species_id) {
        (Some(Some(plant)), _) => subject(&mut db, garden_id, Some(plant), None).await?,
        (_, Some(species)) => subject(&mut db, garden_id, None, species).await?,
        (Some(None), None) => (None, old.species_id),
        (None, None) => (old.plant_id, old.species_id),
    };
    check_equipment(&mut db, garden_id, body.equipment_id.flatten()).await?;
    sqlx::query(
        "UPDATE expenses SET name = COALESCE($3, name), spent_on = COALESCE($4, spent_on), amount = COALESCE($5, amount),
           category = COALESCE($6, category), species_id = $7, plant_id = $8,
           equipment_id = CASE WHEN $9 THEN $10 ELSE equipment_id END, notes = CASE WHEN $11 THEN $12 ELSE notes END,
           updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, MAX_NAME)).transpose()?)
    .bind(body.spent_on)
    .bind(check_money("amount", body.amount)?)
    .bind(body.category)
    .bind(species_id)
    .bind(plant_id)
    .bind(body.equipment_id.is_some())
    .bind(body.equipment_id.flatten())
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .execute(&mut *db)
    .await?;
    find(&mut db, garden_id, id).await?.map(Json).ok_or_else(|| ApiError::not_found("expense"))
}

/// Delete a purchase with its receipts.
#[utoipa::path(
    delete, operation_id = "deleteExpense", path = "/v1/gardens/{garden_id}/expenses/{id}", tag = "expenses",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let files = photos::delete_of_thing(&mut tx, garden_id, "expense_id", id).await?;
    delete_from(&mut tx, "expenses", "expense", garden_id, id).await?;
    tx.commit().await?;
    for id in files {
        state.photos.remove(garden_id, id).await;
    }
    Ok(StatusCode::NO_CONTENT)
}
