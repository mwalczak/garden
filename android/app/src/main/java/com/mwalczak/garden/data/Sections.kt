package com.mwalczak.garden.data

import kotlin.math.floor
import kotlinx.serialization.Serializable

/** A square metre of an area, counted from 0 at the top left corner. */
@Serializable
data class CellPosition(val row: Int, val col: Int)

private val COLORS = listOf(0xFFC2410C, 0xFF1D4ED8, 0xFF7E22CE, 0xFF0F766E, 0xFFBE185D, 0xFFA16207, 0xFF0369A1, 0xFF4D7C0F)

/** A numbered part of the garden ("strefa"), such as "1. Warzywnik": any square metres of its areas, whatever covers them. */
@Serializable
data class GardenSection(val id: String, val number: Int, val name: String? = null, val places: List<Place> = emptyList()) {
    @Serializable
    data class Place(val areaId: String, val cells: List<CellPosition>)

    /** E.g. "1. Warzywnik", or "Strefa 2" for one without a name. */
    val title get() = if (name == null) "Strefa $number" else "$number. $name"

    /** As in the web app. */
    val color get() = COLORS[(number - 1).mod(COLORS.size)]

    fun cellsOn(areaId: String): List<CellPosition> = places.firstOrNull { it.areaId == areaId }?.cells.orEmpty()
}

/** Stands for photos of no section where photos are chosen by section. */
const val NO_SECTION = "none"

/** Photos of a section, of none (`NO_SECTION`), or all (null). */
fun List<ShownPhoto>.inSection(section: String?): List<ShownPhoto> =
    if (section == null) this else filter { it.photo.sectionId == section.takeIf { s -> s != NO_SECTION } }

fun List<GardenSection>.at(areaId: String, x: Double, y: Double): GardenSection? {
    val cell = CellPosition(floor(y).toInt(), floor(x).toInt())
    return firstOrNull { cell in it.cellsOn(areaId) }
}

/** The section a plant on the plan stands in. */
fun Garden.sectionOf(plant: Plant?): GardenSection? = plant?.takeIf { it.archivedAt == null }?.let { sections.at(it.areaId, it.x, it.y) }

/** The sections these plants stand in, each once, by number. */
fun Garden.sectionsOf(plants: List<Plant>): List<GardenSection> = plants.mapNotNull(::sectionOf).distinct().sortedBy { it.number }

/** The sections a species grows in, by number: where its plants stand, and where it was put without a place on the plan. */
fun Garden.sectionsOf(species: Species): List<GardenSection> {
    val standing = sectionsOf(plants.filter { it.speciesId == species.id })
    return sections.filter { it.id in species.sectionIds || it in standing }
}

/** How many plants of a species there are, as far as the user said, e.g. "50 roślin" or "liczba roślin: nie podano". */
fun Garden.plantsText(species: Species): String {
    val known = species.plantCounts.sumOf { it.count }
    if (known == 0) return "liczba ${species.sort.ofMany}: nie podano"
    val everywhere = sectionsOf(species).all { species.plantsIn(it) != null } && plants.none { it.speciesId == species.id && sectionOf(it) == null }
    return if (everywhere) species.sort.count(known) else "co najmniej ${species.sort.count(known)}"
}

/** The number given for a section, or that nobody gave it. */
fun Species.plantsText(section: GardenSection): String = "${sort.ofMany}: ${plantsIn(section) ?: "nie podano"}"

/** The sections a species has photos from but isn't in, to be confirmed by the user. */
fun Garden.sectionsFromPhotos(species: Species, photos: List<ShownPhoto>): List<GardenSection> {
    val from = photos.mapNotNullTo(HashSet()) { (photo) -> photo.sectionId.takeIf { photo.speciesId == species.id } }
    return sections.filter { it.id in from } - sectionsOf(species).toSet()
}

/** What was put in a section and has no plant on the plan there. */
fun Garden.withoutPlace(section: GardenSection): List<Species> {
    val placed = plants.filter { sectionOf(it)?.id == section.id }.mapTo(HashSet()) { it.speciesId }
    return species.filter { it.archivedAt == null && section.id in it.sectionIds && it.id !in placed }
}

/**
 * The section of a photo once another plant was chosen for it. A species suggests none, since it may grow in several, and
 * what the user picked stays when the plant suggests nothing.
 */
fun Snapshot.suggestedSection(section: String?, before: Subject?, now: Subject?): String? {
    fun of(subject: Subject?) = garden.sectionOf(plants[subject?.plantId])?.id
    return of(now) ?: section.takeIf { it != of(before) }
}

/** The sections after these cells of an area became all that one of them has there; the others lose them. */
fun List<GardenSection>.marked(id: String, areaId: String, cells: Set<CellPosition>): List<GardenSection> = map { section ->
    val kept = if (section.id == id) cells.toList() else section.cellsOn(areaId).filter { it !in cells }
    val others = section.places.filter { it.areaId != areaId }
    section.copy(places = if (kept.isEmpty()) others else others + GardenSection.Place(areaId, kept))
}

/** The groups of cells that touch by a side, each to be numbered on the plan. */
fun pieces(cells: Collection<CellPosition>): List<List<CellPosition>> {
    val left = cells.toCollection(LinkedHashSet())
    return buildList {
        while (left.isNotEmpty()) {
            val piece = mutableListOf(left.first().also(left::remove))
            var i = 0
            while (i < piece.size) {
                val (row, col) = piece[i++]
                piece += listOf(CellPosition(row - 1, col), CellPosition(row + 1, col), CellPosition(row, col - 1), CellPosition(row, col + 1)).filter(left::remove)
            }
            add(piece)
        }
    }
}

/** The sides of cells with nothing of the same section behind them, from corner to corner in metres. */
fun border(cells: Collection<CellPosition>): List<Pair<Pair<Int, Int>, Pair<Int, Int>>> {
    val inside = cells.toHashSet()
    return cells.flatMap { (row, col) ->
        listOfNotNull(
            ((col to row) to (col + 1 to row)).takeIf { CellPosition(row - 1, col) !in inside },
            ((col to row + 1) to (col + 1 to row + 1)).takeIf { CellPosition(row + 1, col) !in inside },
            ((col to row) to (col to row + 1)).takeIf { CellPosition(row, col - 1) !in inside },
            ((col + 1 to row) to (col + 1 to row + 1)).takeIf { CellPosition(row, col + 1) !in inside },
        )
    }
}
