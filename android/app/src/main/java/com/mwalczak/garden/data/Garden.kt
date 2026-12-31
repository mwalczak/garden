package com.mwalczak.garden.data

import java.text.Collator
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

// What the screens show, worked out from a snapshot of the garden.

val POLISH: Locale = Locale.forLanguageTag("pl-PL")
val collator: Collator = Collator.getInstance(POLISH)
val byName: Comparator<Species> = Comparator { a, b -> collator.compare(a.name, b.name) }

private val fullDay = DateTimeFormatter.ofPattern("d MMMM yyyy", POLISH)
private val wholeMonth = DateTimeFormatter.ofPattern("d MMMM", POLISH)
private val dayAndMonth = DateTimeFormatter.ofPattern("d MMM", POLISH)
private val withYear = DateTimeFormatter.ofPattern("d MMM yyyy", POLISH)
private val withWeekday = DateTimeFormatter.ofPattern("EEE, d MMM", POLISH)
private val longDay = DateTimeFormatter.ofPattern("EEEE, d MMMM", POLISH)

/** With nothing left out, for screen readers and the like. */
fun LocalDate.full(): String = format(fullDay)
/** Next to another date of the same year: "12 lipca". */
fun LocalDate.withoutYear(): String = format(wholeMonth)
/** With whole names of the months: "12 lipca – 30 września 2026", and one date for one day. */
fun fullTime(from: LocalDate, to: LocalDate): String = if (from == to) from.full() else "${if (from.year == to.year) from.withoutYear() else from.full()} – ${to.full()}"
/** Where the year is written elsewhere, or doesn't matter: "12 paź". */
fun LocalDate.dayAndMonth(): String = format(dayAndMonth)
/** How the app writes dates: "12 paź" this year and "12 paź 2025" in others. */
fun LocalDate.short(today: LocalDate = LocalDate.now()): String = format(if (year == today.year) dayAndMonth else withYear)
/** Always with the year, for what is from another one. */
fun LocalDate.withYear(): String = format(withYear)
fun LocalDate.long(): String = format(longDay)
fun LocalDate.relative(today: LocalDate = LocalDate.now()): String = when {
    this == today -> "dzisiaj"
    this == today.plusDays(1) -> "jutro"
    this == today.minusDays(1) -> "wczoraj"
    year == today.year -> format(withWeekday)
    else -> short(today)
}

/** "1 roślina", "3 rośliny", "12 roślin". */
fun count(n: Int, one: String, few: String, many: String): String {
    val form = when {
        n == 1 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }
    return "$n $form"
}
fun plantCount(n: Int) = count(n, "roślina", "rośliny", "roślin")
/** Of marks on the plan, each of which may stand for more than one plant. */
fun markCount(n: Int) = count(n, "znacznik", "znaczniki", "znaczników")
/** One mark goes without saying. */
fun manyMarks(n: Int) = markCount(n).takeIf { n > 1 }
fun photoCount(n: Int) = count(n, "zdjęcie", "zdjęcia", "zdjęć")
fun yearCount(n: Int) = count(n, "rok", "lata", "lat")

val REPEATS = listOf(
    1 to "codziennie", 2 to "co 2 dni", 3 to "co 3 dni", 7 to "co tydzień", 14 to "co 2 tygodnie", 30 to "co 30 dni",
    90 to "co 3 miesiące", 365 to "co rok",
)
fun repeatLabel(days: Int) = REPEATS.firstOrNull { it.first == days }?.second ?: "co $days dni"

/** What photos are of: one plant, or a species with all its plants. */
@kotlinx.serialization.Serializable
data class Subject(val speciesId: String, val plantId: String? = null)

fun Photo.isOf(subject: Subject) =
    if (subject.plantId != null) plantId == subject.plantId else speciesId == subject.speciesId

/** A photo as shown: on the server, or still waiting on the phone. */
data class ShownPhoto(val photo: Photo, val pending: PendingPhoto? = null)

/** Oldest first. */
fun shownPhotos(snapshot: Snapshot, pending: List<PendingPhoto>): List<ShownPhoto> {
    // Labels of products come with the rest of plant health, and tools, seeds and purchases with their photos.
    val all = snapshot.photos + snapshot.health.photos.filter { it.productId != null } + snapshot.equipment.flatMap { it.photos } + snapshot.seeds.flatMap { it.photos } + snapshot.purchases.flatMap { it.photos }
    val sent = all.mapTo(HashSet()) { it.id }
    val waiting = pending.filter { it.gardenId == snapshot.garden.id && it.id !in sent }.map { ShownPhoto(it.asPhoto(), it) }
    return (all.map { ShownPhoto(it) } + waiting).sortedBy { it.photo.takenOn }
}

