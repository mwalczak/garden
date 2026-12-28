//! Tools and machines, their service and papers. The public link shows none of it.
use std::collections::HashMap;

use axum::{
    extract::{Multipart, State},
    http::{StatusCode, header},
    response::IntoResponse,
};
use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use utoipa::ToSchema;
use uuid::Uuid;

use super::{photos::Photo, trash};
use crate::{
    AppState,
    auth::EditableGarden,
    error::{ApiError, ApiResult, ErrorBody},
    extract::{ItemId, Json},
    models::{
        DocumentKind, EquipmentCategory, EquipmentEntryKind, EquipmentStatus, check_room, delete_from, double_option,
        notes, optional, text,
    },
    photos::{Version, read_file},
};

const MAX_DOCUMENTS: i64 = 1000;

/// A tool or a machine. Its history is in `entries` and in the tasks done with its `equipment_id`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct Equipment {
    pub id: Uuid,
    #[schema(example = "Kosiarka")]
    pub name: String,
    pub category: EquipmentCategory,
    pub status: EquipmentStatus,
    pub manufacturer: Option<String>,
    pub model: Option<String>,
    pub bought_on: Option<NaiveDate>,
    /// In the user's currency.
    pub price: Option<f64>,
    /// The last day of the warranty.
    pub warranty_until: Option<NaiveDate>,
    #[schema(example = "szopa, lewa półka")]
    pub kept_in: Option<String>,
    pub notes: Option<String>,
    /// What was written down about it, the latest first.
    #[sqlx(skip)]
    pub entries: Vec<EquipmentEntry>,
    #[sqlx(skip)]
    pub documents: Vec<EquipmentDocument>,
    /// Oldest first. They aren't among the other photos of the garden.
    #[sqlx(skip)]
    pub photos: Vec<Photo>,
    /// Photos of the garden that show it too, oldest first. They stay among the others.
    #[sqlx(skip)]
    pub gallery_photo_ids: Vec<Uuid>,
}

/// Something done with or to a tool.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct EquipmentEntry {
    pub id: Uuid,
    pub equipment_id: Uuid,
    pub kind: EquipmentEntryKind,
    pub done_on: NaiveDate,
    #[schema(example = "Ostrzenie noża")]
    pub description: String,
    pub cost: Option<f64>,
}

/// A receipt, a manual or another paper. Get the file from its `/file`.
#[derive(Serialize, ToSchema, sqlx::FromRow)]
pub struct EquipmentDocument {
    pub id: Uuid,
    pub equipment_id: Uuid,
    pub kind: DocumentKind,
    pub name: String,
    /// A PDF; otherwise a JPEG picture.
    pub pdf: bool,
}

/// List tools and machines by name, with their history, papers and photos.
#[utoipa::path(
    get, operation_id = "listEquipment", path = "/v1/gardens/{garden_id}/equipment", tag = "equipment",
    params(("garden_id" = Uuid, Path)),
    responses((status = 200, body = Vec<Equipment>), (status = 404, body = ErrorBody))
)]
pub async fn list(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
) -> ApiResult<Json<Vec<Equipment>>> {
    Ok(Json(load(&mut *state.db.acquire().await?, garden_id, None).await?))
}

