package com.mwalczak.garden.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.CropSize
import com.mwalczak.garden.data.Days
import com.mwalczak.garden.data.GrowAgain
import com.mwalczak.garden.data.Harvest
import com.mwalczak.garden.data.HarvestFilter
import com.mwalczak.garden.data.HarvestOrder
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.album
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.fullTime
import com.mwalczak.garden.data.harvestOf
import com.mwalczak.garden.data.isOne
import com.mwalczak.garden.data.photosIn
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.short
import java.time.LocalDate
/** What was picked in the garden: an album with whole cards, one below another. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HarvestsScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    var season by rememberSaveable { mutableStateOf<Int?>(null) }
    var again by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(HarvestOrder.Date) }
    var search by rememberSaveable { mutableStateOf("") }
    val all = snapshot.harvests
    val seasons = remember(all) { all.map { it.season }.distinct().sortedDescending() }
    // The last harvest of a season may have been deleted.
    val filter = HarvestFilter(season?.takeIf { it in seasons }, again, order, search)
    val shown = remember(snapshot, filter) { snapshot.album(filter) }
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
            item("filters") {
                Column {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
                        item { FilterChip(filter.season == null, { season = null }, { Text("Wszystkie") }) }
                        items(seasons) { year -> FilterChip(filter.season == year, { season = year }, { Text("$year") }) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalArrangement = Arrangement.Center) {
                        FilterChip(again, { again = !again }, { Text("Posadzę ponownie") })
                        OrderButton(order) { order = it }
                    }
                }
            }
            if (shown.isEmpty()) item("none") { NothingFits({ search = ""; season = null; again = false }, "Nie ma takiego zbioru.") }
            for (group in shown) {
                val species = snapshot.species[group.speciesId]
                if (group.speciesId != null) item("group ${group.speciesId}") {
                    Column(Modifier.padding(bottom = BESIDE)) {
                        Section(species?.let { "${it.emoji} ${it.name}" } ?: "Roślina", first = group == shown.first())
                        Text(
                            listOfNotNull(harvestCount(group.harvests.size), group.taste?.let { "średni smak ${"%.1f".format(POLISH, it).removeSuffix(",0")}/5" }).joinToString(" · "),
                            color = Muted, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                items(group.harvests, { it.id }) { HarvestCard(snapshot, it, photos, Modifier.padding(bottom = 12.dp)) }
            }
        }
    }
}

private fun harvestCount(n: Int) = count(n, "zbiór", "zbiory", "zbiorów")

@Composable
private fun OrderButton(order: HarvestOrder, onPick: (HarvestOrder) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) {
        Text("Sortuj: ${order.label}")
        Icon(Icons.Rounded.ArrowDropDown, null)
    }
    DropdownMenu(open, { open = false }, containerColor = Card) {
        for (one in HarvestOrder.entries) DropdownMenuItem({ Text(one.label.replaceFirstChar { it.uppercase(POLISH) }) }, { open = false; onPick(one) }, trailingIcon = { if (one == order) Icon(Icons.Rounded.Check, "Wybrane") })
    }
}

/** A harvest over the whole width: its photos, when it was and how it tasted. `named`: with its plant. */
@Composable
fun HarvestCard(snapshot: Snapshot, one: Harvest, photos: List<ShownPhoto>, modifier: Modifier = Modifier, named: Boolean = true) {
    val ui = LocalUi.current
    val its = remember(photos, one) { one.photosIn(photos) }
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, Card) {
        Column {
            if (its.isNotEmpty()) Pictures(its) { ui.nav.open(Screen.Viewer(one.subject, it.photo.id, About(harvestId = one.id))) }
            Column(Modifier.padding(start = 16.dp, bottom = 12.dp), Arrangement.spacedBy(NEAR)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(top = 12.dp)) {
                        val season = "Sezon ${one.season}"
                        Text(if (named) snapshot.species[one.speciesId]?.name ?: "Roślina" else one.variety ?: season, style = MaterialTheme.typography.titleMedium)
                        if (named || one.variety != null) Text(listOfNotNull(one.variety.takeIf { named }, season).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton({ ui.form = HealthForm.OfHarvest(one) }) { Icon(Icons.Rounded.Edit, "Zmień zbiór", tint = Green) }
                }
                Column(Modifier.padding(end = 16.dp), Arrangement.spacedBy(6.dp)) {
                    CardFact(Icons.Rounded.Event, fullTime(one.days.from, one.days.to) + if (one.days.isOne) "" else " (${count(one.days.count, "dzień", "dni", "dni")})")
                    one.taste?.let { Taste(it) }
                    if (one.traits.isNotEmpty()) CardFact(Icons.Rounded.Restaurant, one.traits.joinToString())
                    if (one.cropSize != null || one.quantity != null) CardFact(Icons.Rounded.ShoppingBasket, listOfNotNull(one.cropSize?.let { "Plon ${it.label.lowercase(POLISH)}" }, one.quantity).joinToString(" · "))
                    when (one.growAgain) {
                        GrowAgain.Yes -> CardFact(Icons.Rounded.Replay, "Posadzę ponownie")
                        GrowAgain.Maybe -> CardFact(Icons.AutoMirrored.Rounded.HelpOutline, "Może posadzę ponownie")
                        GrowAgain.No -> CardFact(Icons.Rounded.Block, "Nie posadzę ponownie")
                        null -> {}
                    }
                    one.notes?.let { LongText(it) }
                }
            }
        }
    }
}

