//! A copy of a garden for its owner to keep: tables for people, one file for programs, and where to get the pictures.
//! Whoever asks packs them together, so that a large gallery needs neither time nor room here.
use std::collections::HashMap;

use axum::{
    extract::State,
    http::{HeaderName, header},
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};
use sqlx::{AssertSqlSafe, PgConnection};
use utoipa::{IntoParams, ToSchema};
use uuid::Uuid;

use crate::{
    AppState,
    auth::OwnedGarden,
    error::{ApiResult, ErrorBody},
    extract::{Json, Query},
};

#[derive(Deserialize, IntoParams)]
#[into_params(parameter_in = Query)]
pub struct ExportQuery {
    /// Whether to list the pictures and documents too. Default `true`.
    pub photos: Option<bool>,
}

/// A garden's data to keep. It has no keys, no public link and nobody's address.
#[derive(Serialize, ToSchema)]
pub struct Export {
    pub exported_at: DateTime<Utc>,
    /// Text files, in UTF-8: tables in CSV with semicolons, and everything with its links in `ogrod.json`.
    pub files: Vec<ExportFile>,
    /// Pictures and documents of the garden, under the names that the files call them by.
    pub pictures: Vec<ExportPicture>,
}

#[derive(Serialize, ToSchema)]
pub struct ExportFile {
    #[schema(example = "rosliny.csv")]
    pub name: String,
    pub content: String,
}

#[derive(Serialize, ToSchema)]
pub struct ExportPicture {
    #[schema(example = "zdjecia/2026-05-10-pomidor-9c1f04d2a7be.jpg")]
    pub name: String,
    /// Where to get it from, on this API.
    pub path: String,
}

/// A table for people. The name of a column says what is in it: words of the API after `~`, numbers after `#`, and ids of
/// pictures after `@`; the rest is as it is.
struct Sheet {
    name: &'static str,
    columns: &'static [&'static str],
    /// Gives an array of texts for each row; `$1` is the garden.
    rows: &'static str,
}

/// What the queries below call by name: a plant with its species and section, and what a record is about.
const NAMES: &str = "WITH plant AS (
    SELECT p.*, COALESCE(p.temporary_name, s.name) AS title, s.name AS species, s.kind,
      (SELECT concat_ws('. ', x.number, x.name) FROM section_cells c JOIN sections x ON x.id = c.section_id
       WHERE p.archived_at IS NULL AND c.area_id = p.area_id AND c.col = floor(p.x) AND c.row = floor(p.y)) AS section
    FROM plants p JOIN species s ON s.id = p.species_id WHERE p.garden_id = $1
  ), section AS (SELECT id, concat_ws('. ', number, name) AS title FROM sections WHERE garden_id = $1),
  problem AS (
    SELECT o.*, COALESCE(b.name, 'Nieustalony problem') AS title FROM occurrences o LEFT JOIN problems b ON b.id = o.problem_id
    WHERE o.garden_id = $1
  ) ";

