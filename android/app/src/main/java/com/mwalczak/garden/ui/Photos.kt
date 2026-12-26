package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.EVENT_ICON
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.gardenPhotos
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.plantName
import kotlinx.coroutines.delay

/** A plant's photos full screen, from the oldest to the newest; plays them one after another. */
@Composable
fun ViewerScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Viewer) {
    val ui = LocalUi.current
    val photos = remember(allPhotos, screen) { screen.general?.let(allPhotos::gardenPhotos) ?: allPhotos.of(screen.subject, screen.about) }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) ui.nav.back() }
    if (photos.isEmpty()) return
    val pager = rememberPagerState(photos.indexOfFirst { it.photo.id == screen.photoId }.coerceAtLeast(0)) { photos.size }
    var playing by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val shown = photos[pager.currentPage.coerceAtMost(photos.lastIndex)]

    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        // From the end, it starts over.
        if (pager.currentPage == photos.lastIndex) pager.scrollToPage(0)
        while (pager.currentPage < photos.lastIndex) {
            delay(1200)
            pager.animateScrollToPage(pager.currentPage + 1)
        }
        playing = false
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { photos[it].photo.id }) { page ->
                Zoomable(page == pager.currentPage, { zoomed = it }) { PhotoImage(photos[page], Modifier.fillMaxSize(), small = false, contentScale = ContentScale.Fit) }
            }
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).systemBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(ui.nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz") }
                Text(if (screen.general != null) snapshot.species[shown.photo.speciesId]?.name ?: "Ogród" else snapshot.titleOf(screen.subject, screen.about), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                if (shown.pending == null) IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Zmień datę i notatkę") }
                IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Usuń zdjęcie") }
            }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).systemBarsPadding().padding(16.dp, 10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(shown.photo.takenOn.full(), style = MaterialTheme.typography.titleLarge)
                    val work = snapshot.tasks.firstOrNull { it.id == shown.photo.taskId && screen.about?.taskId == null }
                    val event = snapshot.events.firstOrNull { it.id == shown.photo.eventId && screen.about?.eventId == null }
                    val facts = listOfNotNull(work?.let { snapshot.name(it, showPlace = false) }, event?.let { "$EVENT_ICON ${it.name}" }, snapshot.ageOf(shown), "czeka na wysłanie".takeIf { shown.pending != null })
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Color.White.copy(alpha = 0.8f))
                    shown.photo.notes?.let { Text(it) }
                }
                if (photos.size > 1) {
                    Text("${pager.currentPage + 1} / ${photos.size}", color = Color.White.copy(alpha = 0.8f))
                    IconButton({ playing = !playing }, Modifier.size(56.dp).background(Color.White.copy(alpha = 0.18f), CircleShape)) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Zatrzymaj" else "Odtwórz po kolei", Modifier.size(32.dp))
                    }
                }
            }
            SnackbarHost(ui.snackbar, Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 80.dp))
        }
    }
    if (editing) EditPhoto(snapshot, shown) { editing = false }
    if (deleting) {
        Confirm("Usunąć zdjęcie?", "Z ${shown.photo.takenOn.full()}. Tego nie da się cofnąć.", "Usuń", { deleting = false }) {
            if (shown.pending != null) ui.app.uploads.discard(shown.photo.id) else ui.act { ui.app.gardens.deletePhoto(shown.photo.id) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPhoto(snapshot: Snapshot, shown: ShownPhoto, onClose: () -> Unit) {
    val ui = LocalUi.current
    var day by remember { mutableStateOf(shown.photo.takenOn) }
    var notes by remember { mutableStateOf(shown.photo.notes.orEmpty()) }
    val old = remember { Subject(shown.photo.speciesId, shown.photo.plantId) }
    var subject by remember { mutableStateOf(old) }
    var choosing by remember { mutableStateOf(false) }
    // What a label or symptoms are of is known already.
    val free = shown.photo.run { productId == null && occurrenceId == null && checkId == null }
    var event by remember { mutableStateOf(snapshot.events.firstOrNull { it.id == shown.photo.eventId }) }
    val moved = when {
        subject == old -> emptyArray()
        subject.plantId != null -> arrayOf("plant_id" to subject.plantId)
        else -> arrayOf("species_id" to subject.speciesId.ifEmpty { null })
    }
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(8.dp),
        ) {
            Text("Edytuj zdjęcie", style = MaterialTheme.typography.titleLarge)
            if (free) SubjectField(snapshot, ASSIGN, subject) { choosing = true }
            DayField("Data wykonania zdjęcia", day, pastOnly = true) { day = it }
            OutlinedTextField(notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Opis zdjęcia") }, keyboardOptions = SENTENCES)
            // A photo of work is in the calendar already.
            if (shown.photo.productId == null && shown.photo.taskId == null) EventFields(snapshot, event, day) { event = it }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                {
                    problem = null
                    ui.act(onClose, { problem = it }) {
                        val entry = event?.id.let { if (it == shown.photo.eventId) emptyArray() else arrayOf("event_id" to it) }
                        val text = notes.trim().ifEmpty { null }
                        event?.let { ui.app.gardens.createEvent(snapshot.filled(it, day, text, subject) ?: it) }
                        ui.app.gardens.updatePhoto(shown.photo.id, body("taken_on" to day, "notes" to text, *moved, *entry))
                    }
                },
                Modifier.fillMaxWidth().padding(bottom = 16.dp), enabled = !ui.busy && event.ready,
            ) { Text("Zapisz zmiany") }
        }
    }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }, none = true) { subject = it; choosing = false }
}

