package com.mwalczak.garden.data

import java.time.LocalDate
import kotlinx.serialization.json.JsonObject

/** What a photo of the garden lacks to be found again. Each photo is in one of these at most. */
enum class Lacking(val label: String) {
    Section("Bez strefy"), Plant("Bez rośliny"), Both("Bez obu"),
    /** Left so on purpose. */
    General("Ogólne"),
}

fun Photo.lacking(sections: Boolean): Lacking? {
    // What symptoms are of is known already, also when that is a whole section.
    val noPlant = speciesId.isEmpty() && occurrenceId == null && checkId == null
    val noSection = sections && sectionId == null
    return when {
        ofThing || !noPlant && !noSection -> null
        general -> Lacking.General
        noPlant && noSection -> Lacking.Both
        noPlant -> Lacking.Plant
        else -> Lacking.Section
    }
}

/** Photos of one day that show the same plant, or none: what is said about one is likely true of all. */
data class PhotoSeries(val day: LocalDate, val subject: Subject, val photos: List<ShownPhoto>) {
    val key get() = "$day ${subject.speciesId} ${subject.plantId}"
}

/** The latest day first. Photos still waiting on the phone can be put in order once they are sent. */
fun Snapshot.toSort(all: List<ShownPhoto>): Map<Lacking, List<PhotoSeries>> =
    all.filter { it.pending == null }.groupBy { it.photo.lacking(garden.sections.isNotEmpty()) }.mapNotNull { (lacking, photos) ->
        lacking?.let {
            it to photos.groupBy { (p) -> p.takenOn to Subject(p.speciesId, p.plantId) }.map { (of, some) -> PhotoSeries(of.first, of.second, some) }
                .sortedWith(compareByDescending<PhotoSeries> { s -> s.day }.thenBy { s -> species[s.subject.speciesId]?.name.orEmpty() })
        }
    }.toMap()

/** Where photos of a plant were probably taken: the only `section` it can be, or others to choose from, and `why`. */
data class SectionHint(val section: GardenSection? = null, val why: String? = null, val among: List<GardenSection> = emptyList())

fun Snapshot.sectionHint(subject: Subject): SectionHint {
    val species = species[subject.speciesId] ?: return SectionHint()
    garden.sectionOf(plants[subject.plantId])?.let { return SectionHint(it, "Ten znacznik stoi na planie w tej strefie.") }
    val sections = garden.sectionsOf(species)
    // A mark outside of all sections is another place where it could have been.
    val outside = garden.plants.any { it.speciesId == species.id && it.archivedAt == null && garden.sectionOf(it) == null }
    return when {
        subject.plantId != null && plants[subject.plantId]?.archivedAt == null -> SectionHint(why = "Ten znacznik stoi na planie poza strefami.", among = sections)
        sections.size == 1 && !outside -> SectionHint(sections[0], "${species.name} jest tylko w tej strefie.")
        sections.size > 1 -> SectionHint(why = "Ta roślina jest w kilku strefach. Wybierz właściwą.", among = sections)
        sections.size == 1 -> SectionHint(why = "Ta roślina jest w tej strefie, ale też poza strefami. Wybierz właściwe miejsce.", among = sections)
        else -> SectionHint()
    }
}

/** What a photo gets; null leaves what it has. */
data class Sorted(val id: String, val section: String? = null, val subject: Subject? = null, val general: Boolean? = null) {
    fun fields(): JsonObject = body(
        "id" to id,
        *listOfNotNull(
            section?.let { "section_id" to it },
            subject?.let { if (it.plantId != null) "plant_id" to it.plantId else "species_id" to it.speciesId },
            general?.let { "general" to it },
        ).toTypedArray(),
    )

    fun on(photo: Photo) = photo.copy(
        sectionId = section ?: photo.sectionId, speciesId = subject?.speciesId ?: photo.speciesId, plantId = if (subject != null) subject.plantId else photo.plantId, general = general ?: photo.general,
    )
}
