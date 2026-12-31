package com.mwalczak.garden.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.HARVEST
import com.mwalczak.garden.data.HARVEST_ICON
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sort
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.allTasks
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.harvestOf
import com.mwalczak.garden.data.isOne
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.said
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.suggestedSection
import com.mwalczak.garden.data.titleOf
import kotlinx.coroutines.delay

/** A plant's photos full screen, from the oldest to the newest; plays them one after another. */
@Composable
fun ViewerScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Viewer) {
    val ui = LocalUi.current
    /** Those changed here stay, also when they no longer fit, so that nobody loses the one they look at. */
    var changed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val tool = snapshot.equipment.firstOrNull { it.id == screen.about?.equipmentId }
    val fitting = remember(allPhotos, screen, tool) {
        screen.only?.toHashSet() ?: (screen.filter?.let { snapshot.photosOf(allPhotos, it) } ?: tool?.let { allPhotos.of(it) } ?: allPhotos.of(screen.subject, screen.about)).mapTo(HashSet()) { it.photo.id }
    }
    val photos = remember(allPhotos, fitting, changed) { allPhotos.filter { it.photo.id in fitting || it.photo.id in changed } }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) ui.nav.leave() }
    if (photos.isEmpty()) return
    Turning()
    val pager = rememberPagerState(photos.indexOfFirst { it.photo.id == screen.photoId }.coerceAtLeast(0)) { photos.size }
    var playing by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    /** Only the picture is seen, also after going to another one, until it is touched again. */
    var bare by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    /** What is known of the plant of the photo is open over it. */
    var plantOpen by rememberSaveable { mutableStateOf(false) }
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
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            /** On its side there is little room for words. */
            val wide = maxWidth > maxHeight
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { photos[it].photo.id }) { page ->
                Zoomable(page == pager.currentPage, { zoomed = it }, if (bare) "Pokaż paski" else "Ukryj paski", { bare = !bare }) { PhotoImage(photos[page], Modifier.fillMaxSize(), small = false, contentScale = ContentScale.Fit) }
            }
            val plant = snapshot.titleOf(Subject(shown.photo.speciesId, shown.photo.plantId), null)
            if (!bare) Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.62f)).systemBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(ui.nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz") }
                // The plant of the photo is named below it, so not here again.
                val title = if (screen.filter != null || shown.photo.id !in fitting) "Galeria" else snapshot.titleOf(screen.subject, screen.about)
                Text(if (title == plant || title.isEmpty()) "Zdjęcia" else title, Modifier.weight(1f), maxLines = shortText, style = MaterialTheme.typography.titleMedium)
                if (shown.pending == null) {
                    if (!shown.photo.ofThing) StarButton(snapshot, Marked(MarkKind.Photo, shown.photo.id), off = Color.White)
                    TagButton(snapshot, Marked(MarkKind.Photo, shown.photo.id), "Tagi zdjęcia", Color.White)
                }
                if (shown.pending == null) IconButton({ changed = changed + shown.photo.id; editing = true }) { Icon(Icons.Rounded.Edit, "Zmień datę i notatkę") }
                IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Usuń zdjęcie") }
            }
            if (!bare) Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.62f)).systemBarsPadding().padding(16.dp, if (wide) NEAR else 10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (!wide) Text(shown.photo.takenOn.short(), style = MaterialTheme.typography.titleLarge)
                    val work = snapshot.allTasks.firstOrNull { it.id == shown.photo.taskId && screen.about?.taskId == null }
                    val event = snapshot.events.firstOrNull { it.id == shown.photo.eventId && screen.about?.eventId == null }
                    val facts = listOfNotNull(shown.photo.takenOn.season.label, work?.let { snapshot.name(it, showPlace = false) }, event?.let { "${it.icon} ${it.name}" }, "czeka na wysłanie".takeIf { shown.pending != null }) +
                        snapshot.equipment.filter { it != tool && shown.photo.id in it.galleryPhotoIds }.map { it.title }
                    val section = snapshot.garden.sections.firstOrNull { it.id == shown.photo.sectionId }
                    val opening = if (plant.isEmpty()) Modifier else Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Dane rośliny", role = Role.Button) { playing = false; changed = changed + shown.photo.id; plantOpen = true }.heightIn(min = 48.dp)
                    if (wide) {
                        Row(opening, verticalAlignment = Alignment.CenterVertically) { Text((listOf(shown.photo.takenOn.short(), plant, section?.title.orEmpty()).filter { it.isNotEmpty() } + facts).joinToString(" · ") + if (plant.isEmpty()) "" else " ›", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        return@Column
                    }
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Color.White.copy(alpha = 0.8f))
                    if (plant.isNotEmpty()) Row(opening, verticalAlignment = Alignment.CenterVertically) { Fact({ Text(snapshot.species[shown.photo.speciesId]?.emoji.orEmpty()) }, "$plant\u00a0›") }
                    section?.let { Fact({ Icon(Icons.Rounded.LocationOn, "Strefa", Modifier.size(20.dp)) }, it.title) }
                    snapshot.ageOf(shown)?.let { age ->
                        Row(
                            Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Pokaż historię wzrostu") { ui.nav.open(Screen.Growth(shown.photo.plantId!!)) }.heightIn(min = 48.dp),
                            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.History, null, Modifier.width(24.dp).height(20.dp))
                            Text(age, textDecoration = TextDecoration.Underline)
                        }
                    }
                    val picked = snapshot.harvests.firstOrNull { it.id == shown.photo.harvestId }
                    // Without a plant there is nothing to pick, whatever else is known about the photo.
                    val sort = snapshot.species[shown.photo.speciesId]?.sort
                    if (picked != null || shown.pending == null && shown.photo.harvestId == null && sort != null && sort != Sort.Thing && shown.photo.run { !ofThing && occurrenceId == null && checkId == null }) Row(
                        Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) {
                            playing = false
                            changed = changed + shown.photo.id
                            ui.form = if (picked != null) HealthForm.OfHarvest(picked) else HealthForm.OfHarvest(snapshot.harvestOf(Subject(shown.photo.speciesId, shown.photo.plantId), shown.photo.takenOn, shown.photo.sectionId), listOf(shown.photo.id))
                        }.heightIn(min = 48.dp),
                        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                    ) {
                        Text(HARVEST_ICON, Modifier.width(24.dp))
                        Text(if (picked == null) "Zapisz zbiór" else listOf(if (picked.days.isOne) "$HARVEST z ${picked.time}" else "$HARVEST, ${picked.time}", picked.said()).filter { it.isNotEmpty() }.joinToString(" · "), textDecoration = TextDecoration.Underline)
                    }
                    if (tool != null && shown.photo.id in tool.galleryPhotoIds) TextButton({
                        val before = tool.galleryPhotoIds
                        changed = changed - shown.photo.id
                        ui.act({ ui.undoable("Zdjęcie jest już tylko w galerii ogrodu.") { ui.app.gardens.showEquipmentIn(tool.id, before) } }) { ui.app.gardens.showEquipmentIn(tool.id, before - shown.photo.id) }
                    }, enabled = !ui.busy, shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Rounded.LinkOff, null, Modifier.width(24.dp).height(20.dp), tint = Color.White)
                        Text("Zdejmij z karty sprzętu", Modifier.padding(start = 8.dp), color = Color.White, textDecoration = TextDecoration.Underline)
                    }
                    shown.photo.notes?.takeIf { it.isNotBlank() }?.let { key(shown.photo.id) { Description(it) } }
                    snapshot.tagLine(Marked(MarkKind.Photo, shown.photo.id))?.let { Text(it, color = Color.White.copy(alpha = 0.8f)) }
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
    if (plantOpen) PlantOfPhoto(snapshot, Subject(shown.photo.speciesId, shown.photo.plantId)) { plantOpen = false }
    if (deleting) {
        Confirm("Usunąć zdjęcie?", "Z ${shown.photo.takenOn.short()}. " + if (shown.pending != null) "Nie zostało jeszcze wysłane, więc tego nie da się cofnąć." else (if (tool != null && shown.photo.id in tool.galleryPhotoIds) "Zniknie też z galerii ogrodu. " else "") + "Przez 30 dni można je przywrócić z kosza.", "Usuń", { deleting = false }) {
            if (shown.pending != null) ui.app.uploads.discard(shown.photo.id) else ui.act({ ui.say("Zdjęcie jest w koszu.") }) { ui.app.gardens.deletePhoto(shown.photo.id) }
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
    var section by remember { mutableStateOf(shown.photo.sectionId) }
    // What a label or symptoms are of is known already.
    val free = shown.photo.run { !ofThing && occurrenceId == null && checkId == null }
    var event by remember { mutableStateOf(snapshot.events.firstOrNull { it.id == shown.photo.eventId }) }
    val moved = when {
        subject == old -> emptyArray()
        subject.plantId != null -> arrayOf("plant_id" to subject.plantId)
        else -> arrayOf("species_id" to subject.speciesId.ifEmpty { null })
    }
    var problem by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    val saving = Saving(event.ready, problem = problem) {
        // Once, also when it is slid down right after the button.
        if (sent) return@Saving
        sent = true
        problem = null
        ui.act({ onClose(); ui.say("Zapisano.") }, { problem = it; sent = false }) {
            val entry = event?.id.let { if (it == shown.photo.eventId) emptyArray() else arrayOf("event_id" to it) }
            val place = if (section == shown.photo.sectionId) emptyArray() else arrayOf("section_id" to section)
            val text = notes.trim().ifEmpty { null }
            event?.let { ui.app.gardens.createEvent(snapshot.filled(it, day, text, subject) ?: it) }
            ui.app.gardens.updatePhoto(shown.photo.id, body("taken_on" to day, "notes" to text, *moved, *entry, *place))
        }
    }
    EditSheet("Edytuj zdjęcie", listOf(day, notes, subject, section, event), onClose, saving, slideSaves = true) {
        fun assign(to: Subject) { section = snapshot.suggestedSection(section, subject, to); subject = to }
        if (free) PlantField(snapshot, subject, onChange = ::assign)
        if (!shown.photo.ofThing) SectionField(snapshot, section) { section = it }
        OutlinedTextField(notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Opis") }, keyboardOptions = SENTENCES)
        Details(MORE, listOf(day.short(), event?.name), lacking = !event.ready) {
            if (free) OnePlantField(snapshot, subject, ::assign)
            DayField("Data wykonania zdjęcia · ${day.season.label}", day, pastOnly = true) { day = it }
            // A photo of work is in the calendar already.
            if (!shown.photo.ofThing && shown.photo.taskId == null) EventFields(snapshot, event, day) { event = it }
        }
    }
}

const val ASSIGN = "Przypisz do rośliny"
const val WHOLE_GARDEN = "Cały ogród"
private val SENTENCES = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

private const val MORE = "Więcej szczegółów"

/** What a photo shows; a species is enough, which of its plants it is can be told in the details. */
@Composable
private fun PlantField(snapshot: Snapshot, subject: Subject, recent: List<Subject> = emptyList(), onChange: (Subject) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    SubjectField(snapshot, "Roślina", subject) { choosing = true }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }, recent, none = true, anyOne = true) { onChange(it); choosing = false }
}

