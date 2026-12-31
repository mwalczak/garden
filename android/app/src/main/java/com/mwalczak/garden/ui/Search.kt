package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Found
import com.mwalczak.garden.data.Index
import com.mwalczak.garden.data.Module
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.PlantFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.fits
import com.mwalczak.garden.data.inSection
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.period
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.skyEvent
import com.mwalczak.garden.data.speciesRows
import java.time.LocalDate

/** So many of a module are shown until all of them are asked for. */
private const val FIRST = 5

/** Everything in the garden from one field, by module. What is found opens over it, so going back leads to the same words and place. */
@Composable
fun SearchScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    var query by rememberSaveable { mutableStateOf("") }
    /** Modules shown whole. */
    var whole by rememberSaveable { mutableStateOf(emptyList<Module>()) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    val index = remember(snapshot, photos) { Index(snapshot, photos) }
    val found = remember(index, query) { index.find(query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Szukaj w ogrodzie", ui.nav::back) }) { inside ->
        Column(Modifier.padding(inside).fillMaxSize().imePadding()) {
            SearchField(query, { query = it.take(100); whole = emptyList() }, Modifier.padding(horizontal = 16.dp).focusRequester(focus), "Czego szukasz?")
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
                if (query.trim().length < Index.SHORTEST) item("hint") {
                    Text("Wpisz minimum 2 znaki. Możesz pominąć polskie znaki.", Modifier.padding(vertical = 8.dp), color = Muted)
                } else {
                    item("count") { Found(found.values.sumOf { it.size }, ::positions, filtered = true) }
                    if (found.isEmpty()) item("nothing") { EmptyList("Nic takiego nie ma w tym ogrodzie.") }
                }
                for ((module, all) in found) {
                    item(module.name) { Section("${module.label} (${all.size})") }
                    if (module == Module.Photos) {
                        item("photos") { PhotoRow(all.map { (it as Found.OfPhoto).shown }, filter = PhotoFilter(search = query)) }
                        continue
                    }
                    items(if (module in whole) all else all.take(FIRST), { "$module ${it.key}" }) { FoundRow(snapshot, photos, it) { task -> editing = TaskEdit(task, null) } }
                    if (module !in whole && all.size > FIRST) item("more $module") {
                        TextButton({ whole = whole + module }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż wszystkie: ${module.label.lowercase()} (${all.size})") }
                    }
                }
            }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

@Composable
private fun FoundRow(snapshot: Snapshot, photos: List<ShownPhoto>, found: Found, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    when (found) {
        is Found.OfPlant -> {
            val (species, plant) = found
            val subject = Subject(species.id, plant?.id)
            val latest = remember(photos, subject) { photos.lastOrNull { it.photo.ofPlant && it.photo.speciesId == species.id && (plant == null || it.photo.plantId == plant.id) } }
            val archived = (plant?.archivedAt ?: species.archivedAt) != null
            Fact(
                { if (latest != null) Thumb(latest, Modifier.size(44.dp)) else Text(species.emoji, fontSize = 22.sp) },
                if (plant != null) snapshot.nameOf(subject).orEmpty() else species.name,
                listOfNotNull(species.kind.label, "w archiwum".takeIf { archived && plant == null }).joinToString(" · "), Modifier, plant?.notes ?: species.notes, end = { CorrectButton(species.takeIf { plant?.toIdentify != true }) },
            ) { ui.nav.open(Screen.Page(subject)) }
        }
        is Found.OfSection -> Fact({ SectionDot(found.section) }, found.section.title, photoCount(photos.inSection(found.section.id).size), Modifier) { ui.nav.open(Screen.SectionCard(found.section.id)) }
        is Found.OfBed -> Fact({ Text(found.bed.icon, fontSize = 22.sp) }, found.bed.words.ifEmpty { "Miejsce bez nazwy" }, "Płodozmian", Modifier) { ui.nav.open(Screen.BedHistory(found.bed.id)) }
        is Found.OfPhoto -> {}
        is Found.OfTask -> snapshot.skyEvent(found.task).let { sky -> if (sky != null) SkyRow(found.task.dueOn, sky, Modifier) { onEdit(found.task) } else TaskRow(snapshot, found.task) { onEdit(found.task) } }
        is Found.OfMonth -> Fact({ Text("🗓️", fontSize = 22.sp) }, found.work.work, "Prace miesiąca: ${monthName(found.month)}${if (found.work.once) " ${found.work.fromYear}" else ""}", Modifier) {
            // This year's, or the nearest one that has it.
            val year = LocalDate.now().year.coerceIn(found.work.fromYear, found.work.untilYear ?: Int.MAX_VALUE)
            ui.nav.open(Screen.Month(LocalDate.of(year, found.month, 1)))
        }
        is Found.OfEvent -> EventRow(snapshot, found.event, Modifier)
        is Found.OfSighting -> Fact({ Text("🐾", fontSize = 22.sp) }, "Widziano: ${found.sighting.title}", found.sighting.period(), Modifier) { ui.nav.open(Screen.SightingForm(found.sighting.id)) }
        is Found.OfNote -> NoteRow(found.note, aboutOf(snapshot, found.note))
        is Found.OfRecord -> RecordRow(snapshot, found.record, photos = photos)
        is Found.OfProblem -> ProblemRow(snapshot, found.problem)
        is Found.OfProduct -> ProductRow(snapshot, photos, found.product, LocalDate.now())
        is Found.OfEquipment -> EquipmentRow(found.equipment, photos, LocalDate.now())
        is Found.OfShopping -> ShoppingRow(found.item)
    }
}

/** The sections by number, each opening its own page. */
@Composable
fun SectionsScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val sections = snapshot.garden.sections
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Strefy", ui.nav::back) { InfoButton("Nową strefę zaznaczysz na planie, w menu „Warstwy”. Tam też zmienisz jej nazwę i granice.") } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (sections.isEmpty()) item { Empty("Nie ma jeszcze żadnej strefy. Zaznaczysz ją na planie.") { Button({ ui.nav.home(Tab.Plan) }) { Text("Otwórz plan") } } }
            items(sections, { it.id }) { section ->
                val species = remember(snapshot, section) { snapshot.garden.species.filter { snapshot.fits(it, PlantFilter(section = section.id)) } }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { ui.nav.open(Screen.SectionCard(section.id)) }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    SectionDot(section)
                    Column(Modifier.weight(1f)) {
                        Text(section.title, style = MaterialTheme.typography.titleMedium)
                        Text(if (species.isEmpty()) "Nic tu jeszcze nie rośnie" else species.joinToString { it.name }, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton({ ui.nav.showSection(section.id) }) { Icon(Icons.Rounded.Map, "Pokaż na planie: ${section.title}", tint = Green) }
                }
            }
        }
    }
}

/** What grows in a section and its photos, apart from the plan. */
@Composable
fun SectionCardScreen(snapshot: Snapshot, photos: List<ShownPhoto>, id: String) {
    val ui = LocalUi.current
    val section = snapshot.section(id)
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar(section?.title ?: "Usunięta strefa", ui.nav::back) }) { inside ->
        if (section == null) return@Scaffold
        val rows = remember(snapshot, photos, id) { speciesRows(snapshot, photos.filter { it.photo.ofPlant }, null, "").filter { snapshot.fits(it.species, PlantFilter(section = id)) } }
        val taken = remember(photos, id) { photos.inSection(id).asReversed() }
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item("plan") { TextButton({ ui.nav.showSection(id) }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż na planie") } }
            item("works") { Section("Prace") { TextButton({ editing = TaskEdit(null, null, sectionId = id) }) { Text("Zaplanuj") } } }
            val works = snapshot.tasks.filter { it.sectionId == id && it.doneOn == null }.sortedBy { it.dueOn }
            items(works, { it.id }) { task -> TaskRow(snapshot, task, showPlace = false, stays = false) { editing = TaskEdit(task, null) } }
            item("plants") { Section("Co tu rośnie") }
            if (rows.isEmpty()) item("nothing") { Text("Nic tu jeszcze nie rośnie.", color = Muted, style = MaterialTheme.typography.bodyMedium) }
            items(rows, { it.species.id }) { SpeciesItem(it, snapshot) { ui.nav.open(Screen.Page(it.subject)) } }
            if (taken.isNotEmpty()) item("photos") {
                Section("Zdjęcia") { TextButton({ ui.nav.open(Screen.Photos(id)) }) { Text("Wszystkie (${taken.size})") } }
                PhotoRow(taken, filter = PhotoFilter(section = id))
            }
        }
    }
}
