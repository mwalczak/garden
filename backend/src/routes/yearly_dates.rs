use axum::{extract::State, http::StatusCode};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{check_room, delete_from, double_option, notes, text},
};

const MAX_NAME: usize = 200;
const MAX_ICON: usize = 16;

const COLD_DAYS: &str =
    "Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.";
/// The dates a new garden's calendar starts with: month, day, name, icon and notes.
const DEFAULT_DATES: [(i32, i32, &str, &str, &str); 4] = [
    (5, 12, "Pankracy", "❄️", COLD_DAYS),
    (5, 13, "Serwacy", "❄️", COLD_DAYS),
    (5, 14, "Bonifacy", "❄️", COLD_DAYS),
    (5, 15, "Zimna Zośka", "❄️", "Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki."),
];

pub async fn insert_default(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<()> {
    for (month, day, name, icon, notes) in DEFAULT_DATES {
        sqlx::query(
            "INSERT INTO yearly_dates (id, garden_id, month, day, name, icon, notes) VALUES ($1, $2, $3, $4, $5, $6, $7)",
        )
        .bind(Uuid::now_v7())
        .bind(garden_id)
        .bind(month)
        .bind(day)
        .bind(name)
        .bind(icon)
        .bind(notes)
        .execute(&mut *db)
        .await?;
    }
    Ok(())
}

/// A date the calendar reminds of every year, such as the "ice saints" of May. It is not work, so it is never done nor
/// overdue.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct YearlyDate {
    pub id: Uuid,
    /// 1 (January) to 12.
    #[schema(example = 5)]
    pub month: i32,
    /// 29 February is shown on the 28th in years without it.
    #[schema(example = 12)]
    pub day: i32,
    #[schema(example = "Pankracy")]
    pub name: String,
    /// An emoji.
    #[schema(example = "❄️")]
    pub icon: String,
    pub notes: Option<String>,
}

/// In the order of the year.
pub async fn load_all(db: &mut PgConnection, garden_id: Uuid) -> sqlx::Result<Vec<YearlyDate>> {
    sqlx::query_as("SELECT * FROM yearly_dates WHERE garden_id = $1 ORDER BY month, day, id")
        .bind(garden_id)
        .fetch_all(db)
        .await
}

fn check(month: i32, day: i32) -> ApiResult<()> {
    let (m, d) = (u32::try_from(month).unwrap_or(0), u32::try_from(day).unwrap_or(0));
    // A leap year, for 29 February.
    match NaiveDate::from_ymd_opt(2024, m, d) {
        Some(_) => Ok(()),
        None => Err(ApiError::bad_request("there is no such day of the year")),
    }
}

/// List the dates of every year, from January. They are also in the garden.
#[utoipa::path(
    get, operation_id = "listYearlyDates", path = "/v1/gardens/{garden_id}/yearly-dates", tag = "calendar",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<YearlyDate>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<YearlyDate>>> {
    Ok(Json(load_all(&mut *state.db.acquire().await?, garden_id).await?))
}

#[derive(Deserialize, ToSchema)]
pub struct CreateYearlyDate {
    /// 1 (January) to 12.
    #[schema(example = 5)]
    pub month: i32,
    #[schema(example = 12)]
    pub day: i32,
    #[schema(example = "Pankracy")]
    pub name: String,
    /// An emoji.
    #[schema(example = "❄️")]
    pub icon: String,
    pub notes: Option<String>,
}

/// Add a date the calendar reminds of every year.
#[utoipa::path(
    post, operation_id = "createYearlyDate", path = "/v1/gardens/{garden_id}/yearly-dates", tag = "calendar",
    params(("garden_id" = Uuid, Path)), request_body = CreateYearlyDate,
    responses((status = 201, body = YearlyDate), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many dates"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateYearlyDate>,
) -> ApiResult<(StatusCode, Json<YearlyDate>)> {
    check(body.month, body.day)?;
    let name = text("name", &body.name, MAX_NAME)?;
    let icon = text("icon", &body.icon, MAX_ICON)?;
    let notes = notes(body.notes)?;
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "yearly_dates").await?;
    let created = sqlx::query_as(
        "INSERT INTO yearly_dates (id, garden_id, month, day, name, icon, notes) VALUES ($1, $2, $3, $4, $5, $6, $7)
         RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.month)
    .bind(body.day)
    .bind(name)
    .bind(icon)
    .bind(notes)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(created)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateYearlyDate {
    pub month: Option<i32>,
    pub day: Option<i32>,
    pub name: Option<String>,
    pub icon: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
}

/// Change a date of every year.
#[utoipa::path(
    patch, operation_id = "updateYearlyDate", path = "/v1/gardens/{garden_id}/yearly-dates/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateYearlyDate,
    responses((status = 200, body = YearlyDate), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateYearlyDate>,
) -> ApiResult<Json<YearlyDate>> {
    let name = body.name.map(|name| text("name", &name, MAX_NAME)).transpose()?;
    let icon = body.icon.map(|icon| text("icon", &icon, MAX_ICON)).transpose()?;
    let mut tx = state.db.begin().await?;
    let old: YearlyDate = sqlx::query_as("SELECT * FROM yearly_dates WHERE garden_id = $1 AND id = $2 FOR UPDATE")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(&mut *tx)
        .await?
        .ok_or_else(|| ApiError::not_found("yearly date"))?;
    let (month, day) = (body.month.unwrap_or(old.month), body.day.unwrap_or(old.day));
    check(month, day)?;
    let saved = sqlx::query_as(
        "UPDATE yearly_dates SET month = $2, day = $3, name = $4, icon = $5, notes = $6, updated_at = now()
         WHERE id = $1 RETURNING *",
    )
    .bind(id)
    .bind(month)
    .bind(day)
    .bind(name.unwrap_or(old.name))
    .bind(icon.unwrap_or(old.icon))
    .bind(match body.notes {
        Some(new) => notes(new)?,
        None => old.notes,
    })
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(Json(saved))
}

/// Delete a date of every year.
#[utoipa::path(
    delete, operation_id = "deleteYearlyDate", path = "/v1/gardens/{garden_id}/yearly-dates/{id}", tag = "calendar",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "yearly_dates", "yearly date", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}
