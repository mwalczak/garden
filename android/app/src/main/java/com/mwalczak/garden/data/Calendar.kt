package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// The calendar, worked out on the phone as the API does it, so that it also works without a signal.

private val monthOnly = DateTimeFormatter.ofPattern("LLLL", POLISH)
private val monthAndYear = DateTimeFormatter.ofPattern("LLLL yyyy", POLISH)
/** E.g. "luty". */
fun YearMonth.name(): String = format(monthOnly)

fun YearMonth.title(): String = format(monthAndYear).replaceFirstChar { it.uppercase() }

/** The days shown for a month: whole weeks, from Monday. */
fun YearMonth.grid(): List<LocalDate> {
    val first = atDay(1).let { it.minusDays(it.dayOfWeek.value - 1L) }
    val last = atEndOfMonth().let { it.plusDays(7L - it.dayOfWeek.value) }
    return (0..ChronoUnit.DAYS.between(first, last)).map(first::plusDays)
}

sealed interface Entry {
    val day: LocalDate

    /** A task on the day it is or was due, also once it is done; among memories, on the day it was done. */
    data class Work(override val day: LocalDate, val task: Task) : Entry
    /** A later repeat of an open task, if each is done on its day. */
    data class Repeat(override val day: LocalDate, val task: Task) : Entry
    /** Plants of one species planted on a day. */
    data class Planting(override val day: LocalDate, val species: Species, val plants: List<Plant>) : Entry
    /** Something the user wants to remember. */
    data class Occasion(val event: GardenEvent) : Entry {
        override val day get() = event.day
    }
    /** Something picked in the garden. */
    data class Picked(val harvest: Harvest, val species: Species) : Entry {
        override val day get() = harvest.harvestedOn
    }
    /** What happens in the sky, written down as a task. */
    data class Sky(val task: Task, val event: SkyEvent) : Entry {
        override val day get() = task.dueOn
    }
    /** The last day of a tool's warranty. */
    data class Warranty(override val day: LocalDate, val equipment: Equipment) : Entry
    /** A pest or disease noticed, treated or checked. Without an occurrence, it was a preventive check, or with `productId` a product used. */
    data class Event(
        override val day: LocalDate, val id: String, val icon: String, val problem: String, val what: String, val subject: Subject, val place: String, val occurrenceId: String?,
        val productId: String? = null,
    ) : Entry
}

/** Something to do or to remember in time, or a task that was. */
val Entry.isWork get() = this is Entry.Work || this is Entry.Repeat || this is Entry.Warranty
val Entry.open get() = this is Entry.Repeat || this is Entry.Work && task.doneOn == null

const val EVENT_ICON = "📌"

/** The photos taken on a day and those of its work, but for those of its events: they are shown with them. */
fun Snapshot.picturesOf(day: LocalDate, photos: List<ShownPhoto>): List<ShownPhoto> {
    val work = allTasks.filter { it.dueOn == day }.mapTo(HashSet()) { it.id }
    val events = events.filter { it.day == day }.mapTo(HashSet()) { it.id }
    return photos.filter { (photo) -> !photo.ofThing && photo.eventId !in events && (photo.takenOn == day || photo.taskId in work) }
}

/** The days on which `picturesOf` or an event has photos. */
fun Snapshot.daysWithPhotos(photos: List<ShownPhoto>): Set<LocalDate> {
    val entries = allTasks.associate { it.id to it.dueOn } + events.associate { it.id to it.day }
    return photos.filter { !it.photo.ofThing }.flatMapTo(HashSet()) { (photo) -> listOfNotNull(photo.takenOn, entries[photo.taskId ?: photo.eventId]) }
}

/** What to write under a photo in the calendar. */
fun Snapshot.caption(photo: Photo): String =
    photo.notes ?: allTasks.firstOrNull { it.id == photo.taskId }?.takeIf { photo.speciesId.isEmpty() }?.heading()?.first ?: species[photo.speciesId]?.name ?: "Ogród"

/** What happens in a range of dates, day by day: on each day first the work, done or not. */
fun Snapshot.entries(from: LocalDate, to: LocalDate, today: LocalDate): List<Entry> {
    val work = tasks.filter { it.dueOn in from..to }.inOrder().map { Entry.Work(it.dueOn, it) }
    val repeats = tasks.filter { it.doneOn == null }.flatMap { task -> task.repeats(maxOf(from, today), to).map { Entry.Repeat(it, task) } }
    val warranties = equipment.filter { it.status != EquipmentStatus.Retired && it.warrantyUntil != null && it.warrantyUntil in from..to }.map { Entry.Warranty(it.warrantyUntil!!, it) }
    return (work + warranties + repeats + past(from, to)).sortedBy { it.day }
}