async fn load(db: &mut PgConnection, garden_id: Uuid, id: Option<Uuid>) -> sqlx::Result<Vec<Equipment>> {
    let mut all: Vec<Equipment> = sqlx::query_as(
        "SELECT * FROM equipment WHERE garden_id = $1 AND ($2::uuid IS NULL OR id = $2) ORDER BY lower(name), id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    let entries: Vec<EquipmentEntry> = sqlx::query_as(
        "SELECT * FROM equipment_entries WHERE garden_id = $1 AND ($2::uuid IS NULL OR equipment_id = $2)
         ORDER BY done_on DESC, created_at DESC, id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    let documents: Vec<EquipmentDocument> = sqlx::query_as(
        "SELECT * FROM equipment_documents WHERE garden_id = $1 AND ($2::uuid IS NULL OR equipment_id = $2)
         ORDER BY created_at, id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    let photos: Vec<Photo> = sqlx::query_as(
        "SELECT * FROM photos WHERE garden_id = $1 AND equipment_id IS NOT NULL AND ($2::uuid IS NULL OR equipment_id = $2)
         ORDER BY taken_on, created_at, id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(&mut *db)
    .await?;
    let pictures: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "SELECT e.equipment_id, p.id FROM equipment_pictures e JOIN photos p ON p.garden_id = e.garden_id AND p.id = e.photo_id
         WHERE e.garden_id = $1 AND ($2::uuid IS NULL OR e.equipment_id = $2) ORDER BY p.taken_on, p.created_at, p.id",
    )
    .bind(garden_id)
    .bind(id)
    .fetch_all(db)
    .await?;
    let places: HashMap<Uuid, usize> = all.iter().enumerate().map(|(i, one)| (one.id, i)).collect();
    // Something may have been added since the first query.
    let at = |id: Uuid| places.get(&id).copied();
    for entry in entries {
        if let Some(i) = at(entry.equipment_id) {
            all[i].entries.push(entry);
        }
    }
    for document in documents {
        if let Some(i) = at(document.equipment_id) {
            all[i].documents.push(document);
        }
    }
    for photo in photos {
        if let Some(i) = photo.equipment_id.and_then(at) {
            all[i].photos.push(photo);
        }
    }
    for (equipment_id, photo_id) in pictures {
        if let Some(i) = at(equipment_id) {
            all[i].gallery_photo_ids.push(photo_id);
        }
    }
    Ok(all)
}

async fn find(db: &mut PgConnection, garden_id: Uuid, id: Uuid) -> ApiResult<Equipment> {
    load(db, garden_id, Some(id)).await?.pop().ok_or_else(|| ApiError::not_found("equipment"))
}

/// An amount of money, if given.
pub fn check_money(field: &str, amount: Option<f64>) -> ApiResult<Option<f64>> {
    match amount {
        Some(a) if !(0.0..=1e9).contains(&a) => {
            Err(ApiError::bad_request(format!("{field} must be from 0 to 1000000000")))
        }
        _ => Ok(amount),
    }
}

#[derive(Deserialize, ToSchema)]
pub struct CreateEquipment {
    /// All that is needed.
    pub name: String,
    /// `other` when left out.
    pub category: Option<EquipmentCategory>,
    /// `working` when left out.
    pub status: Option<EquipmentStatus>,
    pub manufacturer: Option<String>,
    pub model: Option<String>,
    pub bought_on: Option<NaiveDate>,
    pub price: Option<f64>,
    pub warranty_until: Option<NaiveDate>,
    pub kept_in: Option<String>,
    pub notes: Option<String>,
}

/// Add a tool or a machine.
#[utoipa::path(
    post, operation_id = "createEquipment", path = "/v1/gardens/{garden_id}/equipment", tag = "equipment",
    params(("garden_id" = Uuid, Path)), request_body = CreateEquipment,
    responses((status = 201, body = Equipment), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too much equipment"))
)]
pub async fn create(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateEquipment>,
) -> ApiResult<(StatusCode, Json<Equipment>)> {
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "equipment").await?;
    let made = sqlx::query_as(
        "INSERT INTO equipment (id, garden_id, name, category, status, manufacturer, model, bought_on, price, warranty_until,
           kept_in, notes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(text("name", &body.name, 200)?)
    .bind(body.category.unwrap_or(EquipmentCategory::Other))
    .bind(body.status.unwrap_or(EquipmentStatus::Working))
    .bind(optional("manufacturer", body.manufacturer, 200)?)
    .bind(optional("model", body.model, 200)?)
    .bind(body.bought_on)
    .bind(check_money("price", body.price)?)
    .bind(body.warranty_until)
    .bind(optional("kept_in", body.kept_in, 200)?)
    .bind(notes(body.notes)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(made)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateEquipment {
    pub name: Option<String>,
    pub category: Option<EquipmentCategory>,
    /// `retired` keeps it with its whole history.
    pub status: Option<EquipmentStatus>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub manufacturer: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub model: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub bought_on: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub price: Option<Option<f64>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<NaiveDate>)]
    pub warranty_until: Option<Option<NaiveDate>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub kept_in: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<String>)]
    pub notes: Option<Option<String>>,
    /// All the photos of the garden that show it too, at most 500. They keep everything they had, and stay when left out.
    pub gallery_photo_ids: Option<Vec<Uuid>>,
}