const SHEETS: [Sheet; 20] = [
    Sheet {
        name: "plan.csv",
        columns: &["Część ogrodu", "Szerokość (m)", "Długość (m)", "~Teren", "Pola (m²)"],
        rows: "SELECT ARRAY[a.name, a.width::text, a.height::text, z.zone, count(z.zone)::text]
               FROM areas a LEFT JOIN area_zones z ON z.area_id = a.id WHERE a.garden_id = $1
               GROUP BY a.id, z.zone ORDER BY a.position, a.id, count(z.zone) DESC",
    },
    Sheet {
        name: "strefy.csv",
        columns: &["Strefa", "Części ogrodu", "Pola (m²)"],
        rows: "SELECT ARRAY[s.title, string_agg(DISTINCT a.name, ', '), count(c.col)::text]
               FROM section s LEFT JOIN section_cells c ON c.section_id = s.id LEFT JOIN areas a ON a.id = c.area_id
               GROUP BY s.id, s.title ORDER BY min((SELECT number FROM sections WHERE id = s.id))",
    },
    Sheet {
        name: "gatunki.csv",
        columns: &["Nazwa", "~Rodzaj", "Znaczniki na planie", "Strefy i liczba roślin", "Opis"],
        rows: "SELECT ARRAY[s.name, s.kind, (SELECT count(*)::text FROM plants p WHERE p.species_id = s.id AND p.archived_at IS NULL),
                 (SELECT string_agg(x.title || COALESCE(': ' || l.plant_count, ''), ', ' ORDER BY x.title)
                  FROM species_sections l JOIN section x ON x.id = l.section_id WHERE l.species_id = s.id), s.notes]
               FROM species s WHERE s.garden_id = $1 ORDER BY s.name, s.id",
    },
    Sheet {
        name: "rosliny.csv",
        columns: &[
            "Nazwa", "Gatunek", "Odmiana", "~Rodzaj", "Część ogrodu", "Strefa", "#Od lewej (m)", "#Od góry (m)", "#Średnica (m)", "#Liczba roślin",
            "Data posadzenia", "W archiwum od", "Do identyfikacji", "Opis",
        ],
        rows: "SELECT ARRAY[p.title, p.species, p.variety, p.kind, a.name, p.section, p.x::text, p.y::text, p.spread::text, p.plant_count::text, p.planted_on::text,
                 p.archived_at::date::text, CASE WHEN p.to_identify THEN 'tak' END, p.notes]
               FROM plant p JOIN areas a ON a.id = p.area_id ORDER BY p.archived_at NULLS FIRST, p.title, p.id",
    },
    Sheet {
        name: "prace.csv",
        columns: &["Termin", "Wykonano", "~Praca", "Czego dotyczy", "Część ogrodu", "Strefa", "Sprzęt", "Preparat", "Powtarzanie (dni)", "#Koszt (zł)", "Opis"],
        rows: "SELECT ARRAY[t.due_on::text, t.done_on::text, t.kind, COALESCE(p.title, s.name), a.name, COALESCE(x.title, p.section), e.name, d.name,
                 t.repeat_days::text, t.cost::text, t.notes]
               FROM tasks t LEFT JOIN plant p ON p.id = t.plant_id LEFT JOIN species s ON s.id = t.species_id
                 LEFT JOIN areas a ON a.id = COALESCE(t.area_id, p.area_id) LEFT JOIN equipment e ON e.id = t.equipment_id
                 LEFT JOIN section x ON x.id = t.section_id LEFT JOIN products d ON d.id = t.product_id
               WHERE t.garden_id = $1 ORDER BY t.due_on, t.id",
    },
    Sheet {
        name: "prace-miesiaca.csv",
        columns: &["Miesiąc", "Praca", "Od roku", "Do roku", "Bez lat", "Wykonano w latach"],
        rows: "SELECT ARRAY[month::text, work, from_year::text, until_year::text, array_to_string(skipped, ', '), array_to_string(done, ', ')]
               FROM monthly_works WHERE garden_id = $1 ORDER BY month, position",
    },
    Sheet {
        name: "dziennik.csv",
        columns: &["Data", "Wpis", "~Co", "Czego dotyczy", "Strefa", "Opis"],
        rows: "SELECT ARRAY[j.day::text, j.entry, j.what, j.about, j.section, j.notes] FROM (
                 SELECT t.done_on AS day, 'praca' AS entry, t.kind AS what, COALESCE(p.title, s.name) AS about, COALESCE(x.title, p.section) AS section, t.notes
                 FROM tasks t LEFT JOIN plant p ON p.id = t.plant_id LEFT JOIN species s ON s.id = t.species_id
                   LEFT JOIN section x ON x.id = t.section_id
                 WHERE t.garden_id = $1 AND t.done_on IS NOT NULL
                 UNION ALL SELECT p.planted_on, 'posadzenie', p.title, p.title, p.section, p.notes FROM plant p WHERE p.planted_on IS NOT NULL
                 UNION ALL SELECT e.day, 'wydarzenie', e.name, COALESCE(p.title, s.name), p.section, e.notes
                 FROM events e LEFT JOIN plant p ON p.id = e.plant_id LEFT JOIN species s ON s.id = e.species_id WHERE e.garden_id = $1
                 UNION ALL SELECT o.noticed_on, 'zauważony problem', o.title, COALESCE(p.title, s.name), COALESCE(x.title, p.section), o.symptoms
                 FROM problem o LEFT JOIN plant p ON p.id = o.plant_id LEFT JOIN species s ON s.id = o.species_id
                   LEFT JOIN section x ON x.id = o.section_id WHERE o.noticed_on IS NOT NULL
                 UNION ALL SELECT t.done_on, 'zabieg', COALESCE(o.title, d.name, t.method), COALESCE(p.title, s.name), COALESCE(x.title, p.section),
                   concat_ws('; ', t.method, d.name, t.dose, t.notes)
                 FROM treatments t LEFT JOIN problem o ON o.id = t.occurrence_id LEFT JOIN products d ON d.id = t.product_id
                   LEFT JOIN plant p ON p.id = COALESCE(t.plant_id, o.plant_id) LEFT JOIN species s ON s.id = COALESCE(t.species_id, o.species_id)
                   LEFT JOIN section x ON x.id = COALESCE(t.section_id, o.section_id) WHERE t.garden_id = $1
                 UNION ALL SELECT c.checked_on, 'kontrola', c.result, COALESCE(p.title, s.name), p.section, concat_ws('; ', o.title, b.name, c.notes)
                 FROM checks c LEFT JOIN problem o ON o.id = c.occurrence_id LEFT JOIN problems b ON b.id = c.problem_id
                   LEFT JOIN plant p ON p.id = COALESCE(c.plant_id, o.plant_id) LEFT JOIN species s ON s.id = COALESCE(c.species_id, o.species_id)
                 WHERE c.garden_id = $1
                 UNION ALL SELECT h.harvested_on, 'zbiór', h.variety, COALESCE(p.title, s.name), COALESCE(x.title, p.section), h.notes
                 FROM harvests h LEFT JOIN plant p ON p.id = h.plant_id LEFT JOIN species s ON s.id = h.species_id
                   LEFT JOIN section x ON x.id = h.section_id WHERE h.garden_id = $1
                 UNION ALL SELECT n.done_on, 'sprzęt', n.kind, e.name, NULL, n.description
                 FROM equipment_entries n JOIN equipment e ON e.id = n.equipment_id WHERE n.garden_id = $1
               ) j ORDER BY j.day, j.entry, j.what",
    },
    Sheet {
        name: "wydarzenia.csv",
        columns: &["Data", "Nazwa", "Pierwsza oznaka sezonu", "Czego dotyczy", "Opis"],
        rows: "SELECT ARRAY[e.day::text, e.name, CASE WHEN e.first_sign THEN 'tak' END, COALESCE(p.title, s.name), e.notes]
               FROM events e LEFT JOIN plant p ON p.id = e.plant_id LEFT JOIN species s ON s.id = e.species_id
               WHERE e.garden_id = $1 ORDER BY e.day, e.id",
    },
    Sheet {
        name: "wnioski.csv",
        columns: &["Z sezonu", "Wniosek", "Czego dotyczy", "Przypięty"],
        rows: "SELECT ARRAY[n.year::text, n.text, COALESCE(p.title, s.name, e.name), CASE WHEN n.pinned THEN 'tak' END]
               FROM season_notes n LEFT JOIN plant p ON p.id = n.plant_id LEFT JOIN species s ON s.id = n.species_id
                 LEFT JOIN events e ON e.id = n.event_id WHERE n.garden_id = $1 ORDER BY n.year, n.id",
    },
    Sheet {
        name: "nasiona.csv",
        columns: &["Gatunek", "Odmiana", "~Stan", "Własny zbiór", "Termin ważności", "Opis"],
        rows: "SELECT ARRAY[s.name, n.variety, n.stock, CASE WHEN n.own THEN 'tak' END, n.expires_on::text, n.notes]
               FROM seed_packets n JOIN species s ON s.id = n.species_id WHERE n.garden_id = $1 ORDER BY s.name, n.variety, n.id",
    },
    Sheet {
        name: "zbiory.csv",
        columns: &[
            "Data",
            "Ostatni zbiór",
            "Gatunek",
            "Odmiana",
            "Strefa",
            "Smak (1-5)",
            "Cechy smaku",
            "~Plon",
            "~Czy posadzę ponownie",
            "#Waga (kg)",
            "Sztuk",
            "Opis",
        ],
        rows: "SELECT ARRAY[h.harvested_on::text, h.last_on::text, s.name, h.variety, COALESCE(x.title, p.section), h.taste::text,
                 array_to_string(h.traits, ', '), h.crop_size, h.grow_again, h.weight_kg::text, h.pieces::text, h.notes]
               FROM harvests h JOIN species s ON s.id = h.species_id LEFT JOIN plant p ON p.id = h.plant_id
                 LEFT JOIN section x ON x.id = h.section_id WHERE h.garden_id = $1 ORDER BY h.harvested_on, h.id",
    },
    Sheet {
        name: "wydatki.csv",
        columns: &["Data", "Nazwa", "#Kwota (zł)", "~Kategoria", "Czego dotyczy", "Sprzęt", "Opis"],
        rows: "SELECT ARRAY[o.spent_on::text, o.name, o.amount::text, o.category,
                 COALESCE(p.title, s.name), e.name, o.notes]
               FROM expenses o LEFT JOIN plant p ON p.id = o.plant_id LEFT JOIN species s ON s.id = o.species_id
                 LEFT JOIN equipment e ON e.id = o.equipment_id WHERE o.garden_id = $1 ORDER BY o.spent_on, o.id",
    },
    Sheet {
        name: "plodozmian.csv",
        columns: &["Miejsce", "Rok", "~Plon", "Uprawa", "Od", "Do", "Współrzędna", "Opis"],
        rows: "SELECT ARRAY[b.name, c.year::text, c.stage, s.name, c.grown_from::text, c.grown_to::text, CASE WHEN c.companion THEN 'tak' END, c.notes]
               FROM beds b LEFT JOIN crops c ON c.bed_id = b.id LEFT JOIN species s ON s.id = c.species_id
               WHERE b.garden_id = $1 ORDER BY b.name, b.id, c.year, c.id",
    },
    Sheet {
        name: "zdrowie.csv",
        columns: &["Zauważono", "Problem", "~Rozpoznanie", "~Nasilenie", "~Stan", "Czego dotyczy", "Strefa", "Objawy"],
        rows: "SELECT ARRAY[COALESCE(o.noticed_on::text, o.noticed_year || COALESCE('-' || lpad(o.noticed_month::text, 2, '0'), '')), o.title,
                 o.diagnosis, o.severity, o.status, COALESCE(p.title, s.name), COALESCE(x.title, p.section), o.symptoms]
               FROM problem o LEFT JOIN plant p ON p.id = o.plant_id LEFT JOIN species s ON s.id = o.species_id
                 LEFT JOIN section x ON x.id = o.section_id ORDER BY o.noticed_on NULLS FIRST, o.id",
    },
    Sheet {
        name: "zabiegi.csv",
        columns: &["Data", "Problem", "Czego dotyczy", "Strefa", "Sposób", "Środek", "Dawka", "~Skutek", "Opis"],
        rows: "SELECT ARRAY[t.done_on::text, o.title, COALESCE(p.title, s.name), COALESCE(x.title, p.section), t.method, d.name, t.dose, t.effect, t.notes]
               FROM treatments t LEFT JOIN problem o ON o.id = t.occurrence_id LEFT JOIN products d ON d.id = t.product_id
                 LEFT JOIN plant p ON p.id = COALESCE(t.plant_id, o.plant_id) LEFT JOIN species s ON s.id = COALESCE(t.species_id, o.species_id)
                 LEFT JOIN section x ON x.id = COALESCE(t.section_id, o.section_id) WHERE t.garden_id = $1 ORDER BY t.done_on, t.id",
    },
    Sheet {
        name: "preparaty.csv",
        columns: &[
            "Nazwa", "~Rodzaj", "Substancja czynna", "Na co", "#Ilość", "Jednostka", "Termin ważności", "Otwarto", "Zużyto", "Domowy",
            "Składniki", "Przepis", "Czas przygotowania", "Opis",
        ],
        rows: "SELECT ARRAY[name, category, active_substance, purpose, amount::text, unit, expires_on::text, opened_on::text, used_up_on::text,
                 CASE WHEN homemade THEN 'tak' END, ingredients, recipe, preparation_time, notes]
               FROM products WHERE garden_id = $1 ORDER BY name, id",
    },
    Sheet {
        name: "sprzet.csv",
        columns: &["Nazwa", "~Rodzaj", "~Stan", "Producent", "Model", "Kupiono", "#Cena (zł)", "Gwarancja do", "Miejsce", "Opis"],
        rows: "SELECT ARRAY[name, category, status, manufacturer, model, bought_on::text, price::text, warranty_until::text, kept_in, notes]
               FROM equipment WHERE garden_id = $1 ORDER BY name, id",
    },
    Sheet {
        name: "sprzet-historia.csv",
        columns: &["Data", "Sprzęt", "~Rodzaj", "Opis", "#Koszt (zł)"],
        rows: "SELECT ARRAY[n.done_on::text, e.name, n.kind, n.description, n.cost::text]
               FROM equipment_entries n JOIN equipment e ON e.id = n.equipment_id WHERE n.garden_id = $1 ORDER BY n.done_on, n.id",
    },
    Sheet {
        name: "zwierzeta.csv",
        columns: &["Nazwa", "Od", "Do", "~Pory roku", "@Zdjęcie"],
        rows: "SELECT ARRAY[name, seen_from::text, seen_to::text, array_to_string(seasons, ', '), photo_id::text]
               FROM sightings WHERE garden_id = $1 ORDER BY seen_from NULLS LAST, id",
    },
    Sheet {
        name: "zdjecia.csv",
        columns: &[
            "@Plik", "Data", "Opis", "Roślina", "Strefa", "~Praca", "Termin pracy", "Wydarzenie", "Problem", "Środek", "Sprzęt",
            "Zbiór", "Nasiona", "Wydatek",
        ],
        rows: "SELECT ARRAY[f.id::text, f.taken_on::text, f.notes, COALESCE(p.title, s.name), COALESCE(x.title, p.section), t.kind, t.due_on::text,
                 e.name, COALESCE(o.title, co.title), d.name, q.name,
                 h.harvested_on::text, n.name, y.name]
               FROM photos f LEFT JOIN plant p ON p.id = f.plant_id LEFT JOIN species s ON s.id = f.species_id
                 LEFT JOIN section x ON x.id = f.section_id LEFT JOIN tasks t ON t.id = f.task_id LEFT JOIN events e ON e.id = f.event_id
                 LEFT JOIN problem o ON o.id = f.occurrence_id LEFT JOIN checks c ON c.id = f.check_id
                 LEFT JOIN problem co ON co.id = c.occurrence_id LEFT JOIN products d ON d.id = f.product_id
                 LEFT JOIN equipment q ON q.id = f.equipment_id LEFT JOIN harvests h ON h.id = f.harvest_id
                 LEFT JOIN seed_packets g ON g.id = f.seed_id LEFT JOIN species n ON n.id = g.species_id LEFT JOIN expenses y ON y.id = f.expense_id
               WHERE f.garden_id = $1 ORDER BY f.taken_on, f.id",
    },
];

