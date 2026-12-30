package com.mwalczak.garden.notices

import kotlinx.serialization.Serializable

/** What can be told about; each has a channel of its own in Android's settings. */
enum class NoticeGroup(val label: String) {
    App("Aplikacja"),
    Own("Własne przypomnienia"),
    Weather("Ostrzeżenia pogodowe"),
    Work("Prace w ogrodzie"),
    Calendar("Kalendarz i wspomnienia"),
    Equipment("Sprzęt"),
    Watering("Nawadnianie"),
    Mower("Kosiarka"),
}

/** When something is told. */
@Serializable
enum class Mode { Off, Now, At, Report, Weekly }

/** What has to be crossed for a warning. */
class Limit(val first: Int, val range: IntRange, val step: Int, val unit: String, /** E.g. "Minimum poniżej". */ val label: String)

/** Everything the user can be told about. Each is chosen on its own, and none is on until it is chosen. */
@Serializable
enum class NoticeKind(
    val group: NoticeGroup, val icon: String, val label: String, val modes: List<Mode>, val about: String? = null, val limit: Limit? = null,
    /** The hour it is told at first, in minutes. */ val hour: Int = 8 * 60, /** How many days before it can be told; the first is the usual one. */ val before: List<Int> = emptyList(),
) {
    Version(NoticeGroup.App, "📦", "Nowa wersja aplikacji", listOf(Mode.Now), "Raz na każdą wersję, na tym telefonie"),
    Own(NoticeGroup.Own, "⏰", "Własne przypomnienia", listOf(Mode.Now), "Każde o swojej godzinie"),
    Cold(NoticeGroup.Weather, "🥶", "Zimna noc, przymrozek", WARNED, limit = Limit(3, -20..10, 1, "°C", "Minimum poniżej"), hour = 18 * 60, before = AHEAD),
    Heat(NoticeGroup.Weather, "🥵", "Upał", WARNED, limit = Limit(30, 20..40, 1, "°C", "Maksimum powyżej"), hour = 18 * 60, before = AHEAD),
    Storm(NoticeGroup.Weather, "⛈️", "Burza", WARNED, hour = 18 * 60, before = AHEAD),
    Hail(NoticeGroup.Weather, "🧊", "Grad", WARNED, "Burza, która według prognozy może przynieść grad", hour = 18 * 60, before = AHEAD),
    Wind(NoticeGroup.Weather, "💨", "Silny wiatr", WARNED, limit = Limit(50, 20..120, 5, "km/h", "Porywy powyżej"), hour = 18 * 60, before = AHEAD),
    Rain(NoticeGroup.Weather, "🌧️", "Intensywne opady", WARNED, limit = Limit(20, 5..100, 5, "mm", "W ciągu doby powyżej"), hour = 18 * 60, before = AHEAD),
    Dry(NoticeGroup.Weather, "🏜️", "Okres bez deszczu", WARNED, "Dni, w których spadnie mniej niż 1 mm", Limit(5, 2..6, 1, "dni", "Bez deszczu przez"), hour = 18 * 60),
    Today(NoticeGroup.Weather, "🌤️", "Pogoda na dziś", listOf(Mode.Report)),
    Sowing(NoticeGroup.Work, "🌰", "Siew", PLANNED, before = DAYS),
    Planting(NoticeGroup.Work, "🌱", "Sadzenie", PLANNED, before = DAYS),
    Replanting(NoticeGroup.Work, "🪴", "Przesadzanie", PLANNED, before = DAYS),
    Works(NoticeGroup.Work, "🌿", "Pozostałe prace", PLANNED, "Nawożenie, przycinanie, podlewanie i inne", before = DAYS),
    Overdue(NoticeGroup.Work, "⏳", "Zaległe prace", listOf(Mode.Report, Mode.At, Mode.Weekly)),
    Moon(NoticeGroup.Calendar, "🌙", "Kwadry Księżyca i czas siewu", listOf(Mode.Report, Mode.At), "W dniu, w którym zaczyna się kwadra, z radą z kalendarza"),
    Memories(NoticeGroup.Calendar, "📷", "Wspomnienia", listOf(Mode.Report, Mode.Weekly), "Zdjęcia z tego samego dnia lub tygodnia w poprzednich latach", hour = 9 * 60),
    Inspection(NoticeGroup.Equipment, "🔍", "Przegląd", PLANNED, "Prace przy sprzęcie z „przegląd” lub „serwis” w opisie", before = LONG),
    Blades(NoticeGroup.Equipment, "🔪", "Wymiana ostrzy", PLANNED, "Według terminu albo czasu koszenia", before = LONG),
    Maintenance(NoticeGroup.Equipment, "🛢️", "Konserwacja i inne prace", PLANNED, before = LONG),
    WateringStarted(NoticeGroup.Watering, "🚿", "Rozpoczęcie podlewania", AT_HOME),
    WateringEnded(NoticeGroup.Watering, "💧", "Zakończenie podlewania", AT_HOME, "Po całym cyklu, a nie po każdej sekcji"),
    RainHold(NoticeGroup.Watering, "☔", "Wstrzymanie z powodu deszczu", AT_HOME),
    MowingEnded(NoticeGroup.Mower, "🌾", "Zakończenie koszenia", AT_HOME, "Kosiarka stoi w stacji i nie wróci tylko na doładowanie"),
    Docked(NoticeGroup.Mower, "🏠", "Powrót do stacji", AT_HOME, "Także na doładowanie"),
    MowerStuck(NoticeGroup.Mower, "🆘", "Zatrzymanie na trawniku", AT_HOME, "Kosiarka stoi poza stacją i czeka na pomoc"),
    MowerFailed(NoticeGroup.Mower, "⚠️", "Błąd kosiarki", AT_HOME),
    /** The morning's summary of what was chosen for it; it isn't chosen itself. */
    Report(NoticeGroup.Work, "☀️", "Poranny raport", emptyList());

    /** Told by a device in the home network, so only while the phone is there. */
    val atHome get() = group == NoticeGroup.Watering || group == NoticeGroup.Mower
    /** The same for all gardens of the phone. */
    val ofPhone get() = this == Version
    val first get() = Choice(at = hour, before = before.firstOrNull() ?: 0, limit = limit?.first ?: 0, loud = this == Own)
}