/// Change a tool or a machine.
#[utoipa::path(
    patch, operation_id = "updateEquipment", path = "/v1/gardens/{garden_id}/equipment/{id}", tag = "equipment",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateEquipment,
    responses((status = 200, body = Equipment), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateEquipment>,
) -> ApiResult<Json<Equipment>> {
    let mut db = state.db.begin().await?;
    let changed = sqlx::query(
        "UPDATE equipment SET name = COALESCE($3, name), category = COALESCE($4, category), status = COALESCE($5, status),
           manufacturer = CASE WHEN $6 THEN $7 ELSE manufacturer END, model = CASE WHEN $8 THEN $9 ELSE model END,
           bought_on = CASE WHEN $10 THEN $11 ELSE bought_on END, price = CASE WHEN $12 THEN $13 ELSE price END,
           warranty_until = CASE WHEN $14 THEN $15 ELSE warranty_until END,
           kept_in = CASE WHEN $16 THEN $17 ELSE kept_in END, notes = CASE WHEN $18 THEN $19 ELSE notes END,
           updated_at = now()
         WHERE garden_id = $1 AND id = $2",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.name.map(|n| text("name", &n, 200)).transpose()?)
    .bind(body.category)
    .bind(body.status)
    .bind(body.manufacturer.is_some())
    .bind(optional("manufacturer", body.manufacturer.flatten(), 200)?)
    .bind(body.model.is_some())
    .bind(optional("model", body.model.flatten(), 200)?)
    .bind(body.bought_on.is_some())
    .bind(body.bought_on.flatten())
    .bind(body.price.is_some())
    .bind(check_money("price", body.price.flatten())?)
    .bind(body.warranty_until.is_some())
    .bind(body.warranty_until.flatten())
    .bind(body.kept_in.is_some())
    .bind(optional("kept_in", body.kept_in.flatten(), 200)?)
    .bind(body.notes.is_some())
    .bind(notes(body.notes.flatten())?)
    .execute(&mut *db)
    .await?;
    if let Some(photos) = body.gallery_photo_ids.filter(|_| changed.rows_affected() > 0) {
        put_pictures(&mut db, garden_id, id, &photos).await?;
    }
    let equipment = find(&mut db, garden_id, id).await?;
    db.commit().await?;
    Ok(Json(equipment))
}

/// Makes these the photos of the garden that show a tool. Those in the trash still will when they come back.
async fn put_pictures(db: &mut PgConnection, garden_id: Uuid, id: Uuid, photos: &[Uuid]) -> ApiResult<()> {
    if photos.len() > 500 {
        return Err(ApiError::bad_request("at most 500 gallery_photo_ids"));
    }
    let known: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM unnest($2::uuid[]) AS given (id) WHERE EXISTS (SELECT 1 FROM photos p
           WHERE p.garden_id = $1 AND p.id = given.id AND p.product_id IS NULL AND p.equipment_id IS NULL)",
    )
    .bind(garden_id)
    .bind(photos)
    .fetch_one(&mut *db)
    .await?;
    if known != photos.len() as i64 {
        return Err(ApiError::bad_request(
            "gallery_photo_ids must be photos of the garden, not of a product or a tool",
        ));
    }
    sqlx::query(
        "DELETE FROM equipment_pictures e WHERE garden_id = $1 AND equipment_id = $2 AND photo_id <> ALL ($3)
           AND EXISTS (SELECT 1 FROM photos p WHERE p.garden_id = $1 AND p.id = e.photo_id)",
    )
    .bind(garden_id)
    .bind(id)
    .bind(photos)
    .execute(&mut *db)
    .await?;
    sqlx::query(
        "INSERT INTO equipment_pictures (garden_id, equipment_id, photo_id) SELECT $1, $2, unnest($3::uuid[])
         ON CONFLICT DO NOTHING",
    )
    .bind(garden_id)
    .bind(id)
    .bind(photos)
    .execute(db)
    .await?;
    Ok(())
}

/// Delete a tool added by mistake, with its history, papers and photos. Tasks done with it stay in the calendar, and photos of
/// the garden in the gallery. To keep the history of one no longer used, set its `status` to `retired` instead.
#[utoipa::path(
    delete, operation_id = "deleteEquipment", path = "/v1/gardens/{garden_id}/equipment/{id}", tag = "equipment",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    let mut tx = state.db.begin().await?;
    let mut files: Vec<Uuid> =
        sqlx::query_scalar("DELETE FROM photos WHERE garden_id = $1 AND equipment_id = $2 RETURNING id")
            .bind(garden_id)
            .bind(id)
            .fetch_all(&mut *tx)
            .await?;
    // Its photos can't come back without it.
    files.extend(trash::forget_photos_of(&mut tx, garden_id, "equipment_id", id).await?);
    let documents: Vec<Uuid> =
        sqlx::query_scalar("DELETE FROM equipment_documents WHERE garden_id = $1 AND equipment_id = $2 RETURNING id")
            .bind(garden_id)
            .bind(id)
            .fetch_all(&mut *tx)
            .await?;
    delete_from(&mut tx, "equipment", "equipment", garden_id, id).await?;
    tx.commit().await?;
    for id in files.into_iter().chain(documents) {
        state.photos.remove(garden_id, id).await;
    }
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize, ToSchema)]
pub struct CreateEquipmentEntry {
    pub equipment_id: Uuid,
    pub kind: EquipmentEntryKind,
    /// The day it was done, in the user's time zone.
    pub done_on: NaiveDate,
    pub description: String,
    pub cost: Option<f64>,
}

