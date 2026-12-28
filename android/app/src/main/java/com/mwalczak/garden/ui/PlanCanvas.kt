package com.mwalczak.garden.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Cell
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.PlanShown
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.border
import com.mwalczak.garden.data.pieces
import com.mwalczak.garden.data.strips
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Which part of the drawing is on screen: `scale` in pixels per metre, `offset` of the drawing's top left corner. */
@Stable
class PlanCamera(val view: PlanView) {
    var scale by mutableFloatStateOf(0f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var size by mutableStateOf(IntSize.Zero)
    private var wanted: (() -> Unit)? = null
    /** Lets the middle of the screen reach every corner, for putting a plant there. */
    var free by mutableStateOf(false)
    /** Where the drawing was on a screen of another size, until it is moved, so that it comes back there. */
    private val before = HashMap<IntSize, Offset>()

    private val fit get() = min(size.width.toFloat() / view.width, size.height.toFloat() / view.height) * 0.96f

    fun resized(new: IntSize) {
        if (new == size || new.width == 0 || new.height == 0) return
        val first = scale == 0f
        val old = size
        // What is in the middle stays there, also when the bars around the plan go away.
        val shift = if (old != IntSize.Zero && (free || centred)) Offset((new.width - old.width) / 2f, (new.height - old.height) / 2f) else Offset.Zero
        val whole = centred && scale == fit
        before[old] = offset
        size = new
        if (first) fit() else if (whole) scaleTo(fit) else moveTo(before[new].takeIf { !free } ?: (offset + shift))
        wanted?.invoke()
    }

    /** The plan has the screen for itself. Its size changes then, there and back, and what is shown should not. */
    var alone = false
        set(value) {
            field = value
            if (value) centred = true
        }
    private var centred = false

    private fun scaleTo(new: Float) {
        scale = new
        moveTo(Offset.Zero)
    }

    fun fit() {
        before.clear()
        scaleTo(fit)
    }

    fun zoom(centre: Offset, pan: Offset, by: Float) {
        before.clear()
        if (!alone) centred = false
        val new = (scale * by).coerceIn(min(fit, scale), max(fit * 12, 60f))
        val moved = centre - (centre - offset) * (new / scale) + pan
        scale = new
        moveTo(moved)
    }

    private fun moveTo(to: Offset) {
        fun hold(at: Float, drawing: Float, screen: Int) = when {
            free -> at.coerceIn(screen / 2f - drawing, screen / 2f)
            drawing <= screen -> (screen - drawing) / 2
            else -> at.coerceIn(screen - drawing, 0f)
        }
        offset = Offset(hold(to.x, view.width * scale, size.width), hold(to.y, view.height * scale, size.height))
    }

    /** What is on screen now, to be put back later. */
    fun shown(water: Boolean, power: Boolean) = PlanShown(view.area.id, view.turned, scale, offset.x, offset.y, water, power)

    fun put(shown: PlanShown) {
        if (size == IntSize.Zero) {
            wanted = { put(shown) }
            return
        }
        wanted = null
        before.clear()
        centred = alone
        if (shown.scale == 0f) return fit()
        scale = shown.scale
        moveTo(Offset(shown.x, shown.y))
    }

    /** Puts a point of the area in the middle, close enough to see what is around it. */
    fun centreOn(x: Double, y: Double) {
        if (size == IntSize.Zero) {
            wanted = { centreOn(x, y) }
            return
        }
        wanted = null
        before.clear()
        // Also once the panel about it has taken some of the room.
        centred = true
        scale = max(scale, min(fit * 12, size.width / 10f))
        val (dx, dy) = view.toDrawing(x, y)
        moveTo(Offset(size.width / 2f - dx.toFloat() * scale, size.height / 2f - dy.toFloat() * scale))
    }

    /** Shows these square metres as large as they fit, with one of them in the middle. */
    fun show(cells: List<CellPosition>) {
        if (cells.isEmpty()) return
        if (size == IntSize.Zero) {
            wanted = { show(cells) }
            return
        }
        wanted = null
        before.clear()
        centred = true
        val points = cells.map { (row, col) -> view.toDrawing(col + 0.5, row + 0.5) }
        val (left, right) = points.minOf { it.first } to points.maxOf { it.first }
        val (top, bottom) = points.minOf { it.second } to points.maxOf { it.second }
        scale = min(size.width / (right - left + 1), size.height / (bottom - top + 1)).toFloat().times(0.85f).coerceIn(fit, max(fit * 12, 60f))
        val (x, y) = points.minBy { hypot(it.first - (left + right) / 2, it.second - (top + bottom) / 2) }
        moveTo(Offset(size.width / 2f - x.toFloat() * scale, size.height / 2f - y.toFloat() * scale))
    }

    /** Keeps which part is shown, for coming back to the plan. */
    companion object {
        fun saver(view: PlanView) = listSaver<PlanCamera, Float>(
            save = { listOf(it.scale, it.offset.x, it.offset.y) },
            restore = { (scale, x, y) -> PlanCamera(view).also { it.scale = scale; it.offset = Offset(x, y) } },
        )
    }

    /** Where a point of the area is on the screen. */
    fun toScreen(x: Double, y: Double): Offset = view.toDrawing(x, y).let { (dx, dy) -> Offset(offset.x + dx.toFloat() * scale, offset.y + dy.toFloat() * scale) }

    /** The point of the area in the middle of the screen. */
    fun centre(): Pair<Double, Double> = at(Offset(size.width / 2f, size.height / 2f))

    fun at(point: Offset): Pair<Double, Double> =
        view.toArea(((point.x - offset.x) / scale).toDouble(), ((point.y - offset.y) / scale).toDouble())
}

/** The plant at a point: the smallest one there, or else the nearest within a fingertip (`slop` metres). */
fun plantAt(plants: List<Plant>, x: Double, y: Double, slop: Double): Plant? {
    fun distance(p: Plant) = hypot(p.x - x, p.y - y)
    return plants.filter { distance(it) <= it.spread / 2 }.minByOrNull { it.spread }
        ?: plants.filter { distance(it) <= it.spread / 2 + slop }.minByOrNull { distance(it) - it.spread / 2 }
}

private data class Marked(val section: GardenSection, val cells: List<CellPosition>, val sides: List<Pair<Pair<Int, Int>, Pair<Int, Int>>>, val pieces: List<List<CellPosition>>)

/** An area seen from above. One finger moves it, two zoom, a tap picks a plant. */
@Composable
fun PlanCanvas(
    camera: PlanCamera,
    plants: List<Plant>,
    species: Map<String, Species>,
    modifier: Modifier = Modifier,
    selected: String? = null,
    /** Plants to point out; the others fade. */
    highlighted: Set<String>? = null,
    /** Numbers to put by some plants. */
    numbered: Map<String, Int> = emptyMap(),
    beds: List<Bed> = emptyList(),
    selectedBed: String? = null,
    sections: List<GardenSection> = emptyList(),
    /** What covers the ground, when it isn't as in the camera's area. */
    zones: List<Cell>? = null,
    selectedSection: String? = null,
    /** While cells are being marked, one finger marks them, and only two move the plan. `Boolean`: the finger has just begun. */
    onMark: ((List<CellPosition>, Boolean) -> Unit)? = null,
    /** While plants are being moved: a plant dragged with one finger, where it is now. `Boolean`: the finger has just begun. Without it no gesture moves plants. */
    onDrag: ((Plant, Boolean) -> Unit)? = null,
    /** A finger held at a point of the area, whatever is there; `false` when nothing answers to it, and it counts as a tap. */
    onHold: ((Double, Double) -> Boolean)? = null,
    /** Plants, sections and the ground are grey, to be only the background of `over`, which is drawn on them. */
    quiet: Boolean = false,
    over: (DrawScope.() -> Unit)? = null,
    /** A tap at a point of the area, with a fingertip in metres; `true` when something answered to it, and nothing under it will. */
    onTouch: ((Double, Double, Double) -> Boolean)? = null,
    /** What one finger put at a point, given as for `onTouch`, takes hold of: it is told how far, in metres, it was dragged. */
    grab: ((Double, Double, Double) -> ((Double, Double) -> Unit)?)? = null,
    /** `Bed`: the smallest one around the point, when no plant is there; `GardenSection`: the one there, without a plant. */
    onTap: (Plant?, Bed?, GardenSection?) -> Unit,
) {
    val area = camera.view.area
    val ground = remember(area, zones) { strips(zones ?: area.zones) }
    val marked = remember(sections, area.id) { sections.map { it to it.cellsOn(area.id) }.filter { it.second.isNotEmpty() }.map { (s, cells) -> Marked(s, cells, border(cells), pieces(cells)) } }
    val mark by rememberUpdatedState(onMark)
    val drag by rememberUpdatedState(onDrag)
    val standing by rememberUpdatedState(plants)
    val hold by rememberUpdatedState(onHold)
    val touch by rememberUpdatedState(onTouch)
    val hand by rememberUpdatedState(grab)
    val chosen by rememberUpdatedState(selected)
    val haptics = LocalHapticFeedback.current
    // Small plants on top, so a tree never hides what grows under it.
    val ordered = remember(plants) { plants.sortedByDescending { it.spread } }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    val numbers = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; color = 0xFFFFFFFF.toInt() } }
    val counts = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; color = Ink.toArgb() } }
    /** The section whose number was touched, with the place of the number. */
    var named by remember(camera, sections) { mutableStateOf<Pair<GardenSection, Rect>?>(null) }
    Canvas(
        modifier.fillMaxSize().clipToBounds().onSizeChanged(camera::resized)
            .semantics { contentDescription = "Plan: ${area.name}, ${area.width} na ${area.height} metrów" }
            .pointerInput(Unit) { oneFingerTaps() }
            .pointerInput(camera, onMark == null, onDrag == null, grab == null) {
                if (mark != null) marking(camera) { cells, first -> mark?.invoke(cells, first) }
                else if (hand != null) dragging(camera) { x, y -> hand?.invoke(x, y, 20.dp.toPx() / camera.scale.toDouble()) }
                else if (drag != null) dragging(camera) { x, y ->
                    val slop = 12.dp.toPx() / camera.scale.toDouble()
                    // The chosen one goes first, also from under a smaller one.
                    val plant = plantAt(standing.filter { it.id == chosen }, x, y, slop) ?: plantAt(standing, x, y, slop)
                    var first = true
                    plant?.let {
                        { dx, dy ->
                            drag?.invoke(plant.copy(x = plant.x + dx, y = plant.y + dy), first)
                            first = false
                        }
                    }
                }
                else detectTransformGestures { centre, pan, zoom, _ -> camera.zoom(centre, pan, zoom) }
            }
            .pointerInput(camera, plants, highlighted, beds, sections, onMark == null, onHold == null) {
                fun tap(point: Offset) {
                    val (x, y) = camera.at(point)
                    if (touch?.invoke(x, y, 20.dp.toPx() / camera.scale.toDouble()) == true) return
                    val candidates = if (highlighted == null) plants else plants.filter { it.id in highlighted }
                    val bed = beds.filter { it.place?.has(x, y) == true }.minByOrNull { it.place!!.width * it.place.height }
                    // A number is small, so the space around it counts too, unless a plant is there.
                    val number = numberBoxes(marked, camera, numbers).let { all ->
                        all.lastOrNull { point in it.second } ?: all.lastOrNull { point in it.second.inflate(12.dp.toPx()) }.takeIf { plantAt(candidates, x, y, 0.0) == null }
                    }
                    if (number != null) {
                        named = number
                        return
                    }
                    // Within a bed the space between plants belongs to it.
                    val plant = plantAt(candidates, x, y, if (bed == null) 20.dp.toPx() / camera.scale.toDouble() else 0.0)
                    onTap(plant, bed.takeIf { plant == null }, if (plant == null) sections.at(area.id, x, y) else null)
                }
                if (mark == null) detectTapGestures(
                    // Lifting the finger is not a tap then, and moving it does not move the plan.
                    onLongPress = if (hold == null) null else { point ->
                        val (x, y) = camera.at(point)
                        if (hold?.invoke(x, y) == true) haptics.performHapticFeedback(HapticFeedbackType.LongPress) else tap(point)
                    },
                    onTap = ::tap,
                )
            },
    ) {
        if (camera.scale == 0f) return@Canvas
        val scale = camera.scale
        val view = camera.view
        fun corner(x: Double, y: Double) = camera.toScreen(x, y)
        fun Color.shown() = if (quiet) quiet() else this
        fun block(x: Double, y: Double, width: Double, height: Double, color: Color, gap: Float = 0.5f) {
            val (a, b) = corner(x, y) to corner(x + width, y + height)
            // Half a pixel more, so no gaps show between blocks; what is seen through would show it darker.
            val size = Size(max(a.x, b.x) - min(a.x, b.x) + gap, max(a.y, b.y) - min(a.y, b.y) + gap)
            drawRect(color, Offset(min(a.x, b.x), min(a.y, b.y)), size)
        }
        block(0.0, 0.0, area.width.toDouble(), area.height.toDouble(), Color(0xFFF3EFDF).shown())
        for (s in ground) block(s.col.toDouble(), s.row.toDouble(), s.length.toDouble(), 1.0, Color(s.zone.color).shown())

        val corner = camera.offset
        val whole = Size(view.width * scale, view.height * scale)
        // A line every metre, or every five when metres would be too dense.
        val step = if (scale >= 14.dp.toPx()) 1 else 5
        val line = Ink.copy(alpha = 0.12f)
        for (x in step until view.width step step) {
            drawLine(line, corner + Offset(x * scale, 0f), corner + Offset(x * scale, whole.height))
        }
        for (y in step until view.height step step) {
            drawLine(line, corner + Offset(0f, y * scale), corner + Offset(whole.width, y * scale))
        }
        drawRect(Ink.copy(alpha = 0.5f), corner, whole, style = Stroke(1.dp.toPx()))

        for ((section, cells, sides) in marked) {
            val color = Color(section.color).shown()
            for ((row, col) in cells) block(col.toDouble(), row.toDouble(), 1.0, 1.0, color.copy(alpha = if (section.id == selectedSection) 0.34f else 0.16f), gap = 0f)
            for ((from, to) in sides) {
                drawLine(color, corner(from.first.toDouble(), from.second.toDouble()), corner(to.first.toDouble(), to.second.toDouble()), 2.5.dp.toPx(), StrokeCap.Square)
            }
        }
        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            val from = Offset(min(a.x, b.x), min(a.y, b.y))
            bedAt(from, Size(max(a.x, b.x) - from.x, max(a.y, b.y) - from.y), if (bed.id == selectedBed) Clay else BedColor, BedColor.shown())
        }
        paint.colorFilter = if (quiet) GREY else null
        for (plant in ordered) {
            val kind = species[plant.speciesId] ?: continue
            val at = corner(plant.x, plant.y)
            val faded = highlighted != null && plant.id !in highlighted
            mark(at, plant.spread.toFloat() * scale, kind, paint, if (quiet) 0.4f else if (faded) 0.25f else 1f)
            if (plant.id == selected || (highlighted != null && !faded)) {
                val radius = max(plant.spread.toFloat() * scale * 0.5f, 9.dp.toPx())
                val color = if (plant.id in numbered) Orange else Clay
                drawCircle(Card, radius, at, style = Stroke(if (plant.id == selected) 6.5.dp.toPx() else 4.dp.toPx()))
                drawCircle(color, radius, at, style = Stroke(if (plant.id == selected) 3.5.dp.toPx() else 2.dp.toPx()))
                // Among others that are pointed out too, it needs more to be seen.
                if (highlighted != null && plant.id == selected) drawCircle(color, radius + 6.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
            }
        }
        // How many plants a mark stands for, at its lower right, so that the picture and the numbers above it are seen.
        for (plant in if (quiet) emptyList() else ordered) {
            if ((plant.plantCount ?: 0) < 2 || highlighted != null && plant.id !in highlighted) continue
            val text = "${plant.plantCount}"
            counts.textSize = 12.sp.toPx()
            val height = counts.descent() - counts.ascent() + 2.dp.toPx()
            val size = Size(max(height, counts.measureText(text) + 8.dp.toPx()), height)
            val beside = max(plant.spread.toFloat() * scale * 0.5f, 9.dp.toPx()) * 0.75f
            val at = corner(plant.x, plant.y) + Offset(beside - height / 4, beside - height / 4)
            val rim = 1.5.dp.toPx()
            drawRoundRect(Green, at - Offset(rim, rim), Size(size.width + 2 * rim, size.height + 2 * rim), CornerRadius(size.height / 2 + rim))
            drawRoundRect(Card, at, size, CornerRadius(size.height / 2))
            drawContext.canvas.nativeCanvas.drawText(text, at.x + size.width / 2, at.y + size.height / 2 - (counts.ascent() + counts.descent()) / 2, counts)
        }
        // The chosen one last, over its neighbours.
        for (plant in ordered.filter { it.id in numbered }.sortedBy { it.id == selected }) {
            val text = "%02d".format(numbered[plant.id])
            numbers.textSize = 12.sp.toPx()
            val size = Size(numbers.measureText(text) + 10.dp.toPx(), numbers.descent() - numbers.ascent() + 4.dp.toPx())
            val at = corner(plant.x, plant.y) - Offset(size.width / 2, max(plant.spread.toFloat() * scale * 0.5f, 9.dp.toPx()) + size.height * 0.7f)
            val rim = 1.5.dp.toPx()
            drawRoundRect(Card, at - Offset(rim, rim), Size(size.width + 2 * rim, size.height + 2 * rim), CornerRadius(size.height / 2 + rim))
            drawRoundRect(Orange, at, size, CornerRadius(size.height / 2))
            drawContext.canvas.nativeCanvas.drawText(text, at.x + size.width / 2, at.y + size.height / 2 - (numbers.ascent() + numbers.descent()) / 2, numbers)
        }
        // Over the plants, so that they can be read.
        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            paint.textSize = 11.sp.toPx()
            paint.alpha = if (quiet) 120 else 255
            drawContext.canvas.nativeCanvas.drawText(bed.name, (a.x + b.x) / 2, min(a.y, b.y) - 3.dp.toPx(), paint)
        }
        // Only numbers, so that nothing hides the plants; touching one shows the name.
        for ((section, box) in numberBoxes(marked, camera, numbers)) {
            // A light rim, so that it is told from the ground of the same colour and from plants.
            val rim = 1.5.dp.toPx()
            drawRoundRect(Card, box.topLeft - Offset(rim, rim), Size(box.width + 2 * rim, box.height + 2 * rim), CornerRadius(box.height / 2 + rim))
            drawRoundRect(Color(section.color).shown(), box.topLeft, box.size, CornerRadius(box.height / 2))
            drawContext.canvas.nativeCanvas.drawText("${section.number}", box.center.x, box.center.y - (numbers.ascent() + numbers.descent()) / 2, numbers)
        }
        over?.invoke(this)
    }
    named?.let { (section, box) ->
        Popup(remember(box) { Above(box) }, { named = null }, PopupProperties(focusable = true)) {
            Surface(Modifier.widthIn(max = 280.dp), MaterialTheme.shapes.medium, Ink, Paper, shadowElevation = 6.dp) { Text(section.title, Modifier.padding(14.dp, 10.dp)) }
        }
    }
}

