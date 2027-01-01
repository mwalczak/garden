package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.Month
import java.time.MonthDay
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Animals seen in the garden. Periods are named as on the web (frontend/src/sightings.ts).

/** An animal with a name, a photo or both. When it was seen is a day, a period, `seasons` of any year, or not known. */
@Serializable
data class Sighting(
    val id: String, val name: String? = null, val seenFrom: Day? = null, val seenTo: Day? = null, val photoId: String? = null, val seasons: List<Season> = emptyList(),
) {
    val title get() = name ?: "Nieznane zwierzę"
    val picture get() = photoId?.let { ShownPhoto(Photo(it, takenOn = seenFrom ?: LocalDate.EPOCH)) }
}

@Serializable
enum class Season(val label: String, /** All of them, of every year. */ val every: String, /** When animals are seen: the first of its three whole months. */ val first: Int, /** Its first day in the calendar; it lasts until the next one begins. */ val from: MonthDay) {
    @SerialName("spring") Spring("wiosna", "Wszystkie wiosny", 3, MonthDay.of(3, 21)),
    @SerialName("summer") Summer("lato", "Wszystkie lata", 6, MonthDay.of(6, 22)),
    @SerialName("autumn") Autumn("jesień", "Wszystkie jesienie", 9, MonthDay.of(9, 23)),
    @SerialName("winter") Winter("zima", "Wszystkie zimy", 12, MonthDay.of(12, 22));

    /** The first and the last day of the one that began in `year`; winter ends in the next one. */
    fun days(year: Int): Pair<LocalDate, LocalDate> {
        val next = entries[(ordinal + 1) % entries.size].from
        return from.atYear(year) to next.atYear(if (this == Winter) year + 1 else year).minusDays(1)
    }

    /** E.g. "zima · 22.12–20.03", or of one year "Zima 2026/2027 · 22.12.2026–20.03.2027". */
    fun dated(year: Int?): String {
        val (first, last) = days(year ?: 2025)
        if (year == null) return "$label · ${first.format(numbers)}–${last.format(numbers)}"
        val years = if (first.year == last.year) "$year" else "$year/${last.year}"
        return "${label.replaceFirstChar { it.uppercase() }} $years · ${first.format(numbersAndYear)}–${last.format(numbersAndYear)}"
    }
}

private val numbers = DateTimeFormatter.ofPattern("dd.MM", POLISH)
private val numbersAndYear = DateTimeFormatter.ofPattern("dd.MM.yyyy", POLISH)

/** By the calendar, with the same days every year. */
val LocalDate.season: Season get() = MonthDay.from(this).let { day -> Season.entries.lastOrNull { it.from <= day } ?: Season.Winter }

/** The year its season began in: for January, the one before. */
val LocalDate.seasonYear: Int get() = if (this < Season.Spring.from.atYear(year)) year - 1 else year

/** E.g. "jesień, zima" for days of December, as they come. */
fun seasonsOf(days: List<LocalDate>): String = days.sorted().map { it.season.label }.distinct().joinToString()

/** How the form asks when an animal was seen. It offers no periods, but keeps one saved before, or through the API. */
@Serializable
data class When(val kind: Kind, val day: Day, val seasons: List<Season> = emptyList(), val from: Day? = null, val to: Day? = null) {
    enum class Kind(val label: String) { Day("Dzień"), Seasons("Pory roku"), Unknown("Nie pamiętam"), Kept("Okres") }

    /** The answers to choose from; `Kept` only when there is a period to keep. */
    val choices get() = Kind.entries.filter { it != Kind.Kept || from != null }.map { it to if (it == Kind.Kept) periodName(from, to) else it.label }
    val complete get() = kind != Kind.Seasons || seasons.isNotEmpty()
    val wholeYear get() = seasons.size == Season.entries.size

    fun toggle(season: Season) = copy(seasons = Season.entries.filter { (it == season) != (it in seasons) })
    fun toggleYear() = copy(seasons = if (wholeYear) emptyList() else Season.entries)

    /** The first and the last day; null for seasons of any year. */
    fun days(): Pair<LocalDate, LocalDate>? = when (kind) {
        Kind.Day -> day to day
        Kind.Kept -> from!! to to!!
        Kind.Seasons, Kind.Unknown -> null
    }

    companion object {
        fun of(from: LocalDate?, to: LocalDate?, seasons: List<Season> = emptyList(), today: LocalDate = LocalDate.now()): When {
            val period = from != to
            val kind = if (period) Kind.Kept else if (seasons.isNotEmpty()) Kind.Seasons else if (from == null) Kind.Unknown else Kind.Day
            return When(kind, to ?: today, seasons, from.takeIf { period }, to.takeIf { period })
        }
    }
}

private val monthName = DateTimeFormatter.ofPattern("LLLL", POLISH)
private val monthAndYear = DateTimeFormatter.ofPattern("LLLL yyyy", POLISH)

fun monthName(month: Int): String = Month.of(month).let(monthName::format)

/** E.g. "5 wrz", "lato 2026" or "kwiecień–maj 2026". */
fun periodName(from: LocalDate?, to: LocalDate?, today: LocalDate = LocalDate.now()): String {
    if (from == null || to == null) return "nie wiadomo kiedy"
    if (from == to) return from.short(today)
    val first = YearMonth.from(from)
    val last = YearMonth.from(to)
    if (from.dayOfMonth != 1 || to != last.atEndOfMonth()) return "${from.short(today)} – ${to.short(today)}"
    val season = Season.entries.firstOrNull { it.first == first.monthValue && last == first.plusMonths(2) }
    return when {
        first == last -> monthAndYear.format(first)
        season != null -> "${season.label} ${if (first.year == last.year) "${first.year}" else "${first.year}/${last.year}"}"
        first.year != last.year -> "${monthAndYear.format(first)} – ${monthAndYear.format(last)}"
        first.monthValue == 1 && last.monthValue == 12 -> "rok ${first.year}"
        else -> "${monthName.format(first)}–${monthAndYear.format(last)}"
    }
}

/** E.g. "wiosna, lato" or "cały rok". */
fun seasonNames(seasons: List<Season>) = if (seasons.size == Season.entries.size) "cały rok" else seasons.joinToString { it.label }

fun Sighting.period() = if (seasons.isEmpty()) periodName(seenFrom, seenTo) else seasonNames(seasons)