/// Write down that a tool was used, serviced or repaired.
#[utoipa::path(
    post, operation_id = "createEquipmentEntry", path = "/v1/gardens/{garden_id}/equipment-entries", tag = "equipment",
    params(("garden_id" = Uuid, Path)), request_body = CreateEquipmentEntry,
    responses((status = 201, body = EquipmentEntry), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many entries"))
)]
pub async fn create_entry(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    Json(body): Json<CreateEquipmentEntry>,
) -> ApiResult<(StatusCode, Json<EquipmentEntry>)> {
    let mut db = state.db.acquire().await?;
    check_room(&mut db, garden_id, "equipment_entries").await?;
    let entry = sqlx::query_as(
        "INSERT INTO equipment_entries (id, garden_id, equipment_id, kind, done_on, description, cost)
         VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *",
    )
    .bind(Uuid::now_v7())
    .bind(garden_id)
    .bind(body.equipment_id)
    .bind(body.kind)
    .bind(body.done_on)
    .bind(text("description", &body.description, 4000)?)
    .bind(check_money("cost", body.cost)?)
    .fetch_one(&mut *db)
    .await?;
    Ok((StatusCode::CREATED, Json(entry)))
}

#[derive(Deserialize, ToSchema)]
pub struct UpdateEquipmentEntry {
    pub kind: Option<EquipmentEntryKind>,
    pub done_on: Option<NaiveDate>,
    pub description: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    #[schema(value_type = Option<f64>)]
    pub cost: Option<Option<f64>>,
}

/// Change an entry in the history of a tool.
#[utoipa::path(
    patch, operation_id = "updateEquipmentEntry", path = "/v1/gardens/{garden_id}/equipment-entries/{id}", tag = "equipment",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)), request_body = UpdateEquipmentEntry,
    responses((status = 200, body = EquipmentEntry), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody))
)]
pub async fn update_entry(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
    Json(body): Json<UpdateEquipmentEntry>,
) -> ApiResult<Json<EquipmentEntry>> {
    let entry = sqlx::query_as(
        "UPDATE equipment_entries SET kind = COALESCE($3, kind), done_on = COALESCE($4, done_on),
           description = COALESCE($5, description), cost = CASE WHEN $6 THEN $7 ELSE cost END, updated_at = now()
         WHERE garden_id = $1 AND id = $2 RETURNING *",
    )
    .bind(garden_id)
    .bind(id)
    .bind(body.kind)
    .bind(body.done_on)
    .bind(body.description.map(|d| text("description", &d, 4000)).transpose()?)
    .bind(body.cost.is_some())
    .bind(check_money("cost", body.cost.flatten())?)
    .fetch_optional(&state.db)
    .await?
    .ok_or_else(|| ApiError::not_found("entry"))?;
    Ok(Json(entry))
}

