package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.CropSize
import com.mwalczak.garden.data.GrowAgain
import com.mwalczak.garden.data.Harvest
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.VarietyHarvests
import com.mwalczak.garden.data.byVariety
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.harvestOf
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.short
import java.time.LocalDate
/** What was picked in the garden, by variety, so that the next harvest is seen beside the one before. */
@Composable
fun HarvestsScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    var search by rememberSaveable { mutableStateOf("") }
    val all = remember(snapshot) { snapshot.harvests.byVariety() }
    val shown = remember(all, search) { all.filter { matches("${snapshot.species[it.speciesId]?.name} ${it.variety.orEmpty()} ${it.harvests.joinToString(" ") { h -> h.notes.orEmpty() }}", search.trim()) } }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Zbiory i smaki", ui.nav::back) { BarAction("Zapisz zbiór") { ui.form = HealthForm.OfHarvest(snapshot.harvestOf(Subject(""), LocalDate.now())) } } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (all.isEmpty()) {
                item("nothing") { EmptyList("Zapisz, co udało się zebrać i jak smakowało. Wystarczą roślina i dzień. Zbiór zapiszesz też z karty rośliny i ze zdjęcia w galerii.") }
                return@LazyColumn
            }
            if (all.size > 3 || search.isNotEmpty()) item("search") { SearchField(search, { search = it.take(100) }, Modifier.padding(vertical = BESIDE), "Szukaj rośliny lub odmiany") }
            if (shown.isEmpty()) item("none") { NothingFits({ search = "" }, "Nie ma takiego zbioru.") }
            items(shown, { it.harvests.first().id }) { VarietyHistory(snapshot, photos, it, first = it == shown.first()) }
        }
    }
}

/** The harvests of a variety side by side, the latest first. */
@Composable
fun VarietyHistory(snapshot: Snapshot, photos: List<ShownPhoto>, of: VarietyHarvests, first: Boolean = false, named: Boolean = true) = Column {
    val species = snapshot.species[of.speciesId]
    if (named) Section(listOfNotNull(species?.let { "${it.emoji} ${it.name}" }, of.variety).joinToString(", "), first = first)
    else if (of.variety != null) Text(of.variety, Modifier.padding(top = BESIDE), style = MaterialTheme.typography.titleMedium)
    val facts = listOfNotNull(harvestCount(of.harvests.size), of.taste?.takeIf { of.harvests.size > 1 }?.let { "średni smak ${"%.1f".format(POLISH, it).removeSuffix(",0")}/5" })
    Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
    LazyRow(Modifier.padding(vertical = BESIDE), horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        items(of.harvests, { it.id }) { HarvestCard(it, photos) }
    }
}

private fun harvestCount(n: Int) = count(n, "zbiór", "zbiory", "zbiorów")

