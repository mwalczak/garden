package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Lacking
import com.mwalczak.garden.data.NO_PLANT
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.PhotoSeries
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sorted
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.sectionHint
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.toSort

/** Photos without a section or a plant, in series by day. Nothing is saved until it is accepted. */
@Composable
fun SortingScreen(snapshot: Snapshot, all: List<ShownPhoto>) {
    val ui = LocalUi.current
    val left = remember(snapshot, all) { snapshot.toSort(all) }
    fun many(lacking: Lacking) = left[lacking].orEmpty().sumOf { it.photos.size }
    val kinds = listOf(Lacking.Section, Lacking.Plant, Lacking.Both).filter { it == Lacking.Plant || snapshot.garden.sections.isNotEmpty() }
    var chosen by rememberSaveable { mutableStateOf(kinds.firstOrNull { many(it) > 0 } ?: kinds[0]) }
    /** Series left for another time. */
    var skipped by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var accepting by remember { mutableStateOf(false) }
    val series = left[chosen].orEmpty().filter { "$chosen ${it.key}" !in skipped }
    val hinted = remember(series, snapshot) { if (chosen != Lacking.Section) emptyList() else series.mapNotNull { one -> snapshot.sectionHint(one.subject).section?.let { one to it } } }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Do uporządkowania", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("kinds") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (kind in kinds + listOf(Lacking.General).filter { many(it) > 0 || chosen == it }) FilterChip(chosen == kind, { chosen = kind }, { Text("${kind.label} (${many(kind)})") })
                    }
                    val hidden = left[chosen].orEmpty().size - series.size
                    if (hidden > 0) TextButton({ skipped = skipped.filter { !it.startsWith("$chosen ") } }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż pominięte serie ($hidden)") }
                    if (hinted.size > 1) Button({ accepting = true }, enabled = !ui.busy) { Text("Zatwierdź podpowiedzi (${hinted.sumOf { it.first.photos.size }})") }
                }
            }
            if (series.isEmpty()) item("none") { Empty("Nic tu nie czeka na uporządkowanie.") }
            items(series, { "$chosen ${it.key}" }) { SeriesCard(snapshot, chosen, it, Modifier.animateItem()) { skipped = skipped + "$chosen ${it.key}" } }
        }
    }
    if (accepting) {
        val sorted = hinted.flatMap { (one, section) -> one.photos.map { Sorted(it.photo.id, section = section.id) } }
        val lines = hinted.groupBy({ it.second }, { it.first.photos.size }).map { (section, sizes) -> "${section.title}: ${photoCount(sizes.sum())}" }
        Confirm("Zatwierdzić podpowiedzi?", lines.joinToString("\n"), "Zatwierdź", { accepting = false }) {
            val before = hinted.flatMap { (one, _) -> one.photos.map { it.photo } }
            ui.act({ ui.undoable("Przypisano: ${photoCount(sorted.size)}.") { ui.app.gardens.putPhotosBack(before) } }) { ui.app.gardens.sortPhotos(sorted) }
        }
    }
}

@Composable
private fun SeriesCard(snapshot: Snapshot, lacking: Lacking, series: PhotoSeries, modifier: Modifier, onSkip: () -> Unit) {
    val ui = LocalUi.current
    val ids = series.photos.map { it.photo.id }
    /** Those of the series that are not to be changed with the rest. */
    var off by remember(ids) { mutableStateOf(emptySet<String>()) }
    val picked = ids.filter { it !in off }
    var subject by remember(ids) { mutableStateOf<Subject?>(null) }
    val hint = remember(snapshot, series, subject) { snapshot.sectionHint(subject ?: series.subject) }
    /** What the user chose; until then it is as suggested. */
    var own by remember(ids) { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val needsSection = lacking == Lacking.Section || lacking == Lacking.Both
    val section = if (needsSection) own ?: hint.section?.id else null
    fun save(said: String, sorted: List<Sorted>) {
        val before = series.photos.map { it.photo }.filter { photo -> sorted.any { it.id == photo.id } }
        ui.act({ ui.undoable(said) { ui.app.gardens.putPhotosBack(before) } }) { ui.app.gardens.sortPhotos(sorted) }
    }
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, Card) {
        Column(Modifier.padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            Text(listOfNotNull(series.day.short(), snapshot.nameOf(series.subject), photoCount(ids.size)).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(series.photos, { it.photo.id }) { shown ->
                    val on = shown.photo.id !in off
                    Box {
                        Thumb(shown, Modifier.size(112.dp).then(if (on && lacking != Lacking.General) Modifier.border(3.dp, Green, MaterialTheme.shapes.small) else Modifier)) {
                            // Among those that lack the same.
                            val filter = PhotoFilter(section = NO_SECTION.takeIf { shown.photo.sectionId == null }, species = NO_PLANT.takeIf { shown.photo.speciesId.isEmpty() })
                            ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, filter = filter))
                        }
                        if (ids.size > 1) IconToggleButton(on, { off = if (it) off - shown.photo.id else off + shown.photo.id }, Modifier.align(Alignment.TopEnd).size(40.dp)) {
                            Icon(
                                if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, "Wybierz zdjęcie z ${shown.photo.takenOn.full()}",
                                Modifier.background(if (on) Card else Ink.copy(alpha = 0.55f), CircleShape), tint = if (on) Green else Color.White,
                            )
                        }
                    }
                }
            }
            if (lacking == Lacking.General) {
                OutlinedButton({ save("Zdjęcia znów czekają na uporządkowanie.", picked.map { Sorted(it, general = false) }) }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Uporządkuj jednak (${picked.size})") }
                return@Column
            }
            if (lacking != Lacking.Section) SubjectField(snapshot, ASSIGN, subject ?: Subject("")) { choosing = true }
            if (needsSection) {
                if (hint.section != null && section == hint.section.id) Column {
                    Text("Podpowiedź: ${hint.section.title}", fontWeight = FontWeight.SemiBold)
                    Text(hint.why.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium)
                } else if (hint.section == null && hint.why != null) Text(hint.why, color = Muted, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val near = listOfNotNull(hint.section) + hint.among
                    for (one in near) FilterChip(section == one.id, { own = one.id }, { Text(one.title) }, leadingIcon = { SectionDot(one) })
                    val rest = snapshot.garden.sections - near.toSet()
                    if (rest.isNotEmpty()) Pick(if (near.isEmpty()) "Wybierz strefę" else "Inna strefa", null, rest.map { it.id to it.title }, section.takeIf { id -> rest.any { it.id == id } }, { id -> rest.firstOrNull { it.id == id }?.let { SectionDot(it) } }) { own = it }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Button(
                    { save("Przypisano: ${photoCount(picked.size)}.", picked.map { Sorted(it, section, subject) }) },
                    enabled = picked.isNotEmpty() && (section != null || subject != null) && !ui.busy,
                ) { Text("Zatwierdź (${picked.size})") }
                OutlinedButton({ save("Zostawiono jako ogólne: ${photoCount(picked.size)}.", picked.map { Sorted(it, general = true) }) }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Zostaw ogólne") }
                TextButton(onSkip) { Text("Pomiń") }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, ASSIGN, { choosing = false }) { subject = it; choosing = false }
}