/// What goes to `ogrod.json` as it is kept. Those who manage the garden, whose stars are only theirs, and the trash stay out.
const TABLES: [&str; 37] = [
    "areas",
    "beds",
    "checks",
    "crops",
    "equipment",
    "equipment_documents",
    "equipment_entries",
    "equipment_pictures",
    "events",
    "expenses",
    "forecast_decisions",
    "harvests",
    "icons",
    "monthly_works",
    "occurrences",
    "photos",
    "plan_versions",
    "plants",
    "problems",
    "product_batches",
    "products",
    "season_notes",
    "section_cells",
    "sections",
    "seed_packets",
    "shopping_items",
    "sightings",
    "species",
    "species_sections",
    "tagged",
    "tags",
    "tasks",
    "treatments",
    "utility_points",
    "water_circuits",
    "water_lines",
    "yearly_dates",
];

/// The same, for tables that don't name the garden themselves.
const LINKED_TABLES: [(&str, &str); 3] = [
    ("area_zones", "SELECT t.* FROM area_zones t JOIN areas a ON a.id = t.area_id WHERE a.garden_id = $1"),
    ("crop_events", "SELECT t.* FROM crop_events t JOIN crops c ON c.id = t.crop_id WHERE c.garden_id = $1"),
    ("crop_tasks", "SELECT t.* FROM crop_tasks t JOIN crops c ON c.id = t.crop_id WHERE c.garden_id = $1"),
];