const val ASSIGN = "Przypisz do rośliny"
const val WHOLE_GARDEN = "Cały ogród"
private val SENTENCES = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

/** Shows which plant something is about; touching it chooses another. */
@Composable
fun SubjectField(snapshot: Snapshot, label: String, subject: Subject, onClick: () -> Unit) =
    ChoiceField(label, snapshot.nameOf(subject) ?: WHOLE_GARDEN, Icons.Rounded.ArrowDropDown, onClick = onClick)

/** Two fingers or a double tap zoom in; the picture goes back when its page is left. */
@Composable
private fun Zoomable(current: Boolean, onZoomed: (Boolean) -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    fun set(newScale: Float, newOffset: Offset, width: Int, height: Int) {
        scale = newScale.coerceIn(1f, 6f)
        val (x, y) = width * (scale - 1) / 2 to height * (scale - 1) / 2
        offset = Offset(newOffset.x.coerceIn(-x, x), newOffset.y.coerceIn(-y, y))
        onZoomed(scale > 1f)
    }
    LaunchedEffect(current) { if (!current) { scale = 1f; offset = Offset.Zero } else onZoomed(false) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    if (scale > 1f) set(1f, Offset.Zero, size.width, size.height) else set(3f, (middle - at) * 2f, size.width, size.height)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // One finger on a whole picture is left to the pager.
                        if (event.changes.count { it.pressed } > 1 || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val middle = Offset(size.width / 2f, size.height / 2f)
                            val held = event.calculateCentroid().takeIf { it != Offset.Unspecified } ?: middle
                            val real = (scale * zoom).coerceIn(1f, 6f) / scale
                            set(scale * zoom, (offset - (held - middle)) * real + (held - middle) + event.calculatePan(), size.width, size.height)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
    ) { content() }
}

/** Two photos on top of each other with a divider to slide: the older one on the left. */
@Composable
fun CompareScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, subject: Subject, about: About?) {
    val ui = LocalUi.current
    val photos = remember(allPhotos, subject, about) { allPhotos.of(subject, about) }
    LaunchedEffect(photos.size) { if (photos.size < 2) ui.nav.back() }
    if (photos.size < 2) return
    var beforeId by rememberSaveable { mutableStateOf(photos.first().photo.id) }
    var afterId by rememberSaveable { mutableStateOf(photos.last().photo.id) }
    val before = photos.firstOrNull { it.photo.id == beforeId } ?: photos.first()
    val after = photos.firstOrNull { it.photo.id == afterId } ?: photos.last()
    var split by rememberSaveable { mutableFloatStateOf(0.5f) }
    Scaffold(
        containerColor = Paper,
        topBar = { PageBar(snapshot.titleOf(subject, about), ui.nav::back) },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().background(Color.Black)
                    .semantics { contentDescription = "Porównanie: ${before.photo.takenOn.full()} i ${after.photo.takenOn.full()}" }
                    .pointerInput(Unit) { detectTapGestures { split = it.x / size.width } }
                    .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> split = (change.position.x / size.width).coerceIn(0f, 1f) } },
            ) {
                PhotoImage(after, Modifier.fillMaxSize(), small = false)
                PhotoImage(before, Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * split) { this@drawWithContent.drawContent() } }, small = false)
                val x = maxWidth * split
                Box(Modifier.offset(x - 1.5.dp).width(3.dp).fillMaxHeight().background(Color.White))
                Icon(
                    Icons.Rounded.SwapHoriz, null,
                    Modifier.align(Alignment.CenterStart).offset(x - 22.dp).size(44.dp).background(Color.White, CircleShape).padding(8.dp), tint = Ink,
                )
                Label(before.photo.takenOn.full(), Modifier.align(Alignment.TopStart))
                Label(after.photo.takenOn.full(), Modifier.align(Alignment.TopEnd))
            }
            Strip("Wcześniej", photos, before) { beforeId = it }
            Strip("Później", photos, after) { afterId = it }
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
        Text("$label: ${chosen.photo.takenOn.full()}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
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

private fun Snapshot.titleOf(subject: Subject, about: About?) = about?.let(::nameOf) ?: species[subject.speciesId]?.name.orEmpty()

/** A plant, a species, or nothing for the garden in general. */
fun Snapshot.nameOf(subject: Subject): String? =
    if (subject.plantId != null) plantName(subject) else species[subject.speciesId]?.let { "${it.emoji} ${it.name}" }

/** What a photo is of, when it is more than a plant. */
fun Snapshot.nameOf(about: About): String {
    tasks.firstOrNull { it.id == about.taskId }?.let { return name(it, showPlace = false) }
    events.firstOrNull { it.id == about.eventId }?.let { return "$EVENT_ICON ${it.name}" }
    val product = health.product(about.productId)
    if (product != null) return "Etykieta: ${product.name}"
    val problem = health.occurrence(about.occurrenceId)?.problemId ?: health.preventiveChecks.firstOrNull { it.id == about.checkId }?.problemId
    return (if (about.checkId != null) "Kontrola: " else "Objawy: ") + health.problemName(problem)
}

/** Pictures just taken or picked: what they show, when they were taken, and off they go. */
@Composable
fun SaveScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Save) {
    val ui = LocalUi.current
    var subject by remember { mutableStateOf(screen.subject ?: Subject("")) }
    // A photo of work done long ago is most likely from that day.
    val done = remember { snapshot.tasks.firstOrNull { it.id == screen.about?.taskId }?.doneOn }
    var drafts by remember { mutableStateOf(screen.drafts.map { it.copy(takenOn = it.takenOn ?: done) }.sortedBy { it.takenOn }) }
    var notes by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var event by remember { mutableStateOf<GardenEvent?>(null) }
    val undated = drafts.count { it.takenOn == null }
    val recent = remember(allPhotos) {
        // Ids made when photos are saved don't tell the order, so the newest days stand for "recently".
        allPhotos.asReversed().filter { it.photo.ofPlant }.map { Subject(it.photo.speciesId, it.photo.plantId) }.distinct().take(4)
    }
    Scaffold(
        Modifier.imePadding(), containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar(if (drafts.size == 1) "Dodaj zdjęcie" else "Dodaj zdjęcia", ui.nav::back) },
        bottomBar = {
            Button(
                {
                    val of = subject
                    val garden = snapshot.garden.id
                    val text = notes.trim().ifEmpty { null }
                    val new = snapshot.filled(event, drafts.first().takenOn, text, of)
                    ui.app.savePhotos(drafts.map {
                        PendingPhoto(
                            it.id, garden, of.speciesId, of.plantId, it.takenOn!!, text,
                            occurrenceId = screen.about?.occurrenceId, checkId = screen.about?.checkId, productId = screen.about?.productId, taskId = screen.about?.taskId,
                            eventId = event?.id ?: screen.about?.eventId, event = new,
                        ) to it.file
                    })
                    // Back to where the photo was started from, or to the plant when it was chosen here.
                    if (screen.subject == null) ui.nav.replace(if (of.speciesId.isEmpty()) Screen.Photos else Screen.Page(of, gallery = true)) else ui.nav.back()
                    ui.say("Zapisano.")
                },
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp),
                enabled = undated == 0 && event.ready,
            ) { Text("Zapisz", Modifier.padding(6.dp)) }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize(), Arrangement.spacedBy(12.dp)) {
            LazyRow(
                Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            ) {
                items(drafts, { it.id }) { draft ->
                    Column(if (drafts.size == 1) Modifier.fillParentMaxWidth() else Modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        coil3.compose.AsyncImage(draft.file, "Podgląd zdjęcia", Modifier.weight(1f).fillMaxWidth())
                        if (drafts.size > 1) DayButton(draft.takenOn, "Podaj datę", pastOnly = true) { day -> drafts = drafts.map { if (it.id == draft.id) it.copy(takenOn = day) else it } }
                    }
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                if (undated > 0) Text("W pliku nie ma daty zrobienia zdjęcia. Podaj ją, żeby trafiło na swoje miejsce w historii.", color = Clay)
                if (screen.about != null) Text(snapshot.nameOf(screen.about))
                if (screen.about == null || screen.about.taskId != null || screen.about.eventId != null) SubjectField(snapshot, ASSIGN, subject) { choosing = true }
                drafts.singleOrNull()?.let { one -> DayField("Data wykonania zdjęcia", one.takenOn, pastOnly = true) { drafts = listOf(one.copy(takenOn = it)) } }
                OutlinedTextField(
                    notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text(if (drafts.size == 1) "Opis zdjęcia" else "Opis zdjęć") },
                    singleLine = true, keyboardOptions = SENTENCES,
                )
                if (screen.about == null) EventFields(snapshot, event, drafts.firstNotNullOfOrNull { it.takenOn }) { event = it }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }, recent, none = true) { subject = it; choosing = false }
}
