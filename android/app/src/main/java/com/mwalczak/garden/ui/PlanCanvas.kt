package com.mwalczak.garden.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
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
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.res.ResourcesCompat
import com.mwalczak.garden.R
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Cell
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.PictureLetter
import com.mwalczak.garden.data.PlanShown
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.border
import com.mwalczak.garden.data.pieces
import com.mwalczak.garden.data.strips
import com.mwalczak.garden.data.together
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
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

    /** All of the plan is on screen, and is to be when there is more room for it. */
    private var whole = false
    /** Shows the same again on a screen of another size, until the plan is moved. */
    private var again: (() -> Unit)? = null

    private val fit get() = min(size.width.toFloat() / view.width, size.height.toFloat() / view.height) * 0.96f
    /** The largest scale. */
    val closest get() = max(fit * 12, 60f)

    fun resized(new: IntSize) {
        if (new == size || new.width == 0 || new.height == 0) return
        val first = scale == 0f
        val old = size
        // What is in the middle stays there, also when the bars around the plan go away.
        val shift = if (old != IntSize.Zero && (free || centred)) Offset((new.width - old.width) / 2f, (new.height - old.height) / 2f) else Offset.Zero
        before[old] = offset
        size = new
        // Nothing changes when a panel goes away, only when one takes the room.
        val repeated = again.takeIf { old == IntSize.Zero || new.width < old.width || new.height < old.height }
        if (first) fit()
        else if (repeated != null) repeated()
        // A panel that opens covers some of it, rather than make all of it smaller.
        else if (whole && (centred || fit > scale)) scaleTo(fit)
        else moveTo(before[new].takeIf { !free } ?: (offset + shift))
        wanted?.invoke()
    }

    /** The plan has the screen for itself. Its size changes then, there and back, and what is shown should not. */
    var alone = false
        set(value) {
            field = value
            if (value) centred = true
        }
    private var centred = false

    /** What was shown is not to be shown again. */
    fun rest() {
        again = null
    }

    private fun scaleTo(new: Float) {
        scale = new
        moveTo(Offset.Zero)
    }

    fun fit() {
        before.clear()
        again = null
        whole = true
        scaleTo(fit)
    }

    fun zoom(centre: Offset, pan: Offset, by: Float) {
        before.clear()
        again = null
        if (!alone) centred = false
        val new = (scale * by).coerceIn(min(fit, scale), max(closest, scale))
        whole = new <= fit
        val moved = centre - (centre - offset) * (new / scale) + pan
        scale = new
        moveTo(moved)
    }

    private fun moveTo(to: Offset) {
        // As much as around all of the plan, so that also what is at its edge is seen whole.
        val margin = min(size.width, size.height) * 0.02f
        fun hold(at: Float, drawing: Float, screen: Int) = when {
            free -> at.coerceIn(screen / 2f - drawing, screen / 2f)
            drawing <= screen -> (screen - drawing) / 2
            else -> at.coerceIn(screen - drawing - margin, margin)
        }
        offset = Offset(hold(to.x, view.width * scale, size.width), hold(to.y, view.height * scale, size.height))
    }

    /** What is on screen now, to be put back later. */
    fun shown(water: Boolean, power: Boolean) = PlanShown(view.area.id, view.turned, scale, offset.x, offset.y, water, power, whole || scale == 0f)

    fun put(shown: PlanShown) {
        if (size == IntSize.Zero) {
            wanted = { put(shown) }
            return
        }
        wanted = null
        before.clear()
        again = null
        centred = alone
        if (shown.whole || shown.scale == 0f) return fit()
        whole = false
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
        again = null
        whole = false
        // Also once the panel about it has taken some of the room.
        centred = true
        scale = max(scale, min(fit * 12, size.width / 10f))
        val (dx, dy) = view.toDrawing(x, y)
        moveTo(Offset(size.width / 2f - dx.toFloat() * scale, size.height / 2f - dy.toFloat() * scale))
    }

    /** Shows these square metres as large as they all fit; `aimed`, with one of them in the middle. */
    fun show(cells: List<CellPosition>, aimed: Boolean = false) {
        if (cells.isEmpty()) return
        if (size == IntSize.Zero) {
            wanted = { show(cells, aimed) }
            return
        }
        wanted = null
        before.clear()
        whole = false
        again = { show(cells, aimed) }
        centred = true
        val points = cells.map { (row, col) -> view.toDrawing(col + 0.5, row + 0.5) }
        val (left, right) = points.minOf { it.first } to points.maxOf { it.first }
        val (top, bottom) = points.minOf { it.second } to points.maxOf { it.second }
        scale = min(size.width / (right - left + 1), size.height / (bottom - top + 1)).toFloat().times(if (aimed) 0.85f else 0.92f).coerceIn(fit, closest)
        val middle = (left + right) / 2 to (top + bottom) / 2
        val (x, y) = if (aimed) points.minBy { hypot(it.first - middle.first, it.second - middle.second) } else middle
        moveTo(Offset(size.width / 2f - x.toFloat() * scale, size.height / 2f - y.toFloat() * scale))
    }

    /** Comes so close to these points of the area that they are told apart, though not closer than `most`. */
    fun part(points: List<Pair<Double, Double>>, most: Float) {
        before.clear()
        again = null
        whole = false
        val drawn = points.map { (x, y) -> view.toDrawing(x, y) }
        val (left, right) = drawn.minOf { it.first } to drawn.maxOf { it.first }
        val (top, bottom) = drawn.minOf { it.second } to drawn.maxOf { it.second }
        scale = min(size.width / (right - left + 2), size.height / (bottom - top + 2)).toFloat().coerceAtMost(most).coerceAtLeast(scale * 1.5f).coerceAtMost(closest)
        moveTo(Offset(size.width / 2f - ((left + right) / 2).toFloat() * scale, size.height / 2f - ((top + bottom) / 2).toFloat() * scale))
    }

    /** Keeps which part is shown, for coming back to the plan. */
    companion object {
        fun saver(view: PlanView) = listSaver<PlanCamera, Float>(
            save = { listOf(it.scale, it.offset.x, it.offset.y, if (it.whole) 1f else 0f) },
            restore = { (scale, x, y, whole) -> PlanCamera(view).also { it.scale = scale; it.offset = Offset(x, y); it.whole = whole == 1f } },
        )
    }

    /** Where a point of the area is on the screen. */
    fun toScreen(x: Double, y: Double): Offset = view.toDrawing(x, y).let { (dx, dy) -> Offset(offset.x + dx.toFloat() * scale, offset.y + dy.toFloat() * scale) }

    /** The point of the area in the middle of the screen. */
    fun centre(): Pair<Double, Double> = at(Offset(size.width / 2f, size.height / 2f))

    fun at(point: Offset): Pair<Double, Double> =
        view.toArea(((point.x - offset.x) / scale).toDouble(), ((point.y - offset.y) / scale).toDouble())
}