/** Where the numbers of the sections are on the canvas: in the highest row of each piece on the screen, at its left end. */
private fun Density.numberBoxes(marked: List<Marked>, camera: PlanCamera, paint: Paint): List<Pair<GardenSection, Rect>> = marked.flatMap { (section, _, _, pieces) ->
    pieces.map { piece ->
        val at = piece.map { (row, col) -> camera.view.toDrawing(col + 0.5, row + 0.5) }.minWith(compareBy({ it.second }, { it.first }))
        val corner = camera.offset + Offset((at.first - 0.5).toFloat(), (at.second - 0.5).toFloat()) * camera.scale + Offset(2.dp.toPx(), 2.dp.toPx())
        paint.textSize = 12.sp.toPx()
        val height = paint.textSize * 1.5f
        section to Rect(corner, Size(max(height, paint.measureText("${section.number}") + height / 2), height))
    }
}

/** Puts a bubble over a box of the canvas, or under it where there is no room above. */
private class Above(private val box: Rect) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = box.height / 3
        val above = anchorBounds.top + box.top - gap - popupContentSize.height
        return IntOffset(
            (anchorBounds.left + box.center.x - popupContentSize.width / 2).toInt().coerceIn(0, max(0, windowSize.width - popupContentSize.width)),
            (if (above >= 0) above else anchorBounds.top + box.bottom + gap).toInt(),
        )
    }
}