/// Delete an entry from the history of a tool.
#[utoipa::path(
    delete, operation_id = "deleteEquipmentEntry", path = "/v1/gardens/{garden_id}/equipment-entries/{id}", tag = "equipment",
    params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete_entry(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "equipment_entries", "entry", garden_id, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The form of `POST …/equipment-documents`, for the OpenAPI document.
#[derive(ToSchema)]
#[allow(dead_code)]
pub struct DocumentForm {
    equipment_id: Uuid,
    kind: DocumentKind,
    /// `Paragon`, for example.
    name: String,
    /// A PDF, or a picture (JPEG, PNG, WebP), at most 25 MB. A picture is scaled down to 1920 pixels.
    #[schema(value_type = String, format = Binary)]
    file: Vec<u8>,
}

/// Add a receipt, an invoice, a manual or another paper of a tool.
#[utoipa::path(
    post, operation_id = "createEquipmentDocument", path = "/v1/gardens/{garden_id}/equipment-documents", tag = "equipment",
    params(("garden_id" = Uuid, Path)),
    request_body(content = DocumentForm, content_type = "multipart/form-data"),
    responses((status = 201, body = EquipmentDocument), (status = 400, body = ErrorBody), (status = 404, body = ErrorBody),
              (status = 409, body = ErrorBody, description = "Too many documents"),
              (status = 503, body = ErrorBody, description = "Too many files at once, or too slow; try again"))
)]
pub async fn create_document(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    mut form: Multipart,
) -> ApiResult<(StatusCode, Json<EquipmentDocument>)> {
    let bad = |e: axum::extract::multipart::MultipartError| ApiError::bad_request(e.body_text());
    let read = async {
        let (mut equipment_id, mut kind, mut name, mut file) = (None, None, None, None);
        while let Some(field) = form.next_field().await.map_err(bad)? {
            match field.name().unwrap_or_default() {
                "file" => file = Some(read_file(field).await.map_err(bad)?),
                "equipment_id" => equipment_id = field.text().await.map_err(bad)?.parse::<Uuid>().ok(),
                "kind" => kind = DocumentKind::parse(&field.text().await.map_err(bad)?),
                "name" => name = Some(text("name", &field.text().await.map_err(bad)?, 200)?),
                _ => {}
            }
        }
        let needed = |what: &str| ApiError::bad_request(format!("{what} is needed"));
        Ok((
            equipment_id.ok_or_else(|| needed("equipment_id"))?,
            kind.ok_or_else(|| needed("kind"))?,
            name.ok_or_else(|| needed("name"))?,
            file.ok_or_else(|| needed("file"))?,
        ))
    };
    let ((equipment_id, kind, name, file), _place) = state.photos.receive(read).await?;
    // No connection is held while the file is worked on.
    {
        let mut db = state.db.acquire().await?;
        find(&mut db, garden_id, equipment_id).await?;
        let count: i64 = sqlx::query_scalar("SELECT count(*) FROM equipment_documents WHERE garden_id = $1")
            .bind(garden_id)
            .fetch_one(&mut *db)
            .await?;
        if count >= MAX_DOCUMENTS {
            return Err(ApiError::conflict(format!("a garden can have at most {MAX_DOCUMENTS} documents")));
        }
    }
    let id = Uuid::now_v7();
    let pdf = file.starts_with(b"%PDF-");
    if pdf {
        state.photos.save_pdf(garden_id, id, file).await?;
    } else {
        state.photos.save(garden_id, id, file).await?;
    }
    let saved = sqlx::query_as(
        "INSERT INTO equipment_documents (id, garden_id, equipment_id, kind, name, pdf) VALUES ($1, $2, $3, $4, $5, $6)
         RETURNING *",
    )
    .bind(id)
    .bind(garden_id)
    .bind(equipment_id)
    .bind(kind)
    .bind(name)
    .bind(pdf)
    .fetch_one(&state.db)
    .await;
    match saved {
        Ok(document) => Ok((StatusCode::CREATED, Json(document))),
        Err(e) => {
            state.photos.remove(garden_id, id).await;
            Err(e.into())
        }
    }
}

/// The file of a document: a PDF, or a JPEG picture.
#[utoipa::path(
    get, operation_id = "getEquipmentDocumentFile", path = "/v1/gardens/{garden_id}/equipment-documents/{id}/file",
    tag = "equipment", params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 200, body = Vec<u8>, content_type = "application/pdf"), (status = 404, body = ErrorBody))
)]
pub async fn document_file(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<impl IntoResponse> {
    let pdf: Option<bool> = sqlx::query_scalar("SELECT pdf FROM equipment_documents WHERE garden_id = $1 AND id = $2")
        .bind(garden_id)
        .bind(id)
        .fetch_optional(&state.db)
        .await?;
    let (file, kind) = match pdf {
        Some(true) => (state.photos.read_pdf(garden_id, id).await?, "application/pdf"),
        Some(false) => (state.photos.read(garden_id, id, Version::Full).await?, "image/jpeg"),
        None => (None, ""),
    };
    let file = file.ok_or_else(|| ApiError::not_found("document"))?;
    let headers = [
        (header::CONTENT_TYPE, kind),
        // Never opened as a part of a page.
        (header::CONTENT_DISPOSITION, "attachment"),
        (header::CACHE_CONTROL, "private, max-age=31536000, immutable"),
    ];
    Ok((headers, file))
}

/// Delete a document for good.
#[utoipa::path(
    delete, operation_id = "deleteEquipmentDocument", path = "/v1/gardens/{garden_id}/equipment-documents/{id}",
    tag = "equipment", params(("garden_id" = Uuid, Path), ("id" = Uuid, Path)),
    responses((status = 204), (status = 404, body = ErrorBody))
)]
pub async fn delete_document(
    State(state): State<AppState>,
    EditableGarden(garden_id): EditableGarden,
    ItemId(id): ItemId,
) -> ApiResult<StatusCode> {
    delete_from(&mut *state.db.acquire().await?, "equipment_documents", "document", garden_id, id).await?;
    state.photos.remove(garden_id, id).await;
    Ok(StatusCode::NO_CONTENT)
}
