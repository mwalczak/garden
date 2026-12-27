package com.mwalczak.garden.data

import java.time.LocalDate

/** What the journal shows of one day. */
data class JournalDay(val day: LocalDate, val entries: List<Entry>, val sightings: List<Sighting>, val photos: List<ShownPhoto>)

/**
 * Everything written down elsewhere in the garden, the newest day first: work on the day it was really done, events, plant
 * health, plantings, animals seen and photos. What has no day isn't there. Only what concerns `section`, if it is given.
 */
fun Snapshot.journal(photos: List<ShownPhoto>, section: String? = null, today: LocalDate = LocalDate.now()): List<JournalDay> {
    val done = tasks.filter { it.doneOn != null }.inOrder().map { Entry.Work(it.doneOn!!, it) }
    val pictures = photos.filter { !it.photo.ofThing }
    val entries = (done + past(LocalDate.MIN, today)).filter { section == null || section in sectionsOf(it, pictures) }.groupBy { it.day }
    val seen = if (section != null) emptyMap() else sightings.filter { it.seenFrom != null && it.seenFrom == it.seenTo }.groupBy { it.seenFrom!! }
    val taken = pictures.filter { section == null || section in sectionsOf(it.photo) }.groupBy { it.photo.takenOn }
    return (entries.keys + seen.keys + taken.keys).sortedDescending().map {
        JournalDay(it, entries[it].orEmpty(), seen[it].orEmpty(), taken[it].orEmpty())
    }
}

private fun Snapshot.sectionsOf(photo: Photo): Set<String> = setOfNotNull(photo.sectionId, garden.sectionOf(plants[photo.plantId])?.id)

private fun Snapshot.sectionsOf(subject: Subject): Set<String> =
    if (subject.plantId != null) setOfNotNull(garden.sectionOf(plants[subject.plantId])?.id)
    else species[subject.speciesId]?.let { s -> garden.sectionsOf(s).mapTo(HashSet()) { it.id } }.orEmpty()

private fun Snapshot.sectionsOf(entry: Entry, photos: List<ShownPhoto>): Set<String> = when (entry) {
    is Entry.Work -> subject(entry.task)?.let { sectionsOf(it) }
        ?: garden.sections.filter { entry.task.areaId != null && it.cellsOn(entry.task.areaId).isNotEmpty() }.mapTo(HashSet()) { it.id } +
        listOfNotNull(health.occurrence(entry.task.occurrenceId)?.sectionId)
    is Entry.Repeat, is Entry.Warranty -> emptySet()
    is Entry.Planting -> garden.sectionsOf(entry.plants).mapTo(HashSet()) { it.id }
    is Entry.Event -> sectionsOf(entry.subject) + listOfNotNull(health.occurrence(entry.occurrenceId)?.sectionId ?: health.uses.firstOrNull { it.id == entry.id }?.sectionId)
    is Entry.Occasion -> sectionsOf(entry.event.subject) + photos.filter { it.photo.eventId == entry.event.id }.mapNotNull { it.photo.sectionId }
}
