package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.Sighting
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.When
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.period
import java.time.LocalDate

/** Animals seen in the garden. */
@Composable
fun SightingsScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Mieszkańcy i goście", ui.nav::back) { BarAction("Dodaj zwierzę") { ui.nav.open(Screen.SightingForm(null)) } } },
    ) { inside ->
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.padding(inside).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (snapshot.sightings.isEmpty()) item("nothing", { GridItemSpan(maxLineSpan) }) { EmptyList("Zapisz, jakie zwierzęta widujesz w ogrodzie. Wystarczy nazwa albo samo zdjęcie.") }
            items(snapshot.sightings, { it.id }) { seen -> SightingCard(seen) { ui.nav.open(Screen.SightingForm(seen.id)) } }
        }
    }
}

@Composable
private fun SightingCard(seen: Sighting, onClick: () -> Unit) = Column(
    Modifier.clip(MaterialTheme.shapes.large).background(Card).clickable(onClick = onClick),
) {
    Box(Modifier.fillMaxWidth().aspectRatio(4 / 3f).background(GreenSoft), Alignment.Center) {
        val picture = seen.picture
        if (picture != null) PhotoImage(picture, Modifier.fillMaxSize(), description = null) else Text("🐾", fontSize = 32.sp)
    }
    Column(Modifier.padding(12.dp, 8.dp)) {
        Text(seen.title, style = MaterialTheme.typography.titleMedium)
        Text(seen.period(), color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** Keeps something from the API's format while another screen is open. */
inline fun <reified T> saver() = Saver<T, String>({ json.encodeToString(it) }, { json.decodeFromString<T>(it) })

/** Adds or changes an animal: its name, photo and when it was seen. */
@Composable
fun SightingFormScreen(snapshot: Snapshot, screen: Screen.SightingForm) {
    val ui = LocalUi.current
    val old = remember { snapshot.sightings.firstOrNull { it.id == screen.id } }
    val first = remember { if (old == null) LocalDate.now().let { When.of(it, it) } else When.of(old.seenFrom, old.seenTo, old.seasons) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var seen by rememberSaveable(stateSaver = saver<When>()) { mutableStateOf(first) }
    var taken by rememberSaveable(stateSaver = saver<Draft?>()) { mutableStateOf(null) }
    var removed by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun take(photo: Draft) {
        taken = photo
        val day = photo.takenOn
        if (old == null && seen == first && day != null) seen = seen.copy(day = minOf(day, LocalDate.now()))
    }
    LaunchedEffect(ui.taken) {
        take(ui.taken ?: return@LaunchedEffect)
        ui.taken = null
    }
    val context = LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) ui.act { take(runCatching { Pictures.draft(context, uri) }.getOrNull() ?: error("Nie udało się odczytać tego zdjęcia.")) }
    }
    val picture = old?.picture?.takeIf { !removed && taken == null }
    val close = { if (ui.nav.current == screen) ui.nav.back() }
    val leaving = rememberLeaving(listOf(name, seen, taken?.file, removed), close, first = listOf(old?.name.orEmpty(), first, null, false))
    BackHandler(onBack = leaving::ask)
    var problem by remember { mutableStateOf<String?>(null) }
    fun save() = ui.act(close, { problem = it }) {
        val gardens = ui.app.gardens
        val called = name.trim().ifEmpty { null }
        if (old == null) gardens.addSighting(called, seen, taken?.file)
        else gardens.updateSighting(old.id, called, seen.takeIf { it != first }, photo = taken?.file, withoutPhoto = removed && old.photoId != null)
    }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(old?.title ?: "Nowe zwierzę", leaving::ask)
        },
    ) { inside ->
        Column(
            Modifier.padding(inside).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val saving = Saving(seen.complete && (name.isNotBlank() || taken != null || picture != null), problem = problem, deletion = if (old != null) "Usuń wpis" to { deleting = true } else null) { problem = null; save() }
            FormContent(saving, leaving::ask) {
                val shape = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(MaterialTheme.shapes.medium)
                taken?.let { AsyncImage(it.file, "Podgląd zdjęcia", shape) }
                if (picture != null) PhotoImage(picture, shape.aspectRatio(4 / 3f).background(GreenSoft), small = false, contentScale = ContentScale.Fit, description = "Zdjęcie: ${old.title}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val has = taken != null || picture != null
                    Box {
                        var open by remember { mutableStateOf(false) }
                        OutlinedButton({ open = true }, enabled = !ui.busy) {
                            Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(20.dp))
                            Text(if (has) "Zmień zdjęcie" else "Dodaj zdjęcie", Modifier.padding(start = 8.dp))
                        }
                        DropdownMenu(open, { open = false }, containerColor = Card) {
                            DropdownMenuItem({ Text("Zrób zdjęcie") }, { open = false; ui.nav.open(Screen.Camera(null, forForm = true)) }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
                            DropdownMenuItem(
                                { Text("Wybierz z galerii") }, { open = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) },
                            )
                        }
                    }
                    if (has) TextButton({ taken = null; removed = true }) { Text("Usuń zdjęcie", color = MaterialTheme.colorScheme.error) }
                }
                TextField(name, { name = it }, "Jakie to zwierzę", 200, "Np. jeż. Nie wiesz? Wystarczy zdjęcie.")
                Lacking(name.isBlank() && taken == null && picture == null, "Podaj nazwę albo dodaj zdjęcie.")
                Chips("Kiedy", first.choices, seen.kind) { if (it != null) seen = seen.copy(kind = it) }
                when (seen.kind) {
                    When.Kind.Day -> DayButton(seen.day, "Kiedy", pastOnly = true) { if (it != null) seen = seen.copy(day = it) }
                    When.Kind.Seasons -> {
                        SeasonChips(seen) { seen = it }
                        Lacking(!seen.complete, "Wybierz co najmniej jedną porę roku.")
                    }
                    When.Kind.Unknown, When.Kind.Kept -> Unit
                }
            }
        }
    }
    leaving.Question()
    if (deleting && old != null) {
        Confirm("Usunąć wpis?", "Razem ze zdjęciem. Tego nie da się cofnąć.", "Usuń", { deleting = false }) {
            ui.act(close) { ui.app.gardens.deleteSighting(old.id) }
        }
    }
}

/** Seasons of any year, one or more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonChips(seen: When, onChange: (When) -> Unit) = Column {
    Text("Jedna lub kilka, bez podawania roku", color = Muted, style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(seen.wholeYear, { onChange(seen.toggleYear()) }, { Text("cały rok") })
        for (season in Season.entries) FilterChip(season in seen.seasons, { onChange(seen.toggle(season)) }, { Text(season.label) })
    }
}