const PICTURES: &str = "SELECT f.id, 'photo' AS kind, f.taken_on::text AS day, COALESCE(p.title, s.name, x.title, q.name, d.name, n.name, y.name, '') AS title
    FROM photos f LEFT JOIN plant p ON p.id = f.plant_id LEFT JOIN species s ON s.id = f.species_id LEFT JOIN section x ON x.id = f.section_id
      LEFT JOIN equipment q ON q.id = f.equipment_id LEFT JOIN products d ON d.id = f.product_id
      LEFT JOIN seed_packets g ON g.id = f.seed_id LEFT JOIN species n ON n.id = g.species_id LEFT JOIN expenses y ON y.id = f.expense_id
    WHERE f.garden_id = $1
    UNION ALL SELECT photo_id, 'photo', seen_from::text, COALESCE(name, 'zwierze') FROM sightings WHERE garden_id = $1 AND photo_id IS NOT NULL
      AND photo_id NOT IN (SELECT id FROM photos WHERE garden_id = $1)
    UNION ALL SELECT t.id, CASE WHEN t.pdf THEN 'pdf' ELSE 'scan' END, NULL, e.name || ' ' || t.name
      FROM equipment_documents t JOIN equipment e ON e.id = t.equipment_id WHERE t.garden_id = $1
    ORDER BY day NULLS LAST, id";

