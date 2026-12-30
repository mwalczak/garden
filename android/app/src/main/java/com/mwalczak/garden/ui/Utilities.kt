package com.mwalczak.garden.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.PropaneTank
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Area
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.LinePoint
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.Share
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Utilities
import com.mwalczak.garden.data.UtilityKind
import com.mwalczak.garden.data.UtilityPoint
import com.mwalczak.garden.data.WaterCircuit
import com.mwalczak.garden.data.WaterLine
import com.mwalczak.garden.data.WaterLineKind
import com.mwalczak.garden.data.WaterableGround
import com.mwalczak.garden.data.Watering
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.kindOf
import com.mwalczak.garden.data.marksToLink
import com.mwalczak.garden.data.placesOf
import com.mwalczak.garden.data.spots
import com.mwalczak.garden.data.squareMetres
import com.mwalczak.garden.data.utilitiesNow
import com.mwalczak.garden.data.wateredMetres
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

private val WaterColor = Color(0xFF0B5A94)
private val PowerColor = Color(0xFFA65300)
private val NoCircuit = Color(0xFF4F6B7D)

/** Of circuits, by number. None is like the colour of power. */
private val CIRCUITS = listOf(0xFF1277C4, 0xFF7B3FB5, 0xFF00806E, 0xFFC2306E, 0xFF4F5FD0, 0xFF3F7D20).map(::Color)

private val UtilityKind.color get() = if (water) WaterColor else PowerColor
private val WaterCircuit?.color get() = if (this == null) NoCircuit else CIRCUITS[(number - 1).mod(CIRCUITS.size)]

/** Material has no tap. */
private val TapIcon = ImageVector.Builder("Tap", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes("M7,3h9v2.2h-3.3V8H14a6,6 0,0 1,6 6v1.5h-4.2V14a1.8,1.8 0,0 0,-1.8 -1.8H8v1.3H4V6.7h4V8h2.300V5.2H7z M17.900,17.300c1.300,1.500 1.900,2.300 1.900,3.100a1.900,1.900 0,0 1,-3.800 0c0,-0.8 0.6,-1.6 1.900,-3.100z"),
    fill = SolidColor(Color.Black),
).build()

private class UtilityIcons(private val points: Map<UtilityKind, VectorPainter>, val drop: VectorPainter) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; color = 0xFFFFFFFF.toInt() }

    fun of(kind: UtilityKind) = points.getValue(kind)
}

@Composable
private fun rememberUtilityIcons(): UtilityIcons {
    val points = UtilityKind.entries.associateWith {
        rememberVectorPainter(
            when (it) {
                UtilityKind.Tap -> TapIcon
                UtilityKind.Source -> Icons.Rounded.Waves
                UtilityKind.Tank -> Icons.Rounded.PropaneTank
                UtilityKind.Sprinkler -> Icons.Rounded.Shower
                UtilityKind.Power -> Icons.Rounded.Bolt
            },
        )
    }
    val drop = rememberVectorPainter(Icons.Rounded.WaterDrop)
    return remember(points.values.toList(), drop) { UtilityIcons(points, drop) }
}

private fun DrawScope.icon(painter: VectorPainter, at: Offset, size: Float, color: Color) =
    translate(at.x - size / 2, at.y - size / 2) { with(painter) { draw(Size(size, size), colorFilter = ColorFilter.tint(color)) } }

/** The same size however close the plan is. */
private fun DrawScope.point(icons: UtilityIcons, kind: UtilityKind, at: Offset, radius: Float, chosen: Boolean) {
    drawCircle(if (chosen) kind.color else Color.White, radius, at)
    drawCircle(kind.color, radius, at, style = Stroke(2.dp.toPx()))
    if (chosen) drawCircle(Clay, radius + 3.dp.toPx(), at, style = Stroke(3.dp.toPx()))
    icon(icons.of(kind), at, radius * 1.4f, if (chosen) Color.White else kind.color)
}

private fun dashes(length: Float) = PathEffect.dashPathEffect(floatArrayOf(length, length * 0.7f))

/** A pipe is a full line with its drippers, what is only more or less watered a patch with a broken edge. */
private fun DrawScope.line(kind: WaterLineKind, points: List<Offset>, color: Color, alpha: Float, strong: Boolean) {
    val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
    if (kind == WaterLineKind.Watered) {
        if (points.size > 2) path.close()
        drawPath(path, color, alpha * if (strong) 0.32f else 0.18f)
        drawPath(path, color, alpha, Stroke((if (strong) 3 else 2).dp.toPx(), pathEffect = dashes(7.dp.toPx())))
        return
    }
    val width = (if (strong) 6 else 4).dp.toPx()
    drawPath(path, Color.White, alpha * 0.9f, Stroke(width + 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, alpha, Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Color.White, alpha, Stroke(width * 0.45f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 9.dp.toPx()))))
}

