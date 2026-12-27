package com.mwalczak.garden.data

import kotlin.math.hypot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class UtilityKind(val label: String, val water: Boolean = true) {
    @SerialName("tap") Tap("Kran"),
    @SerialName("source") Source("Inne źródło wody"),
    @SerialName("tank") Tank("Zbiornik"),
    @SerialName("sprinkler") Sprinkler("Zraszacz"),
    @SerialName("power") Power("Punkt zasilania", water = false),
}

/** A tap, a tank or a socket. With a `plantId` it is where that mark of the plan is. */
@Serializable
data class UtilityPoint(
    val id: String,
    val kind: UtilityKind,
    val name: String? = null,
    val notes: String? = null,
    val plantId: String? = null,
    val areaId: String,
    val x: Double,
    val y: Double,
    /** How far a sprinkler reaches, in metres. */
    val radius: Double? = null,
) {
    val title get() = name ?: kind.label
}

/** A drip circuit. Its number has nothing to do with the numbers of sections. */
@Serializable
data class WaterCircuit(val id: String, val number: Int, val name: String? = null, val notes: String? = null) {
    val title get() = "Obieg $number" + name?.let { " · $it" }.orEmpty()
}

@Serializable
enum class WaterLineKind(val label: String, /** The fewest points it can have. */ val least: Int) {
    /** Where the pipe really runs. */
    @SerialName("drip") Drip("Linia kroplująca", 2),

    /** The outline of what is more or less watered. */
    @SerialName("watered") Watered("Obszar podlewania", 3),
}

@Serializable
data class LinePoint(val x: Double, val y: Double)