/** With a second finger down it is neither a tap nor holding, even before the fingers move. Goes before the gestures, to be the last to see them. */
private suspend fun PointerInputScope.oneFingerTaps() = awaitPointerEventScope {
    while (true) awaitPointerEvent().changes.let { all -> if (all.count { it.pressed } > 1) all.forEach { it.consume() } }
}

/** One finger on something `grab` gives moves it; elsewhere it moves the plan, as two do anywhere. */
private suspend fun PointerInputScope.dragging(camera: PlanCamera, grab: (Double, Double) -> ((Double, Double) -> Unit)?) = awaitEachGesture {
    val start = awaitFirstDown(requireUnconsumed = false).position
    val from = camera.at(start)
    val drag = grab(from.first, from.second)
    var begun = false
    var moving = false
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.filter { it.pressed }
        val at = fingers.firstOrNull()?.position ?: start
        if (!begun && (fingers.size > 1 || (at - start).getDistance() > viewConfiguration.touchSlop)) {
            begun = true
            moving = drag != null && fingers.size == 1
        }
        if (fingers.size > 1) moving = false
        if (begun && fingers.isNotEmpty()) {
            if (moving && drag != null) {
                val (x, y) = camera.at(at)
                drag(x - from.first, y - from.second)
            } else {
                camera.zoom(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
            }
            // Not a tap any more.
            event.changes.forEach { it.consume() }
        }
    } while (fingers.isNotEmpty())
}

