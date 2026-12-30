package com.mwalczak.garden.data

import java.time.LocalDate

/** What the journal shows of one day. */
data class JournalDay(val day: LocalDate, val entries: List<Entry>, val sightings: List<Sighting>, val photos: List<ShownPhoto>)

/**
 * Everything written down elsewhere in the garden, the newest day first: work on the day it was really done, events, plant
 * health, plantings, animals seen and photos. What has no day isn't there. Of `filter`, the month and favourites are left out.
 */
fun Snapshot.journal(photos: List<ShownPhoto>, filter: PhotoFilter = PhotoFilter(), today: LocalDate = LocalDate.now()): List<JournalDay> {
    fun fits(day: LocalDate) = (filter.year == null || day.year == filter.year) && (filter.season == null || day.season == filter.season)
    fun said(vararg words: String?) = filter.search.isBlank() || matches(words.filterNotNull().joinToString(" "), filter.search.trim())
    val section = filter.section
    val pictures = photos.filter { !it.photo.ofThing }
    val entries = (tasks.filter { it.doneOn != null }.inOrder().map { Entry.Work(it.doneOn!!, it) } + past(LocalDate.MIN, today)).filter {
        fits(it.day) && (section == null || section in sectionsOf(it, pictures)) && (filter.species == null || filter.species in speciesOf(it, pictures)) && (filter.tags.isEmpty() || it.marked?.let { m -> hasTags(filter.tags, m) } == true) && said(words(it))
    }.groupBy { it.day }
    // Animals are seen in the garden, not in a section or at a plant.
    val seen = if (section != null || filter.species != null) emptyMap() else {
        sightings.filter { it.seenFrom != null && it.seenFrom == it.seenTo && fits(it.seenFrom) && hasTags(filter.tags, Marked(MarkKind.Sighting, it.id)) && said(it.title) }.groupBy { it.seenFrom!! }
    }
    val taken = pictures.filter { (photo) ->
        fits(photo.takenOn) && (section == null || section in sectionsOf(photo)) && (filter.species == null || photo.speciesId == filter.species) && hasTags(filter.tags, Marked(MarkKind.Photo, photo.id)) &&
            said(species[photo.speciesId]?.name, photo.notes, garden.sections.firstOrNull { it.id == photo.sectionId }?.title)
    }.groupBy { it.photo.takenOn }
    return (entries.keys + seen.keys + taken.keys).sortedDescending().map {
        JournalDay(it, entries[it].orEmpty(), seen[it].orEmpty(), taken[it].orEmpty())
    }
}

/** On how many of these days there is something of each species. */
fun Snapshot.speciesIn(days: List<JournalDay>, photos: List<ShownPhoto>): Map<String, Int> =
    days.flatMap { day -> (day.entries.flatMap { speciesOf(it, photos) } + day.photos.map { it.photo.speciesId }).filter { it.isNotEmpty() }.distinct() }.groupingBy { it }.eachCount()

private fun Snapshot.speciesOf(entry: Entry, photos: List<ShownPhoto>): Set<String> = when (entry) {
    is Entry.Work -> setOfNotNull(subject(entry.task)?.speciesId, health.occurrence(entry.task.occurrenceId)?.speciesId)
    is Entry.Repeat, is Entry.Warranty, is Entry.Sky -> emptySet()
    is Entry.Planting -> setOf(entry.species.id)
    is Entry.Picked -> setOf(entry.species.id)
    is Entry.Event -> setOf(entry.subject.speciesId)
    is Entry.Occasion -> photos.filter { it.photo.eventId == entry.event.id }.mapTo(HashSet()) { it.photo.speciesId } + entry.event.subject.speciesId
}

/** What an entry of the journal is searched by. */
private fun Snapshot.words(entry: Entry): String = when (entry) {
    is Entry.Work -> listOfNotNull(entry.task.kind.label, entry.task.notes, placeOf(entry.task), equipmentOf(entry.task)?.title)
    is Entry.Repeat, is Entry.Warranty -> emptyList()
    is Entry.Sky -> listOfNotNull(entry.task.notes)
    is Entry.Planting -> listOf(entry.species.came, entry.species.name)
    is Entry.Picked -> listOfNotNull(HARVEST, entry.species.name, entry.harvest.variety, entry.harvest.notes)
    is Entry.Event -> listOf(entry.problem, entry.what, entry.place)
    is Entry.Occasion -> listOfNotNull(entry.event.name, entry.event.notes, nameOf(entry.event.subject))
}.joinToString(" ")

private fun Snapshot.sectionsOf(photo: Photo): Set<String> = setOfNotNull(photo.sectionId, garden.sectionOf(plants[photo.plantId])?.id)

private fun Snapshot.sectionsOf(subject: Subject): Set<String> =
    if (subject.plantId != null) setOfNotNull(garden.sectionOf(plants[subject.plantId])?.id)
    else species[subject.speciesId]?.let { s -> garden.sectionsOf(s).mapTo(HashSet()) { it.id } }.orEmpty()

private fun Snapshot.sectionsOf(entry: Entry, photos: List<ShownPhoto>): Set<String> = when (entry) {
    is Entry.Work -> subject(entry.task)?.let { sectionsOf(it) }
        ?: garden.sections.filter { entry.task.areaId != null && it.cellsOn(entry.task.areaId).isNotEmpty() }.mapTo(HashSet()) { it.id } +
        listOfNotNull(entry.task.sectionId, health.occurrence(entry.task.occurrenceId)?.sectionId)
    is Entry.Repeat, is Entry.Warranty, is Entry.Sky -> emptySet()
    is Entry.Planting -> garden.sectionsOf(entry.plants).mapTo(HashSet()) { it.id }
    is Entry.Picked -> entry.harvest.sectionId?.let(::setOf) ?: sectionsOf(entry.harvest.subject)
    is Entry.Event -> sectionsOf(entry.subject) + listOfNotNull(health.occurrence(entry.occurrenceId)?.sectionId ?: health.uses.firstOrNull { it.id == entry.id }?.sectionId)
    is Entry.Occasion -> sectionsOf(entry.event.subject) + photos.filter { it.photo.eventId == entry.event.id }.mapNotNull { it.photo.sectionId }
}