@Serializable
data class WaterLine(val id: String, val areaId: String, val circuitId: String? = null, val kind: WaterLineKind, val points: List<LinePoint>) {
    /** Its pieces, with the one that closes an outline. */
    val pieces get() = points.zipWithNext() + if (kind == WaterLineKind.Watered && points.size > 2) listOf(points.last() to points.first()) else emptyList()
    val length get() = pieces.sumOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }

    /** Metres from a point to the nearest place on it. */
    fun distance(x: Double, y: Double): Double = pieces.minOfOrNull { (a, b) ->
        val (dx, dy) = b.x - a.x to b.y - a.y
        val along = if (dx == 0.0 && dy == 0.0) 0.0 else (((x - a.x) * dx + (y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        hypot(a.x + along * dx - x, a.y + along * dy - y)
    } ?: Double.MAX_VALUE

    /** Whether a point is inside the outline. */
    fun has(x: Double, y: Double): Boolean =
        kind == WaterLineKind.Watered && pieces.count { (a, b) -> (a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x } % 2 == 1

    /** Where its circuit is written: halfway along a pipe, or in the middle of an outline. */
    val middle: LinePoint
        get() {
            if (kind == WaterLineKind.Watered) return LinePoint(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size)
            var left = length / 2
            for ((a, b) in pieces) {
                val piece = hypot(a.x - b.x, a.y - b.y)
                if (left <= piece && piece > 0) return LinePoint(a.x + (b.x - a.x) * left / piece, a.y + (b.y - a.y) * left / piece)
                left -= piece
            }
            return points.last()
        }
}

/**
 * Where its circuit can be written, the best place first: from the middle of a pipe to its ends, or inside an outline, the farthest
 * from its edges, so that it isn't in the notch of one like an L.
 */
fun WaterLine.spots(): List<LinePoint> {
    if (kind == WaterLineKind.Drip) return listOf(middle) + samples().sortedBy { hypot(it.x - middle.x, it.y - middle.y) }.chunked(2).map { it[0] }.take(SPOTS)
    val (left, right) = points.minOf { it.x } to points.maxOf { it.x }
    val (top, bottom) = points.minOf { it.y } to points.maxOf { it.y }
    val step = maxOf(right - left, bottom - top) / 30
    if (step == 0.0) return listOf(middle)
    fun every(from: Double, to: Double) = generateSequence(from + step / 2) { it + step }.takeWhile { it < to }.toList()
    val inside = every(top, bottom).flatMap { y -> every(left, right).map { x -> LinePoint(x, y) } }.filter { has(it.x, it.y) }.sortedByDescending { distance(it.x, it.y) }
    val apart = ArrayList<LinePoint>()
    for (one in inside) if (apart.size < SPOTS && apart.none { hypot(it.x - one.x, it.y - one.y) < step * 3 }) apart += one
    return apart.ifEmpty { listOf(middle) }
}

private const val SPOTS = 12

/** Water and power on the plan, over the plants and the ground, which it doesn't change. */
@Serializable
data class Utilities(val circuits: List<WaterCircuit> = emptyList(), val points: List<UtilityPoint> = emptyList(), val lines: List<WaterLine> = emptyList()) {
    fun with(point: UtilityPoint) = copy(points = points.with(point) { it.id })
    fun with(line: WaterLine) = copy(lines = lines.with(line) { it.id })
    fun with(circuit: WaterCircuit) = copy(circuits = circuits.with(circuit) { it.id }.sortedBy { it.number })

    /** Without the point, line or circuit; the lines of a circuit stay, in none. */
    fun without(id: String) = Utilities(
        circuits.filter { it.id != id }, points.filter { it.id != id },
        lines.filter { it.id != id }.map { if (it.circuitId == id) it.copy(circuitId = null) else it },
    )

    val freeNumber get() = generateSequence(1) { it + 1 }.first { n -> circuits.none { it.number == n } }

    fun circuit(id: String?) = circuits.firstOrNull { it.id == id }

    /** What to send to make `before` this. */
    fun changesSince(before: Utilities) = UtilityChanges(
        delete = before.ids - ids.toSet(),
        circuits = circuits - before.circuits.toSet(), points = points - before.points.toSet(), lines = lines - before.lines.toSet(),
    )

    private val ids get() = circuits.map { it.id } + points.map { it.id } + lines.map { it.id }
}

private fun <T> List<T>.with(one: T, id: (T) -> String) = if (any { id(it) == id(one) }) map { if (id(it) == id(one)) one else it } else this + one

@Serializable
data class UtilityChanges(val delete: List<String>, val circuits: List<WaterCircuit>, val points: List<UtilityPoint>, val lines: List<WaterLine>) {
    val size get() = delete.size + circuits.size + points.size + lines.size
}

/** Marks on the area that may be a tap or a tank already: things rather than plants, that aren't points yet. */
fun Garden.marksToLink(utilities: Utilities, areaId: String): List<Plant> {
    val things = species.filter { it.kind == PlantKind.Structure }.mapTo(HashSet()) { it.id }
    val linked = utilities.points.mapNotNullTo(HashSet()) { it.plantId }
    return plants.filter { it.areaId == areaId && it.speciesId in things && it.id !in linked }
}

/** What the lines of a circuit pass or water: names of beds, and of sections, on every area. */
fun Snapshot.placesOf(lines: List<WaterLine>): List<String> {
    val points = lines.flatMap { line -> line.samples().map { line.areaId to it } }
    val inBeds = beds.filter { bed -> points.any { (area, p) -> area == bed.areaId && bed.place?.has(p.x, p.y) == true } }.map { it.name }
    val inSections = garden.sections.filter { section -> points.any { (area, p) -> garden.sections.at(area, p.x, p.y)?.id == section.id } }.map { it.title }
    return inSections + inBeds
}

/** Points every half a metre along a pipe, or inside an outline. */
private fun WaterLine.samples(): List<LinePoint> = when (kind) {
    WaterLineKind.Drip -> pieces.flatMap { (a, b) ->
        val steps = 1 + (hypot(a.x - b.x, a.y - b.y) * 2).toInt()
        (0..steps).map { LinePoint(a.x + (b.x - a.x) * it / steps, a.y + (b.y - a.y) * it / steps) }
    }
    WaterLineKind.Watered -> {
        fun every(from: Double, to: Double) = generateSequence(from + 0.25) { it + 0.5 }.takeWhile { it < to }.toList()
        every(points.minOf { it.y }, points.maxOf { it.y }).flatMap { y -> every(points.minOf { it.x }, points.maxOf { it.x }).map { LinePoint(it, y) } }.filter { has(it.x, it.y) } + middle
    }
}

/** As saved, with the linked points where their marks are now, and without those whose mark left the plan. */
fun Snapshot.utilitiesNow(): Utilities {
    val marks = garden.plants.associateBy { it.id }
    return utilities.copy(
        points = utilities.points.mapNotNull { point ->
            if (point.plantId == null) point else marks[point.plantId]?.let { point.copy(areaId = it.areaId, x = it.x, y = it.y) }
        },
    )
}