/** Which plant of the species, where it has more than one on the plan. */
@Composable
private fun OnePlantField(snapshot: Snapshot, subject: Subject, onChange: (Subject) -> Unit) {
    val species = snapshot.species[subject.speciesId] ?: return
    if (snapshot.garden.plants.count { it.speciesId == species.id } < 2) return
    var choosing by rememberSaveable { mutableStateOf(false) }
    ChoiceField("Konkretny egzemplarz", if (subject.plantId == null) "Cały gatunek" else snapshot.plantName(subject), Icons.Rounded.ArrowDropDown) { choosing = true }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }, first = species) { onChange(it); choosing = false }
}

/** Shows which plant something is about; touching it chooses another. */
@Composable
fun SubjectField(snapshot: Snapshot, label: String, subject: Subject, /** Said when there is none. */ empty: String = WHOLE_GARDEN, onClick: () -> Unit) =
    WithCorrection(snapshot.species[subject.speciesId].takeIf { snapshot.plants[subject.plantId]?.toIdentify != true }) { ChoiceField(label, snapshot.nameOf(subject) ?: empty, Icons.Rounded.ArrowDropDown, Modifier.weight(1f), onClick) }

/** Photos turn with the phone, unless its owner locked that; the rest of the app is always upright. */
@Composable
private fun Turning() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
}

