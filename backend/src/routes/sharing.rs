use std::collections::HashSet;

use axum::{extract::State, http::StatusCode};
use serde::{Deserialize, Serialize};
use utoipa::ToSchema;
use uuid::Uuid;

use super::{
    calendar::{self, Calendar, Range},
    gardens::{self, Garden},
};
use crate::{
    AppState,
    auth::{GardenAccess, GardenRole, OwnedGarden, email_key},
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json, Path, Query},
    models::text,
};

const MAX_MEMBERS: i64 = 20;

/// Who a garden is shared with.
#[derive(Serialize, ToSchema)]
pub struct Sharing {
    /// The secret of the public link, for `/v1/public/{token}`; `null` when the link is off.
    pub public_token: Option<String>,
    pub members: Vec<Member>,
}

/// Someone who manages the garden with its owner.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Member {
    pub id: Uuid,
    pub email: String,
}

/// Who the garden is shared with. For its owner.
#[utoipa::path(
    get, operation_id = "getSharing", path = "/v1/gardens/{garden_id}/sharing", tag = "sharing",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Sharing), (status = 403, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn get(State(state): State<AppState>, OwnedGarden(id): OwnedGarden) -> ApiResult<Json<Sharing>> {
    let public_token =
        sqlx::query_scalar("SELECT public_token FROM gardens WHERE id = $1").bind(id).fetch_one(&state.db).await?;
    let members = sqlx::query_as("SELECT id, email FROM garden_members WHERE garden_id = $1 ORDER BY id")
        .bind(id)
        .fetch_all(&state.db)
        .await?;
    Ok(Json(Sharing { public_token, members }))
}

#[derive(Serialize, ToSchema)]
pub struct PublicLink {
    pub public_token: String,
}

/// Turn the public link on. Anyone who has it can view the garden, without its notes. For the garden's owner.
///
/// When the link is on already, it stays the same. To replace it, turn it off first.
#[utoipa::path(
    put, operation_id = "openPublicLink", path = "/v1/gardens/{garden_id}/public-link", tag = "sharing",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = PublicLink), (status = 403, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn open_link(State(state): State<AppState>, OwnedGarden(id): OwnedGarden) -> ApiResult<Json<PublicLink>> {
    let public_token = sqlx::query_scalar(
        "UPDATE gardens SET public_token = COALESCE(public_token, $2) WHERE id = $1 RETURNING public_token",
    )
    .bind(id)
    .bind(hex::encode(rand::random::<[u8; 20]>()))
    .fetch_one(&state.db)
    .await?;
    Ok(Json(PublicLink { public_token }))
}

/// Turn the public link off: it stops working at once and for good. For the garden's owner.
#[utoipa::path(
    delete, operation_id = "closePublicLink", path = "/v1/gardens/{garden_id}/public-link", tag = "sharing",
    params(("garden_id" = Uuid, Path)),
    responses((status = 204), (status = 403, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn close_link(State(state): State<AppState>, OwnedGarden(id): OwnedGarden) -> ApiResult<StatusCode> {
    sqlx::query("UPDATE gardens SET public_token = NULL WHERE id = $1").bind(id).execute(&state.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct Invite {
    /// The address of the person's Google account.
    #[schema(example = "jan.kowalski@gmail.com")]
    pub email: String,
}

/// Let someone manage the garden with you. For its owner.
///
/// They see it among their gardens after signing in with the Google account of this address. No e-mail is sent.
#[utoipa::path(
    post, operation_id = "inviteMember", path = "/v1/gardens/{garden_id}/members", tag = "sharing",
    params(("garden_id" = Uuid, Path)), request_body = Invite,
    responses((status = 201, body = Member), (status = 400, body = ErrorBody), (status = 403, body = ErrorBody),
              (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Invited already, the owner, or too many members"))
)]
pub async fn invite(
    State(state): State<AppState>,
    OwnedGarden(garden_id): OwnedGarden,
    Json(body): Json<Invite>,
) -> ApiResult<(StatusCode, Json<Member>)> {
    let email = text("email", &body.email, 254)?;
    let valid = !email.contains(char::is_whitespace)
        && email.split_once('@').is_some_and(|(name, domain)| {
            !name.is_empty()
                && !domain.contains('@')
                && domain.split('.').count() > 1
                && domain.split('.').all(|d| !d.is_empty())
        });
    if !valid {
        return Err(ApiError::bad_request("email is not an e-mail address"));
    }
    let key = email_key(&email);
    let mut tx = state.db.begin().await?;
    // The lock makes the count hold until the member is in.
    let owner: String = sqlx::query_scalar(
        "SELECT u.email FROM gardens g JOIN users u ON u.id = g.owner_id WHERE g.id = $1 FOR UPDATE OF g",
    )
    .bind(garden_id)
    .fetch_one(&mut *tx)
    .await?;
    if email_key(&owner) == key {
        return Err(ApiError::conflict("this is the garden's owner"));
    }
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM garden_members WHERE garden_id = $1")
        .bind(garden_id)
        .fetch_one(&mut *tx)
        .await?;
    if count >= MAX_MEMBERS {
        return Err(ApiError::conflict(format!("a garden can have at most {MAX_MEMBERS} members")));
    }
    let member = sqlx::query_as(
        "INSERT INTO garden_members (id, garden_id, email, email_key) VALUES ($1, $2, $3, $4) RETURNING id, email",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(email)
    .bind(key)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, Json(member)))
}

/// Remove a member. For the garden's owner.
#[utoipa::path(
    delete, operation_id = "removeMember", path = "/v1/gardens/{garden_id}/members/{id}", tag = "sharing",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 403, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn remove(
    State(state): State<AppState>,
    OwnedGarden(garden_id): OwnedGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let removed = sqlx::query("DELETE FROM garden_members WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .execute(&state.db)
        .await?;
    if removed.rows_affected() == 0 {
        return Err(ApiError::not_found("member"));
    }
    Ok(StatusCode::NO_CONTENT)
}

/// Stop managing someone's garden. For its members.
#[utoipa::path(
    post, operation_id = "leaveGarden", path = "/v1/gardens/{garden_id}/leave", tag = "sharing",
    params(("garden_id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "The owner can't leave"))
)]
pub async fn leave(State(state): State<AppState>, garden: GardenAccess) -> ApiResult<StatusCode> {
    if garden.role == GardenRole::Owner {
        return Err(ApiError::conflict("the owner can't leave the garden"));
    }
    sqlx::query("DELETE FROM garden_members WHERE garden_id = $1 AND email_key = $2")
        .bind(garden.id)
        .bind(&garden.email_key)
        .execute(&state.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The garden behind a public link.
async fn shared_garden(state: &AppState, token: &str) -> ApiResult<Uuid> {
    let id = sqlx::query_scalar("SELECT id FROM gardens WHERE public_token = $1")
        .bind(token)
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::not_found("garden"))?;
    state.rate_limiter.check(id).map_err(ApiError::TooManyRequests)?;
    Ok(id)
}

/// View a garden through its public link. No session needed.
///
/// `location` and all `notes` are `null` and `yearly_dates` is empty: they may be private.
#[utoipa::path(
    get, operation_id = "getPublicGarden", path = "/v1/public/{token}", tag = "sharing", security(()),
    params(("token" = String, Path)),
    responses((status = 200, body = Garden), (status = 404, body = ErrorBody, description = "The link is wrong or off"))
)]
pub async fn public_garden(State(state): State<AppState>, Path(token): Path<String>) -> ApiResult<Json<Garden>> {
    let id = shared_garden(&state, &token).await?;
    let mut garden = gardens::load(&mut *state.db.acquire().await?, id, GardenRole::Viewer).await?;
    // Where the garden is may be private too.
    garden.location = None;
    garden.yearly_dates.clear();
    garden.sections.clear();
    garden.species.iter_mut().for_each(|s| {
        s.section_ids.clear();
        s.plant_counts.clear();
    });
    garden.archived_plants.clear();
    garden.species.retain(|s| s.archived_at.is_none());
    garden.plants.iter_mut().for_each(|p| {
        (p.notes, p.temporary_name, p.identify_number, p.variety, p.plant_count) = (None, None, None, None, None)
    });
    garden.species.iter_mut().for_each(|s| (s.notes, s.icon_key) = (None, None));
    Ok(Json(garden))
}

/// The calendar of a garden, through its public link. No session needed.
///
/// All `notes` are `null` and `health` is empty: they may be private.
#[utoipa::path(
    get, operation_id = "getPublicCalendar", path = "/v1/public/{token}/calendar", tag = "sharing", security(()),
    params(("token" = String, Path), Range),
    responses((status = 200, body = Calendar), (status = 400, body = ErrorBody),
              (status = 404, body = ErrorBody, description = "The link is wrong or off"))
)]
pub async fn public_calendar(
    State(state): State<AppState>,
    Path(token): Path<String>,
    Query(range): Query<Range>,
) -> ApiResult<Json<Calendar>> {
    let id = shared_garden(&state, &token).await?;
    let mut calendar = calendar::load(&state.db, id, range).await?;
    calendar.tasks.iter_mut().chain(&mut calendar.overdue).for_each(|t| {
        (t.notes, t.occurrence_id, t.problem_id) = (None, None, None);
        (t.equipment_id, t.product_id, t.cost) = (None, None, None);
    });
    calendar.health.clear();
    calendar.photos.clear();
    calendar.events.clear();
    // The link doesn't show the archive.
    let archived: HashSet<Uuid> = sqlx::query_scalar(
        "SELECT id FROM plants WHERE garden_id = $1 AND archived_at IS NOT NULL
         UNION ALL SELECT id FROM species WHERE garden_id = $1 AND archived_at IS NOT NULL",
    )
    .bind(id)
    .fetch_all(&state.db)
    .await?
    .into_iter()
    .collect();
    calendar.plantings.iter_mut().for_each(|p| p.plant_ids.retain(|id| !archived.contains(id)));
    calendar.plantings.retain(|p| !p.plant_ids.is_empty());
    calendar.tasks.retain(|t| [t.plant_id, t.species_id].into_iter().flatten().all(|id| !archived.contains(&id)));
    Ok(Json(calendar))
}
