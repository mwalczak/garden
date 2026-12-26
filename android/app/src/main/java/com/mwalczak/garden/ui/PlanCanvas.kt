package com.mwalczak.garden.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.strips
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Which part of the drawing is on screen: `scale` in pixels per metre, `offset` of the drawing's top left corner. */
@Stable
class PlanCamera(val view: PlanView) {
    var scale by mutableFloatStateOf(0f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var size by mutableStateOf(IntSize.Zero)
    private var wanted: Pair<Double, Double>? = null
    /** Lets the middle of the screen reach every corner, for putting a plant there. */
    var free by mutableStateOf(false)

    private val fit get() = min(size.width.toFloat() / view.width, size.height.toFloat() / view.height) * 0.96f

    fun resized(new: IntSize) {
        if (new == size || new.width == 0 || new.height == 0) return
        val first = scale == 0f
        size = new
        if (first) fit() else moveTo(offset)
        wanted?.let { (x, y) -> centreOn(x, y) }
    }

    fun fit() {
        scale = fit
        moveTo(Offset.Zero)
    }

    fun zoom(centre: Offset, pan: Offset, by: Float) {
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

    /** Puts a point of the area in the middle, close enough to see what is around it. */
    fun centreOn(x: Double, y: Double) {
        if (size == IntSize.Zero) {
            wanted = x to y
            return
        }
        wanted = null
        scale = max(scale, min(fit * 12, size.width / 10f))
        val (dx, dy) = view.toDrawing(x, y)
        moveTo(Offset(size.width / 2f - dx.toFloat() * scale, size.height / 2f - dy.toFloat() * scale))
    }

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
    beds: List<Bed> = emptyList(),
    selectedBed: String? = null,
    /** `Bed`: the smallest one around the point, when no plant is there. */
    onTap: (Plant?, Bed?) -> Unit,
) {
    val area = camera.view.area
    val ground = remember(area) { strips(area.zones) }
    // Small plants on top, so a tree never hides what grows under it.
    val ordered = remember(plants) { plants.sortedByDescending { it.spread } }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    Canvas(
        modifier.fillMaxSize().clipToBounds().onSizeChanged(camera::resized)
            .semantics { contentDescription = "Plan: ${area.name}, ${area.width} na ${area.height} metrów" }
            .pointerInput(camera) { detectTransformGestures { centre, pan, zoom, _ -> camera.zoom(centre, pan, zoom) } }
            .pointerInput(camera, plants, highlighted, beds) {
                detectTapGestures { point ->
                    val (x, y) = camera.at(point)
                    val candidates = if (highlighted == null) plants else plants.filter { it.id in highlighted }
                    val bed = beds.filter { it.place?.has(x, y) == true }.minByOrNull { it.place!!.width * it.place.height }
                    // Within a bed the space between plants belongs to it.
                    val plant = plantAt(candidates, x, y, if (bed == null) 20.dp.toPx() / camera.scale.toDouble() else 0.0)
                    onTap(plant, bed.takeIf { plant == null })
                }
            },
    ) {
        if (camera.scale == 0f) return@Canvas
        val scale = camera.scale
        val view = camera.view
        fun corner(x: Double, y: Double) = view.toDrawing(x, y).let { (dx, dy) ->
            Offset(camera.offset.x + dx.toFloat() * scale, camera.offset.y + dy.toFloat() * scale)
        }
        fun block(x: Double, y: Double, width: Double, height: Double, color: Color) {
            val (a, b) = corner(x, y) to corner(x + width, y + height)
            // Half a pixel more, so no gaps show between blocks.
            val size = Size(max(a.x, b.x) - min(a.x, b.x) + 0.5f, max(a.y, b.y) - min(a.y, b.y) + 0.5f)
            drawRect(color, Offset(min(a.x, b.x), min(a.y, b.y)), size)
        }
        block(0.0, 0.0, area.width.toDouble(), area.height.toDouble(), Color(0xFFF3EFDF))
        for (s in ground) block(s.col.toDouble(), s.row.toDouble(), s.length.toDouble(), 1.0, Color(s.zone.color))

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

        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            val from = Offset(min(a.x, b.x), min(a.y, b.y))
            bedAt(from, Size(max(a.x, b.x) - from.x, max(a.y, b.y) - from.y), if (bed.id == selectedBed) Clay else BedColor)
        }
        for (plant in ordered) {
            val kind = species[plant.speciesId] ?: continue
            val at = corner(plant.x, plant.y)
            val faded = highlighted != null && plant.id !in highlighted
            mark(at, plant.spread.toFloat() * scale, kind, paint, if (faded) 0.25f else 1f)
            if (plant.id == selected || (highlighted != null && !faded)) {
                val radius = max(plant.spread.toFloat() * scale * 0.5f, 9.dp.toPx())
                drawCircle(Clay, radius, at, style = Stroke(if (plant.id == selected) 3.5.dp.toPx() else 2.dp.toPx()))
            }
        }
        // Over the plants, so that they can be read.
        for (bed in beds) {
            val place = bed.place ?: continue
            val (a, b) = corner(place.x, place.y) to corner(place.x + place.width, place.y + place.height)
            paint.textSize = 11.sp.toPx()
            paint.alpha = 255
            drawContext.canvas.nativeCanvas.drawText(bed.name, (a.x + b.x) / 2, min(a.y, b.y) - 3.dp.toPx(), paint)
        }
    }
}

val BedColor = Color(0xFF8A5A2B)

/** The outline of a bed, through which the ground shows. */
fun DrawScope.bedAt(from: Offset, size: Size, color: Color) {
    drawRect(BedColor, from, size, alpha = 0.12f)
    drawRect(color, from, size, style = Stroke(2.dp.toPx()))
}

fun DrawScope.mark(at: Offset, size: Float, species: Species, paint: Paint, alpha: Float = 1f) {
    drawCircle(Color(0xFFFFFDF6), size * 0.46f, at, alpha = 0.82f * alpha)
    drawCircle(
        Color(species.kind.color), size * 0.46f, at, alpha = alpha,
        style = Stroke((size * 0.05f).coerceIn(1.dp.toPx(), 2.5.dp.toPx())),
    )
    paint.textSize = min(size * 0.55f, 40.dp.toPx())
    paint.alpha = (alpha * 255).toInt()
    // Centred on the letters' height rather than their baseline.
    val baseline = at.y - (paint.ascent() + paint.descent()) / 2
    drawContext.canvas.nativeCanvas.drawText(species.emoji, at.x, baseline, paint)
}