/** Newest year first, and the newest photo first within a year. */
fun byYear(photos: List<ShownPhoto>): List<Pair<Int, List<ShownPhoto>>> =
    photos.asReversed().groupBy { it.photo.takenOn.year }.toList().sortedByDescending { it.first }

/** Photos from about this time of year (10 days either way) in earlier years, newest year first. */
fun thisTimeInEarlierYears(photos: List<ShownPhoto>, today: LocalDate): List<ShownPhoto> = photos.filter {
    val taken = it.photo.takenOn
    val years = (today.year - taken.year).toLong()
    // Around New Year the same season can fall in the neighbouring calendar year.
    taken < today.minusDays(180) &&
        (years - 1..years + 1).any { y -> abs(ChronoUnit.DAYS.between(taken.plusYears(y), today)) <= 10 }
}.sortedByDescending { it.photo.takenOn }

/** How long before `today`, in whole years; at least one. */
fun yearsAgo(taken: LocalDate, today: LocalDate): String {
    val years = max(1, (ChronoUnit.DAYS.between(taken, today) / 365.25).roundToInt())
    return if (years == 1) "rok temu" else "${yearCount(years)} temu"
}

/** How old the plant was when photographed: "w dniu posadzenia", "3 miesiące po posadzeniu". */
fun ageAt(plantedOn: LocalDate?, day: LocalDate): String? {
    if (plantedOn == null || day < plantedOn) return null
    val months = ChronoUnit.MONTHS.between(plantedOn, day).toInt()
    val days = ChronoUnit.DAYS.between(plantedOn, day).toInt()
    val age = when {
        days == 0 -> return "w dniu posadzenia"
        months >= 12 && months % 12 != 0 && months < 60 ->
            "${yearCount(months / 12)} i ${count(months % 12, "miesiąc", "miesiące", "miesięcy")}"
        months >= 12 -> yearCount(months / 12)
        months >= 1 -> count(months, "miesiąc", "miesiące", "miesięcy")
        else -> count(days, "dzień", "dni", "dni")
    }
    return "$age po posadzeniu"
}

data class Agenda(val overdue: List<Task>, val today: List<Task>, val soon: List<Task>, val later: List<Task>)

/** Tasks by when they are due; `soon` is the next two weeks. What is done stays in its place, at least until the next day. */
fun agenda(tasks: List<Task>, today: LocalDate): Agenda {
    val all = tasks.inOrder()
    val twoWeeks = today.plusDays(14)
    return Agenda(
        overdue = all.overdue(today, today),
        today = all.filter { it.dueOn == today },
        soon = all.filter { it.dueOn > today && it.dueOn <= twoWeeks },
        later = all.filter { it.dueOn > twoWeeks && (it.doneOn == null || it.doneOn == today) },
    )
}

/** Ticking a task off doesn't move it. */
fun List<Task>.inOrder(): List<Task> = sortedWith(compareBy({ it.dueOn }, { it.id }))

/** What was due before a day and is still open, or was until today. */
fun List<Task>.overdue(before: LocalDate, today: LocalDate): List<Task> = filter { it.dueOn < before && (it.doneOn == null || it.doneOn == today) }

/** The plant or species a task is about; null for an area and the whole garden. */
fun Snapshot.subject(task: Task): Subject? = subjectOf(task)?.let { Subject(it.id, task.plantId) }

/** Tasks about a plant include those for its whole species. */
fun Task.concerns(subject: Subject): Boolean = when {
    plantId != null -> plantId == subject.plantId
    speciesId != null -> speciesId == subject.speciesId
    else -> false
}

/** Where a plant stands, e.g. "Przed domem: 4,5 m od lewej, 3 m od góry". */
fun Snapshot.placeOf(plant: Plant): String {
    fun metres(n: Double) = n.toBigDecimal().setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
    return "${area(plant.areaId)?.name.orEmpty()}: ${metres(plant.x)} m od lewej, ${metres(plant.y)} m od góry"
}

/** What was done and seen at one plant, not at its whole species, the newest first, e.g. "✓ Podlewanie, wczoraj". */
fun Snapshot.historyOf(plant: Plant): List<String> {
    val done = tasks.filter { it.plantId == plant.id && it.doneOn != null }.map { "${it.doneOn}" to "✓ ${it.heading().first}, ${it.doneOn!!.relative()}" }
    val seen = health.history(HistoryFilter(Subject(plant.speciesId, plant.id))).map { record ->
        record.order to when (record) {
            is HealthRecord.Seen -> "${health.problemName(record.occurrence.problemId)}, ${record.occurrence.noticed(relative = true)}"
            is HealthRecord.Prevention -> "Kontrola: ${health.problemName(record.check.problemId)}, ${record.check.checkedOn.relative()}"
            is HealthRecord.Used -> "Użyto: ${health.nameOf(record.treatment)}, ${record.treatment.doneOn.relative()}"
        }
    }
    return (done + seen).sortedByDescending { it.first }.map { it.second }
}