/** The plant nearest to a point, within `reach` metres. */
fun plantAt(plants: List<Plant>, x: Double, y: Double, reach: Double): Plant? = plants.map { it to hypot(it.x - x, it.y - y) }.filter { it.second <= reach }.minByOrNull { it.second }?.first

/** How wide the mark of every plant is, whatever its `spread`: a metre, but never too small to be told apart nor so large that neighbours can't be. */
fun Density.markSize(scale: Float) = scale.coerceIn(22.dp.toPx(), 42.dp.toPx())

/** The mark of many is never as small as that of one, to have room for the number. */
private fun Density.groupSize(scale: Float) = max(markSize(scale), 28.dp.toPx())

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
    /** `selectedSection` stands out by its outline, and the other sections and `faint` plants fade. */
    outlined: Boolean = false,
    faint: Set<String> = emptySet(),
    /** The selected plant is being moved: it is over everything, and the others are grey. */
    lifted: Boolean = false,
    /** Marks that would cover one another from far away are one with their number, which a tap opens by coming closer. */
    grouped: Boolean = false,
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
    // The chosen one over its neighbours.
    val ordered = remember(plants, selected) { plants.sortedBy { it.id == selected } }
    val density = LocalDensity.current
    val apart = with(density) { min(24.dp.toPx(), camera.closest * 0.8f) }
    // Counted again only when the scale changes noticeably.
    val step by remember(camera, grouped, apart) { derivedStateOf { if (!grouped || camera.scale == 0f || camera.scale >= apart) null else floor(log2(camera.scale) * 4) } }
    val groups = remember(plants, selected, faint, step) {
        val far = step?.let { 2f.pow(it / 4) }
        if (far == null) emptyList() else {
            val (pale, others) = plants.filter { it.id != selected }.partition { it.id in faint }
            listOf(pale, others).flatMap { together(it, with(density) { markSize(far) } / far.toDouble()) }.filter { it.plants.size > 1 }
        }
    }
    val inGroups = remember(groups) { groups.flatMapTo(HashSet()) { group -> group.plants.map { it.id } } }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    val numbers = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; color = 0xFFFFFFFF.toInt() } }
    val counts = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; color = Ink.toArgb() } }
    val context = LocalContext.current
    val names = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = ResourcesCompat.getFont(context, R.font.inter_bold); textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND } }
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
                    val slop = max(markSize(camera.scale) / 2 + 6.dp.toPx(), 24.dp.toPx()) / camera.scale.toDouble()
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
            .pointerInput(camera, plants, groups, highlighted, beds, sections, onMark == null, onHold == null) {
                fun tap(point: Offset) {
                    val (x, y) = camera.at(point)
                    if (touch?.invoke(x, y, 20.dp.toPx() / camera.scale.toDouble()) == true) return
                    val candidates = if (highlighted == null) plants.filter { it.id !in inGroups } else plants.filter { it.id in highlighted }
                    val bed = beds.filter { it.place?.has(x, y) == true }.minByOrNull { it.place!!.width * it.place.height }
                    // A number is small, so the space around it counts too, unless a plant is there.
                    val number = numberBoxes(marked, camera, numbers).let { all ->
                        all.lastOrNull { point in it.second } ?: all.lastOrNull { point in it.second.inflate(12.dp.toPx()) }.takeIf { plantAt(candidates, x, y, markSize(camera.scale) / 2.0 / camera.scale) == null }
                    }
                    if (number != null) {
                        named = number
                        return
                    }
                    val group = groups.minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { group ->
                        val far = hypot(group.x - x, group.y - y)
                        far * camera.scale <= groupSize(camera.scale) / 2 + 6.dp.toPx() && plantAt(candidates, x, y, far) == null
                    }
                    if (group != null) return camera.part(group.plants.map { it.x to it.y }, apart * 3)
                    // Within a bed the space between plants belongs to it.
                    val plant = plantAt(candidates, x, y, (markSize(camera.scale) / 2 + if (bed == null) 14.dp.toPx() else 0f) / camera.scale.toDouble())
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

        for ((section, cells, sides) in marked.sortedBy { outlined && it.section.id == selectedSection }) {
            val color = Color(section.color).shown()
            val here = section.id == selectedSection
            val away = outlined && !here
            for ((row, col) in cells) block(col.toDouble(), row.toDouble(), 1.0, 1.0, color.copy(alpha = if (away) 0.05f else if (here && !outlined) 0.34f else 0.16f), gap = 0f)
            fun edge(color: Color, width: Dp) {
                for ((from, to) in sides) drawLine(color, corner(from.first.toDouble(), from.second.toDouble()), corner(to.first.toDouble(), to.second.toDouble()), width.toPx(), StrokeCap.Square)
            }
            if (here && outlined) edge(Card, 8.dp)
            edge(if (away) color.copy(alpha = 0.3f) else color, if (here && outlined) 5.dp else 2.5.dp)
        }
        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            val from = Offset(min(a.x, b.x), min(a.y, b.y))
            bedAt(from, Size(max(a.x, b.x) - from.x, max(a.y, b.y) - from.y), if (bed.id == selectedBed) Clay else BedColor, BedColor.shown())
        }
        val held = if (lifted) selected else null
        paint.colorFilter = if (quiet || held != null) GREY else null
        val wide = markSize(scale)
        val radius = wide * 0.5f
        /** How many plants a mark stands for, at its lower right, so that the picture and the numbers above it are seen. */
        fun badge(at: Offset, radius: Float, text: String, solid: Boolean = false, alpha: Float = 1f) {
            val letters = if (solid) numbers else counts
            letters.textSize = 12.sp.toPx()
            letters.alpha = (alpha * 255).toInt()
            val height = letters.descent() - letters.ascent() + 2.dp.toPx()
            val size = Size(max(height, letters.measureText(text) + 8.dp.toPx()), height)
            val from = at + Offset(radius * 0.75f - height / 4, radius * 0.75f - height / 4)
            val rim = 1.5.dp.toPx()
            drawRoundRect(if (solid) Card else Green, from - Offset(rim, rim), Size(size.width + 2 * rim, size.height + 2 * rim), CornerRadius(size.height / 2 + rim), alpha = alpha)
            drawRoundRect(if (solid) Green else Card, from, size, CornerRadius(size.height / 2), alpha = alpha)
            drawContext.canvas.nativeCanvas.drawText(text, from.x + size.width / 2, from.y + size.height / 2 - (letters.ascent() + letters.descent()) / 2, letters)
            letters.alpha = 255
        }
        for (plant in ordered) {
            if (plant.id == held || plant.id in inGroups) continue
            val kind = species[plant.speciesId] ?: continue
            val at = corner(plant.x, plant.y)
            val faded = highlighted != null && plant.id !in highlighted
            mark(at, wide, kind, paint, if (quiet) 0.4f else if (held != null) 0.5f else if (faded || plant.id in faint) 0.25f else 1f)
            if (plant.id == selected || (highlighted != null && !faded)) {
                val color = if (plant.id in numbered) Orange else Clay
                drawCircle(Card, radius, at, style = Stroke(if (plant.id == selected) 6.5.dp.toPx() else 4.dp.toPx()))
                drawCircle(color, radius, at, style = Stroke(if (plant.id == selected) 3.5.dp.toPx() else 2.dp.toPx()))
                // Among others that are pointed out too, it needs more to be seen.
                if (highlighted != null && plant.id == selected) drawCircle(color, radius + 6.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
            }
        }
        for (plant in if (quiet || held != null) emptyList() else ordered) {
            if ((plant.plantCount ?: 0) < 2 || highlighted != null && plant.id !in highlighted || plant.id in inGroups || plant.id in faint) continue
            badge(corner(plant.x, plant.y), radius, "${plant.plantCount}")
        }
        for (group in groups) {
            val at = corner(group.x, group.y)
            val alpha = if (group.plants[0].id in faint) 0.25f else 1f
            val kind = group.plants.map { it.speciesId }.distinct().singleOrNull()?.let { species[it] }
            val size = groupSize(scale)
            if (kind != null) {
                mark(at, wide, kind, paint, alpha)
                badge(at, radius, "${group.plants.size}", solid = true, alpha = alpha)
                continue
            }
            // Of many kinds, only the number.
            drawCircle(Card, size / 2, at, alpha = alpha)
            drawCircle(Green, size / 2 - 1.5.dp.toPx(), at, alpha = alpha)
            numbers.textSize = 13.sp.toPx().coerceAtMost(size * 0.55f)
            numbers.alpha = (alpha * 255).toInt()
            drawContext.canvas.nativeCanvas.drawText("${group.plants.size}", at.x, at.y - (numbers.ascent() + numbers.descent()) / 2, numbers)
            numbers.alpha = 255
        }
        // The chosen one last, over its neighbours.
        for (plant in ordered.filter { it.id in numbered }.sortedBy { it.id == selected }) {
            val text = "%02d".format(numbered[plant.id])
            numbers.textSize = 12.sp.toPx()
            val size = Size(numbers.measureText(text) + 10.dp.toPx(), numbers.descent() - numbers.ascent() + 4.dp.toPx())
            val at = corner(plant.x, plant.y) - Offset(size.width / 2, radius + size.height * 0.7f)
            val rim = 1.5.dp.toPx()
            drawRoundRect(Card, at - Offset(rim, rim), Size(size.width + 2 * rim, size.height + 2 * rim), CornerRadius(size.height / 2 + rim))
            drawRoundRect(Orange, at, size, CornerRadius(size.height / 2))
            drawContext.canvas.nativeCanvas.drawText(text, at.x + size.width / 2, at.y + size.height / 2 - (numbers.ascent() + numbers.descent()) / 2, numbers)
        }
        // Over the plants, so that they can be read.
        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            val box = Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
            val marks = if (quiet) emptyList() else ordered.mapNotNull { if (it.id in inGroups) null else corner(it.x, it.y) } + groups.map { corner(it.x, it.y) }
            bedName(bed.name, box, marks.filter { box.inflate(radius).contains(it) }, radius, names, if (quiet) 120 else 255)
        }
        // Only numbers, so that nothing hides the plants; touching one shows the name.
        for ((section, box) in numberBoxes(marked, camera, numbers)) {
            // A light rim, so that it is told from the ground of the same colour and from plants.
            val rim = 1.5.dp.toPx()
            val alpha = if (outlined && section.id != selectedSection) 0.4f else 1f
            drawRoundRect(Card, box.topLeft - Offset(rim, rim), Size(box.width + 2 * rim, box.height + 2 * rim), CornerRadius(box.height / 2 + rim), alpha = alpha)
            drawRoundRect(Color(section.color).shown(), box.topLeft, box.size, CornerRadius(box.height / 2), alpha = alpha)
            drawContext.canvas.nativeCanvas.drawText("${section.number}", box.center.x, box.center.y - (numbers.ascent() + numbers.descent()) / 2, numbers)
        }
        ordered.lastOrNull()?.takeIf { it.id == held }?.let { plant ->
            val at = corner(plant.x, plant.y)
            paint.colorFilter = null
            drawCircle(Card, radius + 5.dp.toPx(), at)
            species[plant.speciesId]?.let { mark(at, wide, it, paint) }
            drawCircle(Clay, radius + 2.dp.toPx(), at, style = Stroke(4.dp.toPx()))
            if ((plant.plantCount ?: 0) > 1) badge(at, radius, "${plant.plantCount}")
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

/**
 * The name of a bed in the middle of its outline, in two lines rather than in small letters, and beside the marks (`around`,
 * each of `radius`) if it can be. Where there is no room for it inside, it is above the outline.
 */
private fun DrawScope.bedName(name: String, box: Rect, around: List<Offset>, radius: Float, paint: Paint, alpha: Int) {
    val words = name.trim().split(Regex("\\s+"))
    val halves = (1 until words.size).map { listOf(words.take(it).joinToString(" "), words.drop(it).joinToString(" ")) }
    val room = Size(box.width - 20.dp.toPx(), box.height - 14.dp.toPx())
    fun width(lines: List<String>) = lines.maxOf(paint::measureText)
    var lines: List<String>? = null
    for (size in listOf(16.sp, 14.sp, 12.sp)) {
        paint.textSize = size.toPx()
        lines = (listOf(listOf(name.trim())) + listOfNotNull(halves.minByOrNull(::width))).firstOrNull { width(it) <= room.width && it.size * paint.fontSpacing <= room.height }
        if (lines != null) break
    }
    val inside = lines != null
    val shown = lines ?: listOf(name.trim())
    val size = Size(width(shown), shown.size * paint.fontSpacing)
    val middle = if (!inside) box.top - 2.dp.toPx() - size.height / 2 else {
        val away = (room.height - size.height) / 2
        // As near to the middle as it can be without covering marks.
        (0..4).flatMap { listOf(-it, it) }.map { box.center.y + away * it / 4 }.minBy { y ->
            val text = Rect(Offset(box.center.x - size.width / 2, y - size.height / 2), size).inflate(radius * 0.8f)
            around.count(text::contains)
        }
    }
    shown.forEachIndexed { i, line ->
        val y = middle - size.height / 2 + i * paint.fontSpacing + (paint.fontSpacing - paint.ascent() - paint.descent()) / 2
        // A light rim keeps the letters apart from the ground and from marks under them.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4.dp.toPx()
        paint.color = Card.toArgb()
        paint.alpha = alpha
        drawContext.canvas.nativeCanvas.drawText(line, box.center.x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = Ink.toArgb()
        paint.alpha = alpha
        drawContext.canvas.nativeCanvas.drawText(line, box.center.x, y, paint)
    }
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
    val picture = PictureLetter.of(species.emoji)?.picture
    if (picture != null) {
        val half = min(size * 0.32f, 24.dp.toPx())
        paint.isFilterBitmap = true
        drawContext.canvas.nativeCanvas.drawBitmap(picture, null, RectF(at.x - half, at.y - half, at.x + half, at.y + half), paint)
        return
    }
    // Centred on the letters' height rather than their baseline.
    val baseline = at.y - (paint.ascent() + paint.descent()) / 2
    drawContext.canvas.nativeCanvas.drawText(PictureLetter.spoken(species.emoji), at.x, baseline, paint)
}
