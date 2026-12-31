package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class CropState(val label: String) { Planned("planowana"), Growing("posadzona"), Finished("zakończona") }

/** Days from the first to the last one, both counted. */
data class Days(val from: LocalDate, val to: LocalDate) {
    val count get() = ChronoUnit.DAYS.between(from, to).toInt() + 1
    fun shared(other: Days): Days? = Days(maxOf(from, other.from), minOf(to, other.to)).takeIf { it.from <= it.to }
}

/** One day is one date. */
val Days.isOne get() = from == to

/** Fewer days than these aren't worth telling as free time. */
private const val WORTH = 7

/** Planned also after its first day, while the sowing or planting it is linked with isn't done. */
fun Snapshot.stateOf(crop: Crop, today: LocalDate): CropState {
    val works = tasks.filter { it.id in crop.taskIds && (it.kind == TaskKind.Sowing || it.kind == TaskKind.Planting) }
    return when {
        crop.isPlanned(today) || works.isNotEmpty() && works.none { it.doneOn != null } -> CropState.Planned
        crop.grownTo?.let { it < today } ?: (crop.year < today.year) -> CropState.Finished
        else -> CropState.Growing
    }
}

/** When it takes the place: to the end of its season when the last day isn't known, and from its start when the first one isn't. Null when no day is known. */
val Crop.taken: Days?
    get() {
        val from = grownFrom ?: grownTo?.let { LocalDate.of(minOf(year, it.year), 1, 1) } ?: return null
        return Days(from, grownTo ?: LocalDate.of(maxOf(year, from.year), 12, 31)).takeIf { it.from <= it.to }
    }

/** The time in `within` when nothing grows in the bed, nor is planned; crops without any day aren't counted. */
fun Bed.free(within: Days): List<Days> {
    val free = ArrayList<Days>()
    var from = within.from
    for (taken in crops.mapNotNull { it.taken }.sortedBy { it.from }) {
        if (taken.from > from) free += Days(from, minOf(taken.from.minusDays(1), within.to))
        from = maxOf(from, taken.to.plusDays(1))
        if (from > within.to) break
    }
    if (from <= within.to) free += Days(from, within.to)
    return free.filter { it.from <= it.to && it.count >= WORTH }
}

/**
 * The day until which the bed is taken without a break worth telling, counted from `day` on, also in later years; null when it is
 * free on that day. What isn't planned yet can't be known, so it is never later than the last crop.
 */
fun Bed.takenUntil(day: LocalDate): LocalDate? {
    val last = crops.mapNotNull { it.taken?.to }.maxOrNull()?.takeIf { it >= day } ?: return null
    val next = free(Days(day, last.plusDays(WORTH.toLong()))).first().from
    return next.minusDays(1).takeIf { next > day }
}

/** Free time in the bed from its first day; `to` is null when nothing is planned after it. */
data class FreeTime(val from: LocalDate, val to: LocalDate?)

/** When the bed is free from `day` on, each time whole, also when it ends in a later year. The last one has no end. */
fun Bed.freeFrom(day: LocalDate): List<FreeTime> {
    val last = crops.mapNotNull { it.taken?.to }.maxOrNull()?.takeIf { it >= day } ?: return listOf(FreeTime(day, null))
    return free(Days(day, last.plusDays(WORTH.toLong()))).let { all -> all.dropLast(1).map { FreeTime(it.from, it.to) } + FreeTime(all.last().from, null) }
}

/**
 * What to propose after `day` of the bed's timeline was touched, or null when it is taken then. By the `month` it is the month's first
 * free day, since a finger can't point at one day there. It ends before the crop that follows.
 */
fun Bed.offeredAt(day: LocalDate, within: Days, month: Boolean): Days? {
    val free = free(within).firstOrNull { day in it.from..it.to } ?: return null
    val from = if (month) maxOf(day.withDayOfMonth(1), free.from) else day
    return Days(from, freeFrom(from).first().to ?: LocalDate.MAX)
}

/** Crops of the season of `year` without any day, which can't be put on the timeline. */
fun Bed.undated(year: Int): List<Crop> = crops.filter { it.year == year && it.taken == null }

/** Another crop in the bed at the same time. */
data class Overlap(val other: Crop, val days: Days)

/** The crops that take the place at the same time as `crop`, but for those grown together on purpose. */
fun Bed.overlaps(crop: Crop): List<Overlap> {
    val own = crop.taken.takeIf { !crop.companion } ?: return emptyList()
    return crops.filter { it.id != crop.id && !it.companion }.mapNotNull { other -> other.taken?.shared(own)?.let { Overlap(other, it) } }.sortedBy { it.days.from }
}

/** The same crop beginning on another day and growing as long as before. */
fun Crop.movedTo(day: LocalDate): Crop = copy(grownFrom = day, grownTo = grownTo?.let { to -> grownFrom?.let { day.plusDays(ChronoUnit.DAYS.between(it, to)) } })