/** One finger marks cells, by touch or by dragging; two move and zoom the plan. */
private suspend fun PointerInputScope.marking(camera: PlanCamera, onMark: (List<CellPosition>, Boolean) -> Unit) = awaitEachGesture {
    val area = camera.view.area
    /** The cells from one point to another, without those outside. */
    fun cells(from: Offset, to: Offset): List<CellPosition> {
        val steps = 1 + ((to - from).getDistance() / camera.scale * 3).toInt()
        return (0..steps).map { camera.at(from + (to - from) * (it / steps.toFloat())) }
            .filter { (x, y) -> x >= 0 && y >= 0 && x < area.width && y < area.height }
            .map { (x, y) -> CellPosition(y.toInt(), x.toInt()) }.distinct()
    }
    val start = awaitFirstDown().position
    var last = start
    var marked = false
    var moving = false
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.filter { it.pressed }
        if (fingers.size > 1) {
            moving = true
            camera.zoom(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
        } else if (fingers.size == 1 && !moving) {
            val at = fingers[0].position
            if (marked || (at - start).getDistance() > viewConfiguration.touchSlop) {
                onMark(cells(last, at), !marked)
                marked = true
                last = at
            }
        }
        event.changes.forEach { it.consume() }
    } while (fingers.isNotEmpty())
    if (!marked && !moving) onMark(cells(start, start), true)
}

