package com.mwalczak.garden.data

import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val HARVEST_ICON = "🧺"
const val HARVEST = "Zbiór"

@Serializable
enum class CropSize(val label: String) {
    @SerialName("small") Small("Mały"),
    @SerialName("medium") Medium("Średni"),
    @SerialName("abundant") Abundant("Obfity"),
}

@Serializable
enum class GrowAgain(val label: String) {
    @SerialName("yes") Yes("Tak"),
    @SerialName("maybe") Maybe("Może"),
    @SerialName("no") No("Nie"),
}

/** What was picked from a plant or a species on a day, or from one day to another, and how it tasted. Its photos are those with its `harvestId`. */
@Serializable
data class Harvest(
    val id: String,
    val speciesId: String,
    val plantId: String? = null,
    val variety: String? = null,
    /** Where it grew. */
    val sectionId: String? = null,
    /** The only day, or the first one. */
    val harvestedOn: Day,
    /** Null for one day, and while the last one isn't known. */
    val lastOn: Day? = null,
    /** From 1 to 5 stars. */
    val taste: Int? = null,
    /** What the taste was like, e.g. "słodki". */
    val traits: List<String> = emptyList(),
    val cropSize: CropSize? = null,
    val growAgain: GrowAgain? = null,
    val weightKg: Double? = null,
    val pieces: Int? = null,
    val notes: String? = null,
    /** The photo shown first; it may be missing by now. */
    val coverPhotoId: String? = null,
) {
    val subject get() = Subject(speciesId, plantId)
    val days get() = Days(harvestedOn, lastOn?.takeIf { it > harvestedOn } ?: harvestedOn)
    val season get() = harvestedOn.year

    /** E.g. "12 lip – 30 wrz", as short as other dates. */
    val time get() = days.let { if (it.count == 1) it.from.short() else "${if (it.from.year == it.to.year) it.from.dayAndMonth() else it.from.short()} – ${it.to.short()}" }

    /** E.g. "1,5 kg · 12 szt.", or null when it wasn't measured. */
    val quantity get() = listOfNotNull(weightKg?.let { "${it.plain()} kg" }, pieces?.let { "$it szt." }).joinToString(" · ").ifEmpty { null }

    fun fields() = body(
        if (plantId != null) "plant_id" to plantId else "species_id" to speciesId, "variety" to variety, "section_id" to sectionId, "harvested_on" to harvestedOn, "last_on" to lastOn, "taste" to taste, "traits" to traits,
        "crop_size" to cropSize?.id(), "grow_again" to growAgain?.id(), "weight_kg" to weightKg, "pieces" to pieces, "notes" to notes, "cover_photo_id" to coverPhotoId,
    )
}

/** What is known of it in a line, e.g. "smak 4/5 · plon obfity"; empty when nothing was said. */
fun Harvest.said(): String = listOfNotNull(
    taste?.let { "smak $it/5" }, cropSize?.let { "plon ${it.label.lowercase(POLISH)}" }, growAgain?.let { "posadzić znowu: ${it.label.lowercase(POLISH)}" }, quantity,
).joinToString(" · ")

/** What people pick to eat. */
val PlantKind.edible get() = this == PlantKind.Vegetable || this == PlantKind.Fruit || this == PlantKind.Herb || this == PlantKind.Fungus

/** Its photos, the cover first. */
fun Harvest.photosIn(photos: List<ShownPhoto>): List<ShownPhoto> = photos.filter { it.photo.harvestId == id }.sortedBy { it.photo.id != coverPhotoId }

enum class HarvestOrder(val label: String) { Date("data"), Taste("smak"), Name("nazwa") }

/** What of the harvests is shown. Null `season`: all of them. */
data class HarvestFilter(val season: Int? = null, val again: Boolean = false, val order: HarvestOrder = HarvestOrder.Date, val search: String = "")

/** Harvests under one heading: of a species, or without one when those of all species are in one order. */
data class HarvestGroup(val speciesId: String?, val harvests: List<Harvest>) {
    /** Of those with a taste, when there are more. */
    val taste: Double? = harvests.mapNotNull { it.taste }.takeIf { it.size > 1 }?.average()
}

/** By species, that picked last first, or by name. By taste the best are first, whatever their species, and those not tasted last. */
fun Snapshot.album(filter: HarvestFilter): List<HarvestGroup> {
    val latest = compareByDescending<Harvest> { it.harvestedOn }
    val found = harvests.filter {
        (filter.season == null || it.season == filter.season) && (!filter.again || it.growAgain == GrowAgain.Yes) &&
            matches(listOfNotNull(species[it.speciesId]?.name, it.variety, it.notes, it.traits.joinToString(" ")).joinToString(" "), filter.search.trim())
    }.sortedWith(latest)
    fun groups(all: List<Harvest>) = all.groupBy { it.speciesId }.map { (species, its) -> HarvestGroup(species, its) }
    return when (filter.order) {
        HarvestOrder.Date -> groups(found)
        HarvestOrder.Taste -> if (found.isEmpty()) emptyList() else listOf(HarvestGroup(null, found.sortedByDescending { it.taste ?: 0 }))
        HarvestOrder.Name -> groups(found.sortedWith { a, b -> collator.compare(a.variety.orEmpty(), b.variety.orEmpty()) })
            .sortedWith { a, b -> collator.compare(species[a.speciesId]?.name.orEmpty(), species[b.speciesId]?.name.orEmpty()) }
    }
}

/** The harvests of a plant, or of all plants of a species. With a plant, also those of its variety picked elsewhere. */
fun Snapshot.harvestsOf(subject: Subject): List<Harvest> {
    val variety = plants[subject.plantId]?.variety?.let(::plain)
    return harvests.filter { it.speciesId == subject.speciesId && (subject.plantId == null || it.plantId == subject.plantId || variety != null && it.variety?.let(::plain) == variety) }
        .sortedByDescending { it.harvestedOn }
}

/** A new harvest of a plant, with what is known of it. */
fun Snapshot.harvestOf(subject: Subject, day: LocalDate, section: String? = null): Harvest {
    val plant = plants[subject.plantId]
    val varieties = garden.plants.filter { it.speciesId == subject.speciesId }.map { it.variety }.distinct()
    return Harvest(
        UUID.randomUUID().toString(), subject.speciesId, subject.plantId,
        // Without a plant, only when all of the species are the same one.
        if (plant != null) plant.variety else varieties.singleOrNull(), section ?: plant?.let { garden.sectionOf(it)?.id }, day,
    )
}