/** Two fingers or a double tap zoom in; the picture goes back when its page is left. A single touch, which is none of these nor a swipe, does `onTap`. */
@Composable
private fun Zoomable(current: Boolean, onZoomed: (Boolean) -> Unit, tapLabel: String, onTap: () -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val tapped by rememberUpdatedState(onTap)
    fun set(newScale: Float, newOffset: Offset, width: Int, height: Int) {
        scale = newScale.coerceIn(1f, 6f)
        val (x, y) = width * (scale - 1) / 2 to height * (scale - 1) / 2
        offset = Offset(newOffset.x.coerceIn(-x, x), newOffset.y.coerceIn(-y, y))
        onZoomed(scale > 1f)
    }
    LaunchedEffect(current) { if (!current) { scale = 1f; offset = Offset.Zero } else onZoomed(false) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            // Turned with the phone, it is whole again.
            .onSizeChanged { if (scale > 1f) set(1f, Offset.Zero, it.width, it.height) }
            .semantics { onClick(tapLabel) { tapped(); true } }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tapped() }, onDoubleTap = { at ->
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    if (scale > 1f) set(1f, Offset.Zero, size.width, size.height) else set(3f, (middle - at) * 2f, size.width, size.height)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moving = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // A finger that hardly moves only touches.
                        moving = moving || fingers > 1 || event.changes.any { it.id == down.id && (it.position - down.position).getDistance() > viewConfiguration.touchSlop }
                        // One finger on a whole picture is left to the pager.
                        if (moving && (fingers > 1 || scale > 1f)) {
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

fun Snapshot.titleOf(subject: Subject, about: About?) = about?.let(::nameOf) ?: plants[subject.plantId]?.temporaryName?.takeIf { plants[subject.plantId]!!.toIdentify } ?: species[subject.speciesId]?.name.orEmpty()

/** What a photo is assigned to. */
@Composable
private fun Fact(icon: @Composable () -> Unit, name: String) = Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Box(Modifier.width(24.dp), Alignment.Center) { icon() }
    Text(name)
}

/** The first lines of what is written about a photo; the rest when touched. */
@Composable
private fun Description(text: String) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }
    val opening = if (long || whole) Modifier.clickable(onClickLabel = if (whole) "Zwiń opis" else "Rozwiń opis") { whole = !whole } else Modifier
    Column(Modifier.padding(top = 4.dp).then(opening)) {
        Text(
            text, if (whole) Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()) else Modifier,
            maxLines = if (whole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!whole) long = it.hasVisualOverflow },
        )
        if (long || whole) Text(if (whole) "Zwiń" else "Rozwiń", Modifier.padding(vertical = 6.dp), textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.labelLarge)
    }
}