private val WARNED = listOf(Mode.At, Mode.Now, Mode.Report)
private val PLANNED = listOf(Mode.Report, Mode.At)
private val AT_HOME = listOf(Mode.Now)
private val AHEAD = listOf(1, 0, 2)
private val DAYS = listOf(0, 1, 2, 3, 7)
private val LONG = listOf(0, 1, 3, 7, 14)

/** How the user wants to be told about one kind. */
@Serializable
data class Choice(
    val mode: Mode = Mode.Off, /** In minutes from midnight. */ val at: Int = 8 * 60, val before: Int = 0, val limit: Int = 0, /** 1 is Monday. */ val weekday: Int = 6,
    /** Also in the quiet hours. */ val loud: Boolean = false, /** When it was chosen, in milliseconds: what was to be told earlier isn't any more. */ val since: Long = 0,
)

@Serializable
data class GardenChoices(
    val choices: Map<NoticeKind, Choice> = emptyMap(), val reportAt: Int = 7 * 60, val reportSince: Long = 0, /** Tools about which nothing is told. */ val silentTools: Set<String> = emptySet(),
    /** After how many hours of mowing the blades of a mower are to be changed, by its id. */ val blades: Map<String, Blades> = emptyMap(),
)

@Serializable
data class Blades(val every: Int, /** What the mower had cut when they were changed last. */ val from: Int)

/** What a user of this phone wants to be told about, and when not to be disturbed. */
@Serializable
data class NoticeSettings(
    val on: Boolean = false, val quiet: Boolean = true, val quietFrom: Int = 22 * 60, val quietTo: Int = 7 * 60, val phone: Map<NoticeKind, Choice> = emptyMap(), val gardens: Map<String, GardenChoices> = emptyMap(),
) {
    fun of(garden: String) = gardens[garden] ?: GardenChoices()
    fun choice(garden: String, kind: NoticeKind): Choice = (if (kind.ofPhone) phone else of(garden).choices)[kind] ?: kind.first

    fun choose(garden: String, kind: NoticeKind, choice: Choice): NoticeSettings =
        if (kind.ofPhone) copy(phone = phone + (kind to choice)) else change(garden) { it.copy(choices = it.choices + (kind to choice)) }

    fun change(garden: String, update: (GardenChoices) -> GardenChoices) = copy(gardens = gardens + (garden to update(of(garden))))

    /** Whether anything of these is wanted in some garden. */
    fun wants(which: (NoticeKind) -> Boolean) = on && (phone.any { (kind, choice) -> which(kind) && choice.mode != Mode.Off } || gardens.values.any { g -> g.choices.any { (kind, choice) -> which(kind) && choice.mode != Mode.Off } })

    /** When a moment of the day, in minutes, falls in the quiet hours, how many minutes they still last. */
    fun quietFor(minute: Int): Int {
        if (!quiet || quietFrom == quietTo) return 0
        val inside = if (quietFrom < quietTo) minute in quietFrom..<quietTo else minute >= quietFrom || minute < quietTo
        return if (inside) (quietTo - minute + DAY) % DAY else 0
    }

    companion object {
        private const val DAY = 24 * 60
    }
}

/** E.g. "7:05". */
fun clock(minutes: Int): String = "%d:%02d".format(minutes / 60, minutes % 60)