/** What was done and happened on the same day a year before. Work counts on the day it was really done. */
fun Snapshot.yearBefore(day: LocalDate): List<Entry> {
    val then = day.minusYears(1)
    return tasks.filter { it.doneOn == then }.inOrder().map { Entry.Work(then, it) } + past(then, then)
}

/** Whether a photo shows what an entry is about, on its day. Work has photos of its own. */
fun Photo.isOf(entry: Entry): Boolean = when (entry) {
    is Entry.Work -> taskId == entry.task.id
    is Entry.Sky -> taskId == entry.task.id
    is Entry.Occasion -> eventId == entry.event.id
    is Entry.Event -> checkId == entry.id || occurrenceId != null && occurrenceId == entry.occurrenceId && takenOn == entry.day
    is Entry.Picked -> harvestId == entry.harvest.id
    is Entry.Planting -> ofPlant && eventId == null && takenOn == entry.day && speciesId == entry.species.id && (plantId == null || entry.plants.any { it.id == plantId })
    is Entry.Repeat, is Entry.Warranty -> false
}

/** Events, also those in the sky, plant health, harvests and plantings. */
fun Snapshot.past(from: LocalDate, to: LocalDate): List<Entry> = events.filter { it.day in from..to }.sortedBy { it.id }.map { Entry.Occasion(it) } +
    sky.filter { it.dueOn in from..to }.mapNotNull { task -> skyEvent(task)?.let { Entry.Sky(task, it) } } +
    healthEvents().filter { it.day in from..to } +
    harvests.filter { it.harvestedOn in from..to }.mapNotNull { harvest -> species[harvest.speciesId]?.let { Entry.Picked(harvest, it) } } +
    plants.values.filter { it.plantedOn != null && it.plantedOn in from..to }
        .groupBy { it.plantedOn!! to it.speciesId }
        .mapNotNull { (key, plants) -> species[key.second]?.let { Entry.Planting(key.first, it, plants) } }
        .sortedWith { a, b -> byName.compare(a.species, b.species) }

/** The history of plants' health, for the calendar. It is never something to do. */
private fun Snapshot.healthEvents(): List<Entry.Event> {
    fun checked(check: PlantCheck, problem: String, subject: Subject, place: String) = Entry.Event(
        check.checkedOn, check.id, CHECK_ICON, problem, "kontrola, ${check.result.label.lowercase(POLISH)}", subject, place, check.occurrenceId,
    )
    return health.occurrences.flatMap { o ->
        val problem = health.problemName(o.problemId)
        val place = placeOf(o)
        listOfNotNull(o.noticedOn?.let { Entry.Event(it, o.id, health.problemIcon(o.problemId), problem, "zauważono", o.subject, place, o.id) }) +
            o.treatments.map { Entry.Event(it.doneOn, it.id, TREATMENT_ICON, problem, "zabieg, ${health.nameOf(it)}", o.subject, place, o.id) } +
            o.checks.map { checked(it, problem, o.subject, place) }
    } + health.preventiveChecks.map { check ->
        val subject = Subject(check.speciesId.orEmpty(), check.plantId)
        checked(check, health.problemName(check.problemId), subject, plantName(subject))
    } + health.uses.map { Entry.Event(it.doneOn, it.id, TREATMENT_ICON, health.nameOf(it), "użyto", Subject(it.speciesId, it.plantId), placeOf(it), null, it.productId) }
}

/** The repeats of an open task that fall in the range, without the task itself. */
private fun Task.repeats(from: LocalDate, to: LocalDate): List<LocalDate> {
    val every = repeatDays?.takeIf { it > 0 }?.toLong() ?: return emptyList()
    val before = ChronoUnit.DAYS.between(dueOn, from).coerceAtLeast(0)
    val first = ((before + every - 1) / every).coerceAtLeast(1)
    return generateSequence(dueOn.plusDays(first * every)) { it.plusDays(every) }.takeWhile { it <= to }.toList()
}

/** Splits notes like "Zimna Zośka. Sprawdź prognozę." after what they are about. */
private val firstPhrase = Regex("""^(.+?)(?:\s+[–—-]\s+|[.:;!?]\s+|\s*\n\s*|[.:;]?$)""")

/** A task's name and the rest of its notes. Work of kind "other" says nothing by itself, so its notes name it. */
fun Task.heading(): Pair<String, String?> {
    val phrase = if (kind == TaskKind.Other) notes?.let { firstPhrase.find(it) } else null
    return if (phrase == null) kind.label to notes else phrase.groupValues[1] to notes!!.drop(phrase.value.length).replaceFirstChar { it.uppercase(POLISH) }.ifBlank { null }
}

