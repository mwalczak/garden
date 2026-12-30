package com.mwalczak.garden.notices

import com.mwalczak.garden.data.Day
import com.mwalczak.garden.data.yearCount
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

@Serializable
enum class Repeat(val unit: ChronoUnit?) { Once(null), Days(ChronoUnit.DAYS), Weeks(ChronoUnit.WEEKS), Months(ChronoUnit.MONTHS), Years(ChronoUnit.YEARS) }

/** Something the user wants to be reminded of. Kept only on this phone, so it works without a connection. */
@Serializable
data class Reminder(
    val id: String,
    val garden: String,
    val text: String,
    /** The first day; the others are counted from it. */
    val first: Day,
    /** In minutes from midnight, on the phone's clock, also after it is moved to summer time. */
    val at: Int,
    val repeat: Repeat = Repeat.Once,
    val every: Int = 1,
    val speciesId: String? = null,
    val plantId: String? = null,
    val sectionId: String? = null,
    val equipmentId: String? = null,
    val paused: Boolean = false,
    /** Since when it is on, in milliseconds: earlier times are left out. */
    val since: Long = 0,
    /** Days on which it was done, or left out. */
    val done: Set<Day> = emptySet(),
    val skipped: Set<Day> = emptySet(),
    /** Put off: its day, and the moment in milliseconds it is told instead. The others stay on their days. */
    val moved: Map<Day, Long> = emptyMap(),
) {
    /** Its days from one on, in their order. */
    fun days(from: LocalDate): Sequence<LocalDate> {
        val unit = repeat.unit ?: return sequenceOf(first).filter { it >= from }
        // From the first day each time, so that the 31st comes back after a shorter month.
        val before = (ChronoUnit.DAYS.between(first, from).coerceAtLeast(0) / (unit.duration.toDays() * every)).coerceAtLeast(1) - 1
        return generateSequence(before) { it + 1 }.map { first.plus(it * every, unit) }.filter { it >= from }
    }

    /** When it is told about a day, in milliseconds. */
    fun moment(day: LocalDate, zone: ZoneId): Long = moved[day] ?: day.atStartOfDay().plusMinutes(at.toLong()).atZone(zone).toInstant().toEpochMilli()

    /** Days it is still to be told about, with their moments, from yesterday on, as the phone may have been off. */
    fun ahead(now: Long, zone: ZoneId): Sequence<Pair<LocalDate, Long>> {
        if (paused) return emptySequence()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // One put off may be from a day long gone.
        val put = moved.keys.filter { it < today.minusDays(MISSED) }.sorted().asSequence()
        return (put + days(today.minusDays(MISSED))).filter { it !in done && it !in skipped }.map { it to moment(it, zone) }.filter { it.second >= since }
    }

    /** The next time after a moment. */
    fun next(now: Long, zone: ZoneId): Pair<LocalDate, Long>? = ahead(now, zone).take(500).filter { it.second > now }.take(3).minByOrNull { it.second }

    fun describe(): String = when (repeat) {
        Repeat.Once -> "raz"
        Repeat.Days -> if (every == 1) "codziennie" else "co $every dni"
        Repeat.Weeks -> if (every == 1) "co tydzień" else "co $every tyg."
        Repeat.Months -> if (every == 1) "co miesiąc" else "co $every mies."
        Repeat.Years -> if (every == 1) "co rok" else "co ${yearCount(every)}"
    }

    /** Without what is no longer needed of its past. */
    fun tidy(today: LocalDate) = today.minusDays(30).let { old -> copy(done = done.filter { repeat == Repeat.Once || it >= old }.toSet(), skipped = skipped.filter { it >= old }.toSet(), moved = moved.filterKeys { it >= old && it !in done && it !in skipped }) }

    companion object {
        private const val MISSED = 2L
    }
}
