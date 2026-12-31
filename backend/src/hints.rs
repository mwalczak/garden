//! Short hints for planning crops and describing tastes. The apps only show them, so changing one needs no new app.
use serde::Serialize;
use utoipa::ToSchema;

use crate::models::PlantKind;

#[derive(Serialize, ToSchema)]
pub struct GrowingHints {
    /// What to grow at each stage of a bed's season.
    pub stages: StageHints,
    /// Words for tastes. The first entry that fits the species counts.
    pub tastes: &'static [TasteWords],
}

#[derive(Serialize, ToSchema)]
pub struct StageHints {
    pub before: &'static str,
    pub main: &'static str,
    pub after: &'static str,
}

/// Fits a species whose name begins with one of `names` (small letters), or one of the `kinds`. With neither, it fits all.
#[derive(Serialize, ToSchema)]
pub struct TasteWords {
    pub names: &'static [&'static str],
    pub kinds: &'static [PlantKind],
    #[schema(example = json!(["słodki", "soczysty"]))]
    pub words: &'static [&'static str],
}

const fn of(names: &'static [&'static str], words: &'static [&'static str]) -> TasteWords {
    TasteWords { names, kinds: &[], words }
}

const fn any(kinds: &'static [PlantKind], words: &'static [&'static str]) -> TasteWords {
    TasteWords { names: &[], kinds, words }
}

pub const HINTS: GrowingHints = GrowingHints {
    stages: StageHints {
        before: "Coś szybkiego przed główną uprawą, np. rzodkiewka, szpinak lub sałata przed pomidorami.",
        main: "Najważniejsza uprawa sezonu, np. pomidory, ogórki, papryka lub kapusta.",
        after: "Po zbiorach, np. facelia lub gorczyca na poprawę gleby albo roszponka na jesień.",
    },
    tastes: &[
        of(&["pomidor"], &["słodki", "kwaśny", "soczysty", "aromatyczny", "wyrazisty", "mączysty", "wodnisty"]),
        of(&["papryk"], &["słodki", "ostry", "soczysty", "chrupiący", "aromatyczny", "gorzki", "wodnisty"]),
        of(&["jabłoń", "jabłko", "grusz"], &["słodki", "kwaśny", "soczysty", "chrupiący", "aromatyczny", "mączysty"]),
        of(
            &["ogór", "cukini", "kabacz", "arbuz", "melon"],
            &["słodki", "soczysty", "chrupiący", "delikatny", "gorzki", "wodnisty"],
        ),
        of(&["dyni", "ziemniak", "batat"], &["słodki", "maślany", "mączysty", "aromatyczny", "delikatny", "wodnisty"]),
        of(
            &["marchew", "burak", "pietruszk", "rzodkiew", "rzep", "kalarep", "seler"],
            &["słodki", "ostry", "soczysty", "chrupiący", "aromatyczny", "łykowaty"],
        ),
        of(
            &["sałat", "rukol", "szpinak", "roszpon", "jarmuż", "kapust", "botwin"],
            &["delikatny", "chrupiący", "wyrazisty", "ostry", "gorzki", "łykowaty"],
        ),
        any(&[PlantKind::Herb], &["aromatyczny", "wyrazisty", "delikatny", "cytrusowy", "ostry", "gorzki"]),
        any(&[PlantKind::Fungus], &["aromatyczny", "wyrazisty", "delikatny", "jędrny", "gorzki", "wodnisty"]),
        any(
            &[PlantKind::Fruit, PlantKind::Tree, PlantKind::Shrub],
            &["słodki", "kwaśny", "soczysty", "aromatyczny", "wyrazisty", "cierpki", "wodnisty"],
        ),
        any(&[], &["słodki", "kwaśny", "soczysty", "aromatyczny", "wyrazisty", "chrupiący", "mączysty", "wodnisty"]),
    ],
};
