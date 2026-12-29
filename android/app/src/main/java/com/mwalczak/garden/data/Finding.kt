package com.mwalczak.garden.data

import kotlinx.serialization.Serializable

/** Which part of the plan was on screen, to go back there. */
@Serializable
data class PlanShown(val area: String, val turned: Boolean, val scale: Float, val x: Float, val y: Float, val water: Boolean = false, val power: Boolean = false, /** All of it was, as large as it fitted. */ val whole: Boolean = false)

/** A species looked for on the plan, now at one of its spots. */
@Serializable
data class Finding(val species: String, val at: Int = 0, val before: PlanShown? = null)

/** Where a species is: a mark, or, when it has none, a section it was put in, on one area. */
data class Spot(val area: String, val plant: Plant? = null, val section: GardenSection? = null)

/** All marks of a species, area by area and from the top; without any, its sections. */
fun Garden.spotsOf(speciesId: String): List<Spot> {
    val order = areas.withIndex().associate { (i, area) -> area.id to i }
    val marks = plants.filter { it.speciesId == speciesId && it.archivedAt == null && it.areaId in order }.sortedWith(compareBy({ order[it.areaId] }, { it.y }, { it.x }, { it.id }))
    if (marks.isNotEmpty()) return marks.map { Spot(it.areaId, it, sectionOf(it)) }
    val put = species.firstOrNull { it.id == speciesId }?.sectionIds.orEmpty()
    return sections.filter { it.id in put }.flatMap { section -> section.places.filter { it.cells.isNotEmpty() && it.areaId in order }.map { Spot(it.areaId, section = section) } }.sortedBy { order[it.area] }
}

/** Species to look for on the plan, also by the temporary name of one of its plants; those that are somewhere go first. */
fun Snapshot.findable(search: String): List<SpeciesRow> {
    val named = garden.plants.filter { p -> p.toIdentify && p.temporaryName?.let { matches(it, search) } == true }.mapTo(HashSet()) { it.speciesId }
    val rows = speciesRows(this, emptyList(), null, "").filter { matches(it.species.name, search) || it.species.id in named }
    return rows.sortedByDescending { it.grows }
}
