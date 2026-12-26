package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.gardenPhotos
import com.mwalczak.garden.data.inSection
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.title
import java.time.YearMonth

/** All photos of the garden by year and month, the newest first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GardenPhotosScreen(snapshot: Snapshot, all: List<ShownPhoto>, first: String? = null) {
    val ui = LocalUi.current
    var general by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(first) }
    /** Photos chosen to be compared, or to be put in a section when `marking`; null when a photo just opens. */
    var chosen by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var marking by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(chosen != null) { chosen = null }
    // Deleted in the meantime.
    val place = section?.takeIf { it == NO_SECTION || snapshot.garden.sections.any { s -> s.id == it } }
    val listed = remember(all, general, place) { all.gardenPhotos(general).inSection(place) }
    val years = remember(listed) {
        listed.asReversed().groupBy { it.photo.takenOn.year }.mapValues { (_, photos) -> photos.groupBy { YearMonth.from(it.photo.takenOn) } }
    }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Zdjęcia ogrodu", ui.nav::back) },
        bottomBar = {
            val picked = chosen
            if (picked != null && marking) Surface(color = Card, shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                    // Those still waiting on the phone can be changed once they are sent.
                    val sent = listed.filter { it.pending == null }.map { it.photo.id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (picked.isEmpty()) "Wybierz zdjęcia" else "Wybrane: ${picked.size}", Modifier.weight(1f))
                        TextButton({ chosen = if (picked.size == sent.size) emptyList() else sent }) { Text(if (picked.size == sent.size) "Odznacz wszystkie" else "Zaznacz wszystkie") }
                    }
                    SectionField(snapshot, target) { target = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.act({ chosen = null; ui.say("Przypisano: ${photoCount(picked.size)}.") }) { ui.app.gardens.putPhotosInSection(picked.toSet(), target) } }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Przypisz") }
                        TextButton({ chosen = null }) { Text("Anuluj") }
                    }
                }
            } else if (picked != null) {
                Surface(color = Card, shadowElevation = 8.dp) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Text("Wybrane: ${picked.size} z 2", Modifier.weight(1f))
                        TextButton({ chosen = null }) { Text("Anuluj") }
                        Button({ ui.nav.open(Screen.Compare(Subject(""), chosen = picked)) }, enabled = picked.size == 2) { Text("Porównaj") }
                    }
                }
            }
        },
    ) { inside ->
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.padding(inside), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item("actions", { GridItemSpan(maxLineSpan) }) {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.nav.open(Screen.Import(null)) }) { Text("Importuj zdjęcia z telefonu") }
                        if (all.size > 1 && chosen == null) OutlinedButton({ marking = false; chosen = emptyList() }) { Text("Porównaj dwa zdjęcia") }
                        if (listed.isNotEmpty() && chosen == null && snapshot.garden.sections.isNotEmpty()) {
                            OutlinedButton({ marking = true; target = snapshot.garden.sections.first().id; chosen = emptyList() }) { Text("Przypisz do strefy") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!general, { general = false; if (marking) chosen = chosen?.let { emptyList() } }, { Text("Wszystkie") })
                        FilterChip(general, { general = true; if (marking) chosen = chosen?.let { emptyList() } }, { Text("Ogród, bez roślin") })
                    }
                    SectionFilter(snapshot, place) { section = it; if (marking) chosen = chosen?.let { emptyList() } }
                }
            }
            if (years.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Empty("Nie ma tu jeszcze zdjęć.") }
            for ((year, months) in years) {
                item("$year", { GridItemSpan(maxLineSpan) }) { Section("$year · ${photoCount(months.values.sumOf { it.size })}") }
                for ((month, photos) in months) {
                    item("$month", { GridItemSpan(maxLineSpan) }) {
                        Box {
                            Text(
                                month.title().substringBefore(' '),
                                Modifier.clickable(onClickLabel = "Pokaż w kalendarzu") { ui.nav.open(Screen.Month(month.atDay(1))) }.padding(top = 10.dp, bottom = 6.dp, end = 16.dp),
                                color = Muted, textDecoration = TextDecoration.Underline,
                            )
                        }
                    }
                    items(photos, { it.photo.id }) { shown ->
                        Column {
                            val id = shown.photo.id
                            val picked = chosen
                            val on = picked != null && id in picked
                            Thumb(shown, Modifier.fillMaxWidth().aspectRatio(1f).then(if (on) Modifier.border(4.dp, Clay, MaterialTheme.shapes.small).semantics { selected = true } else Modifier)) {
                                // A third one takes the place of the one chosen last.
                                when {
                                    picked == null -> ui.nav.open(Screen.Viewer(Subject(""), id, general = general, section = place))
                                    on -> chosen = picked - id
                                    !marking -> chosen = picked.take(1) + id
                                    shown.pending != null -> ui.say("To zdjęcie czeka jeszcze na wysłanie.")
                                    else -> chosen = picked + id
                                }
                            }
                            Text(snapshot.species[shown.photo.speciesId]?.name ?: "Ogród", color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