@Composable
private fun HarvestCard(one: Harvest, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    val cover = remember(photos, one.id) { photos.firstOrNull { it.photo.harvestId == one.id } }
    Surface(Modifier.width(156.dp).clickable(onClickLabel = "Zmień zbiór", role = Role.Button) { ui.form = HealthForm.OfHarvest(one) }, MaterialTheme.shapes.large, Card) {
        Column {
            if (cover != null) Thumb(cover, Modifier.fillMaxWidth().aspectRatio(4 / 3f)) { ui.nav.open(Screen.Viewer(one.subject, cover.photo.id, About(harvestId = one.id))) }
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(NEAR)) {
                Text(one.harvestedOn.short(), style = MaterialTheme.typography.titleMedium)
                one.taste?.let { Taste(it) }
                for (fact in listOfNotNull(one.cropSize?.let { "Plon: ${it.label.lowercase(POLISH)}" }, one.growAgain?.let { "Posadzić znowu: ${it.label.lowercase(POLISH)}" }, one.quantity)) Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
                one.notes?.let { Text(it, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

/** How it tasted, to look at. */
@Composable
private fun Taste(taste: Int) = Row(Modifier.clearAndSetSemantics { contentDescription = "Smak: $taste z 5" }) {
    for (n in 1..5) Icon(if (n <= taste) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(20.dp), tint = if (n <= taste) Gold else Muted)
}

/** Chooses from one to five stars; touching the chosen one takes the choice back. */
@Composable
private fun TasteField(taste: Int?, onPick: (Int?) -> Unit) = Column {
    Text("Smak", color = Muted, style = MaterialTheme.typography.bodyMedium)
    Row {
        for (n in 1..5) IconButton({ onPick(n.takeIf { it != taste }) }, Modifier.semantics { selected = n == taste }) {
            val on = taste != null && n <= taste
            Icon(if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder, "Smak $n z 5", Modifier.size(32.dp), tint = if (on) Gold else Muted)
        }
    }
}

/** A harvest: the plant and the day are enough. */
@Composable
fun HarvestSheet(snapshot: Snapshot, form: HealthForm.OfHarvest) {
    val ui = LocalUi.current
    val given = form.harvest
    val new = snapshot.harvests.none { it.id == given.id }
    val all = allPhotos(snapshot)
    var subject by remember { mutableStateOf(given.subject) }
    var day by remember { mutableStateOf(given.harvestedOn) }
    var variety by remember { mutableStateOf(given.variety.orEmpty()) }
    var section by remember { mutableStateOf(given.sectionId) }
    var taste by remember { mutableStateOf(given.taste) }
    var size by remember { mutableStateOf(given.cropSize) }
    var again by remember { mutableStateOf(given.growAgain) }
    var weight by remember { mutableStateOf(given.weightKg?.plain().orEmpty()) }
    var pieces by remember { mutableStateOf(given.pieces?.toString().orEmpty()) }
    var notes by remember { mutableStateOf(given.notes.orEmpty()) }
    /** Those of the gallery that show it. */
    var pictures by remember { mutableStateOf((all.filter { it.pending == null && it.photo.harvestId == given.id }.map { it.photo.id } + form.photos).distinct()) }
    var choosing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    FormSheet(
        if (new) "Nowy zbiór" else "Zbiór", subject.speciesId.isNotEmpty() && amountIsValid(weight),
        {
            ui.app.gardens.saveHarvest(
                given.copy(
                    speciesId = subject.speciesId, plantId = subject.plantId, variety = text(variety), sectionId = section, harvestedOn = day, taste = taste, cropSize = size, growAgain = again,
                    weightKg = amountOf(weight), pieces = pieces.toIntOrNull(), notes = text(notes),
                ),
                pictures.toSet(),
            )
            Next(subject, About(harvestId = given.id)) { ui.say("Zbiór zapisany.") }
        },
        listOf(subject, day, variety, section, taste, size, again, weight, pieces, notes, pictures),
        photo = "Zapisz i zrób zdjęcie",
        deletion = if (new) null else Deletion("Usuń zbiór", "Usunąć zbiór?", "Zdjęcia zostaną w galerii. Tego nie da się cofnąć.", "harvests", given.id),
    ) {
        SubjectField(snapshot, "Co zebrano", subject, empty = "Wybierz roślinę") { choosing = true }
        Lacking(subject.speciesId.isEmpty(), "Wybierz roślinę.")
        val shown = all.filter { it.photo.id in pictures || it.pending != null && it.photo.harvestId == given.id }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalAlignment = Alignment.CenterVertically) {
            items(shown, { it.photo.id }) { photo ->
                Box(Modifier.size(84.dp, 108.dp)) {
                    Thumb(photo, Modifier.fillMaxSize())
                    if (photo.pending == null) RemoveButton("Zdejmij zdjęcie ze zbioru") { pictures = pictures - photo.photo.id }
                }
            }
            item("choose") {
                TextButton({ picking = true }) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
                    Text("Zdjęcie z galerii ogrodu", Modifier.padding(start = BESIDE))
                }
            }
        }
        DayField("Dzień zbioru", day, pastOnly = true) { day = it }
        TasteField(taste) { taste = it }
        Chips("Plon", CropSize.entries.map { it to it.label }, size, clearable = true) { size = it }
        Chips("Czy posadzę ponownie?", GrowAgain.entries.map { it to it.label }, again, clearable = true) { again = it }
        TextField(notes, { notes = it }, "Notatka", 4000, "np. słodkie, cienka skórka")
        Details("Odmiana, miejsce i ilość", listOf(variety, snapshot.section(section)?.title, amountOf(weight)?.let { "${it.plain()} kg" }, pieces.ifBlank { null }?.let { "$it szt." }), lacking = !amountIsValid(weight)) {
            TextField(variety, { variety = it }, "Odmiana", 200, "np. Malinowy Ożarowski")
            SectionField(snapshot, section) { section = it }
            Row(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
                OutlinedTextField(
                    weight, { weight = it.take(12) }, Modifier.weight(1f), label = { Text("Waga (kg)") }, singleLine = true, isError = !amountIsValid(weight), supportingText = notNumber(weight),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    pieces, { pieces = it.filter(Char::isDigit).take(6) }, Modifier.weight(1f), label = { Text("Sztuki") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Co zebrano?", { choosing = false }, first = null) {
        // What is known of this plant, unless something was written by hand.
        val (before, now) = snapshot.harvestOf(subject, day) to snapshot.harvestOf(it, day)
        if (variety.isBlank() || variety == before.variety) variety = now.variety.orEmpty()
        if (section == null || section == before.sectionId) section = now.sectionId
        subject = it
        choosing = false
    }
    if (picking) GalleryPicker(snapshot, all, subject, pictures, given.id, { picking = false }) { pictures = pictures + it; picking = false }
}

/** One of the garden's photos, those of the plant first. It isn't copied. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryPicker(snapshot: Snapshot, all: List<ShownPhoto>, subject: Subject, chosen: List<String>, harvest: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val offered = remember(all, subject, chosen) {
        all.filter { it.pending == null && !it.photo.ofThing && it.photo.occurrenceId == null && it.photo.checkId == null && it.photo.id !in chosen && (it.photo.harvestId == null || it.photo.harvestId == harvest) }
            .sortedWith(compareByDescending<ShownPhoto> { subject.speciesId.isNotEmpty() && it.photo.speciesId == subject.speciesId }.thenByDescending { it.photo.takenOn })
    }
    Sheet("Zdjęcie z galerii ogrodu", onClose, info = "Zdjęcie zostanie w galerii, a zbiór tylko je pokaże. Nic się nie skopiuje.", tall = true) {
        if (offered.isEmpty()) EmptyList("Nie ma tu zdjęć do wybrania.")
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalArrangement = Arrangement.spacedBy(BESIDE)) {
            items(offered, { it.photo.id }) { shown ->
                Column(Modifier.clickable(role = Role.Button) { onPick(shown.photo.id) }) {
                    Thumb(shown, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(shown.photo.takenOn.short(), style = MaterialTheme.typography.bodySmall)
                    Text(snapshot.species[shown.photo.speciesId]?.name ?: "Ogród", color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