/** How large the sign of a circuit is, `scale` times the usual. */
private fun DrawScope.badgeSize(icons: UtilityIcons, circuit: WaterCircuit, scale: Float = 1f): Size {
    icons.paint.textSize = 12.sp.toPx() * scale
    val height = icons.paint.textSize * 1.6f
    return Size(height * 1.3f + icons.paint.measureText("${circuit.number}"), height)
}

/** A drop with the circuit's number. */
private fun DrawScope.badge(icons: UtilityIcons, circuit: WaterCircuit, at: Offset, alpha: Float = 1f, scale: Float = 1f) {
    val (width, height) = badgeSize(icons, circuit, scale)
    val number = "${circuit.number}"
    val drop = height * 0.7f
    val from = at - Offset(width / 2, height / 2)
    drawRoundRect(Color.White, from - Offset(1.5.dp.toPx(), 1.5.dp.toPx()), Size(width + 3.dp.toPx(), height + 3.dp.toPx()), CornerRadius(height), alpha = alpha)
    drawRoundRect(circuit.color, from, Size(width, height), CornerRadius(height / 2), alpha = alpha)
    icon(icons.drop, from + Offset(height * 0.25f + drop / 2, height / 2), drop, Color.White)
    drawContext.canvas.nativeCanvas.drawText(number, from.x + height * 0.3f + drop, at.y - (icons.paint.ascent() + icons.paint.descent()) / 2, icons.paint)
}

private class Badge(val line: WaterLine, val circuit: WaterCircuit, val at: Offset, val scale: Float)

/**
 * A sign for each line, within what it waters and off the points and other signs. Where there is no room it gets smaller, and at
 * last covers something, but never moves out of its line.
 */
private fun DrawScope.placeBadges(icons: UtilityIcons, lines: List<WaterLine>, all: Utilities, camera: PlanCamera, spots: Map<String, List<LinePoint>>, points: List<Offset>): List<Badge> {
    val radius = 14.dp.toPx()
    val taken = points.mapTo(ArrayList()) { Rect(it, radius) }
    return lines.mapNotNull { line ->
        val circuit = all.circuit(line.circuitId) ?: return@mapNotNull null
        val places = spots[line.id]?.map { camera.toScreen(it.x, it.y) }?.ifEmpty { null } ?: return@mapNotNull null
        fun box(at: Offset, scale: Float) = badgeSize(icons, circuit, scale).let { Rect(at - Offset(it.width / 2, it.height / 2), it) }
        fun within(box: Rect) = line.kind == WaterLineKind.Drip ||
            listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).all { corner -> camera.at(corner).let { (x, y) -> line.has(x, y) } } && line.points.none { camera.toScreen(it.x, it.y) in box }
        val (at, scale) = listOf(1f, 0.85f, 0.7f).firstNotNullOfOrNull { scale ->
            places.firstOrNull { at -> box(at, scale).let { box -> within(box) && taken.none { it.overlaps(box) } } }?.let { it to scale }
        } ?: ((places.firstOrNull { at -> box(at, 0.7f).let { box -> taken.none { it.overlaps(box) } } } ?: places[0]) to 0.7f)
        taken += box(at, scale)
        Badge(line, circuit, at, scale)
    }
}

/** What a touch of the plan adds. */
private sealed interface Adding {
    data class Point(val kind: UtilityKind) : Adding
    data class Line(val kind: WaterLineKind, val points: List<LinePoint> = emptyList()) : Adding
}

/** To 5 cm, within the area. */
private fun Area.place(x: Double, y: Double): LinePoint {
    fun near(n: Double, side: Int) = ((n * 20).roundToInt() / 20.0).coerceIn(0.0, side.toDouble())
    return LinePoint(near(x, width), near(y, height))
}

/**
 * The plan with water, power or both in front and everything else grey behind them. Changes are kept here until they are saved,
 * all together, or given up. They are never of the plants, the ground or the sections.
 */
