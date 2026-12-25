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
    non_blank(s).map(|s| text("notes", &s, 4000)).transpose()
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
