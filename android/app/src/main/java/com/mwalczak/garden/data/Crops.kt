package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val BED_ICON = "🪴"

/** A place where crops change from year to year, such as a raised bed. The web's `crops.ts` counts its history the same way. */
@Serializable
data class Bed(
    val id: String,
    val areaId: String,
    val name: String,
    /** Null: not marked on the plan yet. */
    val place: Place? = null,
    /** The latest year first, in a year in the order of the stages. */
    val crops: List<Crop> = emptyList(),
) {
    /** The picture its name begins with, or the usual one. */
    val icon get() = picture.ifEmpty { BED_ICON }
    private val picture get() = name.codePoints().toArray().takeWhile { Character.getType(it).toByte() in PICTURES }.joinToString("") { String(Character.toChars(it)) }
    /** Its name without the picture; empty when it is only a picture. */
    val words get() = name.removePrefix(picture).trim()
    /** E.g. "🪴 Skrzynia przy tarasie". */
    val title get() = "$icon ${words.ifEmpty { "Miejsce bez nazwy" }}"

    /** With another name and the same picture. A new picture in the name takes its place. */
    fun named(words: String) = copy(name = if (copy(name = words.trim()).picture.isNotEmpty()) words.trim() else "$picture ${words.trim()}".trim())

    /** On its area, in metres from the top left corner. */
    @Serializable
    data class Place(val x: Double, val y: Double, val width: Double, val height: Double) {
        fun has(x: Double, y: Double) = x in this.x..this.x + width && y in this.y..this.y + height
        val size get() = "${decimal(width.toFloat())} × ${decimal(height.toFloat())} m"
    }
}

/** What emoji are made of: signs, their variants and joiners. */
private val PICTURES = setOf(Character.OTHER_SYMBOL, Character.MODIFIER_SYMBOL, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT)

@Serializable
enum class Stage(val id: String, val label: String) {
    @SerialName("before") Before("before", "Przedplon"),
    @SerialName("main") Main("main", "Plon główny"),
    @SerialName("after") After("after", "Poplon"),
}

/** What grew in a bed in the season of `year`, or is planned there. */
@Serializable
data class Crop(
    val id: String,
    val bedId: String,
    val speciesId: String,
    val year: Int,
    val stage: Stage = Stage.Main,
    val grownFrom: Day? = null,
    val grownTo: Day? = null,
    val notes: String? = null,
    /** Entries of the calendar it is linked with. */
    val taskIds: List<String> = emptyList(),
    val eventIds: List<String> = emptyList(),
    /** Grown on purpose together with another one, so sharing the place with it is no mistake. */
    val companion: Boolean = false,
) {
    /** E.g. "10 marca – 5 maja 2026", or what is known of it. */
    val days: String?
        get() = when {
            grownFrom != null && grownFrom == grownTo -> grownFrom.short()
            grownFrom != null && grownTo != null -> "${if (grownFrom.year == grownTo.year) grownFrom.dayAndMonth() else grownFrom.short()} – ${grownTo.short()}"
            grownFrom != null -> "od ${grownFrom.short()}"
            grownTo != null -> "do ${grownTo.short()}"
            else -> null
        }

    /** With the year at both dates, e.g. "10 mar 2026 – 5 maj 2026". */
    val fullDays: String?
        get() = if (grownFrom != null && grownTo != null && grownFrom != grownTo) "${grownFrom.withYear()} – ${grownTo.withYear()}" else (grownFrom ?: grownTo)?.let { if (grownFrom == null) "do ${it.withYear()}" else if (grownTo == null) "od ${it.withYear()}" else it.withYear() }

    fun isPlanned(today: LocalDate) = if (grownFrom != null) grownFrom > today else year > today.year
}

/** The latest of the `rest` years before that of `crop` in which its species grew in the bed, which crop rotation avoids. */
fun Bed.repeated(crop: Crop, rest: Int): List<Int> =
    crops.filter { it.id != crop.id && it.speciesId == crop.speciesId && it.year in crop.year - rest until crop.year }.map { it.year }.distinct().sortedDescending()

/** Plants of the plan and the archive that stand in the bed and aren't in its history, by species and the day of planting. */
fun Snapshot.plantsWithoutCrop(bed: Bed): List<Pair<Crop, Int>> {
    val place = bed.place ?: return emptyList()
    return plants.values.filter { p ->
        p.areaId == bed.areaId && place.has(p.x, p.y) &&
            bed.crops.none { it.speciesId == p.speciesId && (p.plantedOn == null || it.year == p.plantedOn.year || it.grownFrom == p.plantedOn) }
    }.groupingBy { p -> Triple(p.speciesId, p.plantedOn, p.archivedAt?.takeIf { p.plantedOn == null || it >= p.plantedOn }) }.eachCount()
        .map { (group, count) ->
            val (species, from, to) = group
            Crop("", bed.id, species, from?.year ?: LocalDate.now().year, grownFrom = from, grownTo = to) to count
        }.sortedByDescending { it.first.grownFrom }
}

/** Crops side by side, e.g. "🥬 Szpinak (przedplon), 🍅 Pomidor". */
fun Snapshot.line(crops: List<Crop>): String =
    crops.joinToString { (nameOf(Subject(it.speciesId)) ?: "Roślina") + if (it.stage == Stage.Main) "" else " (${it.stage.label.lowercase(POLISH)})" }

/** An entry of the calendar a crop can be linked with. */
data class CropEntry(val id: String, val isTask: Boolean, val day: LocalDate, val text: String, /** E.g. "🌱 Sadzenie". */ val what: String)

fun Snapshot.cropEntries(): List<CropEntry> = tasks.map { task ->
    val (name, notes) = task.heading()
    val day = task.doneOn ?: task.dueOn
    CropEntry(task.id, true, day, listOfNotNull("${task.icon} $name, ${day.short()}", nameOf(Subject(task.speciesId.orEmpty(), task.plantId)), notes?.take(60)).joinToString(" · "), "${task.icon} $name")
} + events.map { CropEntry(it.id, false, it.day, "${it.icon} ${it.name}, ${it.day.short()}", "${it.icon} ${it.name}") }

/** The entries of `crop`; one deleted in the meantime is left out. */
fun List<CropEntry>.of(crop: Crop) = filter { it.id in if (it.isTask) crop.taskIds else crop.eventIds }

/** Those not linked with `crop`, the closest to it in time first. */
fun List<CropEntry>.offeredTo(crop: Crop): List<CropEntry> {
    val near = crop.grownFrom ?: LocalDate.of(crop.year, 6, 15)
    return (this - of(crop).toSet()).sortedBy { abs(ChronoUnit.DAYS.between(it.day, near)) }
}

/** Which crops a task or an event is linked with, e.g. "🪴 Skrzynia: 🍅 Pomidor, 2026". */
fun Snapshot.cropsOf(entry: String): List<String> = beds.flatMap { bed ->
    bed.crops.filter { entry in it.taskIds || entry in it.eventIds }.map { "${bed.title}: ${line(listOf(it))}, ${it.year}" }
}

/** Where a bed of this size lands when its middle is put at a point: by tenths of a metre, within the area. */
fun placeAround(x: Double, y: Double, width: Double, height: Double, area: Area): Bed.Place {
    fun side(middle: Double, side: Double, max: Int): Pair<Double, Double> {
        val fits = side.coerceIn(0.2, max.toDouble())
        return (((middle - fits / 2) * 10).roundToInt() / 10.0).coerceIn(0.0, max - fits) to fits
    }
    val (left, w) = side(x, width, area.width)
    val (top, h) = side(y, height, area.height)
    return Bed.Place(left, top, w, h)
}