@Composable
private fun CardFact(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
    Icon(icon, null, Modifier.size(20.dp), tint = Green)
    Text(text)
}

/** Photos moved with a finger, with the number of the one that is seen. */
@Composable
private fun Pictures(photos: List<ShownPhoto>, onOpen: (ShownPhoto) -> Unit) = Box(Modifier.fillMaxWidth().aspectRatio(4 / 3f)) {
    val pager = rememberPagerState { photos.size }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos.getOrNull(it)?.photo?.id ?: it }) { page ->
        photos.getOrNull(page)?.let { photo -> Thumb(photo, Modifier.fillMaxSize(), small = false) { onOpen(photo) } }
    }
    if (photos.size > 1) Text(
        "${pager.currentPage + 1}/${photos.size}", Modifier.align(Alignment.BottomEnd).padding(BESIDE).background(Ink.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(BESIDE, NEAR)
            .semantics { contentDescription = "Zdjęcie ${pager.currentPage + 1} z ${photos.size}" },
        color = Color.White, style = MaterialTheme.typography.labelMedium,
    )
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

/** One of a few of the same width; touching the chosen one takes the choice back. */
@Composable
private fun <T : Any> OneOf(label: String, options: List<Pair<T, String>>, chosen: T?, onPick: (T?) -> Unit) = Column {
    Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
    ViewSwitch(options.map { it.second }, options.indexOfFirst { it.first == chosen }, Modifier.fillMaxWidth()) { i -> onPick(options[i].first.takeIf { it != chosen }) }
}

/** A harvest: the plant and the day are enough. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HarvestSheet(snapshot: Snapshot, form: HealthForm.OfHarvest) {
    val ui = LocalUi.current
    val given = form.harvest
    val new = snapshot.harvests.none { it.id == given.id }
    val all = allPhotos(snapshot)
    var subject by remember { mutableStateOf(given.subject) }
    var day by remember { mutableStateOf(given.harvestedOn) }
    var last by remember { mutableStateOf(given.lastOn) }
    var variety by remember { mutableStateOf(given.variety.orEmpty()) }
    var section by remember { mutableStateOf(given.sectionId) }
    var taste by remember { mutableStateOf(given.taste) }
    var traits by remember { mutableStateOf(given.traits) }
    var cover by remember { mutableStateOf(given.coverPhotoId) }
    var size by remember { mutableStateOf(given.cropSize) }
    var again by remember { mutableStateOf(given.growAgain) }
    var weight by remember { mutableStateOf(given.weightKg?.plain().orEmpty()) }
    var pieces by remember { mutableStateOf(given.pieces?.toString().orEmpty()) }
    var notes by remember { mutableStateOf(given.notes.orEmpty()) }
    /** Those of the gallery that show it. */
    var pictures by remember { mutableStateOf((all.filter { it.pending == null && it.photo.harvestId == given.id }.map { it.photo.id } + form.photos).distinct()) }
    var choosing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val backwards = last?.let { it < day } == true
    FormSheet(
        if (new) "Nowy zbiór" else "Zbiór", subject.speciesId.isNotEmpty() && amountIsValid(weight) && !backwards,
        {
            ui.app.gardens.saveHarvest(
                given.copy(
                    speciesId = subject.speciesId, plantId = subject.plantId, variety = text(variety), sectionId = section, harvestedOn = day, lastOn = last?.takeIf { it > day }, taste = taste, traits = traits, cropSize = size, growAgain = again,
                    weightKg = amountOf(weight), pieces = pieces.toIntOrNull(), notes = text(notes), coverPhotoId = cover,
                ),
                pictures.toSet(),
            )
            Next(subject, About(harvestId = given.id)) { ui.say("Zbiór zapisany.") }
        },
        listOf(subject, day, last, variety, section, taste, traits, cover, size, again, weight, pieces, notes, pictures),
        photo = "Zapisz i zrób zdjęcie",
        deletion = if (new) null else Deletion("Usuń zbiór", "Usunąć zbiór?", "Zdjęcia zostaną w galerii. Tego nie da się cofnąć.", "harvests", given.id, inMenu = true),
    ) {
        SubjectField(snapshot, "Co zebrano", subject, empty = "Wybierz roślinę") { choosing = true }
        Lacking(subject.speciesId.isEmpty(), "Wybierz roślinę.")
        TextField(variety, { variety = it }, "Odmiana (opcjonalnie)", 200, "np. Malinowy Ożarowski")
        val shown = all.filter { it.photo.id in pictures || it.pending != null && it.photo.harvestId == given.id }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalAlignment = Alignment.CenterVertically) {
            items(shown, { it.photo.id }) { photo ->
                val first = photo.photo.id == (cover.takeIf { id -> shown.any { it.photo.id == id } } ?: shown.first().photo.id)
                Column(Modifier.width(132.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(108.dp)) {
                        Thumb(photo, Modifier.fillMaxSize().then(if (first && shown.size > 1) Modifier.border(3.dp, Green, MaterialTheme.shapes.small) else Modifier))
                        if (photo.pending == null) RemoveButton("Zdejmij zdjęcie ze zbioru") { pictures = pictures - photo.photo.id }
                    }
                    if (shown.size > 1) {
                        if (first) Text("✓ Okładka", Modifier.heightIn(min = 48.dp).wrapContentHeight(), color = Green, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        else TextButton({ cover = photo.photo.id }, contentPadding = PaddingValues(NEAR)) { Text("Ustaw jako okładkę", textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            item("choose") {
                TextButton({ picking = true }) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
                    Text("Zdjęcie z galerii ogrodu", Modifier.padding(start = BESIDE))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(BESIDE)) {
            Text("Okres zbiorów", color = Muted, style = MaterialTheme.typography.bodyMedium)
            DayField("Pierwszy zbiór", day, pastOnly = true) { day = it }
            ClearableDayField("Ostatni zbiór (opcjonalnie)", last, "Uzupełnisz później", pastOnly = true) { last = it }
            if (backwards) Mistake("Ostatni zbiór jest przed pierwszym.")
            else last?.takeIf { it > day }?.let { Text("Razem ${count(Days(day, it).count, "dzień", "dni", "dni")}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
        }
        TasteField(taste) { taste = it }
        // Those chosen before stay to be seen also for another plant.
        val words = (snapshot.garden.growingHints.tastesOf(snapshot.species[subject.speciesId]) + given.traits + traits).distinct()
        if (words.isNotEmpty()) Details("Cechy smaku", traits) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
                for (word in words) FilterChip(word in traits, { traits = if (word in traits) traits - word else traits + word }, { Text(word) })
            }
        }
        OneOf("Plon", CropSize.entries.map { it to it.label }, size) { size = it }
        OneOf("Czy posadzę ponownie?", GrowAgain.entries.map { it to it.label }, again) { again = it }
        TextField(notes, { notes = it }, "Notatka", 4000, "np. słodkie, cienka skórka", lines = 3)
        Details("Miejsce i ilość", listOf(snapshot.section(section)?.title, amountOf(weight)?.let { "${it.plain()} kg" }, pieces.ifBlank { null }?.let { "$it szt." }), lacking = !amountIsValid(weight)) {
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
