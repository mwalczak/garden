package com.mwalczak.garden.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

const val SIGN_ICON = "🌱"
const val NOTE_ICON = "💡"

/** A conclusion for the next season, drawn from that of `year`: about a plant, a species, an event or the whole garden. It is never something to do by a day. */
@Serializable
data class SeasonNote(
    val id: String,
    val year: Int,
    val text: String,
    val speciesId: String? = null,
    val plantId: String? = null,
    /** Instead of a plant or a species. */
    val eventId: String? = null,
) {
    val subject get() = Subject(speciesId.orEmpty(), plantId)

    /** About a plant itself, or about a species and all of its plants. */
    fun isOf(subject: Subject) = if (subject.plantId != null) plantId == subject.plantId else speciesId == subject.speciesId
}

/** The first sign of one name in each year, latest first. */
data class FirstSign(val name: String, val years: List<Year>) {
    /** `shift`: days later than in the year below, or earlier when negative. */
    data class Year(val event: GardenEvent, val shift: Int?)
}

/** The day in a year that isn't a leap one, so that dates of different years can be compared. The web's `seasons.ts` counts the same. */
private fun LocalDate.inYear(): LocalDate = if (monthValue == 2 && dayOfMonth == 29) LocalDate.of(2025, 3, 1) else withYear(2025)

/** How many days later in its year than `before`, the shorter way round the New Year. */
fun shiftBetween(before: LocalDate, day: LocalDate): Int {
    val days = ChronoUnit.DAYS.between(before.inYear(), day.inYear()).toInt()
    return if (days > 182) days - 365 else if (days < -182) days + 365 else days
}

/** The marked events by name, in the order they come in a year. Of those marked in one year the earliest counts. */
fun firstSigns(events: List<GardenEvent>): List<FirstSign> = events.filter { it.firstSign }.sortedBy { it.day }
    .groupBy { it.name.trim().lowercase(POLISH) }.values
    .map { same ->
        val years = same.distinctBy { it.day.year }.reversed()
        FirstSign(years.first().name, years.mapIndexed { i, event -> FirstSign.Year(event, years.getOrNull(i + 1)?.let { shiftBetween(it.day, event.day) }) })
    }
    .sortedBy { it.years.first().event.day.inYear() }

/** E.g. "6 dni wcześniej niż w 2024". */
fun compared(shift: Int, year: Int): String =
    if (shift == 0) "tego samego dnia co w $year" else "${count(kotlin.math.abs(shift), "dzień", "dni", "dni")} ${if (shift < 0) "wcześniej" else "później"} niż w $year"