/// The API's words as people know them, the same as in the apps.
const WORDS: [(&str, &str); 84] = [
    ("abundant", "Obfity"),
    ("accessory", "Akcesoria"),
    ("active", "Aktywny"),
    ("after", "Poplon"),
    ("autumn", "jesień"),
    ("battery", "Akumulatory i ładowarki"),
    ("before", "Przedplon"),
    ("confirmed", "Potwierdzone"),
    ("disabled", "Wyłączone"),
    ("fertilizer", "Nawóz"),
    ("fertilizing", "Nawożenie"),
    ("flower", "Kwiat"),
    ("flowerbed", "Rabata"),
    ("foil", "Folia"),
    ("fruit", "Owoc"),
    ("full", "Pełne"),
    ("fungus", "Grzyby"),
    ("grass", "Trawa"),
    ("gravel", "Żwir"),
    ("greenhouse", "Szklarnia"),
    ("hand_tool", "Narzędzia ręczne"),
    ("harvesting", "Zbiór"),
    ("helped", "Pomogło"),
    ("herb", "Zioło"),
    ("house", "Dom"),
    ("improved", "Poprawa"),
    ("irrigation", "Nawadnianie"),
    ("lent", "Wypożyczony"),
    ("low", "Końcówka"),
    ("machine", "Maszyny"),
    ("main", "Plon główny"),
    ("maintenance", "Konserwacja"),
    ("maybe", "Może"),
    ("medium", "Średni"),
    ("mild", "Słabe"),
    ("moderate", "Średnie"),
    ("neighbor", "Sąsiad"),
    ("no", "Nie"),
    ("no_effect", "Bez efektu"),
    ("no_symptoms", "Bez objawów"),
    ("opened", "Otwarte"),
    ("other", "Inne"),
    ("partly", "Pomogło częściowo"),
    ("path", "Ścieżka"),
    ("patio", "Taras"),
    ("planting", "Sadzenie"),
    ("plants_and_seeds", "Rośliny i nasiona"),
    ("protecting", "Osłona na zimę"),
    ("protection", "Środek ochrony roślin"),
    ("pruning", "Przycinanie"),
    ("repair", "Naprawa"),
    ("resolved", "Rozwiązany"),
    ("retired", "Wycofany"),
    ("service", "Usługi"),
    ("severe", "Silne"),
    ("shed", "Szopa"),
    ("shrub", "Krzew"),
    ("small", "Mały"),
    ("soil", "Ziemia i nawozy"),
    ("sowing", "Siew"),
    ("spraying", "Oprysk"),
    ("spring", "wiosna"),
    ("stairs", "Schody"),
    ("street", "Ulica"),
    ("structure", "Obiekt"),
    ("summer", "lato"),
    ("suspected", "Podejrzenie"),
    ("symptoms", "Są objawy"),
    ("to_repair", "Do naprawy"),
    ("tools", "Narzędzia i akcesoria"),
    ("tree", "Drzewo"),
    ("unchanged", "Bez zmian"),
    ("undetermined", "Nieustalone"),
    ("use", "Użytkowanie"),
    ("used_up", "Zużyte"),
    ("vegetable", "Warzywo"),
    ("watched", "Obserwacja"),
    ("water", "Woda"),
    ("watering", "Podlewanie"),
    ("weeding", "Pielenie"),
    ("winter", "zima"),
    ("working", "Sprawny"),
    ("worse", "Pogorszenie"),
    ("yes", "Tak"),
];

