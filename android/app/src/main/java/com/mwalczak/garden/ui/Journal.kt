package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.JournalDay
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.journal
import com.mwalczak.garden.data.long

/** The garden's journal: it is made of what was written down elsewhere, and leads there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JournalScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    val days = remember(snapshot, photos, section) { snapshot.journal(photos, section) }
    val years = remember(days) { days.map { it.day.year }.distinct() }
    val shown = days.filter { year == null || it.day.year == year }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Dziennik ogrodu", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("filters") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sections = snapshot.garden.sections
                    if (sections.isNotEmpty()) Pick("Cały ogród", "Cały ogród", sections.map { it.id to it.title }, section) { section = it }
                    // The chosen year stays on the list when the section has nothing from it.
                    Pick("Wszystkie lata", "Wszystkie lata", (years + listOfNotNull(year)).distinct().sortedDescending().map { it to "$it" }, year) { year = it }
                }
            }
            if (shown.isEmpty()) item("nothing") {
                Text(
                    if (section == null && year == null) "Dziennik wypełni się sam zdjęciami, wykonanymi pracami i obserwacjami." else "Nic nie pasuje do wybranych filtrów.",
                    Modifier.padding(vertical = 16.dp), color = Muted,
                )
            }
            items(shown, { "${it.day}" }) { Day(snapshot, it) { task -> editing = TaskEdit(task, null) } }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

@Composable
private fun Day(snapshot: Snapshot, day: JournalDay, onEdit: (Task) -> Unit) = Column(Modifier.padding(top = 16.dp)) {
    val ui = LocalUi.current
    Text("${day.day.long()} ${day.day.year}".replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
    for (entry in day.entries) PastRow(snapshot, entry, onEdit = onEdit)
    for (seen in day.sightings) Fact({ Text("🐾", fontSize = 22.sp) }, "Widziano: ${seen.title}", "Mieszkańcy i goście", Modifier) { ui.nav.open(Screen.SightingForm(seen.id)) }
    PhotoRow(day.photos)
}

/** Photos of the garden side by side; each opens among all of them. */
@Composable
fun PhotoRow(photos: List<ShownPhoto>, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    if (photos.isNotEmpty()) LazyRow(modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, { it.photo.id }) { shown ->
            Thumb(shown, Modifier.size(96.dp, 122.dp)) { ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, filter = PhotoFilter())) }
        }
    }
}
