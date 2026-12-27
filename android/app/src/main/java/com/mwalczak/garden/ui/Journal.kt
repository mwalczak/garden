package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.JournalDay
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.journal
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.marked
import com.mwalczak.garden.data.partsOf
import com.mwalczak.garden.data.speciesIn
import com.mwalczak.garden.data.stillThere

/** The garden's journal: it is made of what was written down elsewhere, and leads there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JournalScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    var wanted by rememberSaveable(stateSaver = PhotoFilterSaver) { mutableStateOf(PhotoFilter()) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    val filter = remember(snapshot, wanted) { snapshot.stillThere(wanted) }
    val shown = remember(snapshot, photos, filter) { snapshot.journal(photos, filter) }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Dziennik ogrodu", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (shown.isEmpty() && !filter.any) {
                item("nothing") { EmptyList("Dziennik wypełni się sam zdjęciami, wykonanymi pracami i obserwacjami.") }
                return@LazyColumn
            }
            item("filters") {
                val criteria = snapshot.partsOf(filter.copy(search = "")).map { Criterion(it.label) { wanted = it.without.copy(search = filter.search) } }
                FilterBar(
                    filter.search, { wanted = filter.copy(search = it) }, criteria, { words -> wanted = PhotoFilter(search = if (words) "" else filter.search) }, shown.size,
                    title = "Filtry dziennika", said = { count(it, "dzień", "dni", "dni") },
                ) { JournalFilters(snapshot, photos, filter) { wanted = it } }
            }
            if (shown.isEmpty()) item("nothing") { NothingFits({ wanted = PhotoFilter() }) }
            items(shown, { "${it.day}" }) { Day(snapshot, it) { task -> editing = TaskEdit(task, null) } }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** Each works apart from the others, so that a season can be compared from year to year. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JournalFilters(snapshot: Snapshot, photos: List<ShownPhoto>, filter: PhotoFilter, onFilter: (PhotoFilter) -> Unit) {
    val all = remember(snapshot, photos) { snapshot.journal(photos) }
    val plants = remember(all) { snapshot.speciesIn(all, photos) }
    val years = remember(all) { all.map { it.day.year }.distinct() }
    Chips("Pora roku", Season.entries.map { it to it.label }, filter.season, clearable = true) { onFilter(filter.copy(season = it)) }
    if (years.isNotEmpty()) Chips("Rok", years.map { it to "$it" }, filter.year, clearable = true) { onFilter(filter.copy(year = it)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionPick(snapshot, filter.section) { onFilter(filter.copy(section = it)) }
        PlantPick(snapshot, "Wpisy o której roślinie?", filter.species, plants, all.size, { count(it, "dzień", "dni", "dni") }) { onFilter(filter.copy(species = it)) }
    }
    MarkFilters(snapshot, null, {}, filter.tags) { onFilter(filter.copy(tags = it)) }
}

@Composable
private fun Day(snapshot: Snapshot, day: JournalDay, onEdit: (Task) -> Unit) = Column(Modifier.padding(top = 16.dp)) {
    val ui = LocalUi.current
    Text("${day.day.long()} ${day.day.year}".replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
    for (entry in day.entries) Tagged(snapshot, entry.marked) { PastRow(snapshot, entry, onEdit = onEdit) }
    for (seen in day.sightings) Tagged(snapshot, Marked(MarkKind.Sighting, seen.id)) { Fact({ Text("🐾", fontSize = 22.sp) }, "Widziano: ${seen.title}", "Mieszkańcy i goście", Modifier) { ui.nav.open(Screen.SightingForm(seen.id)) } }
    PhotoRow(day.photos)
}

/** An entry with its tags and the button that changes them. */
@Composable
private fun Tagged(snapshot: Snapshot, of: Marked?, entry: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        entry()
        of?.let { snapshot.tagLine(it) }?.let { Text(it, Modifier.padding(start = 52.dp), color = Green, style = MaterialTheme.typography.bodyMedium) }
    }
    if (of != null) TagButton(snapshot, of, "Tagi wpisu")
}

/** Photos of the garden side by side; each opens among all that fit `filter`. */
@Composable
fun PhotoRow(photos: List<ShownPhoto>, modifier: Modifier = Modifier, filter: PhotoFilter = PhotoFilter()) {
    val ui = LocalUi.current
    if (photos.isNotEmpty()) LazyRow(modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, { it.photo.id }) { shown ->
            Thumb(shown, Modifier.size(96.dp, 122.dp)) { ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, filter = filter)) }
        }
    }
}
