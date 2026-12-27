use axum::extract::State;
use chrono::{NaiveDate, Utc};
use serde::Serialize;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    checks::{self, Check, CheckFilter},
    forecasts::{self, Forecast},
    occurrences::{self, Occurrence, OccurrenceFilter},
    photos::Photo,
    problems::{self, Problem},
    products::{self, Product},
    tasks::Task,
    treatments::Treatment,
};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiResult, ErrorBody},
    extract::Json,
    models::{CheckResult, Diagnosis, not_archived},
};

/// Everything about the health of the garden's plants, and the products for them.
#[derive(Serialize, ToSchema)]
pub struct Health {
    pub products: Vec<Product>,
    pub problems: Vec<Problem>,
    /// Oldest first.
    pub occurrences: Vec<Occurrence>,
    /// Oldest first. The checks of occurrences come with them.
    pub preventive_checks: Vec<Check>,
    /// Products used without any problem, oldest first. The treatments of occurrences come with them.
    pub uses: Vec<Treatment>,
    pub forecasts: Vec<Forecast>,
    /// Open tasks that remind of a check, by day.
    pub reminders: Vec<Task>,
    /// The photos of occurrences, checks and product labels, oldest first.
    pub photos: Vec<Photo>,
}

/// Everything about plant health at once: products, problems, their occurrences and proposed checks.
#[utoipa::path(
    get, operation_id = "getHealth", path = "/v1/gardens/{garden_id}/health", tag = "health",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Health), (status = 404, body = ErrorBody))
)]
pub async fn get(State(state): State<AppState>, EditableGarden(garden_id): EditableGarden) -> ApiResult<Json<Health>> {
    let mut db = state.db.acquire().await?;
    Ok(Json(Health {
        products: products::load(&mut db, garden_id, None).await?,
        problems: problems::load(&mut db, garden_id).await?,
        occurrences: occurrences::load(&mut db, garden_id, OccurrenceFilter::default()).await?,
        preventive_checks: checks::load_preventive(&mut db, garden_id, CheckFilter::default()).await?,
        uses: sqlx::query_as(
            "SELECT * FROM treatments WHERE garden_id = $1 AND occurrence_id IS NULL ORDER BY done_on, created_at, id",
        )
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?,
        forecasts: forecasts::load(&mut db, garden_id, Utc::now().date_naive()).await?,
        reminders: sqlx::query_as(concat!(
            "SELECT * FROM tasks WHERE garden_id = $1 AND done_on IS NULL
                   AND (occurrence_id IS NOT NULL OR problem_id IS NOT NULL) AND ",
            not_archived!(),
            " ORDER BY due_on, id"
        ))
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?,
        photos: sqlx::query_as(
            "SELECT * FROM photos WHERE garden_id = $1 AND (occurrence_id IS NOT NULL OR check_id IS NOT NULL
               OR product_id IS NOT NULL) ORDER BY taken_on, created_at, id",
        )
        .bind(garden_id)
        .fetch_all(&mut *db)
        .await?,
    }))
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, sqlx::Type, ToSchema)]
#[sqlx(type_name = "text", rename_all = "snake_case")]
#[serde(rename_all = "snake_case")]
pub enum HealthEventKind {
    /// A problem was noticed.
    Noticed,
    /// Something was done about it.
    Treatment,
    /// The plant was looked at.
    Check,
}

/// Something in the history of a plant's health. It already happened, so it is never overdue.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct HealthEvent {
    pub date: NaiveDate,
    pub kind: HealthEventKind,
    /// `null` for a preventive check, and for a product used without any problem.
    pub occurrence_id: Option<Uuid>,
    /// `null` when it concerns a section or the whole garden.
    pub species_id: Option<Uuid>,
    pub plant_id: Option<Uuid>,
    pub section_id: Option<Uuid>,
    pub problem_id: Option<Uuid>,
    /// The problem's name.
    pub problem: Option<String>,
    pub diagnosis: Option<Diagnosis>,
    /// Of a treatment: the product's name, or else the method.
    pub treatment: Option<String>,
    /// Of a check.
    pub result: Option<CheckResult>,
}

/// What happened to the plants' health in a range of dates, by day.
pub async fn events(
    db: &sqlx::PgPool,
    garden_id: Uuid,
    from: NaiveDate,
    to: NaiveDate,
) -> sqlx::Result<Vec<HealthEvent>> {
    sqlx::query_as(
        "SELECT e.date, e.kind, o.id AS occurrence_id, COALESCE(o.species_id, e.species_id) AS species_id,
           COALESCE(o.plant_id, e.plant_id) AS plant_id, COALESCE(o.section_id, e.section_id) AS section_id, p.id AS problem_id, p.name AS problem, o.diagnosis,
           e.treatment, e.result
         FROM (
           SELECT id, 1 AS step, noticed_on AS date, 'noticed' AS kind, id AS occurrence_id, NULL::uuid AS species_id,
             NULL::uuid AS plant_id, NULL::uuid AS section_id, NULL::uuid AS problem_id, NULL::text AS treatment, NULL::text AS result
           FROM occurrences WHERE garden_id = $1 AND noticed_on BETWEEN $2 AND $3
           UNION ALL
           SELECT t.id, 2, t.done_on, 'treatment', t.occurrence_id, t.species_id, t.plant_id, t.section_id, NULL, COALESCE(m.name, t.method), NULL
           FROM treatments t LEFT JOIN products m ON m.id = t.product_id
           WHERE t.garden_id = $1 AND t.done_on BETWEEN $2 AND $3
           UNION ALL
           SELECT id, 3, checked_on, 'check', occurrence_id, species_id, plant_id, NULL, problem_id, NULL, result
           FROM checks WHERE garden_id = $1 AND checked_on BETWEEN $2 AND $3
         ) e
         LEFT JOIN occurrences o ON o.id = e.occurrence_id
         LEFT JOIN problems p ON p.id = COALESCE(o.problem_id, e.problem_id)
         ORDER BY e.date, e.step, e.id",
    )
    .bind(garden_id)
    .bind(from)
    .bind(to)
    .fetch_all(db)
    .await
}
