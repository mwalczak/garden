package com.mwalczak.garden.data

import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor

/** A place is compared with what is watered in squares of a quarter of a metre. */
private const val PER_METRE = 4
private const val ROW = 1 shl 14

/** Squares of an area, each as one number. */
private typealias Spots = Set<Int>

private fun spot(col: Int, row: Int) = row * ROW + col
private val Int.col get() = this % ROW
private val Int.row get() = this / ROW
private fun Spots.metres() = size.toDouble() / (PER_METRE * PER_METRE)
private fun Spots.common(other: Spots) = if (size <= other.size) count { it in other } else other.count { it in this }

private fun spotsIn(left: Double, top: Double, right: Double, bottom: Double, has: (Double, Double) -> Boolean): Spots {
    fun every(from: Double, to: Double) = floor(from * PER_METRE).toInt().coerceAtLeast(0) until ceil(to * PER_METRE).toInt()
    val columns = every(left, right)
    return every(top, bottom).flatMapTo(HashSet()) { row -> columns.filter { col -> has((col + 0.5) / PER_METRE, (row + 0.5) / PER_METRE) }.map { spot(it, row) } }
}

private fun WaterLine.watered(): Spots = spotsIn(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y }, ::has)

private fun Bed.Place.spots(): Spots = spotsIn(x, y, x + width, y + height, ::has)

/** "12 m²" */
fun squareMetres(size: Double) = "${decimal(size.toFloat())} m²"

/** What kind of place a bed is, as far as its name or the ground under it tells. */
fun Snapshot.kindOf(bed: Bed): String {
    val name = plain(bed.name)
    val ground = area(bed.areaId)?.zones.orEmpty().filter { cell -> bed.place?.has(cell.col + 0.5, cell.row + 0.5) == true }
    return when {
        "szklarni" in name || ground.count { it.zone == Zone.Greenhouse } * 2 > ground.size -> "szklarnia"
        "tunel" in name -> "tunel"
        "skrzyn" in name -> "skrzynia"
        "grzad" in name -> "grządka"
        else -> "skrzynia lub grządka"
    }
}

/** The sections and beds of an area, with the ground they take. */
class WaterableGround(val snapshot: Snapshot, val area: Area) {
    internal val bedSpots: Map<String, Spots> = snapshot.beds.filter { it.areaId == area.id && it.place != null }.associate { it.id to it.place!!.spots() }.filterValues { it.isNotEmpty() }
    val beds = snapshot.beds.filter { it.id in bedSpots }
    internal val sectionSpots: Map<String, Spots> = snapshot.garden.sections.associate { section ->
        section.id to section.cellsOn(area.id).flatMapTo(HashSet()) { cell -> (0 until PER_METRE * PER_METRE).map { spot(cell.col * PER_METRE + it % PER_METRE, cell.row * PER_METRE + it / PER_METRE) } }
        // One that is a bed and nothing else is only shown as the bed.
    }.filterValues { all -> all.isNotEmpty() && bedSpots.values.none { alike(it, all) } }
    val sections = snapshot.garden.sections.filter { it.id in sectionSpots }.sortedBy { it.number }

    /** The section most of a bed lies in. */
    fun sectionOf(bed: Bed): GardenSection? = sections.firstOrNull { sectionSpots.getValue(it.id).common(bedSpots.getValue(bed.id)) * 2 > bedSpots.getValue(bed.id).size }
    fun metres(section: GardenSection) = sectionSpots.getValue(section.id).metres()
    fun metres(bed: Bed) = bed.place!!.width * bed.place.height

    internal companion object {
        /** Whether they are the same place, drawn a little differently. */
        fun alike(a: Spots, b: Spots) = a.common(b).let { it >= 0.7 * (a.size + b.size - it) }
    }
}

enum class Share { None, Part, Whole }

/**
 * What a circuit waters on an area, as places that can be chosen: whole sections, and beds, each on its own. A bed standing in a
 * section doesn't make the section watered, nor does a whole section stand for the beds in it. Pipes aren't touched here.
 */