/** What a plant is called: its species, or the temporary name of one that nobody has recognised yet. */
fun Snapshot.labelOf(plant: Plant): String {
    val species = species[plant.speciesId]
    val name = if (plant.toIdentify) plant.temporaryName ?: numbered(plant) else listOfNotNull(species?.name ?: "Roślina", plant.variety).joinToString(" ")
    return "${species?.emoji ?: "🌱"} $name"
}

/** Tells a plant to identify from the others, the same everywhere and always, e.g. "Drzewko 04". */
fun Snapshot.numbered(plant: Plant): String {
    val species = species[plant.speciesId]
    val word = if (species == null || species.name == UNKNOWN_SPECIES) "Roślina" else when (species.kind) {
        PlantKind.Tree -> "Drzewko"
        PlantKind.Fruit -> "Roślina"
        PlantKind.Fungus -> "Grzyb"
        else -> species.kind.label
    }
    return listOfNotNull(word, plant.identifyNumber?.let { "%02d".format(it) }).joinToString(" ")
}

/** Those on the plan that nobody has recognised yet, section by section as they stand there. */
val Snapshot.toIdentify: List<Plant> get() = garden.plants.filter { it.toIdentify }.sortedWith(
    compareBy({ garden.sectionOf(it)?.number ?: Int.MAX_VALUE }, { p -> garden.areas.indexOfFirst { it.id == p.areaId } }, { it.identifyNumber ?: Int.MAX_VALUE }),
)

/** The one to recognise after this one, or the first again when only earlier ones are left; null when none is. */
fun Snapshot.nextToIdentify(plant: Plant): Plant? = toIdentify.let { all ->
    val at = all.indexOfFirst { it.id == plant.id }
    (all.drop(at + 1) + all.take(at.coerceAtLeast(0))).firstOrNull()
}

/** What a task is about, e.g. "Pomidor" or "Front Yard"; null for the whole garden. */
fun Snapshot.subjectOf(task: Task): Species? = species[task.speciesId] ?: plants[task.plantId]?.let { species[it.speciesId] }
fun Snapshot.placeOf(task: Task): String? = plants[task.plantId]?.let(::labelOf) ?: subjectOf(task)?.let { "${it.emoji} ${it.name}" } ?: area(task.areaId)?.name
    ?: (task.sectionId ?: health.occurrence(task.occurrenceId)?.sectionId)?.let { id -> garden.sections.firstOrNull { it.id == id }?.title }

/** A species in the list of what grows in the garden. */
data class SpeciesRow(val species: Species, val plants: List<Plant>, val photos: List<ShownPhoto>, /** How many plants there are, as far as the user said. */ val known: String? = null) {
    val grows get() = plants.isNotEmpty() || photos.isNotEmpty() || species.sectionIds.isNotEmpty()
    /** Opens the only plant itself, unless some photos show the species in general or it was put in sections. */
    val subject: Subject
        get() {
            val only = plants.singleOrNull()?.id
            return Subject(species.id, only?.takeIf { id -> species.sectionIds.isEmpty() && photos.all { it.photo.plantId == id } })
        }
}

fun plain(text: String) = java.text.Normalizer.normalize(text.lowercase(POLISH).replace('ł', 'l'), java.text.Normalizer.Form.NFD)
    .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

/** The same but for case, accents and spaces around. */
fun sameName(a: String, b: String): Boolean = plain(a.trim()) == plain(b.trim())

/** Any word order, ignoring case and accents. */
fun matches(name: String, search: String): Boolean {
    val words = plain(name)
    return plain(search).split(' ').all { it in words }
}

/** Which plants to show; all that is set must fit at once. */
@Serializable
data class PlantFilter(val area: String? = null, val section: String? = null, /** Plants, mushrooms or things. */ val sort: Sort? = null, val kind: PlantKind? = null, val favourite: Boolean = false, /** Ids; all are needed, on the species or its plants. */ val tags: List<String> = emptyList())