/** What a photo is of, when it is more than a plant. */
fun Snapshot.nameOf(about: About): String {
    allTasks.firstOrNull { it.id == about.taskId }?.let { return name(it, showPlace = false) }
    events.firstOrNull { it.id == about.eventId }?.let { return "${it.icon} ${it.name}" }
    equipment.firstOrNull { it.id == about.equipmentId }?.let { return it.title }
    seeds.firstOrNull { it.id == about.seedId }?.let { return "Nasiona: ${titleOf(it)}" }
    purchases.firstOrNull { it.id == about.expenseId }?.let { return "Paragon: ${it.name}" }
    harvests.firstOrNull { it.id == about.harvestId }?.let { return "$HARVEST_ICON Zbiór, ${it.time}" }
    val product = health.product(about.productId)
    if (product != null) return if (product.homemade) product.name else "Etykieta: ${product.name}"
    val problem = health.occurrence(about.occurrenceId)?.problemId ?: health.preventiveChecks.firstOrNull { it.id == about.checkId }?.problemId
    return (if (about.checkId != null) "Kontrola: " else "Objawy: ") + health.problemName(problem)
}

/** Pictures just taken or picked: what they show, when they were taken, and off they go. */
@Composable
fun SaveScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Save) {
    val ui = LocalUi.current
    var subject by remember { mutableStateOf(screen.subject ?: Subject("")) }
    var section by remember { mutableStateOf(snapshot.suggestedSection(snapshot.health.occurrence(screen.about?.occurrenceId)?.sectionId ?: snapshot.harvests.firstOrNull { it.id == screen.about?.harvestId }?.sectionId, null, screen.subject)) }
    // A photo of work done long ago is most likely from that day.
    val done = remember { snapshot.tasks.firstOrNull { it.id == screen.about?.taskId }?.doneOn }
    fun dated(new: List<Draft>) = new.map { it.copy(takenOn = it.takenOn ?: done) }.sortedBy { it.takenOn }
    var drafts by rememberSaveable(stateSaver = saver<List<Draft>>()) { mutableStateOf(dated(screen.drafts)) }
    /** Those that are in the garden already, or are repeated here, to be decided on before anything is saved. */
    var copies by remember { mutableStateOf<List<Copy>>(emptyList()) }
    /** Copies to be added all the same. */
    var added by remember { mutableStateOf<Set<String>>(emptySet()) }
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { picked ->
        val new = ArrayList<Draft>()
        if (picked.isNotEmpty()) ui.act({ drafts = dated(new) }) {
            for (uri in picked) runCatching { Pictures.draft(context, uri) }.onSuccess { new += it }
            check(new.isNotEmpty()) { "Nie udało się odczytać tych zdjęć." }
        }
    }
    // Takes a while the first time.
    LaunchedEffect(Unit) { if (drafts.any { it.picked }) ui.app.lookAlikes.prepare() }
    var notes by rememberSaveable { mutableStateOf(screen.note) }
    var event by remember { mutableStateOf<GardenEvent?>(null) }
    val undated = drafts.count { it.takenOn == null }
    var dateless by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(undated) { if (undated > 0) dateless = true }
    val recent = remember(allPhotos) {
        // Ids made when photos are saved don't tell the order, so the newest days stand for "recently".
        allPhotos.asReversed().filter { it.photo.ofPlant }.map { Subject(it.photo.speciesId, it.photo.plantId) }.distinct().take(4)
    }
    fun save(photos: List<Draft>, message: String) {
        val of = subject
        if (photos.isNotEmpty()) {
            val garden = snapshot.garden.id
            val text = notes.trim().ifEmpty { null }
            val new = snapshot.filled(event, photos.first().takenOn, text, of)
            ui.app.savePhotos(photos.map {
                PendingPhoto(
                    it.id, garden, of.speciesId, of.plantId, it.takenOn!!, text,
                    occurrenceId = screen.about?.occurrenceId, checkId = screen.about?.checkId, productId = screen.about?.productId, taskId = screen.about?.taskId,
                    eventId = event?.id ?: screen.about?.eventId, event = new, sectionId = section, equipmentId = screen.about?.equipmentId, seedId = screen.about?.seedId, expenseId = screen.about?.expenseId, harvestId = screen.about?.harvestId,
                ) to it.file
            })
        }
        // Back to where the photo was started from, or to the plant when it was chosen here.
        if (screen.subject == null && photos.isNotEmpty()) (if (of.speciesId.isEmpty()) ui.nav.home(Tab.Gallery) else ui.nav.replace(Screen.Page(of, gallery = true))) else ui.nav.back()
        ui.say(message)
    }
    /** Saves the photos, or asks first about those that are there already. One just taken can't be. */
    fun check() {
        val all = drafts
        var known = true
        var found = emptyList<Copy>()
        if (all.none { it.picked }) return save(all, "Zapisano.")
        ui.act({
            copies = found
            added = emptySet()
            if (found.isEmpty()) save(all, (if (all.size == 1) "Zapisano." else addedAndSkipped(all.size, 0)) + if (known) "" else " Bez połączenia nie udało się sprawdzić, czy zdjęcia się nie powtarzają.")
        }) {
            known = ui.app.lookAlikes.prepare()
            found = ui.app.lookAlikes.copies(all.filter { it.picked }).map { (draft, same, twin) -> Copy(draft.id, draft.file, draft.takenOn, same, twin?.file) }
        }
    }
    // A photo just taken is nowhere else.
    val leaving = rememberLeaving(listOf(notes, event, subject, section, drafts.any { !it.picked }), ui.nav::back, first = remember { listOf(notes, event, subject, section, false) })
    BackHandler(onBack = leaving::ask)
    leaving.Question(if (drafts.size > 1) "Zdjęcia nie zostaną zapisane w ogrodzie." else "Zdjęcie nie zostanie zapisane w ogrodzie.")
    Scaffold(
        Modifier.imePadding(), containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar(if (drafts.size <= 1) "Dodaj zdjęcie" else "Dodaj zdjęcia", leaving::ask) },
        bottomBar = {
            if (drafts.isEmpty()) TextButton(ui.nav::back, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp)) { Text("Anuluj", Modifier.padding(6.dp)) }
            else Button({ check() }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp), enabled = undated == 0 && event.ready && !ui.busy) {
                Text(if (undated > 0) "Najpierw podaj brakujące daty" else if (!event.ready) "Najpierw nazwij wydarzenie" else "Zapisz", Modifier.padding(6.dp))
            }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize(), Arrangement.spacedBy(12.dp)) {
            if (drafts.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("Nie wybrano żadnego zdjęcia.", color = Muted)
                Button({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !ui.busy) { Text("Wybierz inne zdjęcia") }
            }
            else LazyRow(
                Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                items(drafts, { it.id }) { draft ->
                    Column(if (drafts.size == 1) Modifier.fillParentMaxWidth() else Modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            coil3.compose.AsyncImage(draft.file, "Podgląd zdjęcia", Modifier.fillMaxSize())
                            RemoveButton { drafts = drafts.filter { it.id != draft.id } }
                        }
                        if (drafts.size > 1) DayButton(draft.takenOn, "Podaj datę", pastOnly = true) { day -> drafts = drafts.map { if (it.id == draft.id) it.copy(takenOn = day) else it } }
                        if (drafts.size > 1) draft.takenOn?.let { Text(it.season.label, color = Muted, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                if (undated > 0) Text("W pliku nie ma daty zrobienia zdjęcia. Podaj ją, żeby trafiło na swoje miejsce w historii.", color = Clay)
                if (screen.about != null) Text(snapshot.nameOf(screen.about))
                fun assign(to: Subject) { section = snapshot.suggestedSection(section, subject, to); subject = to }
                val free = screen.about == null || screen.about.taskId != null || screen.about.eventId != null
                val one = drafts.singleOrNull()
                val date = @Composable { one?.let { DayField(listOfNotNull("Data wykonania zdjęcia", it.takenOn?.season?.label).joinToString(" · "), it.takenOn, pastOnly = true) { day -> drafts = listOf(it.copy(takenOn = day)) } } }
                // One that has to be given stays in view also after that.
                if (dateless) date()
                if (free) PlantField(snapshot, subject, recent, ::assign)
                if (screen.about?.ofThing != true) SectionField(snapshot, section) { section = it }
                OutlinedTextField(
                    notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Opis") },
                    singleLine = true, keyboardOptions = SENTENCES,
                )
                Details(MORE, listOf(one?.takenOn?.short(), event?.name), lacking = !event.ready) {
                    if (free) OnePlantField(snapshot, subject, ::assign)
                    if (!dateless) date()
                    if (screen.about == null) EventFields(snapshot, event, drafts.firstNotNullOfOrNull { it.takenOn }) { event = it }
                }
            }
        }
    }
    if (copies.isNotEmpty()) {
        val repeated = copies.mapTo(HashSet()) { it.key }
        CopiesSheet(
            snapshot, copies, added, drafts.count { it.id !in repeated || it.id in added }, { copies = emptyList() },
            onAdd = { copy, add -> added = if (add) added + copy.key else added - copy.key }, onDate = { _, _ -> },
        ) { skipAll ->
            val left = drafts.filter { it.id !in repeated || !skipAll && it.id in added }
            // A photo that is in the garden already isn't added again, but it still shows this harvest.
            val harvest = screen.about?.harvestId
            val there = if (harvest == null) emptyList() else copies.filter { copy -> left.none { it.id == copy.key } }.mapNotNull { it.same }.filter { it.pending == null }.map { it.photo.id }.distinct()
            copies = emptyList()
            save(left, addedAndSkipped(left.size, drafts.size - left.size))
            if (there.isNotEmpty()) ui.act({ ui.say("Zbiór pokaże zdjęcie, które jest już w galerii.") }) { for (id in there) ui.app.gardens.updatePhoto(id, body("harvest_id" to harvest)) }
        }
    }
}