class Watering(private val ground: WaterableGround, private val all: Utilities, private val circuitId: String) {
    private val patches = all.lines.filter { it.circuitId == circuitId && it.areaId == ground.area.id && it.kind == WaterLineKind.Watered }.associateWith { it.watered() }
    /** Patches drawn over a bed, by the bed. */
    private val ofBeds: Map<String, List<WaterLine>> = ground.bedSpots.mapValues { (_, bed) -> patches.filterValues { WaterableGround.alike(it, bed) }.keys.toList() }
    private val others = patches.filterKeys { patch -> ofBeds.values.none { patch in it } }
    private val covered: Spots = others.values.flatMapTo(HashSet()) { it }

    private val whole = ground.sections.filter { section -> ground.sectionSpots.getValue(section.id).let { it.common(covered) >= 0.9 * it.size } }

    fun has(bed: Bed): Boolean {
        if (ofBeds.getValue(bed.id).isNotEmpty()) return true
        val spots = ground.bedSpots.getValue(bed.id)
        return spots.common(covered) * 2 >= spots.size && whole.none { ground.sectionSpots.getValue(it.id).common(spots) * 2 >= spots.size }
    }

    private val chosenBeds = ground.beds.filter(::has)

    private val shares = ground.sections.associate { section ->
        val beds = chosenBeds.flatMapTo(HashSet()) { ground.bedSpots.getValue(it.id) }
        section.id to when {
            section in whole -> Share.Whole
            // Edges drawn by hand go a little over.
            ground.sectionSpots.getValue(section.id).count { it in covered && it !in beds } >= 2 * PER_METRE -> Share.Part
            else -> Share.None
        }
    }

    fun of(section: GardenSection): Share = shares.getValue(section.id)

    fun with(bed: Bed, on: Boolean): Utilities = when {
        on == has(bed) -> all
        on -> all.with(outlineOf(bed))
        ofBeds.getValue(bed.id).isNotEmpty() -> ofBeds.getValue(bed.id).fold(all) { left, patch -> left.without(patch.id) }.let { left ->
            // A patch drawn over more than the bed may be there too.
            Watering(ground, left, circuitId).run { if (has(bed)) cut(ground.bedSpots.getValue(bed.id)) else left }
        }
        else -> cut(ground.bedSpots.getValue(bed.id))
    }

    /** Beds stay as they were chosen, whatever happens to the section around them. */
    fun with(section: GardenSection, on: Boolean): Utilities {
        val spots = ground.sectionSpots.getValue(section.id)
        val left = if (!on) cut(spots) else others.filterValues { it.common(spots) >= 0.95 * it.size }.keys.fold(all) { left, patch -> left.without(patch.id) }
        val kept = chosenBeds.filter { ofBeds.getValue(it.id).isEmpty() && ground.bedSpots.getValue(it.id).common(spots) > 0 }.fold(left) { now, bed -> now.with(outlineOf(bed)) }
        return if (on) outlines(spots).fold(kept) { now, points -> now.with(patch(points)) } else kept
    }

    private fun patch(points: List<LinePoint>) = WaterLine(UUID.randomUUID().toString(), ground.area.id, circuitId, WaterLineKind.Watered, points)

    private fun outlineOf(bed: Bed) = bed.place!!.run { patch(listOf(LinePoint(x, y), LinePoint(x + width, y), LinePoint(x + width, y + height), LinePoint(x, y + height))) }

    /** Takes a place out of all patches but those of beds. */
    private fun cut(place: Spots): Utilities = others.entries.fold(all) { now, (patch, spots) ->
        val rest = spots - place
        when {
            rest.size == spots.size -> now
            rest.size < 0.1 * spots.size -> now.without(patch.id)
            else -> outlines(rest).fold(now.without(patch.id)) { all, points -> all.with(patch(points)) }
        }
    }
}

/** Something a circuit waters; `within`: the section it stands in, where that isn't watered itself. */
data class WateredPlace(val name: String, val within: String? = null)

