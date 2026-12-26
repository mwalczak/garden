package com.mwalczak.garden.ui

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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.Sighting
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.When
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.period
import com.mwalczak.garden.data.periodName
import java.time.LocalDate

/** Animals seen in the garden. */
@Composable
fun SightingsScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Mieszkańcy i goście", ui.nav::back) },
        floatingActionButton = {
            ExtendedFloatingActionButton({ ui.nav.open(Screen.SightingForm(null)) }, containerColor = Green, contentColor = Card) {
                Icon(Icons.Rounded.Add, null)
                Text("Dodaj zwierzę", Modifier.padding(start = 8.dp))
            }
        },
    ) { inside ->
        if (snapshot.sightings.isEmpty()) Empty("Zapisz, jakie zwierzęta widujesz w ogrodzie. Wystarczy nazwa albo samo zdjęcie.", Modifier.padding(inside))
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.padding(inside).fillMaxSize(),
            // The last ones can be moved from under the button.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(snapshot.sightings, { it.id }) { seen -> SightingCard(seen) { ui.nav.open(Screen.SightingForm(seen.id)) } }
        }
    }
}

@Composable
private fun SightingCard(seen: Sighting, onClick: () -> Unit) = Column(
    Modifier.clip(MaterialTheme.shapes.medium).background(Card).clickable(onClick = onClick),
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
private inline fun <reified T> saver() = Saver<T, String>({ json.encodeToString(it) }, { json.decodeFromString<T>(it) })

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
    LaunchedEffect(ui.taken) {
        val photo = ui.taken ?: return@LaunchedEffect
        ui.taken = null
        taken = photo
        val day = photo.takenOn
        if (old == null && seen == first && day != null) seen = seen.copy(day = minOf(day, LocalDate.now()))
    }
    val picture = old?.picture?.takeIf { !removed && taken == null }
    val close = { if (ui.nav.current == screen) ui.nav.back() }
    fun save() = ui.act(close) {
        val gardens = ui.app.gardens
        val called = name.trim().ifEmpty { null }
        if (old == null) gardens.addSighting(called, seen, taken?.file)
        else gardens.updateSighting(old.id, called, seen.takeIf { it != first }, photo = taken?.file, withoutPhoto = removed && old.photoId != null)
    }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(old?.title ?: "Nowe zwierzę", ui.nav::back) {
                if (old != null) IconButton({ deleting = true }, enabled = !ui.busy) { Icon(Icons.Rounded.Delete, "Usuń wpis") }
            }
        },
    ) { inside ->
        Column(
            Modifier.padding(inside).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val shape = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(MaterialTheme.shapes.medium)
            taken?.let { AsyncImage(it.file, "Podgląd zdjęcia", shape) }
            if (picture != null) PhotoImage(picture, shape.aspectRatio(4 / 3f).background(GreenSoft), small = false, contentScale = ContentScale.Fit, description = "Zdjęcie: ${old.title}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val has = taken != null || picture != null
                OutlinedButton({ ui.nav.open(Screen.Camera(null, forSighting = true)) }) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
                    Text(if (has) "Zmień zdjęcie" else "Dodaj zdjęcie", Modifier.padding(start = 8.dp))
                }
                if (has) TextButton({ taken = null; removed = true }) { Text("Usuń zdjęcie") }
            }
            TextField(name, { name = it }, "Jakie to zwierzę", 200, "Np. jeż. Nie wiesz? Wystarczy zdjęcie.")
            Chips("Kiedy", When.Kind.entries.map { it to it.label }, seen.kind) { if (it != null) seen = seen.copy(kind = it) }
            when (seen.kind) {
                When.Kind.Day -> DayButton(seen.day, "Kiedy", pastOnly = true) { if (it != null) seen = seen.copy(day = it) }
                When.Kind.Period -> PeriodFields(seen) { seen = it }
                When.Kind.Seasons -> SeasonChips(seen) { seen = it }
                When.Kind.Unknown -> Unit
            }
            Button(::save, Modifier.fillMaxWidth(), enabled = !ui.busy && seen.complete && (name.isNotBlank() || taken != null || picture != null)) { Text("Zapisz", Modifier.padding(6.dp)) }
        }
    }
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
    Text("Jedna lub kilka, bez podawania roku", color = Muted, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(seen.wholeYear, { onChange(seen.toggleYear()) }, { Text("cały rok") })
        for (season in Season.entries) FilterChip(season in seen.seasons, { onChange(seen.toggle(season)) }, { Text(season.label) })
    }
}

@Composable
private fun PeriodFields(seen: When, onChange: (When) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val months = (1..12).map { it to monthName(it) }
    val years = (maxOf(LocalDate.now().year, seen.year) downTo minOf(1990, seen.year)).map { it to "$it" }
    Chips("Pora roku", Season.entries.map { it to it.label }, Season.entries.firstOrNull { it.first == seen.first && it.last == seen.last }) {
        if (it != null) onChange(seen.copy(first = it.first, last = it.last))
    }
    Column {
        Text("Albo miesiące i rok", color = Muted, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pick("Od", null, months, seen.first) { if (it != null) onChange(seen.copy(first = it)) }
            Text("–")
            Pick("Do", null, months, seen.last) { if (it != null) onChange(seen.copy(last = it)) }
            Pick("Rok", null, years, seen.year) { if (it != null) onChange(seen.copy(year = it)) }
        }
    }
    seen.days()?.let { (from, to) -> Text("Zapisze się jako: ${periodName(from, to)}", color = Muted) }
}