@Composable
fun ColumnScope.UtilitiesPlan(
    snapshot: Snapshot, area: Area, camera: PlanCamera, sections: List<GardenSection>, water: Boolean, power: Boolean, onArea: (String) -> Unit, onOff: () -> Unit,
    /** What stands above the plan while nothing is being changed; it is given what begins that. */ tools: @Composable (onEdit: () -> Unit) -> Unit,
) {
    val ui = LocalUi.current
    val icons = rememberUtilityIcons()
    val saved = remember(snapshot.utilities, snapshot.garden.plants) { snapshot.utilitiesNow() }
    /** As it was when changing began, and as it is now. */
    var before by remember { mutableStateOf(saved) }
    var draft by remember { mutableStateOf<Utilities?>(null) }
    val editing = draft != null
    val all = draft ?: saved
    /** The id of a point, a line or a circuit. */
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    /** Which point of the chosen line. */
    var vertex by remember { mutableStateOf<Int?>(null) }
    var adding by remember { mutableStateOf<Adding?>(null) }
    var leaving by remember { mutableStateOf(false) }
    /** The places watered by the chosen circuit are being chosen. */
    var watering by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf<UtilityPoint?>(null) }
    var numbering by remember { mutableStateOf<WaterCircuit?>(null) }
    /** The circuit new lines go to. */
    var last by remember { mutableStateOf<String?>(null) }
    val points = all.points.filter { it.areaId == area.id && if (it.kind.water) water else power }
    val lines = if (water) all.lines.filter { it.areaId == area.id } else emptyList()
    val spots = remember(lines) { lines.associate { it.id to it.spots() } }
    val beds = snapshot.beds.filter { it.areaId == area.id }
    val point = points.firstOrNull { it.id == chosen }
    val line = lines.firstOrNull { it.id == chosen }
    val circuit = all.circuit(line?.circuitId ?: chosen).takeIf { water }
    val changes = draft?.changesSince(before)
    /** The draft and what was being added to it. */
    val steps = remember { Steps<Pair<Utilities?, Adding?>>() }
    var on by remember { mutableStateOf(area.id) }

    fun keep() = steps.keep(draft to adding, area.id)
    fun change(new: Utilities) {
        keep()
        draft = new
    }
    fun undo() {
        val (state, areaId) = steps.back(draft to adding) ?: return
        draft = state.first
        adding = state.second
        vertex = null
        on = areaId
        onArea(areaId)
    }
    /** Points of a line not yet ended can be brought back. */
    fun stopAdding() {
        if ((adding as? Adding.Line)?.points?.isNotEmpty() == true) keep()
        adding = null
    }
    fun choose(id: String?) {
        chosen = id
        vertex = null
        all.circuit(id)?.let { last = id }
    }
    /** Only the panel is put away: the layer, what is chosen and the place on the plan stay. */
    var folded by rememberSaveable { mutableStateOf(false) }
    fun edit() {
        folded = false
        before = saved
        draft = saved
        ui.nav.editingPlan = true
    }
    fun leave() {
        draft = null
        steps.clear()
        adding = null
        watering = false
        vertex = null
        ui.nav.editingPlan = false
    }
    fun add(point: UtilityPoint) {
        change(all.with(point))
        adding = null
        choose(point.id)
        describing = point
    }
    LaunchedEffect(area.id) {
        if (on != area.id) {
            adding = null
            vertex = null
            on = area.id
        }
    }
    BackHandler(!editing && chosen != null) { choose(null) }
    BackHandler(editing) { if (changes?.size == 0) leave() else leaving = true }
    BackHandler(adding != null) { stopAdding() }
    BackHandler(watering) { watering = false }

    /** The point there, or else a pipe, or else a watered patch. */
    fun at(x: Double, y: Double, slop: Double): String? =
        points.map { it to hypot(it.x - x, it.y - y) }.filter { it.second <= slop }.minByOrNull { it.second }?.first?.id
            ?: lines.filter { it.kind == WaterLineKind.Drip }.map { it to it.distance(x, y) }.filter { it.second <= slop }.minByOrNull { it.second }?.first?.id
            ?: lines.filter { it.has(x, y) }.minByOrNull { it.length }?.id
    fun vertexAt(x: Double, y: Double, slop: Double): Int? =
        line?.points?.withIndex()?.map { (i, p) -> i to hypot(p.x - x, p.y - y) }?.filter { it.second <= slop }?.minByOrNull { it.second }?.first
    fun touch(x: Double, y: Double, slop: Double): Boolean {
        if (watering) return true
        when (val what = adding) {
            is Adding.Point -> area.place(x, y).let { add(UtilityPoint(UUID.randomUUID().toString(), what.kind, areaId = area.id, x = it.x, y = it.y)) }
            is Adding.Line -> {
                keep()
                adding = what.copy(points = what.points + area.place(x, y))
            }
            null -> {
                val corner = if (editing) vertexAt(x, y, slop) else null
                if (corner != null) {
                    vertex = corner
                    return true
                }
                val found = at(x, y, slop)
                choose(found)
                // The number of a section can still be asked for its name.
                return found != null || editing
            }
        }
        return true
    }
    fun grab(x: Double, y: Double, slop: Double): ((Double, Double) -> Unit)? {
        if (adding != null || watering) return null
        var first = true
        /** The whole gesture is one change. */
        fun drag(new: Utilities) {
            if (first) keep()
            first = false
            draft = new
        }
        if (line != null) {
            vertexAt(x, y, slop)?.let { i ->
                val from = line.points[i]
                return { dx, dy ->
                    vertex = i
                    drag(all.with(line.copy(points = line.points.toMutableList().also { it[i] = area.place(from.x + dx, from.y + dy) })))
                }
            }
            val (i, middle) = line.pieces.map { (a, b) -> LinePoint((a.x + b.x) / 2, (a.y + b.y) / 2) }.withIndex().minByOrNull { (_, p) -> hypot(p.x - x, p.y - y) } ?: return null
            if (hypot(middle.x - x, middle.y - y) <= slop && line.points.size < 500) return { dx, dy ->
                vertex = i + 1
                drag(all.with(line.copy(points = line.points.toMutableList().also { it.add(i + 1, area.place(middle.x + dx, middle.y + dy)) })))
            }
        }
        val held = points.filter { it.plantId == null }.map { it to hypot(it.x - x, it.y - y) }.filter { it.second <= slop }.minWithOrNull(compareBy({ it.first.id != chosen }, { it.second }))?.first ?: return null
        return { dx, dy ->
            choose(held.id)
            area.place(held.x + dx, held.y + dy).let { drag(all.with(held.copy(x = it.x, y = it.y))) }
        }
    }

    if (!editing) tools { edit() }
    Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val linked = points.mapNotNullTo(HashSet()) { it.plantId }
        PlanCanvas(
            camera, snapshot.garden.plants.filter { it.areaId == area.id && it.id !in linked }, snapshot.species,
            beds = beds, sections = sections, quiet = true,
            over = {
                fun LinePoint.shown() = camera.toScreen(x, y)
                // Patches first, so that they don't cover pipes.
                val ordered = lines.sortedBy { it.kind != WaterLineKind.Watered }
                fun faded(one: WaterLine) = circuit != null && one.circuitId != circuit.id
                fun draw(one: WaterLine) = line(one.kind, one.points.map { it.shown() }, all.circuit(one.circuitId).color, if (faded(one)) 0.3f else 1f, one.id == chosen || circuit != null && one.circuitId == circuit.id)
                for (one in ordered) if (one.kind == WaterLineKind.Watered) draw(one)
                for (p in points) p.radius?.let {
                    val at = camera.toScreen(p.x, p.y)
                    drawCircle(WaterColor, it.toFloat() * camera.scale, at, alpha = 0.12f)
                    drawCircle(WaterColor, it.toFloat() * camera.scale, at, style = Stroke(1.5.dp.toPx(), pathEffect = dashes(5.dp.toPx())))
                }
                bedEdges(beds, camera)
                for (one in ordered) if (one.kind == WaterLineKind.Drip) draw(one)
                // It would cover the points that can be dragged.
                val signed = ordered.filter { !editing || it.id != chosen }
                for (sign in placeBadges(icons, signed, all, camera, spots, points.map { camera.toScreen(it.x, it.y) })) badge(icons, sign.circuit, sign.at, if (faded(sign.line)) 0.4f else 1f, sign.scale)
                for (p in points) point(icons, p.kind, camera.toScreen(p.x, p.y), 13.dp.toPx(), p.id == chosen)
                if (editing && line != null) {
                    for ((a, b) in line.pieces) (a.shown() + b.shown()).let { drawCircle(Color.White, 5.dp.toPx(), it / 2f); drawCircle(Clay, 5.dp.toPx(), it / 2f, style = Stroke(1.5.dp.toPx())) }
                    line.points.forEachIndexed { i, p ->
                        drawCircle(if (i == vertex) Clay else Color.White, 8.dp.toPx(), p.shown())
                        drawCircle(Clay, 8.dp.toPx(), p.shown(), style = Stroke(2.5.dp.toPx()))
                    }
                }
                (adding as? Adding.Line)?.let { new ->
                    line(new.kind, new.points.map { it.shown() }, Clay, 1f, strong = false)
                    for (p in new.points) drawCircle(Clay, 6.dp.toPx(), p.shown())
                }
            },
            // Not references to the functions: those are equal whatever they see, so an old one would be kept.
            onTouch = { x, y, slop -> touch(x, y, slop) }, grab = if (editing) { x, y, slop -> grab(x, y, slop) } else null,
        ) { _, _, _ -> }
        if (editing) FilledTonalIconButton({ camera.fit() }, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(Icons.Rounded.FitScreen, "Pokaż całość") }
        SnackbarHost(ui.snackbar, Modifier.align(Alignment.BottomCenter))
    }
    val layer = if (water && power) "Woda i prąd" else if (water) "Woda" else "Prąd"
    FoldingPanel(if (!folded || editing) layer else point?.title ?: circuit?.title ?: line?.kind?.label ?: layer, folded && !editing, { folded = it }, foldable = !editing) {
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            val what = adding
            if (point != null || circuit != null || line != null || what != null) Heading(
                when {
                    what is Adding.Point -> "Nowy: ${what.kind.label.lowercase()}"
                    what is Adding.Line -> if (what.kind == WaterLineKind.Drip) "Nowa linia kroplująca" else "Nowy obszar podlewania"
                    point != null -> point.title
                    line != null -> line.kind.label
                    watering -> "Obszary podlewania: ${circuit!!.title}"
                    else -> circuit!!.title
                },
                { if (point != null && what == null) UtilityMark(icons, point.kind) else if (circuit != null && what == null) CircuitMark(icons, circuit) },
            ) { if (what != null) stopAdding() else if (watering) watering = false else choose(null) }
            when {
                what is Adding.Point -> {
                    Text("Dotknij na planie miejsca, w którym jest. Potem możesz je nazwać i przesunąć.")
                    Marks(snapshot, all, area, "Albo wybierz znacznik, który już jest na planie:") { plant ->
                        add(UtilityPoint(UUID.randomUUID().toString(), what.kind, plantId = plant.id, areaId = area.id, x = plant.x, y = plant.y))
                    }
                }
                what is Adding.Line -> {
                    Text(
                        if (what.kind == WaterLineKind.Drip) "Dotykaj po kolei miejsc, przez które naprawdę biegnie przewód." else "Dotykaj po kolei rogów orientacyjnego obszaru, który jest podlewany.",
                    )
                    Button(
                        {
                            val into = all.circuit(last)?.id ?: all.circuits.singleOrNull()?.id
                            val new = WaterLine(UUID.randomUUID().toString(), area.id, into, what.kind, what.points)
                            change(all.with(new))
                            adding = null
                            choose(new.id)
                        },
                        enabled = what.points.size >= what.kind.least,
                    ) { Text("Gotowe") }
                }
                point != null -> PointDetails(snapshot, point)
                watering && circuit != null -> WateringChoice(snapshot, area, all, circuit) { change(it) }
                line != null || circuit != null -> LineDetails(snapshot, all, line, circuit) {
                    val id = circuit!!.id
                    if (!editing) edit()
                    choose(id)
                    watering = true
                }
                !editing -> Overview(snapshot, all, icons, points, lines, all.circuits.takeIf { water }.orEmpty(), onOff) { choose(it) }
            }
            if (editing && what == null && !watering) when {
                point != null -> {
                    Text(if (point.plantId == null) "Przeciągnij, żeby przesunąć." else "Stoi tam, gdzie jego znacznik na planie. Usunięcie stąd nie usuwa znacznika.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ describing = point }) { Text("Nazwa i opis") }
                        TextButton({ change(all.without(point.id)); choose(null) }) { Text("Usuń: ${point.kind.label.lowercase()}", color = MaterialTheme.colorScheme.error) }
                    }
                    if (point.plantId == null) Marks(snapshot, all, area, "Jest już na planie jako znacznik? Powiąż je:") { change(all.with(point.copy(plantId = it.id, x = it.x, y = it.y))) }
                }
                line != null -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        fun put(id: String?) {
                            change(all.with(line.copy(circuitId = id)))
                            last = id
                        }
                        for (one in all.circuits) FilterChip(line.circuitId == one.id, { put(one.id) }, { Text(one.title) }, leadingIcon = { CircuitMark(icons, one) })
                        FilterChip(line.circuitId == null, { put(null) }, { Text("Bez obiegu") })
                        AssistChip({ numbering = WaterCircuit(UUID.randomUUID().toString(), all.freeNumber) }, { Text("Nowy obieg") })
                    }
                    Text("Przeciągnij punkt, żeby go przesunąć, albo małą kropkę między punktami, żeby dodać nowy.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vertex?.takeIf { it in line.points.indices && line.points.size > line.kind.least }?.let { i ->
                            TextButton({ change(all.with(line.copy(points = line.points.filterIndexed { at, _ -> at != i }))); vertex = null }) { Text("Usuń punkt", color = MaterialTheme.colorScheme.error) }
                        }
                        TextButton({ change(all.without(line.id)); choose(null) }) { Text(if (line.kind == WaterLineKind.Drip) "Usuń linię" else "Usuń obszar", color = MaterialTheme.colorScheme.error) }
                    }
                }
                circuit != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ numbering = circuit }) { Text("Numer i nazwa") }
                    TextButton({ change(all.without(circuit.id)); choose(null) }) { Text("Usuń obieg", color = MaterialTheme.colorScheme.error) }
                }
                else -> AddMenu(snapshot, all, icons, water, power, all.circuits, { adding = it }, { numbering = WaterCircuit(UUID.randomUUID().toString(), all.freeNumber) }) { choose(it) }
            }
        }
        if (changes != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Button({ ui.act({ leave(); ui.say("Zapisano.") }) { ui.app.gardens.saveUtilities(changes) } }, enabled = changes.size > 0 && adding == null && !ui.busy) { Text("Zapisz") }
            UndoButton(steps.any(draft to adding) && !ui.busy) { undo() }
            TextButton({ if (changes.size == 0) leave() else leaving = true }) { Text("Anuluj") }
            if (changes.size > 0) Text("Zmian: ${changes.size}", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
    describing?.let { one -> PointSheet(one, { describing = null }) { change(all.with(it)); describing = null } }
    numbering?.let { one ->
        CircuitSheet(one, all, { numbering = null }) { new ->
            numbering = null
            last = new.id
            // Made for a line, or on its own.
            change(all.with(new).let { if (line != null) it.with(line.copy(circuitId = new.id)) else it })
            if (line == null) choose(new.id)
        }
    }
    if (leaving) Confirm("Porzucić zmiany?", "Woda i prąd na planie będą takie jak przed zmianami.", "Porzuć", { leaving = false }) { choose(null); leave() }
}

@Composable
private fun Heading(title: String, mark: @Composable () -> Unit, onClose: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    mark()
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
}

@Composable
private fun UtilityMark(icons: UtilityIcons, kind: UtilityKind) = Canvas(Modifier.size(26.dp)) { point(icons, kind, center, 12.dp.toPx(), chosen = false) }

@Composable
private fun CircuitMark(icons: UtilityIcons, circuit: WaterCircuit) = Canvas(Modifier.size(if (circuit.number > 99) 52.dp else 42.dp, 26.dp)) { badge(icons, circuit, center) }

@Composable
private fun LineMark(kind: WaterLineKind) = Canvas(Modifier.size(32.dp, 20.dp)) {
    val edge = 4.dp.toPx()
    val points = if (kind == WaterLineKind.Drip) listOf(Offset(edge, size.height / 2), Offset(size.width - edge, size.height / 2))
    else listOf(Offset(2f, 2f), Offset(size.width - 2f, 2f), Offset(size.width - 2f, size.height - 2f), Offset(2f, size.height - 2f))
    line(kind, points, NoCircuit, 1f, strong = false)
}

/** Below the plan; it can be put away by a touch or a drag of its handle, which stays. */
@Composable
private fun FoldingPanel(title: String, folded: Boolean, onFold: (Boolean) -> Unit, foldable: Boolean, content: @Composable () -> Unit) = BottomPanel {
    Column(Modifier.fillMaxWidth()) {
        if (foldable) {
            val enough = with(LocalDensity.current) { 16.dp.toPx() }
            var moved by remember { mutableFloatStateOf(0f) }
            Column(
                Modifier.fillMaxWidth()
                    .draggable(rememberDraggableState { moved += it }, Orientation.Vertical, onDragStarted = { moved = 0f }, onDragStopped = { if (moved > enough) onFold(true) else if (moved < -enough) onFold(false) })
                    .clickable(onClickLabel = if (folded) "Rozwiń panel" else "Zwiń panel", role = Role.Button) { onFold(!folded) }.padding(16.dp, 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(32.dp, 4.dp).background(Line, CircleShape))
                Row(Modifier.heightIn(min = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(if (folded) "Rozwiń" else "Zwiń", color = Green, style = MaterialTheme.typography.labelLarge)
                    Icon(if (folded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Green)
                }
            }
        }
        if (!folded) Column(Modifier.fillMaxWidth().padding(16.dp, if (foldable) 0.dp else 12.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) { content() }
    }
}

/** The circuits of the whole garden, and what the signs mean, only of those on the area, when asked for. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Overview(snapshot: Snapshot, all: Utilities, icons: UtilityIcons, points: List<UtilityPoint>, lines: List<WaterLine>, circuits: List<WaterCircuit>, onOff: () -> Unit, onCircuit: (String) -> Unit) {
    val empty = points.isEmpty() && lines.isEmpty()
    var legend by rememberSaveable { mutableStateOf(false) }
    if (empty) Text("Na tej części ogrodu nic jeszcze nie zaznaczono. Dotknij ołówka, żeby dodać na przykład kran.", color = Muted)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        if (!empty) TextButton({ legend = !legend }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) {
            Text("Legenda")
            Icon(if (legend) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (legend) "Zwiń legendę" else "Rozwiń legendę")
        }
        TextButton(onOff, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Wyłącz warstwę") }
    }
    if (legend) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun Sign(label: String, mark: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            mark()
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        for (kind in UtilityKind.entries) if (points.any { it.kind == kind }) Sign(kind.label) { UtilityMark(icons, kind) }
        if (lines.any { it.kind == WaterLineKind.Drip }) Sign("Linia kroplująca") { LineMark(WaterLineKind.Drip) }
        if (lines.any { it.kind == WaterLineKind.Watered }) Sign("Obszar podlewania, orientacyjny") { LineMark(WaterLineKind.Watered) }
    }
    Circuits(snapshot, all, icons, circuits, onCircuit)
}

/** One under another by number, each with everything it waters. */
@Composable
private fun Circuits(snapshot: Snapshot, all: Utilities, icons: UtilityIcons, circuits: List<WaterCircuit>, onCircuit: (String) -> Unit) = Column {
    val places = remember(snapshot, all.lines) { all.lines.groupBy { it.circuitId }.mapValues { (_, lines) -> snapshot.placesOf(lines) } }
    for (one in circuits) Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Pokaż na planie", role = Role.Button) { onCircuit(one.id) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp),
    ) {
        CircuitMark(icons, one)
        Column(Modifier.weight(1f)) {
            Text(one.title, style = MaterialTheme.typography.titleSmall)
            for (place in places[one.id].orEmpty()) Text(place.name, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddMenu(snapshot: Snapshot, all: Utilities, icons: UtilityIcons, water: Boolean, power: Boolean, circuits: List<WaterCircuit>, onAdd: (Adding) -> Unit, onNewCircuit: () -> Unit, onCircuit: (String) -> Unit) {
    Text("Dotknij czegoś na planie, żeby to zmienić, albo dodaj:")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (kind in UtilityKind.entries) if (if (kind.water) water else power) AssistChip({ onAdd(Adding.Point(kind)) }, { Text(kind.label) }, leadingIcon = { UtilityMark(icons, kind) })
        if (water) {
            for (kind in WaterLineKind.entries) AssistChip({ onAdd(Adding.Line(kind)) }, { Text(kind.label) }, leadingIcon = { LineMark(kind) })
            AssistChip(onNewCircuit, { Text("Nowy obieg") })
        }
    }
    if (water) Circuits(snapshot, all, icons, circuits, onCircuit)
}

/** Things already on the plan that can stand for a point, instead of a second sign in the same place. */
@Composable
private fun Marks(snapshot: Snapshot, all: Utilities, area: Area, hint: String, onPick: (Plant) -> Unit) {
    val marks = snapshot.garden.marksToLink(all, area.id)
    if (marks.isEmpty()) return
    Text(hint, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (mark in marks) {
            val species = snapshot.species[mark.speciesId]
            val section = snapshot.garden.sections.at(area.id, mark.x, mark.y)
            AssistChip({ onPick(mark) }, { Text(listOfNotNull("${species?.emoji} ${species?.name}", section?.title).joinToString(" · ")) })
        }
    }
}

@Composable
private fun PointDetails(snapshot: Snapshot, point: UtilityPoint) {
    val ui = LocalUi.current
    val facts = listOfNotNull(
        point.kind.label.takeIf { point.name != null }, point.radius?.let { "zasięg ${decimal(it.toFloat())} m" }, snapshot.garden.sections.at(point.areaId, point.x, point.y)?.title,
    )
    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
    point.notes?.let { Text(it) }
    val mark = snapshot.plants[point.plantId]
    if (mark != null && !ui.nav.editingPlan) {
        val species = snapshot.species[mark.speciesId]
        mark.notes?.takeIf { point.notes == null }?.let { Text(it) }
        OutlinedButton({ ui.nav.open(Screen.Page(Subject(mark.speciesId, mark.id))) }) { Text("Otwórz znacznik ${species?.emoji} ${species?.name}") }
    }
}

/** Of a line and its circuit, or of a circuit alone, with everything it waters. */
@Composable
private fun LineDetails(snapshot: Snapshot, all: Utilities, line: WaterLine?, circuit: WaterCircuit?, onAreas: () -> Unit) {
    if (line != null) {
        Text(
            if (line.kind == WaterLineKind.Drip) "Rzeczywista trasa przewodu, ${decimal(line.length.toFloat())} m" else "Orientacyjnie, bez trasy przewodu",
            color = Muted, style = MaterialTheme.typography.bodyMedium,
        )
        if (LocalUi.current.nav.editingPlan) return
        Text(circuit?.title ?: "Nie należy do żadnego obiegu.", style = MaterialTheme.typography.titleSmall)
    }
    if (circuit == null) return
    val lines = all.lines.filter { it.circuitId == circuit.id }
    val pipes = lines.filter { it.kind == WaterLineKind.Drip }
    val places = remember(snapshot, lines) { snapshot.placesOf(lines) }
    circuit.notes?.let { Text(it) }
    if (lines.isEmpty()) Text("Nie ma jeszcze żadnej linii ani obszaru.", color = Muted)
    if (pipes.isNotEmpty()) Text("Cały obieg: ${decimal(pipes.sumOf { it.length }.toFloat())} m linii kroplującej", style = MaterialTheme.typography.bodyMedium)
    if (places.isNotEmpty()) Column {
        Text("Podlewa:", style = MaterialTheme.typography.titleSmall)
        for ((within, some) in places.groupBy { it.within }) {
            if (within != null) Text(if (within.first().isDigit()) "W strefie „$within”:" else "$within:", color = Muted, style = MaterialTheme.typography.bodyMedium)
            for (place in some) Text(place.name, Modifier.padding(start = if (within != null) 12.dp else 0.dp), style = MaterialTheme.typography.bodyMedium)
        }
        val metres = remember(lines) { lines.wateredMetres() }
        if (metres > 0) Text("Obszary łącznie: ${squareMetres(metres)}", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    val areas = lines.map { it.areaId }.distinct()
    if (areas.size > 1) Text("Części ogrodu: ${areas.mapNotNull { snapshot.area(it)?.name }.joinToString()}", style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onAreas) { Text("Edytuj obszary podlewania") }
}

/** What a circuit waters on this area: each section and each bed on its own. */
@Composable
private fun WateringChoice(snapshot: Snapshot, area: Area, all: Utilities, circuit: WaterCircuit, onChange: (Utilities) -> Unit) = Column {
    val ground = remember(snapshot, area) { WaterableGround(snapshot, area) }
    val watering = remember(ground, all, circuit.id) { Watering(ground, all, circuit.id) }
    @Composable
    fun Choice(name: String, about: String, state: ToggleableState, inside: Boolean = false, onClick: () -> Unit) = Row(
        Modifier.fillMaxWidth().triStateToggleable(state, role = Role.Checkbox, onClick = onClick).heightIn(min = 48.dp).padding(start = if (inside) 24.dp else 0.dp, top = NEAR, bottom = NEAR),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state, null)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
    @Composable
    fun Beds(beds: List<Bed>, inside: Boolean) {
        for (bed in beds) {
            val on = watering.has(bed)
            Choice(bed.name, "${snapshot.kindOf(bed)}, ${squareMetres(ground.metres(bed))}", ToggleableState(on), inside) { onChange(watering.with(bed, !on)) }
        }
    }
    Text("Zaznacz, co podlewa ten obieg. Zmieniasz tylko zasięg na planie, nie sterownik.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    if (ground.sections.isEmpty() && ground.beds.isEmpty()) Text("Na tej części ogrodu nie ma jeszcze stref, szklarni ani skrzyń.", color = Muted)
    val bySection = ground.beds.groupBy { ground.sectionOf(it)?.id }
    for (section in ground.sections) {
        val share = watering.of(section)
        Choice(
            "${section.title} (cała strefa)", squareMetres(ground.metres(section)) + if (share == Share.Part) ", teraz tylko część" else "",
            when (share) { Share.Whole -> ToggleableState.On; Share.Part -> ToggleableState.Indeterminate; Share.None -> ToggleableState.Off },
        ) { onChange(watering.with(section, share != Share.Whole)) }
        Beds(bySection[section.id].orEmpty(), inside = true)
    }
    Beds(bySection[null].orEmpty(), inside = false)
}

@Composable
private fun NameField(name: String, example: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) = OutlinedTextField(
    name, { onChange(it.take(100)) }, modifier, label = { Text("Nazwa (opcjonalnie)") }, placeholder = { Text(example) }, singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
private fun NotesField(notes: String, onChange: (String) -> Unit) = OutlinedTextField(
    notes, { onChange(it.take(2000)) }, Modifier.fillMaxWidth(), label = { Text("Opis (opcjonalnie)") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
private fun PointSheet(point: UtilityPoint, onClose: () -> Unit, onDone: (UtilityPoint) -> Unit) {
    var name by remember { mutableStateOf(point.name.orEmpty()) }
    var notes by remember { mutableStateOf(point.notes.orEmpty()) }
    var reach by remember { mutableStateOf(point.radius?.toString()?.removeSuffix(".0")?.replace('.', ',').orEmpty()) }
    val radius = reach.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.1..50.0 }
    val wrong = reach.isNotBlank() && radius == null
    // It is only noted here; the whole plan of water and power is saved at once.
    val saving = Saving(!wrong, "Gotowe") { onDone(point.copy(name = name.trim().ifEmpty { null }, notes = notes.trim().ifEmpty { null }, radius = radius)) }
    EditSheet(point.kind.label, listOf(name, notes, reach), onClose, saving) {
        NameField(name, if (point.kind == UtilityKind.Power) "Np. Gniazdko przy tarasie" else "Np. ${point.kind.label} przy tarasie") { name = it }
        if (point.kind == UtilityKind.Sprinkler) OutlinedTextField(
            reach, { reach = it.take(5) }, Modifier.fillMaxWidth(), label = { Text("Zasięg w metrach (opcjonalnie)") }, singleLine = true, isError = wrong,
            supportingText = if (wrong) ({ Text("Wpisz liczbę od 0,1 do 50.") }) else null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        NotesField(notes) { notes = it }
    }
}

@Composable
private fun CircuitSheet(circuit: WaterCircuit, all: Utilities, onClose: () -> Unit, onDone: (WaterCircuit) -> Unit) {
    var number by remember { mutableStateOf("${circuit.number}") }
    var name by remember { mutableStateOf(circuit.name.orEmpty()) }
    var notes by remember { mutableStateOf(circuit.notes.orEmpty()) }
    val wanted = number.toIntOrNull()?.takeIf { it in 1..999 }
    val taken = all.circuits.any { it.number == wanted && it.id != circuit.id }
    val saving = Saving(wanted != null && !taken, "Gotowe") { onDone(circuit.copy(number = wanted!!, name = name.trim().ifEmpty { null }, notes = notes.trim().ifEmpty { null })) }
    EditSheet(if (all.circuit(circuit.id) == null) "Nowy obieg" else "Zmień obieg", listOf(number, name, notes), onClose, saving) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                number, { number = it.filter(Char::isDigit).take(3) }, Modifier.width(96.dp), label = { Text("Numer") }, singleLine = true, isError = wanted == null || taken,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            NameField(name, "Np. Szklarnia i skrzynie", Modifier.weight(1f)) { name = it }
        }
        if (taken) Mistake("Obieg z tym numerem już jest.") else if (wanted == null) Mistake("Podaj numer od 1 do 999.")
        else Text("Numer obiegu nie ma związku z numerami stref.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        NotesField(notes) { notes = it }
    }
}
