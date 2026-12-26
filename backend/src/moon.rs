//! What folk tradition advises for each quarter of the moon. The apps work out when the quarters are, and show this.
use serde::Serialize;
use utoipa::ToSchema;

#[derive(Serialize, ToSchema)]
pub struct MoonAdvice {
    /// The four gardening quarters, from the new moon on. Each begins on the day of its phase.
    pub quarters: [Quarter; 4],
    /// What to say on the days of the garden's `rest_phases`, instead of the quarter's `advice`.
    pub rest_day: &'static str,
}

#[derive(Serialize, ToSchema)]
pub struct Quarter {
    #[schema(example = "🍃")]
    pub icon: &'static str,
    #[schema(example = "Liść")]
    pub name: &'static str,
    #[schema(example = "Od nowiu do pierwszej kwadry.")]
    pub period: &'static str,
    /// Which kind of plants it favours.
    pub advice: &'static str,
}

pub const ADVICE: MoonAdvice = MoonAdvice {
    quarters: [
        Quarter {
            icon: "🍃",
            name: "Liść",
            period: "Od nowiu do pierwszej kwadry.",
            advice: "Tradycyjnie czas na siew i sadzenie roślin liściowych: sałaty, szpinaku, kapusty i ziół.",
        },
        Quarter {
            icon: "🍎",
            name: "Owoc",
            period: "Od pierwszej kwadry do pełni.",
            advice: "Tradycyjnie czas na siew i sadzenie roślin owocujących: pomidorów, ogórków, papryki, fasoli i grochu.",
        },
        Quarter {
            icon: "🥕",
            name: "Korzeń",
            period: "Od pełni do ostatniej kwadry.",
            advice: "Tradycyjnie czas na rośliny korzeniowe i cebulowe oraz sadzenie bylin, krzewów i drzew.",
        },
        Quarter {
            icon: "🪏",
            name: "Uprawa",
            period: "Od ostatniej kwadry do nowiu.",
            advice: "Tradycyjnie bez siewu i sadzenia: czas na pielenie, spulchnianie ziemi, kompost i przycinanie.",
        },
    ],
    rest_day: "Dzień odpoczynku według kalendarza księżycowego – odłóż siew i sadzenie",
};