fun Snapshot.fits(one: Species, filter: PlantFilter): Boolean =
    (filter.sort == null || one.sort == filter.sort) && (filter.kind == null || one.kind == filter.kind) && (filter.section == null || garden.sectionsOf(one).any { it.id == filter.section }) &&
        (!filter.favourite || isFavourite(Marked(MarkKind.Species, one.id))) &&
        (filter.tags.isEmpty() || hasTags(filter.tags, Marked(MarkKind.Species, one.id), *garden.plants.filter { it.speciesId == one.id }.map { Marked(MarkKind.Plant, it.id) }.toTypedArray()))

fun speciesRows(snapshot: Snapshot, photos: List<ShownPhoto>, areaId: String?, search: String): List<SpeciesRow> {
    val plants = snapshot.garden.plants.groupBy { it.speciesId }
    val bySpecies = photos.groupBy { it.photo.speciesId }
    return snapshot.garden.species.filter { it.archivedAt == null && matches(it.name, search) }.sortedWith(byName)
        .map { s -> SpeciesRow(s, plants[s.id].orEmpty(), bySpecies[s.id].orEmpty(), snapshot.garden.plantsText(s)) }
        .filter { row -> areaId == null || row.plants.any { it.areaId == areaId } || snapshot.garden.sections.any { it.id in row.species.sectionIds && it.cellsOn(areaId).isNotEmpty() } }
}

/** What was chosen last, completed with what was planted last. */
fun Snapshot.recentSpecies(chosen: List<String>, today: LocalDate = LocalDate.now()): List<Species> =
    (chosen + garden.plants.filter { it.plantedOn != null && it.plantedOn <= today }.sortedByDescending { it.plantedOn }.map { it.speciesId })
        .distinct().mapNotNull { species[it] }.filter { it.archivedAt == null && it.name != UNKNOWN_SPECIES }

/** What is in the archive of a species: the species itself or only some of its plants, with all photos of the species. */
data class ArchiveRow(val species: Species, val plants: List<Plant>, val photos: List<ShownPhoto>)

fun archiveRows(snapshot: Snapshot, photos: List<ShownPhoto>, search: String): List<ArchiveRow> {
    val plants = snapshot.garden.archivedPlants.groupBy { it.speciesId }
    val bySpecies = photos.groupBy { it.photo.speciesId }
    return snapshot.garden.species.filter { matches(it.name, search) && (it.archivedAt != null || it.id in plants) }.sortedWith(byName)
        .map { s -> ArchiveRow(s, plants[s.id].orEmpty().sortedByDescending { it.archivedAt }, bySpecies[s.id].orEmpty()) }
}

/** The work about a plant or species. An archived plant has only what was done while it grew. */
fun Snapshot.workOn(subject: Subject): List<Task> {
    val plant = plants[subject.plantId]
    val about = tasks.filter { it.concerns(subject) }
    val until = plant?.archivedAt ?: return about
    return about.filter { it.doneOn != null && (it.plantId != null || it.doneOn <= until && (plant.plantedOn == null || it.doneOn >= plant.plantedOn)) }
}

/**
 * An area as drawn on a phone. A phone is held upright, so an area wider than it is tall is turned a quarter to the
 * right, and fills the screen instead of a thin strip.
 */
data class PlanView(val area: Area, val turned: Boolean) {
    val width get() = if (turned) area.height else area.width
    val height get() = if (turned) area.width else area.height

    /** From metres in the area to metres on the drawing. */
    fun toDrawing(x: Double, y: Double) = if (turned) area.height - y to x else x to y
    fun toArea(x: Double, y: Double) = if (turned) y to area.height - x else x to y
}

/** Neighbouring cells of a row with the same zone, drawn as one. */
data class Strip(val row: Int, val col: Int, val length: Int, val zone: Zone)

fun strips(cells: List<Cell>): List<Strip> {
    val out = ArrayList<Strip>()
    for (cell in cells.sortedWith(compareBy({ it.row }, { it.col }))) {
        val last = out.lastOrNull()
        if (last != null && last.row == cell.row && last.zone == cell.zone && last.col + last.length == cell.col) {
            out[out.lastIndex] = last.copy(length = last.length + 1)
        } else {
            out += Strip(cell.row, cell.col, 1, cell.zone)
        }
    }
    return out
}

/**
 * Where a plant put at a point lands, as in the web app: plants of a metre or more snap to half metres, smaller ones to
 * quarters, and none sticks out of the area.
 */
fun snap(x: Double, y: Double, spread: Double, area: Area): Pair<Double, Double> {
    val step = if (spread >= 1) 0.5 else 0.25
    fun to(n: Double, size: Int): Double {
        val edge = ceil(min(spread / 2, size / 2.0) / step) * step
        return ((n / step).roundToInt() * step).coerceIn(min(edge, size - edge), max(edge, size - edge))
    }
    return to(x, area.width) to to(y, area.height)
}
