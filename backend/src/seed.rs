//! Starting data: the "Veggie Palace" garden, converted from https://github.com/ewelinqa/veggie-palace.
use std::collections::HashMap;

use anyhow::{Context, Result, ensure};
use chrono::NaiveDate;
use serde::Deserialize;
use sqlx::PgPool;
use uuid::Uuid;

use crate::{
    auth::ensure_user,
    models::{PlantKind, TaskKind, Zone},
    routes::{insert_default_dates, set_zone},
};

const VEGGIE_PALACE: &str = include_str!("../seed/veggie-palace.json");

#[derive(Deserialize)]
struct Seed {
    garden: String,
    /// The letters used in `areas[].zones`.
    zone_legend: HashMap<char, Zone>,
    areas: Vec<SeedArea>,
    species: Vec<SeedSpecies>,
    plants: Vec<SeedPlant>,
    tasks: Vec<SeedTask>,
}

#[derive(Deserialize)]
struct SeedArea {
    name: String,
    width: i32,
    height: i32,
    /// A string per row, a letter per square metre.
    zones: Vec<String>,
}

#[derive(Deserialize)]
struct SeedSpecies {
    name: String,
    emoji: String,
    kind: PlantKind,
}

#[derive(Deserialize)]
struct SeedPlant {
    /// Index in `areas`.
    area: usize,
    species: String,
    x: f64,
    y: f64,
    spread: f64,
    planted_on: Option<NaiveDate>,
    notes: Option<String>,
}

#[derive(Deserialize)]
struct SeedTask {
    kind: TaskKind,
    done_on: NaiveDate,
    notes: Option<String>,
}

/// Gives `email` the Veggie Palace garden, creating the user if needed. Runs once per database: afterwards it returns
/// `false` and changes nothing, even if the garden was changed or deleted.
pub async fn veggie_palace(db: &PgPool, email: &str) -> Result<bool> {
    let seed: Seed = serde_json::from_str(VEGGIE_PALACE).context("reading the seed")?;
    let mut tx = db.begin().await?;
    let first = sqlx::query("INSERT INTO seeds (name) VALUES ('veggie-palace') ON CONFLICT DO NOTHING")
        .execute(&mut *tx)
        .await?
        .rows_affected();
    if first == 0 {
        return Ok(false);
    }
    let owner = ensure_user(&mut tx, email).await?;
    let garden = Uuid::now_v7();
    sqlx::query("INSERT INTO gardens (id, owner_id, name) VALUES ($1, $2, $3)")
        .bind(garden)
        .bind(owner)
        .bind(&seed.garden)
        .execute(&mut *tx)
        .await?;

    insert_default_dates(&mut tx, garden).await?;

    let mut areas = Vec::new();
    for (position, area) in (0i32..).zip(&seed.areas) {
        let id = Uuid::now_v7();
        sqlx::query("INSERT INTO areas (id, garden_id, name, width, height, position) VALUES ($1, $2, $3, $4, $5, $6)")
            .bind(id)
            .bind(garden)
            .bind(&area.name)
            .bind(area.width)
            .bind(area.height)
            .bind(position)
            .execute(&mut *tx)
            .await?;
        for (letter, zone) in &seed.zone_legend {
            let (mut rows, mut cols) = (Vec::new(), Vec::new());
            for (row, line) in (0i32..).zip(&area.zones) {
                for (col, _) in (0i32..).zip(line.chars()).filter(|(_, c)| c == letter) {
                    rows.push(row);
                    cols.push(col);
                }
            }
            set_zone(&mut tx, id, &rows, &cols, Some(*zone)).await?;
        }
        areas.push(id);
    }

    let mut species = HashMap::new();
    for s in &seed.species {
        let id = Uuid::now_v7();
        sqlx::query("INSERT INTO species (id, garden_id, name, emoji, kind) VALUES ($1, $2, $3, $4, $5)")
            .bind(id)
            .bind(garden)
            .bind(&s.name)
            .bind(&s.emoji)
            .bind(s.kind)
            .execute(&mut *tx)
            .await?;
        species.insert(s.name.as_str(), id);
    }

    for p in &seed.plants {
        let area = &seed.areas[p.area];
        ensure!(p.x <= f64::from(area.width) && p.y <= f64::from(area.height), "{} is outside its area", p.species);
        sqlx::query(
            "INSERT INTO plants (id, garden_id, area_id, species_id, x, y, spread, planted_on, notes)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)",
        )
        .bind(Uuid::now_v7())
        .bind(garden)
        .bind(areas[p.area])
        .bind(species.get(p.species.as_str()).with_context(|| format!("unknown species {}", p.species))?)
        .bind(p.x)
        .bind(p.y)
        .bind(p.spread)
        .bind(p.planted_on)
        .bind(&p.notes)
        .execute(&mut *tx)
        .await?;
    }
    for t in &seed.tasks {
        sqlx::query("INSERT INTO tasks (id, garden_id, kind, notes, due_on, done_on) VALUES ($1, $2, $3, $4, $5, $5)")
            .bind(Uuid::now_v7())
            .bind(garden)
            .bind(t.kind)
            .bind(&t.notes)
            .bind(t.done_on)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    Ok(true)
}