/// Each of the words in a list, those unknown as they are.
fn words(text: &str) -> String {
    let word =
        |w: &str| WORDS.iter().find(|(key, _)| *key == w).map_or_else(|| w.to_owned(), |(_, word)| (*word).to_owned());
    text.split(", ").map(word).collect::<Vec<_>>().join(", ")
}

/// Spreadsheets take some texts for formulas, and what other people wrote in the garden mustn't become one.
fn cell(text: &str) -> String {
    let safe = if text.starts_with(['=', '+', '-', '@', '\t', '\r']) && text.parse::<f64>().is_err() {
        format!("'{text}")
    } else {
        text.to_owned()
    };
    if safe.contains([';', '"', '\n', '\r']) { format!("\"{}\"", safe.replace('"', "\"\"")) } else { safe }
}

/// With a mark that tells spreadsheets it is UTF-8.
fn csv(columns: &[&str], rows: &[Vec<Option<String>>], pictures: &HashMap<Uuid, String>) -> String {
    let line = |cells: Vec<String>| cells.join(";") + "\r\n";
    let mut text =
        "\u{feff}".to_owned() + &line(columns.iter().map(|c| cell(c.trim_start_matches(['~', '#', '@']))).collect());
    for row in rows {
        text += &line(
            columns
                .iter()
                .zip(row)
                .map(|(column, value)| {
                    let Some(value) = value else { return String::new() };
                    match column.as_bytes()[0] {
                        b'~' => cell(&words(value)),
                        b'#' => value.replace('.', ","),
                        b'@' => value.parse().ok().and_then(|id: Uuid| pictures.get(&id).cloned()).unwrap_or_default(),
                        _ => cell(value),
                    }
                })
                .collect(),
        );
    }
    text
}