/** What the lines of a circuit pass or water on every area: whole sections or parts of them, and beds. */
fun Snapshot.placesOf(lines: List<WaterLine>): List<WateredPlace> = lines.groupBy { it.areaId }.flatMap { (id, some) ->
    val ground = WaterableGround(this, area(id) ?: return@flatMap emptyList())
    val one = "one"
    val watering = Watering(ground, Utilities(lines = some.map { it.copy(circuitId = one) }), one)
    val piped = some.filter { it.kind == WaterLineKind.Drip }.flatMap { it.samples() }
    val beds = ground.beds.filter { bed -> watering.has(bed) || piped.any { bed.place!!.has(it.x, it.y) } }
    val between = piped.filter { p -> ground.beds.none { it.place!!.has(p.x, p.y) } }.mapNotNullTo(HashSet()) { garden.sections.at(id, it.x, it.y)?.id }
    val sections = ground.sections.mapNotNull { section ->
        when {
            watering.of(section) == Share.Whole -> section to "${section.title} (cała strefa, ${squareMetres(ground.metres(section))})"
            watering.of(section) == Share.Part -> section to "${section.title} (część strefy)"
            section.id in between -> section to "${section.title} (linia kroplująca)"
            else -> null
        }
    }
    sections.map { WateredPlace(it.second) } + beds.map { bed ->
        WateredPlace("${bed.name} (${kindOf(bed)}, ${squareMetres(ground.metres(bed))})", ground.sectionOf(bed)?.takeIf { s -> sections.none { it.first == s } }?.title)
    }.sortedBy { it.within }
}

/** How much ground patches water together, without counting any of it twice. */
fun List<WaterLine>.wateredMetres(): Double =
    filter { it.kind == WaterLineKind.Watered }.groupBy { it.areaId }.values.sumOf { some -> some.flatMapTo(HashSet()) { it.watered() }.metres() }

/** Lines around squares. A place with a hole in it is cut in two, as an outline can't have holes. */
private fun outlines(spots: Spots): List<List<LinePoint>> {
    val left = HashSet(spots)
    val found = ArrayList<List<LinePoint>>()
    while (left.isNotEmpty()) {
        val start = left.first()
        val part = hashSetOf(start)
        left -= start
        val next = ArrayDeque(listOf(start))
        while (next.isNotEmpty()) {
            val at = next.removeFirst()
            for (beside in listOf(spot(at.col + 1, at.row), spot(at.col, at.row + 1), at - 1, at - ROW)) if (left.remove(beside)) { part += beside; next += beside }
        }
        // Crumbs left at the edges.
        if (part.size < PER_METRE && part.size < spots.size) continue
        val loops = loops(part)
        if (loops.size == 1) {
            found += loops[0].map { LinePoint(it.col.toDouble() / PER_METRE, it.row.toDouble() / PER_METRE) }
        } else {
            val columns = part.minOf { it.col }..part.maxOf { it.col }
            val cut = loops.map { loop -> loop.minOf { it.col } }.firstOrNull { it > columns.first } ?: ((columns.first + columns.last + 1) / 2)
            val (a, b) = part.partition { it.col < cut }
            found += outlines(a.toSet()) + outlines(b.toSet())
        }
    }
    return found
}

/** The edges of squares joined into loops, only with the points where they turn. */
private fun loops(part: Spots): List<List<Int>> {
    val edges = HashMap<Int, MutableList<Int>>()
    fun edge(from: Int, to: Int) { edges.getOrPut(from) { ArrayList(2) } += to }
    for (at in part) {
        val (right, below) = at + 1 to at + ROW
        if (at - ROW !in part) edge(at, right)
        if (at + 1 !in part) edge(right, below + 1)
        if (at + ROW !in part) edge(below + 1, below)
        if (at.col == 0 || at - 1 !in part) edge(below, at)
    }
    val loops = ArrayList<List<Int>>()
    while (edges.isNotEmpty()) {
        val first = edges.keys.first()
        val loop = ArrayList<Int>()
        var at = first
        do {
            loop += at
            val to = edges.getValue(at)
            val next = to.removeAt(0)
            if (to.isEmpty()) edges -= at
            at = next
        } while (at != first)
        loops += loop.filterIndexed { i, one -> one - loop[(i + loop.size - 1) % loop.size] != loop[(i + 1) % loop.size] - one }
    }
    return loops
}