val BedColor = Color(0xFF8A5A2B)

private val GREY by lazy { ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }

/** A light grey instead of the colour, still lighter or darker than others. */
private fun Color.quiet(): Color = lerp(Color.White, luminance().let { l -> (l.pow(1 / 2.2f)).let { Color(it, it, it) } }, 0.55f)

/** The outline of a bed, through which the ground shows. */
fun DrawScope.bedAt(from: Offset, size: Size, color: Color, fill: Color = BedColor) {
    drawRect(fill, from, size, alpha = 0.12f)
    bedEdge(from, size, color)
}

/** All of it is within the bed, with a light line around, so that two narrow ones side by side are told apart also from far away. */
private fun DrawScope.bedEdge(from: Offset, size: Size, color: Color) {
    val light = min(1.5.dp.toPx(), size.minDimension * 0.08f)
    val width = min(3.5.dp.toPx(), size.minDimension * 0.2f)
    fun edge(inset: Float, width: Float, color: Color) = drawRect(color, from + Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(width))
    edge(light / 2, light, Color.White)
    edge(light + width / 2, width, color)
}

/** The outlines once more, over what was drawn on the plan since. */
fun DrawScope.bedEdges(beds: List<Bed>, camera: PlanCamera) {
    for (bed in beds) {
        val place = bed.place ?: continue
        val (a, b) = camera.toScreen(place.x, place.y) to camera.toScreen(place.x + place.width, place.y + place.height)
        val from = Offset(min(a.x, b.x), min(a.y, b.y))
        bedEdge(from, Size(max(a.x, b.x) - from.x, max(a.y, b.y) - from.y), BedColor)
    }
}

fun DrawScope.mark(at: Offset, size: Float, species: Species, paint: Paint, alpha: Float = 1f) {
    drawCircle(Color(0xFFFFFDF6), size * 0.46f, at, alpha = 0.82f * alpha)
    drawCircle(
        Color(species.kind.color).let { if (paint.colorFilter == null) it else it.quiet() }, size * 0.46f, at, alpha = alpha,
        style = Stroke((size * 0.05f).coerceIn(1.5.dp.toPx(), 2.5.dp.toPx())),
    )
    paint.textSize = min(size * 0.55f, 40.dp.toPx())
    paint.alpha = (alpha * 255).toInt()
    // Centred on the letters' height rather than their baseline.
    val baseline = at.y - (paint.ascent() + paint.descent()) / 2
    drawContext.canvas.nativeCanvas.drawText(species.emoji, at.x, baseline, paint)
}
