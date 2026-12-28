package com.mwalczak.garden.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mwalczak.garden.data.Album
import com.mwalczak.garden.data.Candidate
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.ImportState
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.subject
import com.mwalczak.garden.data.suggestedSection
import com.mwalczak.garden.data.title
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Brings many photos from the phone at once: they are picked, or `shared` by another app, looked through, and saved group by group. */
@Composable
fun ImportScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, first: Subject?, shared: Boolean = false) {
    val ui = LocalUi.current
    val import = ui.app.photoImport
    val garden = snapshot.garden.id
    val all = import.state.collectAsStateWithLifecycle().value
    val state = all?.takeIf { it.gardenId == garden && (it.photos.isNotEmpty() || it.reading > 0 || it.saving != null) }
    var leaving by remember { mutableStateOf(false) }
    val activity = LocalActivity.current
    fun close() {
        ui.nav.back()
        // To the app the photos came from.
        if (shared) activity?.moveTaskToBack(true)
    }
    fun leave() {
        // What is being saved goes on without the screen.
        if (state != null && state.saving == null) leaving = true else close()
    }
    BackHandler { leave() }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Import zdjęć", ::leave) },
        bottomBar = { if (state != null) Choices(snapshot, allPhotos, state, first) },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            if (state == null) Sources(garden, all?.unreadable ?: 0) else Preview(snapshot, state, shared)
        }
    }
    // The last of them is saved: on to where they can be seen.
    var saved by remember { mutableStateOf(false) }
    if (all != null && all.gardenId == garden && (all.saving != null || all.skipped > 0)) saved = true
    LaunchedEffect(state == null) {
        if (state != null || !saved) return@LaunchedEffect
        val (added, skipped) = import.state.value.let { (it?.added ?: 0) to (it?.skipped ?: 0) }
        import.clear()
        if (shared) {
            close()
            // Seen there too.
            Toast.makeText(ui.app, addedAndSkipped(added, skipped), Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        if (first != null && first.speciesId.isNotEmpty()) ui.nav.replace(Screen.Page(first, gallery = true)) else ui.nav.home(Tab.Gallery)
        ui.say(addedAndSkipped(added, skipped))
    }
    if (leaving) Confirm("Zakończyć import?", "Zdjęcia, których nie udało się jeszcze zapisać, zostają w telefonie.", "Zakończ", { leaving = false }) {
        import.clear()
        close()
    }
}

private fun Context.allows(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Where the photos come from: picked one by one, or a whole album. */
@Composable
private fun Sources(garden: String, unreadable: Int) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val import = ui.app.photoImport
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { if (it.isNotEmpty()) import.add(garden, it) }
    val all = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    // From Android 14 on, the user can let the app see only some photos.
    fun some() = Build.VERSION.SDK_INT >= 34 && !context.allows(all) && context.allows(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    var albums by remember { mutableStateOf<List<Album>?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var looking by rememberSaveable { mutableStateOf(false) }
    fun load() = ui.act { albums = import.albums() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refused = !context.allows(all) && !some()
        looking = !refused
        if (!refused) load()
    }
    fun askForPhotos() = ask.launch(if (Build.VERSION.SDK_INT >= 34) arrayOf(all, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else arrayOf(all))
    LaunchedEffect(Unit) { if (looking && albums == null) load() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            if (unreadable > 0) Text("Nie udało się odczytać: ${photoCount(unreadable)}.", Modifier.padding(bottom = 10.dp), color = Clay)
            Text("Przed zapisaniem obejrzysz zdjęcia. Aplikacja odczyta, kiedy powstały, i oznaczy te, które mogą już być w ogrodzie.", color = Muted)
        }
        item {
            Button({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
                Text("Wybierz zdjęcia", Modifier.padding(8.dp))
            }
        }
        item {
            OutlinedButton({ if (context.allows(all)) { looking = true; load() } else askForPhotos() }, Modifier.fillMaxWidth()) { Text("Wybierz cały album", Modifier.padding(8.dp)) }
        }
        if (refused) item {
            Column {
                Text("Aby pokazać albumy, aplikacja potrzebuje dostępu do zdjęć. Bez niego możesz wybrać zdjęcia pojedynczo.")
                TextButton({ context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }) { Text("Ustawienia") }
            }
        }
        val found = albums ?: return@LazyColumn
        if (some()) item {
            Column {
                Text("Aplikacja widzi tylko zdjęcia, które jej udostępniono, więc albumy mogą być niepełne.")
                TextButton(::askForPhotos) { Text("Zmień dostęp") }
            }
        }
        if (found.isEmpty()) item { Empty("Nie ma tu zdjęć.") }
        items(found) { album ->
            Row(
                Modifier.fillMaxWidth().clickable { import.add(garden, album.photos) }.padding(vertical = 4.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                AsyncImage(album.photos.first(), null, Modifier.size(64.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop)
                Column {
                    Text(album.name, style = MaterialTheme.typography.titleMedium)
                    Text(photoCount(album.photos.size), color = Muted)
                }
            }
        }
    }
}

/** All photos picked, by month; those without a date first. */
@Composable
private fun Preview(snapshot: Snapshot, state: ImportState, shared: Boolean) {
    val ui = LocalUi.current
    val import = ui.app.photoImport
    var opened by remember { mutableStateOf<Uri?>(null) }
    val groups = remember(state.photos) {
        state.photos.groupBy { it.takenOn?.let(YearMonth::from) }.toList()
            .sortedWith(compareBy<Pair<YearMonth?, List<Candidate>>> { it.first != null }.thenByDescending { it.first ?: YearMonth.now() })
            .map { (month, photos) -> month to photos.sortedByDescending { it.takenOn } }
    }
    if (state.reading > 0) {
        LinearProgressIndicator({ state.photos.size / (state.photos.size + state.reading).toFloat() }, Modifier.fillMaxWidth())
        Text("Czytam zdjęcia, zostało: ${state.reading}", Modifier.padding(16.dp, 4.dp), color = Muted)
    }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item("notes", { GridItemSpan(maxLineSpan) }) {
            Column {
                // Nobody chose it on the way here.
                if (shared) Text("Do ogrodu: ${snapshot.garden.name}", color = Muted)
                if (state.added + state.skipped > 0) Text("Do tej pory: ${addedAndSkipped(state.added, state.skipped)}", color = Muted)
                val twice = state.photos.count { it.duplicate }
                if (twice > 0) Text("Możliwe duplikaty: ${photoCount(twice)}. Zapytamy o nie przed zapisaniem.", color = Clay)
                val failed = state.photos.count { it.failed }
                if (failed > 0) Text("Nie udało się zapisać: ${photoCount(failed)}.", color = Clay)
                if (state.unreadable > 0) Text("Nie udało się odczytać: ${photoCount(state.unreadable)}.", color = Clay)
                if (state.unchecked) Text("Nie udało się wczytać zdjęć ogrodu, więc część duplikatów może nie być zaznaczona.", color = Clay)
            }
        }
        for ((month, photos) in groups) {
            item("$month", { GridItemSpan(maxLineSpan) }) {
                // Possible duplicates are chosen only one by one.
                val some = photos.filter { !it.duplicate }.ifEmpty { photos }
                val uris = some.mapTo(HashSet()) { it.uri }
                val chosen = some.all { it.chosen }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(month?.let { "${it.title()} · ${it.atDay(1).season.label}" } ?: "Bez daty", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton({ import.choose(uris, !chosen) }) { Text(if (chosen) "Odznacz" else "Zaznacz") }
                }
            }
            items(photos, { it.uri.toString() }) { photo -> Tile(photo, { import.choose(setOf(photo.uri), it) }, { import.remove(photo.uri) }.takeIf { state.saving == null }) { opened = photo.uri } }
        }
    }
    state.photos.firstOrNull { it.uri == opened }?.let { Closer(snapshot, it) { opened = null } }
}

@Composable
private fun Tile(photo: Candidate, onChoose: (Boolean) -> Unit, onRemove: (() -> Unit)?, onOpen: () -> Unit) = Column {
    val day = photo.takenOn?.short() ?: "bez daty"
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)
            .toggleable(photo.chosen, onValueChange = onChoose)
            .semantics { contentDescription = "Zdjęcie, $day" + if (photo.duplicate) ", możliwy duplikat" else "" },
    ) {
        AsyncImage(photo.uri, null, Modifier.fillMaxSize().alpha(if (photo.chosen) 1f else 0.45f), contentScale = ContentScale.Crop)
        Icon(
            if (photo.chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
            Modifier.align(Alignment.TopStart).padding(4.dp).size(26.dp).background(if (photo.chosen) Color.White else Ink.copy(alpha = 0.4f), CircleShape),
            tint = if (photo.chosen) Green else Color.White,
        )
        if (onRemove != null) RemoveButton(onRemove)
        IconButton(onOpen, Modifier.align(Alignment.BottomEnd).size(40.dp)) {
            Icon(Icons.Rounded.ZoomIn, "Powiększ", Modifier.background(Ink.copy(alpha = 0.55f), CircleShape).padding(4.dp), tint = Color.White)
        }
    }
    Text(
        if (photo.failed) "Nie zapisano" else if (photo.duplicate) "Duplikat?" else photo.takenOn?.let { "${it.dayOfMonth}.${"%02d".format(it.monthValue)}.${it.year}" } ?: "Bez daty",
        color = if (photo.duplicate || photo.failed || photo.takenOn == null) Clay else Muted, style = MaterialTheme.typography.bodySmall,
    )
}

/** One photo larger, next to the one it may repeat, with its date to correct. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Closer(snapshot: Snapshot, photo: Candidate, onClose: () -> Unit) {
    val import = LocalUi.current.app.photoImport
    Sheet(photo.takenOn?.short() ?: "Bez daty", onClose, tall = true) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
            AsyncImage(photo.uri, "Zdjęcie z telefonu", Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Fit)
            photo.same?.let { PhotoImage(it, Modifier.weight(1f).fillMaxHeight(), small = false, contentScale = ContentScale.Fit, description = "Zdjęcie, które już jest w ogrodzie") }
        }
        photo.same?.let {
            val of = if (it.photo.speciesId.isEmpty()) "" else ", " + snapshot.plantOrSpecies(Subject(it.photo.speciesId, it.photo.plantId))
            Text("Po prawej zdjęcie, które już jest w ogrodzie, z ${it.photo.takenOn.short()}$of.", color = Clay)
        }
        if (photo.twin != null) Text("Takie samo zdjęcie jest już wśród wybranych.", color = Clay)
        DayButton(photo.takenOn, "Podaj datę", pastOnly = true) { if (it != null) import.date(setOf(photo.uri), it) }
        Button({ import.choose(setOf(photo.uri), !photo.chosen); onClose() }, Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(if (photo.chosen) "Pomiń to zdjęcie" else "Zaznacz do zapisania")
        }
    }
}

/** What the chosen photos are of, and the button to save them. */
@Composable
private fun Choices(snapshot: Snapshot, allPhotos: List<ShownPhoto>, state: ImportState, first: Subject?) {
    val import = LocalUi.current.app.photoImport
    var speciesId by rememberSaveable { mutableStateOf(first?.speciesId.orEmpty()) }
    var plantId by rememberSaveable { mutableStateOf(first?.plantId) }
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    // Kept for the next photos, which may be of the same event.
    var event by remember { mutableStateOf<GardenEvent?>(null) }
    val task = snapshot.tasks.firstOrNull { it.id == taskId }
    val subject = Subject(speciesId, plantId)
    var sectionId by rememberSaveable { mutableStateOf(snapshot.suggestedSection(null, null, first)) }
    fun set(of: Subject) {
        sectionId = snapshot.suggestedSection(sectionId, subject, of)
        speciesId = of.speciesId
        plantId = of.plantId
    }
    val chosen = state.photos.filter { it.chosen }
    val undated = chosen.filter { it.takenOn == null }
    val copies = state.photos.filter { it.duplicate }.map { Copy(it.uri.toString(), it.uri, it.takenOn, it.same, it.twin) }
    /** Duplicates are being decided on, before anything is saved. */
    var deciding by remember { mutableStateOf(false) }
    fun save() = import.saveChosen(subject, task?.id, event?.id, snapshot.filled(event, chosen.mapNotNull { it.takenOn }.minOrNull(), null, subject), sectionId)
    Surface(color = Card, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(16.dp, 12.dp), Arrangement.spacedBy(6.dp)) {
            val saving = state.saving
            if (saving != null) {
                Text("Zapisuję: ${saving.first} z ${saving.second}. Możesz wyjść z tego ekranu.")
                LinearProgressIndicator({ saving.first / saving.second.toFloat() }, Modifier.fillMaxWidth())
                return@Column
            }
            Text(if (chosen.isEmpty()) "Zaznacz zdjęcia do zapisania." else "Zaznaczone: ${photoCount(chosen.size)}. Możesz zapisywać je partiami, każdą do innej rośliny.", style = MaterialTheme.typography.bodyMedium)
            SubjectField(snapshot, ASSIGN, subject) { choosing = true }
            SectionField(snapshot, sectionId) { sectionId = it }
            ChoiceField("Praca z kalendarza", task?.let { "${snapshot.name(it)}, ${(it.doneOn ?: it.dueOn).short()}" } ?: "Bez pracy", Icons.Rounded.ArrowDropDown) { linking = true }
            if (task == null) EventFields(snapshot, event, chosen.mapNotNull { it.takenOn }.minOrNull()) { event = it }
            if (undated.isNotEmpty()) {
                DayButton(null, "Podaj datę: ${photoCount(undated.size)}", Modifier.fillMaxWidth(), pastOnly = true) { if (it != null) import.date(undated.mapTo(HashSet()) { p -> p.uri }, it) }
            }
            Button({ if (copies.isEmpty()) save() else deciding = true }, Modifier.fillMaxWidth(), enabled = (chosen.isNotEmpty() || copies.isNotEmpty()) && undated.isEmpty() && event.ready && state.reading == 0) {
                Text(if (undated.isNotEmpty()) "Najpierw podaj brakujące daty" else if (chosen.isEmpty() && copies.isNotEmpty()) "Sprawdź duplikaty: ${photoCount(copies.size)}" else "Zapisz: ${photoCount(chosen.size)}")
            }
        }
    }
    val recent = remember(allPhotos) { allPhotos.asReversed().filter { it.photo.ofPlant }.map { Subject(it.photo.speciesId, it.photo.plantId) }.distinct().take(4) }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }, recent, none = true) { set(it); choosing = false }
    if (deciding && copies.isNotEmpty()) CopiesSheet(
        snapshot, copies, chosen.mapTo(HashSet()) { it.uri.toString() }, chosen.size, { deciding = false },
        onAdd = { copy, add -> import.choose(setOf(copy.key.toUri()), add) }, onDate = { copy, day -> import.date(setOf(copy.key.toUri()), day) },
    ) { skipAll ->
        deciding = false
        if (skipAll) import.choose(copies.mapTo(HashSet()) { it.key.toUri() }, false)
        import.skipDuplicates()
        save()
    }
    if (linking) TaskPicker(snapshot, chosen.firstNotNullOfOrNull { it.takenOn } ?: LocalDate.now(), { linking = false }) {
        taskId = it?.id
        // Photos are in one entry of the calendar at most.
        if (it != null) event = null
        // Work on a plant is most likely what its photos show.
        if (it != null && speciesId.isEmpty()) snapshot.subject(it)?.let(::set)
        linking = false
    }
}

/** Chooses work from the calendar, the closest to a day first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskPicker(snapshot: Snapshot, near: LocalDate, onClose: () -> Unit, onPick: (Task?) -> Unit) {
    var search by remember { mutableStateOf("") }
    val tasks = remember(snapshot, near, search) {
        snapshot.tasks.filter { matches(snapshot.name(it) + " " + it.notes.orEmpty(), search) }
            .sortedBy { abs(ChronoUnit.DAYS.between(it.doneOn ?: it.dueOn, near)) }.take(100)
    }
    Sheet("Do której pracy należą?", onClose, tall = true) {
        SearchField(search, { search = it }, hint = "Szukaj w kalendarzu")
        OutlinedButton({ onPick(null) }, Modifier.fillMaxWidth()) { Text("Bez pracy z kalendarza") }
        LazyColumn(Modifier.weight(1f).imePadding()) {
            items(tasks, { it.id }) { task ->
                Column(Modifier.fillMaxWidth().clickable { onPick(task) }.padding(vertical = 8.dp)) {
                    Text(snapshot.name(task), style = MaterialTheme.typography.titleMedium)
                    Text(task.doneOn?.let { "zrobione ${it.short()}" } ?: "zaplanowane na ${task.dueOn.short()}", color = Muted)
                }
            }
            if (tasks.isEmpty()) item { Empty("Nie ma takiej pracy w kalendarzu.") }
        }
    }
}

private fun Snapshot.plantOrSpecies(subject: Subject) = if (subject.plantId != null) plantName(subject) else species[subject.speciesId]?.name.orEmpty()
