package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.short

/** How a photo is moved and enlarged for comparing, in parts of the frame. The photo itself stays as it is. */
private data class Framing(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun moved(pan: Offset, zoom: Float, size: IntSize) = Framing((scale * zoom).coerceIn(0.5f, 6f), (x + pan.x / size.width).coerceIn(-2f, 2f), (y + pan.y / size.height).coerceIn(-2f, 2f))
}

private val FramingSaver = listSaver<MutableState<Framing>, Float>({ listOf(it.value.scale, it.value.x, it.value.y) }, { (scale, x, y) -> mutableStateOf(Framing(scale, x, y)) })

private fun Modifier.framed(by: Framing) = graphicsLayer {
    scaleX = by.scale
    scaleY = by.scale
    translationX = by.x * size.width
    translationY = by.y * size.height
}

/** Two photos on top of each other with a divider to slide: the older one on the left. Each can be moved to match the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Compare) {
    val ui = LocalUi.current
    val (subject, about, chosen) = screen
    /** Of many plants, not of one. */
    val anything = chosen != null && about == null && subject.speciesId.isEmpty()
    val photos = remember(allPhotos, screen) { if (anything) snapshot.photosOf(allPhotos, PhotoFilter()) else allPhotos.of(subject, about) }
    LaunchedEffect(photos.size) { if (photos.size < 2) ui.nav.back() }
    if (photos.size < 2) return
    // `photos` go from the oldest.
    val first = remember { photos.filter { chosen == null || it.photo.id in chosen } }
    var beforeId by rememberSaveable { mutableStateOf(first.firstOrNull()?.photo?.id) }
    var afterId by rememberSaveable { mutableStateOf(first.lastOrNull()?.photo?.id) }
    val before = photos.firstOrNull { it.photo.id == beforeId } ?: photos.first()
    val after = photos.firstOrNull { it.photo.id == afterId } ?: photos.last()
    val framings = listOf(rememberSaveable(before.photo.id, saver = FramingSaver) { mutableStateOf(Framing()) }, rememberSaveable(after.photo.id, saver = FramingSaver) { mutableStateOf(Framing()) })
    var split by rememberSaveable { mutableFloatStateOf(0.5f) }
    /** Which photo is being matched to the other: 0 the older one, 1 the newer one. */
    var fitting by rememberSaveable { mutableStateOf<Int?>(null) }
    Scaffold(
        containerColor = Paper,
        topBar = { PageBar(if (anything) "Kiedyś i dziś" else snapshot.titleOf(subject, about), ui.nav::back) },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            val gestures = when (val moving = fitting?.let(framings::get)) {
                null -> Modifier
                    .pointerInput(Unit) { detectTapGestures { split = it.x / size.width } }
                    .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> split = (change.position.x / size.width).coerceIn(0f, 1f) } }
                else -> Modifier.pointerInput(moving) { detectTransformGestures { _, pan, zoom, _ -> moving.value = moving.value.moved(pan, zoom, size) } }
            }
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color.Black)
                    .semantics { contentDescription = "Porównanie: ${before.photo.takenOn.full()} i ${after.photo.takenOn.full()}" }
                    .then(gestures),
            ) {
                val whole = Modifier.fillMaxSize()
                when (fitting) {
                    null -> {
                        PhotoImage(after, whole.framed(framings[1].value), small = false)
                        PhotoImage(before, whole.drawWithContent { clipRect(right = size.width * split) { this@drawWithContent.drawContent() } }.framed(framings[0].value), small = false)
                        val x = maxWidth * split
                        Box(Modifier.offset(x - 1.5.dp).width(3.dp).fillMaxHeight().background(Color.White))
                        Icon(
                            Icons.Rounded.SwapHoriz, null,
                            Modifier.align(Alignment.CenterStart).offset(x - 22.dp).size(44.dp).background(Color.White, CircleShape).padding(8.dp), tint = Ink,
                        )
                    }
                    // The one being moved is seen through, on top.
                    0 -> {
                        PhotoImage(after, whole.framed(framings[1].value), small = false)
                        PhotoImage(before, whole.alpha(0.5f).framed(framings[0].value), small = false)
                    }
                    else -> {
                        PhotoImage(before, whole.framed(framings[0].value), small = false)
                        PhotoImage(after, whole.alpha(0.5f).framed(framings[1].value), small = false)
                    }
                }
                if (fitting != 1) Label(before.photo.takenOn.short(), Modifier.align(Alignment.TopStart))
                if (fitting != 0) Label(after.photo.takenOn.short(), Modifier.align(Alignment.TopEnd))
            }
            // The controls of matching cover the rest, so that the frame, and what was matched in it, stays the same.
            Box {
                Column(if (fitting == null) Modifier else Modifier.clearAndSetSemantics {}) {
                    TextButton({ fitting = 0 }, Modifier.padding(horizontal = 4.dp)) { Text("Dopasuj kadr") }
                    Strip("Wcześniej", photos, before) { beforeId = it }
                    Strip("Później", photos, after) { afterId = it }
                }
                if (fitting != null) Surface(Modifier.matchParentSize(), color = Paper) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 8.dp), Arrangement.spacedBy(4.dp)) {
                        Text("Przesuwaj zdjęcie palcem, a dwoma palcami powiększaj, aż pokryje się z drugim. Oryginał się nie zmieni.", color = Muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(fitting == 0, { fitting = 0 }, { Text("Wcześniejsze") })
                            FilterChip(fitting == 1, { fitting = 1 }, { Text("Późniejsze") })
                            TextButton({ framings.forEach { it.value = Framing() } }) { Text("Od nowa") }
                            Button({ fitting = null }) { Text("Gotowe") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) = Text(
    text, modifier.padding(10.dp).background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(8.dp, 4.dp), color = Color.White,
)

@Composable
private fun Strip(label: String, photos: List<ShownPhoto>, chosen: ShownPhoto, onChoose: (String) -> Unit) {
    val state = rememberLazyListState(photos.indexOf(chosen).coerceAtLeast(0))
    Column(Modifier.padding(vertical = 6.dp)) {
        Text("$label: ${chosen.photo.takenOn.short()}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
        LazyRow(
            state = state, horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        ) {
            items(photos, { it.photo.id }) { shown ->
                val border = if (shown == chosen) Modifier.border(3.dp, Clay, MaterialTheme.shapes.small) else Modifier
                Thumb(shown, Modifier.size(52.dp, 68.dp).then(border)) { onChoose(shown.photo.id) }
            }
        }
    }
}
