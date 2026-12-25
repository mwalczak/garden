package com.mwalczak.garden.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// Animals seen in the garden. Periods are named as on the web (frontend/src/sightings.ts).

/** An animal with a name, a photo or both. When it was seen is a day, a period, or not known (both days null). */
@Serializable
data class Sighting(val id: String, val name: String? = null, val seenFrom: Day? = null, val seenTo: Day? = null, val photoId: String? = null) {
    val title get() = name ?: "Nieznane zwierzę"
    val picture get() = photoId?.let { ShownPhoto(Photo(it, takenOn = seenFrom ?: LocalDate.EPOCH)) }
}

enum class Season(val label: String, val first: Int) {
    Spring("wiosna", 3), Summer("lato", 6), Autumn("jesień", 9), Winter("zima", 12);

    val last get() = Month.of(first).plus(2).value
}

/** How the form asks when an animal was seen. A last month before the first one is in the next year. */
@Serializable
data class When(val kind: Kind, val day: Day, val first: Int, val last: Int, val year: Int) {
    enum class Kind(val label: String) { Day("Konkretny dzień"), Period("Mniej więcej"), Unknown("Nie pamiętam") }

    /** The first and the last day. */
    fun days(): Pair<LocalDate, LocalDate>? = when (kind) {
        Kind.Day -> day to day
        Kind.Period -> YearMonth.of(year, first).atDay(1) to YearMonth.of(if (last < first) year + 1 else year, last).atEndOfMonth()
        Kind.Unknown -> null
    }

    companion object {
        fun of(from: LocalDate?, to: LocalDate?, today: LocalDate = LocalDate.now()): When {
            val start = from ?: today
            val end = to ?: today
            return When(if (from == null) Kind.Unknown else if (start == end) Kind.Day else Kind.Period, end, start.monthValue, end.monthValue, start.year)
        }
    }
}

private val monthName = DateTimeFormatter.ofPattern("LLLL", POLISH)
private val monthAndYear = DateTimeFormatter.ofPattern("LLLL yyyy", POLISH)

fun monthName(month: Int): String = Month.of(month).let(monthName::format)

/** E.g. "5 września 2026", "lato 2026" or "kwiecień–maj 2026". */
fun periodName(from: LocalDate?, to: LocalDate?): String {
    if (from == null || to == null) return "nie wiadomo kiedy"
    if (from == to) return from.full()
    val first = YearMonth.from(from)
    val last = YearMonth.from(to)
    if (from.dayOfMonth != 1 || to != last.atEndOfMonth()) return "${from.full()} – ${to.full()}"
    val season = Season.entries.firstOrNull { it.first == first.monthValue && last == first.plusMonths(2) }
    return when {
        first == last -> monthAndYear.format(first)
        season != null -> "${season.label} ${if (first.year == last.year) "${first.year}" else "${first.year}/${last.year}"}"
        first.year != last.year -> "${monthAndYear.format(first)} – ${monthAndYear.format(last)}"
        first.monthValue == 1 && last.monthValue == 12 -> "rok ${first.year}"
        else -> "${monthName.format(first)}–${monthAndYear.format(last)}"
    }
}

fun Sighting.period() = periodName(seenFrom, seenTo)