/// "Róża pnąca" as "roza-pnaca", which any system can have in the name of a file.
fn plain(text: &str) -> String {
    let mut name = String::new();
    for c in text.to_lowercase().chars() {
        let c = match c {
            'ą' => 'a',
            'ć' => 'c',
            'ę' => 'e',
            'ł' => 'l',
            'ń' => 'n',
            'ó' => 'o',
            'ś' => 's',
            'ź' | 'ż' => 'z',
            c if c.is_ascii_alphanumeric() => c,
            _ => '-',
        };
        if c != '-' || !(name.is_empty() || name.ends_with('-')) {
            name.push(c);
        }
        if name.len() == 40 {
            break;
        }
    }
    name.trim_end_matches('-').to_owned()
}

#[derive(sqlx::FromRow)]
struct Picture {
    id: Uuid,
    kind: String,
    day: Option<String>,
    title: String,
}

impl Picture {
    fn name(&self) -> String {
        let id = self.id.simple().to_string();
        // The end of an id is what differs between pictures sent together.
        let parts = [self.day.clone().unwrap_or_default(), plain(&self.title), id[20..].to_owned()];
        let name = parts.into_iter().filter(|p| !p.is_empty()).collect::<Vec<_>>().join("-");
        match self.kind.as_str() {
            "photo" => format!("zdjecia/{name}.jpg"),
            "pdf" => format!("dokumenty/{name}.pdf"),
            _ => format!("dokumenty/{name}.jpg"),
        }
    }

    fn path(&self, garden_id: Uuid) -> String {
        let of = if self.kind == "photo" { ("photos", "image") } else { ("equipment-documents", "file") };
        format!("/v1/gardens/{garden_id}/{}/{}/{}", of.0, self.id, of.1)
    }
}

fn readme(name: &str, at: DateTime<Utc>, pictures: Option<usize>) -> String {
    let pictures = match pictures {
        Some(n) => {
            format!("Zdjęcia są w folderze „zdjecia”, a dokumenty sprzętu w folderze „dokumenty” (razem plików: {n}).")
        }
        None => {
            "Tę kopię pobrano bez zdjęć i dokumentów, więc plików wymienionych w tabelach w niej nie ma.".to_owned()
        }
    };
    format!(
        "Kopia ogrodu „{name}” z {} (UTC).\r\n\r\n\
         Pliki .csv otworzysz w arkuszu kalkulacyjnym (Excel, LibreOffice, Arkusze Google): kolumny rozdziela średnik, kodowanie to UTF-8.\r\n\
         Plik zdjecia.csv mówi, co jest na każdym zdjęciu, kiedy je zrobiono i do którego wpisu należy.\r\n\
         Plik ogrod.json ma wszystkie dane razem z powiązaniami, dla programów.\r\n\
         {pictures}\r\n\r\n\
         Kopia nie zawiera kluczy dostępu, publicznego linku, adresów osób z dostępem do ogrodu ani zawartości kosza.\r\n",
        at.format("%Y-%m-%d %H:%M"),
    )
}

