//! Values shared by the database and the API, and small helpers. Enums are stored as text.
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;

use crate::error::{ApiError, ApiResult};

/// What covers a square metre of an area.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum Zone {
    Grass,
    Foil,
    Gravel,
    Path,
    Patio,
    Flowerbed,
    Water,
    Greenhouse,
    Shed,
    House,
    Stairs,
    Street,
    Neighbor,
    /// Not usable for planting.
    Disabled,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum PlantKind {
    Flower,
    Tree,
    Shrub,
    Vegetable,
    Fruit,
    Herb,
    Grass,
    /// Not a plant, but it grows. Its species needn't be known: "a mushroom" will do.
    Fungus,
    /// Not a plant: a rock, a bench, a compost bin.
    Structure,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum TaskKind {
    Watering,
    Fertilizing,
    Pruning,
    Weeding,
    Spraying,
    Sowing,
    Planting,
    Harvesting,
    /// Covering plants for the winter, or uncovering them.
    Protecting,
    Other,
}

/// The moon's main phases.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum MoonPhase {
    NewMoon,
    FirstQuarter,
    FullMoon,
    LastQuarter,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum ProblemKind {
    Pest,
    Disease,
    /// E.g. a lack of nutrients, or frost damage.
    Other,
}

/// How sure the diagnosis is.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum Diagnosis {
    /// Nobody knows yet what it is; `problem_id` is `null`.
    Undetermined,
    Suspected,
    Confirmed,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum Severity {
    Mild,
    Moderate,
    Severe,
}

/// How a problem is going.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum OccurrenceStatus {
    Active,
    /// Dealt with, and looked at from time to time.
    Watched,
    Resolved,
}

/// Whether a treatment helped.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum TreatmentEffect {
    Helped,
    Partly,
    NoEffect,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum ProductCategory {
    Fertilizer,
    /// Against pests and diseases.
    Protection,
    Other,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum ShoppingKind {
    Plant,
    /// For the plants: a fertilizer or a plant protection product.
    Product,
    Accessory,
}

/// How much of a packet of seeds is left.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum SeedStock {
    Full,
    Opened,
    /// Hardly any left.
    Low,
    UsedUp,
}

/// How much there was in a harvest, as the user judges it.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum CropSize {
    Small,
    Medium,
    Abundant,
}

/// Whether the user wants to grow it again.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum GrowAgain {
    Yes,
    Maybe,
    No,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum ExpenseCategory {
    PlantsAndSeeds,
    /// Soil, compost, mulch and fertilizers.
    Soil,
    /// Against pests and diseases.
    Protection,
    /// Tools and accessories.
    Tools,
    Service,
    Other,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum EquipmentCategory {
    HandTool,
    Machine,
    Irrigation,
    /// Batteries and chargers.
    Battery,
    Accessory,
    Other,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum EquipmentStatus {
    Working,
    ToRepair,
    /// Lent to somebody.
    Lent,
    /// Not used any more. It stays with its history.
    Retired,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum EquipmentEntryKind {
    Use,
    Maintenance,
    Repair,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum DocumentKind {
    Receipt,
    Invoice,
    Manual,
    Other,
}

impl DocumentKind {
    /// From a field of a form.
    pub fn parse(value: &str) -> Option<Self> {
        serde_json::from_value(value.into()).ok()
    }
}

/// What a check showed.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum CheckResult {
    Improved,
    Unchanged,
    Worse,
    /// The problem is gone.
    Resolved,
    /// A preventive check found nothing.
    NoSymptoms,
    /// A preventive check found something.
    Symptoms,
}

impl CheckResult {
    /// Whether it is about a problem expected to come back, not about an occurrence.
    pub fn is_preventive(self) -> bool {
        matches!(self, Self::NoSymptoms | Self::Symptoms)
    }
}

/// Distinguishes "field absent" (`None`) from "field set to null" (`Some(None)`) in PATCH bodies.
pub fn double_option<'de, T, D>(d: D) -> Result<Option<Option<T>>, D::Error>
where
    T: Deserialize<'de>,
    D: serde::Deserializer<'de>,
{
    Option::<T>::deserialize(d).map(Some)
}

/// Trims a string, turning blank into `None`.
pub fn non_blank(s: Option<String>) -> Option<String> {
    s.map(|s| s.trim().to_owned()).filter(|s| !s.is_empty())
}

/// A required text of at most `max` characters, trimmed.
pub fn text(field: &str, s: &str, max: usize) -> ApiResult<String> {
    let s = s.trim();
    match s.chars().count() {
        0 => Err(ApiError::bad_request(format!("{field} must not be empty"))),
        n if n > max => Err(ApiError::bad_request(format!("{field} is too long (at most {max} characters)"))),
        _ => Ok(s.to_owned()),
    }
}

/// Optional notes, trimmed; blank is `None`.
pub fn notes(s: Option<String>) -> ApiResult<Option<String>> {
    optional("notes", s, 4000)
}

/// An optional text of at most `max` characters, trimmed; blank is `None`.
pub fn optional(field: &str, s: Option<String>, max: usize) -> ApiResult<Option<String>> {
    non_blank(s).map(|s| text(field, &s, max)).transpose()
}

const MAX_BATCH: usize = 1000;

/// Refuses a batch with too many items: `sizes` are the lengths of its lists.
pub fn check_batch(sizes: &[usize]) -> ApiResult<()> {
    match sizes.iter().sum::<usize>() {
        n if n > MAX_BATCH => {
            Err(ApiError::bad_request(format!("a batch can have at most {MAX_BATCH} items; split it into several")))
        }
        _ => Ok(()),
    }
}

/// Makes the garden's batches run one after another, so that two can't lock the same records in a different order.
pub async fn lock_for_batch(db: &mut sqlx::PgConnection, garden_id: uuid::Uuid) -> sqlx::Result<()> {
    sqlx::query("SELECT 1 FROM gardens WHERE id = $1 FOR NO KEY UPDATE").bind(garden_id).execute(db).await?;
    Ok(())
}

const MAX_RECORDS: i64 = 10_000;

/// Refuses one more record in `table`, one that only its own routes write to, when the garden has too many.
pub async fn check_room(db: &mut sqlx::PgConnection, garden_id: uuid::Uuid, table: &'static str) -> ApiResult<()> {
    let count: i64 =
        sqlx::query_scalar(sqlx::AssertSqlSafe(format!("SELECT count(*) FROM {table} WHERE garden_id = $1")))
            .bind(garden_id)
            .fetch_one(db)
            .await?;
    if count >= MAX_RECORDS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_RECORDS} {table}")));
    }
    Ok(())
}

/// Deletes a record of `table`; `what` names it in the error.
pub async fn delete_from(
    db: &mut sqlx::PgConnection,
    table: &'static str,
    what: &str,
    garden_id: uuid::Uuid,
    id: uuid::Uuid,
) -> ApiResult<()> {
    let deleted = sqlx::query(sqlx::AssertSqlSafe(format!("DELETE FROM {table} WHERE garden_id = $1 AND id = $2")))
        .bind(garden_id)
        .bind(id)
        .execute(db)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::not_found(what));
    }
    Ok(())
}

/// The condition that leaves out work still to do on what is in the archive: a plant, or a whole species.
macro_rules! not_archived {
    () => {
        "(done_on IS NOT NULL OR NOT (
            EXISTS (SELECT 1 FROM plants p WHERE p.id = tasks.plant_id AND p.archived_at IS NOT NULL)
            OR EXISTS (SELECT 1 FROM species s WHERE s.id = tasks.species_id AND s.archived_at IS NOT NULL)))"
    };
}
pub(crate) use not_archived;
