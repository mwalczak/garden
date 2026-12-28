package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What was done, happened and was photographed around the same day so many `years` before; a photo of an entry is shown with it. */
data class Memories(val years: Int, val entries: List<Entry>, val photos: List<ShownPhoto>)

/** So many days on both sides of the day, which makes a week. */
private const val AROUND = 3

/** How many years before `day` its week was, if `then` is in one. Around New Year it can be in the neighbouring calendar year. */
fun yearsBetween(then: LocalDate, day: LocalDate): Int? =
    (day.year - then.year).let { it - 1..it + 1 }.firstOrNull { it >= 1 && abs(ChronoUnit.DAYS.between(then, day.minusYears(it.toLong()))) <= AROUND }

/**
 * The week of `day` in earlier years, the latest first. Nothing is shown twice: what `yearBefore` has is left out when it is
 * shown too (`withoutDay`).
 */
fun Snapshot.weekInEarlierYears(day: LocalDate, photos: List<ShownPhoto>, withoutDay: Boolean): List<Memories> {
    val done = tasks.filter { it.doneOn != null }.inOrder().map { Entry.Work(it.doneOn!!, it) }
    val entries = (done + past(LocalDate.MIN, day)).filter { yearsBetween(it.day, day) != null }
    val loose = photos.filter { (photo) -> !photo.ofThing && yearsBetween(photo.takenOn, day) != null && entries.none(photo::isOf) }
    val exact = day.minusYears(1).takeIf { withoutDay }
    val told = entries.filter { it.day != exact }.groupBy { yearsBetween(it.day, day)!! }
    val shown = loose.groupBy { yearsBetween(it.photo.takenOn, day)!! }
    return (told.keys + shown.keys).sorted().map { years ->
        Memories(years, told[years].orEmpty().sortedByDescending { it.day }, shown[years].orEmpty().sortedByDescending { it.photo.takenOn })
    }
}