async fn tables(
    db: &mut PgConnection,
    garden_id: Uuid,
    pictures: &HashMap<Uuid, String>,
) -> sqlx::Result<Map<String, Value>> {
    let mut all = Map::new();
    let own = TABLES.map(|t| (t, format!("SELECT * FROM {t} WHERE garden_id = $1")));
    let linked = LINKED_TABLES.map(|(t, rows)| (t, rows.to_owned()));
    for (table, rows) in own.into_iter().chain(linked) {
        let sql = format!("SELECT COALESCE(jsonb_agg(to_jsonb(r) - 'garden_id'), '[]') FROM ({rows}) r");
        let mut rows: Value = sqlx::query_scalar(AssertSqlSafe(sql)).bind(garden_id).fetch_one(&mut *db).await?;
        let id = match table {
            "photos" | "equipment_documents" => Some("id"),
            "sightings" => Some("photo_id"),
            _ => None,
        };
        if let Some(id) = id {
            for row in rows.as_array_mut().into_iter().flatten() {
                let file = row[id].as_str().and_then(|id| id.parse().ok()).and_then(|id: Uuid| pictures.get(&id));
                row["file"] = json!(file);
            }
        }
        all.insert(table.to_owned(), rows);
    }
    Ok(all)
}

/// A copy of the garden's data to keep, for its owner. It changes nothing. Get the pictures one by one, as they may be many.
#[utoipa::path(
    get, operation_id = "exportGarden", path = "/v1/gardens/{garden_id}/export", tag = "gardens",
    params(("garden_id" = Uuid, Path), ExportQuery),
    responses((status = 200, body = Export), (status = 403, body = ErrorBody, description = "Not the garden's owner"),
              (status = 404, body = ErrorBody))
)]
pub async fn get(
    State(state): State<AppState>,
    OwnedGarden(garden_id): OwnedGarden,
    Query(query): Query<ExportQuery>,
) -> ApiResult<([(HeaderName, &'static str); 1], Json<Export>)> {
    // Everything as it was at one moment.
    let mut db = state.db.begin_with("BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY").await?;
    let exported_at = Utc::now();
    let garden: Value =
        sqlx::query_scalar("SELECT to_jsonb(g) - 'owner_id' - 'public_token' FROM gardens g WHERE id = $1")
            .bind(garden_id)
            .fetch_one(&mut *db)
            .await?;
    let found: Vec<Picture> =
        sqlx::query_as(AssertSqlSafe(format!("{NAMES} {PICTURES}"))).bind(garden_id).fetch_all(&mut *db).await?;
    let names: HashMap<Uuid, String> = found.iter().map(|p| (p.id, p.name())).collect();
    let listed = query.photos.unwrap_or(true);
    let mut files = vec![ExportFile {
        name: "CZYTAJ.txt".to_owned(),
        content: readme(garden["name"].as_str().unwrap_or_default(), exported_at, listed.then_some(found.len())),
    }];
    for sheet in &SHEETS {
        let rows: Vec<Vec<Option<String>>> = sqlx::query_scalar(AssertSqlSafe(format!("{NAMES} {}", sheet.rows)))
            .bind(garden_id)
            .fetch_all(&mut *db)
            .await?;
        files.push(ExportFile { name: sheet.name.to_owned(), content: csv(sheet.columns, &rows, &names) });
    }
    let tables = tables(&mut db, garden_id, &names).await?;
    let all = json!({ "format": 1, "exported_at": exported_at, "garden": garden, "tables": tables });
    files.push(ExportFile { name: "ogrod.json".to_owned(), content: format!("{all:#}") });
    let pictures = if listed {
        found.iter().map(|p| ExportPicture { name: names[&p.id].clone(), path: p.path(garden_id) }).collect()
    } else {
        Vec::new()
    };
    Ok(([(header::CACHE_CONTROL, "no-store")], Json(Export { exported_at, files, pictures })))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cells_and_names() {
        assert_eq!(cell("=1+1"), "'=1+1");
        assert_eq!(cell("-2.5"), "-2.5");
        assert_eq!(cell("a;\"b\""), "\"a;\"\"b\"\"\"");
        assert_eq!(words("spring, other, kret"), "wiosna, Inne, kret");
        assert_eq!(plain("Róża „Żółta”, pnąca"), "roza-zolta-pnaca");
        assert_eq!(plain("🌹"), "");
    }
}
