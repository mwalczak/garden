package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import kotlinx.serialization.Serializable

/** Which photos of the garden to show; all that is set must fit at once. */
@Serializable
data class PhotoFilter(
    /** Words of the plant's name, the note, the section, the work or the event. */
    val search: String = "",
    /** With a season, the year it began in, so that a winter is one period: 2026 is the winter of 2026/2027. */
    val year: Int? = null,
    /** Of the day a photo was taken. */
    val season: Season? = null,
    /** From 1; without a year, the same month of every year. */
    val month: Int? = null,
    /** `NO_SECTION`: those put in none. */
    val section: String? = null,
    /** `NO_PLANT`: those that show no plant. */
    val species: String? = null,
    /** Only the user's own. */
    val favourite: Boolean = false,
    /** Ids of tags; all of them are needed. */
    val tags: List<String> = emptyList(),
) {
    /** Neither a section nor a plant was given to them. */
    val unmarked get() = section == NO_SECTION && species == NO_PLANT
    val any get() = this != PhotoFilter()

    /** Whether the day is of the year and the season. */
    fun fits(day: LocalDate) = (season == null || day.season == season) && (year == null || year == if (season == null) day.year else day.seasonYear)
}

/** Stands for photos of no plant where photos are chosen by plant. */
const val NO_PLANT = "none"

val MONTHS: List<String> = Month.entries.map { it.getDisplayName(TextStyle.FULL_STANDALONE, POLISH) }

/** Photos of the garden that fit, the oldest first; never labels of products or tools. */
fun Snapshot.photosOf(all: List<ShownPhoto>, filter: PhotoFilter): List<ShownPhoto> {
    val words by lazy { photoWords() }
    return all.filter { (photo) ->
        !photo.ofThing &&
            filter.fits(photo.takenOn) &&
            (filter.month == null || photo.takenOn.monthValue == filter.month) &&
            (filter.section == null || photo.sectionId == filter.section.takeIf { it != NO_SECTION }) &&
            (filter.species == null || photo.speciesId == if (filter.species == NO_PLANT) "" else filter.species) &&
            (!filter.favourite || isFavourite(Marked(MarkKind.Photo, photo.id))) && hasTags(filter.tags, Marked(MarkKind.Photo, photo.id)) &&
            (filter.search.isBlank() || matches(words(photo), filter.search.trim()))
    }
}

/** What a photo is searched by. */
fun Snapshot.photoWords(): (Photo) -> String {
    val names = garden.sections.associate { it.id to it.title }
    val work = allTasks.associate { it.id to it.heading().first }
    val happened = events.associate { it.id to it.name }
    return { photo -> listOfNotNull(species[photo.speciesId]?.name, photo.notes, names[photo.sectionId], work[photo.taskId], happened[photo.eventId]).joinToString(" ") }
}

/** An active part of a filter: what it is called, and the filter without it. */
data class FilterPart(val label: String, val without: PhotoFilter)

fun Snapshot.partsOf(filter: PhotoFilter): List<FilterPart> = listOfNotNull(
    filter.search.trim().takeIf { it.isNotEmpty() }?.let { FilterPart("„$it”", filter.copy(search = "")) },
    filter.season?.let { FilterPart(it.dated(filter.year), filter.copy(season = null, year = null)) } ?: filter.year?.let { FilterPart("$it", filter.copy(year = null)) },
    filter.month?.let { FilterPart(MONTHS[it - 1], filter.copy(month = null)) },
    if (filter.unmarked) FilterPart("Bez oznaczeń", filter.copy(section = null, species = null)) else null,
    filter.section?.takeIf { !filter.unmarked }?.let { id ->
        FilterPart(if (id == NO_SECTION) "Bez strefy" else garden.sections.firstOrNull { it.id == id }?.title.orEmpty(), filter.copy(section = null))
    },
    filter.species?.takeIf { !filter.unmarked }?.let { id ->
        FilterPart(if (id == NO_PLANT) "Bez rośliny" else species[id]?.let { "${it.emoji} ${it.name}" }.orEmpty(), filter.copy(species = null))
    },
    if (filter.favourite) FilterPart(FAVOURITES, filter.copy(favourite = false)) else null,
) + tags.filter { it.id in filter.tags }.map { FilterPart("#${it.name}", filter.copy(tags = filter.tags - it.id)) }

const val FAVOURITES = "★ Ulubione"

/** The filter without what was deleted in the meantime. */
fun Snapshot.stillThere(filter: PhotoFilter) = filter.copy(
    section = filter.section?.takeIf { it == NO_SECTION || garden.sections.any { s -> s.id == it } },
    species = filter.species?.takeIf { it == NO_PLANT || it in species },
    tags = filter.tags.filter { id -> tags.any { it.id == id } },
)
