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

/** What was picked from a plant or a species on a day, and how it tasted. Its photos are those with its `harvestId`. */
@Serializable
data class Harvest(
    val id: String,
    val speciesId: String,
    val plantId: String? = null,
    val variety: String? = null,
    /** Where it grew. */
    val sectionId: String? = null,
    val harvestedOn: Day,
    /** From 1 to 5 stars. */
    val taste: Int? = null,
    val cropSize: CropSize? = null,
    val growAgain: GrowAgain? = null,
    val weightKg: Double? = null,
    val pieces: Int? = null,
    val notes: String? = null,
) {
    val subject get() = Subject(speciesId, plantId)

    /** E.g. "1,5 kg · 12 szt.", or null when it wasn't measured. */
    val quantity get() = listOfNotNull(weightKg?.let { "${it.plain()} kg" }, pieces?.let { "$it szt." }).joinToString(" · ").ifEmpty { null }

    fun fields() = body(
        if (plantId != null) "plant_id" to plantId else "species_id" to speciesId, "variety" to variety, "section_id" to sectionId, "harvested_on" to harvestedOn, "taste" to taste,
        "crop_size" to cropSize?.id(), "grow_again" to growAgain?.id(), "weight_kg" to weightKg, "pieces" to pieces, "notes" to notes,
    )
}

/** What is known of it in a line, e.g. "smak 4/5 · plon obfity"; empty when nothing was said. */
fun Harvest.said(): String = listOfNotNull(
    taste?.let { "smak $it/5" }, cropSize?.let { "plon ${it.label.lowercase(POLISH)}" }, growAgain?.let { "posadzić znowu: ${it.label.lowercase(POLISH)}" }, quantity,
).joinToString(" · ")

/** What people pick to eat. */
val PlantKind.edible get() = this == PlantKind.Vegetable || this == PlantKind.Fruit || this == PlantKind.Herb || this == PlantKind.Fungus

/** Harvests of a variety, the latest first. */
data class VarietyHarvests(val speciesId: String, val variety: String?, val harvests: List<Harvest>) {
    /** Of those with a taste; null when none was tasted. */
    val taste: Double? = harvests.mapNotNull { it.taste }.takeIf { it.isNotEmpty() }?.average()
}

/** By species and variety, however it is written; the one picked last is first. */
fun List<Harvest>.byVariety(): List<VarietyHarvests> = sortedByDescending { it.harvestedOn }
    .groupBy { it.speciesId to it.variety?.let(::plain) }.values
    .map { VarietyHarvests(it.first().speciesId, it.first().variety, it) }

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
