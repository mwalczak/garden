use axum::extract::State;
use chrono::{Days, NaiveDate};
use serde::{Deserialize, Serialize};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use super::{
    events::Event,
    health::{self, HealthEvent},
    photos::Photo,
    tasks::Task,
};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{Json, Query},
    models::not_archived,
};

const MAX_DAYS: i64 = 400;

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct Range {
    /// First day.
    pub from: NaiveDate,
    /// Last day, at most 400 days later.
    pub to: NaiveDate,
}

/// What happens in the garden in a range of dates.
#[derive(Serialize, ToSchema)]
pub struct Calendar {
    /// What was planted, by day and species.
    pub plantings: Vec<Planting>,
    /// Tasks by the day they are due, also those done; `done_on` says when that was.
    pub tasks: Vec<Task>,
    /// Open tasks due before `from`.
    pub overdue: Vec<Task>,
    /// Later repeats of open tasks, if each is done on its day.
    pub upcoming: Vec<Upcoming>,
    /// Pests and diseases noticed, treated and checked, by day.
    pub health: Vec<HealthEvent>,
    /// What the user wants to remember, by day.
    pub events: Vec<Event>,
    /// The photos of the tasks and events above, by their `task_id` and `event_id`, and those taken in the range. Oldest
    /// first, without labels.
    pub photos: Vec<Photo>,
}

#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Planting {
    pub date: NaiveDate,
    pub species_id: Uuid,
    pub plant_ids: Vec<Uuid>,
}

#[derive(Debug, PartialEq, Serialize, ToSchema)]
pub struct Upcoming {
    pub date: NaiveDate,
    pub task_id: Uuid,
}

/// The garden's calendar.
#[utoipa::path(
    get, operation_id = "getCalendar", path = "/v1/gardens/{garden_id}/calendar", tag = "calendar",
    params(("garden_id" = Uuid, Path), Range),
    responses((status = 200, body = Calendar), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn get(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Query(range): Query<Range>,
) -> ApiResult<Json<Calendar>> {
    Ok(Json(load(&state.db, garden_id, range).await?))
}

pub async fn load(db: &sqlx::PgPool, garden_id: Uuid, Range { from, to }: Range) -> ApiResult<Calendar> {
    if !(0..=MAX_DAYS).contains(&(to - from).num_days()) {
        return Err(ApiError::bad_request(format!("`to` must be from 0 to {MAX_DAYS} days after `from`")));
    }
    let plantings = sqlx::query_as(
        "SELECT planted_on AS date, species_id, array_agg(id ORDER BY id) AS plant_ids FROM plants
         WHERE garden_id = $1 AND planted_on BETWEEN $2 AND $3 GROUP BY planted_on, species_id ORDER BY 1, 2",
    )
    .bind(garden_id)
    .bind(from)
    .bind(to)
    .fetch_all(db)
    .await?;
    let tasks: Vec<Task> = sqlx::query_as(concat!(
        "SELECT * FROM tasks WHERE garden_id = $1 AND due_on BETWEEN $2 AND $3 AND ",
        not_archived!(),
        " ORDER BY due_on, id"
    ))
    .bind(garden_id)
    .bind(from)
    .bind(to)
    .fetch_all(db)
    .await?;
    let overdue: Vec<Task> = sqlx::query_as(concat!(
        "SELECT * FROM tasks WHERE garden_id = $1 AND done_on IS NULL AND due_on < $2 AND ",
        not_archived!(),
        " ORDER BY due_on, id"
    ))
    .bind(garden_id)
    .bind(from)
    .fetch_all(db)
    .await?;
    let mut upcoming: Vec<Upcoming> =
        overdue.iter().chain(&tasks).filter(|t| t.done_on.is_none()).flat_map(|t| repeats(t, from, to)).collect();
    upcoming.sort_by_key(|u| u.date);
    let health = health::events(db, garden_id, from, to).await?;
    let events: Vec<Event> =
        sqlx::query_as("SELECT * FROM events WHERE garden_id = $1 AND day BETWEEN $2 AND $3 ORDER BY day, id")
            .bind(garden_id)
            .bind(from)
            .bind(to)
            .fetch_all(db)
            .await?;
    let photos = sqlx::query_as(
        "SELECT * FROM photos WHERE garden_id = $1 AND product_id IS NULL AND equipment_id IS NULL
           AND (task_id = ANY($2) OR event_id = ANY($3) OR taken_on BETWEEN $4 AND $5)
         ORDER BY taken_on, created_at, id",
    )
    .bind(garden_id)
    .bind(overdue.iter().chain(&tasks).map(|t| t.id).collect::<Vec<_>>())
    .bind(events.iter().map(|e| e.id).collect::<Vec<_>>())
    .bind(from)
    .bind(to)
    .fetch_all(db)
    .await?;
    Ok(Calendar { plantings, tasks, overdue, upcoming, health, events, photos })
}

/// The repeats of an open task that fall in the range, without the task itself.
fn repeats(task: &Task, from: NaiveDate, to: NaiveDate) -> Vec<Upcoming> {
    let Some(every) = task.repeat_days.filter(|d| *d > 0) else { return Vec::new() };
    let to_from = (from - task.due_on).num_days().max(0);
    let first = (to_from + i64::from(every) - 1) / i64::from(every);
    (first.max(1)..)
        .map_while(|n| task.due_on.checked_add_days(Days::new((n * i64::from(every)).unsigned_abs())))
        .take_while(|date| *date <= to)
        .map(|date| Upcoming { date, task_id: task.id })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::TaskKind;

    fn day(s: &str) -> NaiveDate {
        s.parse().unwrap()
    }

    #[test]
    fn repeats_in_the_range() {
        let task = |due: &str, repeat_days| Task {
            id: Uuid::nil(),
            kind: TaskKind::Watering,
            notes: None,
            area_id: None,
            species_id: None,
            plant_id: None,
            due_on: day(due),
            done_on: None,
            repeat_days,
            occurrence_id: None,
            problem_id: None,
            equipment_id: None,
            cost: None,
            section_id: None,
            product_id: None,
        };
        let dates = |t: &Task| -> Vec<String> {
            repeats(t, day("2026-05-01"), day("2026-05-31")).iter().map(|u| u.date.to_string()).collect()
        };
        assert!(dates(&task("2026-05-10", None)).is_empty());
        assert_eq!(dates(&task("2026-05-10", Some(10))), ["2026-05-20", "2026-05-30"]);
        assert_eq!(dates(&task("2026-04-21", Some(10))), ["2026-05-01", "2026-05-11", "2026-05-21", "2026-05-31"]);
        assert_eq!(dates(&task("2026-05-31", Some(1))), Vec::<String>::new());
    }
}