private val WORDS = listOf(
    "podl" to TaskKind.Watering, "nawoz" to TaskKind.Fertilizing, "nawoź" to TaskKind.Fertilizing, "nawóz" to TaskKind.Fertilizing, "zasil" to TaskKind.Fertilizing,
    "przyci" to TaskKind.Pruning, "przytn" to TaskKind.Pruning, "przycięci" to TaskKind.Pruning, "piel" to TaskKind.Weeding, "wypiel" to TaskKind.Weeding, "chwast" to TaskKind.Weeding, "odchwa" to TaskKind.Weeding,
    "oprys" to TaskKind.Spraying, "sia" to TaskKind.Sowing, "siew" to TaskKind.Sowing, "wysi" to TaskKind.Sowing, "posi" to TaskKind.Sowing, "zasi" to TaskKind.Sowing,
    "sadz" to TaskKind.Planting, "posadz" to TaskKind.Planting, "zasadz" to TaskKind.Planting, "sadź" to TaskKind.Planting, "posadź" to TaskKind.Planting, "zasadź" to TaskKind.Planting, "zbi" to TaskKind.Harvesting, "zebr" to TaskKind.Harvesting, "zerw" to TaskKind.Harvesting,
    "okry" to TaskKind.Protecting, "osłon" to TaskKind.Protecting, "osłoń" to TaskKind.Protecting,
)

/** The kind of work that the first word that names one tells of, e.g. watering for "podlać pomidory". */
fun kindIn(text: String): TaskKind? = text.lowercase(POLISH).split(Regex("""[^\p{L}]+""")).firstNotNullOfOrNull { word ->
    WORDS.firstOrNull { (start, _) -> word.startsWith(start) && word !in NOT_WORK }?.second
}

/** Things that begin like work with them. */
private val NOT_WORK = setOf("siatka", "siatkę", "siatki", "siatkami", "siano", "siana", "zbiornik", "zbiornika", "zbiorniki", "sadzonki", "sadzonkę", "sadzonka", "sadzonek", "pieluchy", "podlewaczka")

/** The few words that fit in a day of the calendar, e.g. "💧 Pomidor". */
fun Snapshot.brief(entry: Entry): String = when (entry) {
    is Entry.Planting -> "${entry.species.emoji} ${entry.species.name}"
    is Entry.Picked -> "$HARVEST_ICON ${entry.species.name}"
    is Entry.Work -> brief(entry.task)
    is Entry.Repeat -> brief(entry.task)
    is Entry.Warranty -> "🛡️ ${entry.equipment.name}"
    is Entry.Event -> "${entry.icon} ${entry.problem}"
    is Entry.Occasion -> skyEvent(entry.event)?.let { "${it.icon} ${it.short}" } ?: "${entry.event.icon} ${entry.event.name}"
    is Entry.Sky -> "${entry.event.icon} ${entry.event.short}"
}

/** What to call it in a day of the calendar, the shorter the later. */
fun Snapshot.labels(entry: Entry): List<String> {
    val task = (entry as? Entry.Work)?.task ?: (entry as? Entry.Repeat)?.task
    val sky = (entry as? Entry.Sky)?.event ?: (entry as? Entry.Occasion)?.let { skyEvent(it.event) }
    val kind = task?.let { if (it.isCheck) null else if (it.kind == TaskKind.Other) kindIn(it.heading().first) else it.kind }
    // The colour of the mark tells what kind of event it is.
    val name = when (entry) {
        is Entry.Occasion -> entry.event.name
        is Entry.Planting -> entry.species.name
        is Entry.Picked -> entry.species.name
        is Entry.Warranty -> "Gwarancja"
        is Entry.Event -> entry.problem
        else -> null
    }
    return listOfNotNull(brief(entry), name.takeIf { sky == null }, "Kontrola".takeIf { task?.isCheck == true }, kind?.short, sky?.let { "${it.icon} ${it.short.substringBefore(' ')}" }, sky?.short?.substringBefore(' '))
}

private val TaskKind.short get() = when (this) {
    TaskKind.Watering -> "Woda"
    TaskKind.Fertilizing -> "Nawóz"
    TaskKind.Pruning -> "Cięcie"
    TaskKind.Weeding -> "Pielić"
    TaskKind.Spraying -> "Oprysk"
    TaskKind.Sowing -> "Siew"
    TaskKind.Planting -> "Sadzić"
    TaskKind.Harvesting -> "Zbiór"
    TaskKind.Protecting -> "Osłona"
    TaskKind.Other -> null
}

private fun Snapshot.brief(task: Task): String {
    val about = subjectOf(task)?.name ?: task.notes?.let { firstPhrase.find(it) }?.groupValues?.get(1) ?: area(task.areaId)?.name ?: task.kind.label
    // The icon of "other" would only take the place of words.
    return if (task.kind == TaskKind.Other && !task.isCheck) about else "${task.icon} $about"
}
