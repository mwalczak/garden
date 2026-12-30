package com.mwalczak.garden.ui

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sort
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.ageAt
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.byVariety
import com.mwalczak.garden.data.byYear
import com.mwalczak.garden.data.came
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.edible
import com.mwalczak.garden.data.harvestOf
import com.mwalczak.garden.data.harvestsOf
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.historyOf
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plantsText
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.said
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.sectionsFromPhotos
import com.mwalczak.garden.data.sectionsOf
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.since
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.workOn
import java.time.LocalDate
import kotlinx.coroutines.launch

private const val COLUMNS = 3

/**
 * The one card of a plant: its species with all its places and photos. A plant marked on the plan can be chosen among the
 * places; it is `subject`'s at first, and what is written or photographed is then about it alone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubjectScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, subject: Subject, startInGallery: Boolean = false) {
    val ui = LocalUi.current
    var chosen by rememberSaveable { mutableStateOf(subject.plantId) }
    val species = snapshot.species[subject.speciesId]
    val plant = chosen?.let { snapshot.plants[it] }
    // It was recognised as something else, or that was taken back.
    val moved = plant?.speciesId?.takeIf { it != subject.speciesId }
    // Deleted in the meantime, here or by someone else.
    val gone = moved == null && (species == null || (chosen != null && plant == null))
    LaunchedEffect(gone, moved) {
        if (moved != null) ui.nav.replace(Screen.Page(Subject(moved, chosen), startInGallery))
        else if (gone && species != null && chosen != subject.plantId) chosen = null
        else if (gone) ui.nav.back()
    }
    if (gone || moved != null || species == null) return

    val about = Subject(species.id, plant?.id)
    val photos = remember(allPhotos, species.id) { allPhotos.filter { it.photo.speciesId == species.id } }
    val own = remember(photos, plant?.id) { if (plant == null) photos else photos.filter { it.photo.plantId == plant.id } }
    val plants = remember(snapshot, species.id) { snapshot.garden.plants.filter { it.speciesId == species.id } }
    val archived = if (plant != null) plant.archivedAt else species.archivedAt
    val tasks = remember(snapshot, about) { snapshot.workOn(about) }
    val records = remember(snapshot, about) { snapshot.health.history(HistoryFilter(about)) }
    var editingTask by remember { mutableStateOf<TaskEdit?>(null) }
    var editing by remember { mutableStateOf(false) }
    var gallery by rememberSaveable { mutableStateOf(startInGallery) }
    var where by rememberSaveable { mutableStateOf(false) }
    var work by rememberSaveable { mutableStateOf(false) }
    var health by rememberSaveable { mutableStateOf(false) }
    var past by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(false) }
    val shown = rememberSaveable(saver = GalleryChoice.Saver) { GalleryChoice() }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(if (plant != null) snapshot.labelOf(plant) else "${species.emoji} ${species.name}", ui.nav::back) {
                StarButton(snapshot, Marked(MarkKind.Species, species.id))
                CorrectButton(species.takeIf { plant?.toIdentify != true })
                SubjectMenu(species, plant, plants.size, own.size, snapshot.garden.sectionOf(plant))
            }
        },
    ) { inside ->
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS), Modifier.padding(inside), grid, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalArrangement = Arrangement.spacedBy(BESIDE),
        ) {
            wide("tabs") {
                ViewSwitch(listOf(species.sort.label, "Galeria (${photos.size})"), if (gallery) 1 else 0, Modifier.fillMaxWidth().padding(bottom = 6.dp)) { gallery = it == 1 }
            }
            if (archived != null) wide("archived") { Archived(snapshot, species, plant, archived) }
            if (plant?.toIdentify == true && archived == null) wide("to identify") { ToIdentify(snapshot, plant) }
            if (gallery) {
                gallery(snapshot, photos, species, about, shown)
                return@LazyVerticalGrid
            }
            val latest = own.lastOrNull() ?: photos.lastOrNull()
            if (latest != null) wide("latest") {
                Box(Modifier.clip(MaterialTheme.shapes.large)) {
                    Thumb(latest, Modifier.fillMaxWidth().aspectRatio(4 / 3f), small = false) { ui.nav.open(Screen.Viewer(Subject(species.id), latest.photo.id)) }
                }
            }
            val sections = snapshot.garden.sectionsOf(species)
            wide("facts") {
                Column {
                    Text(
                        listOfNotNull(sections.takeIf { archived == null && it.isNotEmpty() }?.joinToString { it.title }, photoCount(photos.size)).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val marks = if (plants.isEmpty()) "nie ma na planie" else manyMarks(plants.size)
                    Text(listOfNotNull(species.kind.label, marks, if (archived == null) snapshot.garden.plantsText(species) else null).joinToString(" · "), color = Muted)
                    species.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
                    if (plant == null) TagRow(snapshot, Marked(MarkKind.Species, species.id))
                }
            }
            if (plant != null) wide("chosen") { Chosen(snapshot, species, plant, single = plants.size < 2 && archived == null, { editing = true }) { chosen = null } }
            wide("actions") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AddPhoto(about)
                    if (archived == null && plants.isNotEmpty()) OutlinedButton({ ui.nav.showOnPlan(about) }) { Text("Pokaż na planie") }
                    if (archived == null && species.kind.edible) OutlinedButton({ ui.form = HealthForm.OfHarvest(snapshot.harvestOf(about, LocalDate.now())) }) { Text("Zapisz zbiór") }
                }
            }
            if (archived == null) wide("where") {
                val places = listOfNotNull(
                    sections.joinToString { it.title }.ifEmpty { plants.mapNotNull { snapshot.area(it.areaId)?.name }.distinct().joinToString() }.ifEmpty { null },
                    if (plants.isEmpty()) null else manyMarks(plants.size), snapshot.garden.sectionsFromPhotos(species, photos).firstOrNull()?.let { "są zdjęcia ze strefy „${it.title}”" },
                )
                Folding("Lokalizacje", places.joinToString(" · ").ifEmpty { "Jeszcze nie wiadomo" }, where, { where = it }, line = true) {
                    Where(snapshot, species, plant, plants, photos) {
                        chosen = it.id
                        scope.launch { grid.animateScrollToItem(0) }
                    }
                }
            }
            val open = tasks.filter { it.doneOn == null }.sortedBy { it.dueOn }
            if (archived == null || open.isNotEmpty()) wide("care") {
                Folding("Prace", open.firstOrNull()?.let { "${it.heading().first}, ${it.dueOn.relative()}" + if (open.size > 1) " · razem ${open.size}" else "" } ?: "Nic nie zaplanowano", work, { work = it }, line = true) {
                    for (task in open) TaskRow(snapshot, task, showPlace = false, stays = false) { editingTask = TaskEdit(task, null) }
                    if (archived == null) OutlinedButton({ editingTask = TaskEdit(null, about) }) { Text("Zaplanuj pracę") }
                }
            }
            val forecasts = snapshot.health.forecasts.filter { if (plant != null) it.plantId == plant.id else plants.any { p -> p.id == it.plantId } }
            // A tap or a mower gets no diseases.
            if (species.sort != Sort.Thing && archived == null || records.isNotEmpty()) wide("health") {
                val known = listOfNotNull(
                    "warto sprawdzić wcześniej: ${forecasts.size}".takeIf { forecasts.isNotEmpty() }, if (records.isEmpty()) null else count(records.size, "wpis", "wpisy", "wpisów"),
                )
                Folding("Zdrowie", known.joinToString(" · ").replaceFirstChar(Char::uppercase).ifEmpty { "Bez wpisów" }, health, { health = it }, line = true) {
                    for (f in forecasts) ForecastCard(snapshot, f)
                    for (r in records.take(3)) RecordRow(snapshot, r, showPlant = plant == null)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (plants.isNotEmpty() && archived == null) {
                            OutlinedButton({ ui.form = HealthForm.Noticed(subject = if (plant != null) about else Subject(species.id, plants.singleOrNull()?.id)) }) { Text("Dodaj problem") }
                        }
                        if (records.isNotEmpty()) TextButton({ ui.nav.open(Screen.History(HistoryFilter(about))) }) { Text("Cała historia zdrowia (${records.size})") }
                    }
                }
            }
            val harvests = snapshot.harvestsOf(about)
            if (harvests.isNotEmpty() || archived == null && species.sort != Sort.Thing) wide("harvests") {
                Folding("Zbiory", harvests.firstOrNull()?.let { listOf(it.harvestedOn.short(), it.said()).filter { fact -> fact.isNotEmpty() }.joinToString(" · ") } ?: "Bez zapisanych zbiorów", picked, { picked = it }, line = true) {
                    for (one in harvests.byVariety()) VarietyHistory(snapshot, allPhotos, one, named = false)
                    if (archived == null) OutlinedButton({ ui.form = HealthForm.OfHarvest(snapshot.harvestOf(about, LocalDate.now())) }) { Text(if (harvests.isEmpty()) "Zapisz zbiór" else "Zapisz kolejny zbiór") }
                }
            }
            wide("past") {
                val done = tasks.filter { it.doneOn != null }.sortedByDescending { it.doneOn }
                val notes = snapshot.seasonNotes.filter { it.isOf(about) }
                Folding("Historia", done.firstOrNull()?.let { "${it.heading().first}, ${it.doneOn!!.relative()}" } ?: if (notes.isEmpty()) "Bez wykonanych prac" else "Wnioski: ${notes.size}", past, { past = it }, line = true) {
                    var all by rememberSaveable { mutableStateOf(false) }
                    for (t in if (all || archived != null) done else done.take(DONE_SHOWN)) Text("✓ ${t.heading().first}, ${t.doneOn!!.relative()}", Modifier.padding(vertical = 2.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    if (!all && archived == null && done.size > DONE_SHOWN) Link("Pokaż wszystkie (${done.size})") { all = true }
                    SeasonNotes(snapshot, notes) { newNote(about) }
                }
            }
        }
    }
    editingTask?.let { TaskSheet(snapshot, it) { editingTask = null } }
    if (editing && plant != null) EditPlant(snapshot, plant, species) { editing = false }
}

private const val DONE_SHOWN = 5

/** The plant of the species that was touched on the plan or among its places. A `single` one is the species, so it isn't called one of many. */
@Composable
private fun Chosen(snapshot: Snapshot, species: Species, plant: Plant, single: Boolean, onEdit: () -> Unit, onWhole: () -> Unit) {
    val section = snapshot.garden.sectionOf(plant)
    val facts = @Composable {
        species.since(plant.plantedOn)?.let { Text(it, color = Muted) }
        if (!plant.toIdentify) plant.temporaryName?.let { Text("Przed rozpoznaniem: $it", color = Muted) }
        plant.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
        TagRow(snapshot, Marked(MarkKind.Plant, plant.id))
        TextButton(onEdit, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) {
            Icon(Icons.Rounded.Edit, null, Modifier.size(20.dp))
            Text(if (species.sort.plant) "Edytuj datę, odmianę i notatki" else "Edytuj datę i notatki", Modifier.padding(start = BESIDE))
        }
    }
    if (single) return Column { facts() }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text("Wybrany okaz", fontWeight = FontWeight.Bold)
            Text(listOfNotNull(section?.title, snapshot.placeOf(plant)).joinToString(" · "))
            facts()
            TextButton(onWhole, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) { Text("Pokaż cały gatunek") }
        }
    }
}

/** The one way to add a photo here: a new one, or those the phone has. */
@Composable
private fun AddPhoto(subject: Subject) {
    val ui = LocalUi.current
    var open by remember { mutableStateOf(false) }
    Box {
        Button({ open = true }) {
            Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
            Text("Dodaj zdjęcie", Modifier.padding(start = 8.dp))
        }
        DropdownMenu(open, { open = false }, containerColor = Card) {
            DropdownMenuItem({ Text("Zrób aparatem") }, { open = false; ui.nav.open(Screen.Camera(subject)) }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
            DropdownMenuItem({ Text("Wybierz z telefonu") }, { open = false; ui.nav.open(Screen.Import(subject)) }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) })
        }
    }
}

/**
 * Where a species grows, with one row for each section, which opens to show its places; touching a place chooses its plant. The
 * species can be put in sections, and its places pointed out on the plan, each on its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Where(snapshot: Snapshot, species: Species, chosen: Plant?, plants: List<Plant>, photos: List<ShownPhoto>, onChoose: (Plant) -> Unit) = Column {
    val ui = LocalUi.current
    val garden = snapshot.garden
    val sections = garden.sectionsOf(species)
    val bySection = remember(garden, plants) { plants.groupBy { garden.sectionOf(it)?.id } }
    var choosing by remember { mutableStateOf(false) }
    val alone = sections.size + (if (null in bySection) 1 else 0) == 1
    for (section in sections) key(section.id) { Places(snapshot, species, section, bySection[section.id].orEmpty(), chosen, alone, onChoose) }
    bySection[null]?.let { Places(snapshot, species, null, it, chosen, alone, onChoose) }
    if (sections.isEmpty() && plants.isEmpty()) Text("Jeszcze nie wiadomo.", color = Muted)
    for (section in garden.sectionsFromPhotos(species, photos)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Są zdjęcia ze strefy „${section.title}”. ${species.sort.isThere}", Modifier.weight(1f), color = Muted)
            TextButton({
                ui.act({ ui.undoable("Dodano do strefy: ${section.title}.") { ui.app.gardens.putSpeciesInSections(species.id, species.sectionIds) } }) {
                    ui.app.gardens.putSpeciesInSections(species.id, species.sectionIds + section.id)
                }
            }, enabled = !ui.busy) { Text("Tak, dodaj") }
        }
    }
    EqualButtons(Modifier.padding(top = 4.dp)) {
        if (garden.sections.isNotEmpty()) OutlinedButton({ choosing = true }, contentPadding = IN_ROW) { Text("Dodaj do strefy") }
        // A section has a button of its own.
        if (garden.areas.isNotEmpty() && sections.isEmpty()) OutlinedButton({ ui.nav.placeSpecies(species.id, null) }, contentPadding = IN_ROW) { Text("Wskaż miejsce na planie") }
    }
    if (choosing) SpeciesSectionsSheet(snapshot, species) { choosing = false }
}

/** One section of a species, or its places outside sections (null), with how much of it grows there; opens to show each place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Places(snapshot: Snapshot, species: Species, section: GardenSection?, plants: List<Plant>, chosen: Plant?, /** The only row. */ alone: Boolean, onChoose: (Plant) -> Unit) {
    val ui = LocalUi.current
    var open by rememberSaveable { mutableStateOf(alone || chosen != null && chosen in plants) }
    var counting by remember { mutableStateOf(false) }
    // One without square metres on the plan is still somewhere in the garden.
    val point = { ui.nav.placeSpecies(species.id, section?.id?.takeIf { section.places.isNotEmpty() }) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = if (open) "Zwiń" else "Rozwiń") { open = !open }.padding(vertical = 6.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            if (section != null) SectionDot(section)
            Column(Modifier.weight(1f)) {
                Text(section?.title ?: if (snapshot.garden.sections.isEmpty()) "Na planie" else "Poza strefami", style = MaterialTheme.typography.titleMedium)
                val marks = if (plants.isEmpty()) "bez miejsca na planie" else manyMarks(plants.size)
                val numbers = listOfNotNull(marks, section?.let(species::plantsText))
                if (numbers.isNotEmpty()) Text(numbers.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (plants.isEmpty() && !open) TextButton(point) { Text("Wskaż miejsce") }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Zwiń" else "Rozwiń", tint = Muted)
        }
        if (open) Column {
            Column(Modifier.padding(start = 24.dp)) { for (plant in plants) Place(snapshot, plant, species, plant.id == chosen?.id && (!alone || plants.size > 1)) { onChoose(plant) } }
            EqualButtons {
                // Things and mushrooms aren't counted, unless they were before.
                if (section != null && (species.sort.plant || species.plantsIn(section) != null)) OutlinedButton({ counting = true }, contentPadding = IN_ROW) { Text(if (species.plantsIn(section) == null) "Podaj liczbę ${species.sort.ofMany}" else "Zmień liczbę ${species.sort.ofMany}") }
                if (section != null) OutlinedButton(point, contentPadding = IN_ROW) { Text(if (plants.isEmpty()) "Wskaż miejsce" else "Wskaż kolejne miejsce") }
            }
        }
    }
    if (counting && section != null) PlantCountSheet(species, section) { counting = false }
}

/** One place on the plan: where exactly, since when, and what was done or seen there. */
@Composable
private fun Place(snapshot: Snapshot, plant: Plant, species: Species, chosen: Boolean, onChoose: () -> Unit) {
    val history = remember(snapshot, plant) { snapshot.historyOf(plant) }
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Wybierz", onClick = onChoose).padding(vertical = 6.dp), Arrangement.Center) {
        Text(snapshot.placeOf(plant) + if (chosen) " (wybrany)" else "", fontWeight = if (chosen) FontWeight.Bold else null)
        val facts = listOfNotNull(species.since(plant.plantedOn), plant.plantCount?.let { "${species.sort.ofMany} w tej grupie: $it" })
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        for (line in history.take(HISTORY_SHOWN)) Text(line, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (history.size > HISTORY_SHOWN) Text("i jeszcze ${history.size - HISTORY_SHOWN}", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val HISTORY_SHOWN = 3

/** Says how many plants grow in a section, whatever is on the plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlantCountSheet(species: Species, section: GardenSection, onClose: () -> Unit) {
    val ui = LocalUi.current
    var count by remember { mutableStateOf(species.plantsIn(section)?.toString().orEmpty()) }
    val number = count.toIntOrNull()
    var problem by remember { mutableStateOf<String?>(null) }
    val saving = Saving(number != 0, problem = problem) { problem = null; ui.act(onClose, { problem = it }) { ui.app.gardens.setPlantCount(species.id, section.id, number) } }
    EditSheet(if (species.sort.plant) "Ile roślin tu rośnie?" else "Ile sztuk tu jest?", count, onClose, saving, "Zostaw puste, jeśli nie wiesz. Znaczniki na planie nie zmieniają tej liczby.") {
        Text("${species.emoji} ${species.name}, ${section.title}")
        OutlinedTextField(
            count, { count = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Liczba ${species.sort.ofMany}") }, singleLine = true,
            isError = number == 0, supportingText = if (number == 0) ({ Text("Wpisz co najmniej 1 albo zostaw puste.") }) else null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

/** Says that a plant or species is in the archive, and brings it back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Archived(snapshot: Snapshot, species: Species, plant: Plant?, since: LocalDate) {
    val ui = LocalUi.current
    val kept = snapshot.garden.archivedPlants.filter { it.speciesId == species.id }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text("W archiwum od ${since.short()}", fontWeight = FontWeight.Bold)
            Text("Nie widać na planie ani na liście, a zdjęcia i historia zostają.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plant != null) {
                    Button({ ui.act({ ui.say(species.sort.backOnPlan) }) { ui.app.gardens.archivePlants(listOf(plant.id), false) } }, enabled = !ui.busy) { Text("Przywróć") }
                } else {
                    Button({ ui.act({ ui.say("Przywrócono na listę.") }) { ui.app.gardens.archiveSpecies(species.id, false) } }, enabled = !ui.busy) {
                        Text(if (kept.isEmpty()) "Przywróć" else if (species.sort == Sort.Thing) "Przywróć tylko na listę" else "Przywróć sam gatunek")
                    }
                    if (kept.isNotEmpty()) OutlinedButton(
                        { ui.act({ ui.say("Przywrócono na plan: ${markCount(kept.size)}.") }) { ui.app.gardens.archivePlants(kept.map { it.id }, false) } }, enabled = !ui.busy,
                    ) { Text(if (species.sort.plant) "Przywróć z roślinami (${kept.size})" else "Przywróć też na plan (${kept.size})") }
                }
            }
        }
    }
}

/** An item as wide as the screen. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

/** Which of the photos the gallery shows: those of one section, or of one plant. */
private class GalleryChoice(section: String? = null, plant: String? = null) {
    var section by mutableStateOf(section)
    var plant by mutableStateOf(plant)

    companion object {
        val Saver = listSaver<GalleryChoice, String?>({ listOf(it.section, it.plant) }, { (section, plant) -> GalleryChoice(section, plant) })
    }
}

/** All photos of a species and its plants, each once, by year; they can be narrowed to a section or a plant. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyGridScope.gallery(snapshot: Snapshot, all: List<ShownPhoto>, species: Species, about: Subject, choice: GalleryChoice) {
    val garden = snapshot.garden
    fun sectionOf(shown: ShownPhoto) = shown.photo.sectionId ?: garden.sectionOf(snapshot.plants[shown.photo.plantId])?.id
    val sections = garden.sections.filter { s -> all.any { sectionOf(it) == s.id } }
    val plants = snapshot.plants.values.filter { p -> p.speciesId == species.id && all.any { it.photo.plantId == p.id } }
    val section = choice.section?.takeIf { id -> sections.any { it.id == id } }
    val plant = choice.plant?.takeIf { id -> plants.any { it.id == id } }
    val photos = all.filter { (section == null || sectionOf(it) == section) && (plant == null || it.photo.plantId == plant) }
    val only = if (photos.size < all.size) photos.map { it.photo.id } else null
    wide("gallery actions") {
        val ui = LocalUi.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AddPhoto(about)
            if (photos.size > 1) {
                OutlinedButton({ ui.nav.open(Screen.Compare(Subject(species.id), chosen = only)) }) {
                    Icon(Icons.Rounded.Compare, null, Modifier.size(20.dp))
                    Text("Porównaj", Modifier.padding(start = 8.dp))
                }
                OutlinedButton({ ui.nav.open(Screen.Viewer(Subject(species.id), photos.first().photo.id, only = only)) }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Text("Od początku", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
    val several = garden.sectionsOf(species).size > 1 || sections.size > 1
    if (several && sections.isNotEmpty() || plants.isNotEmpty() && snapshot.plants.values.count { it.speciesId == species.id } > 1) wide("gallery filters") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (several && sections.isNotEmpty()) Pick("Wszystkie strefy", "Wszystkie strefy", sections.map { it.id to it.title }, section) { choice.section = it }
            if (plants.isNotEmpty()) Pick("Wszystkie okazy", "Wszystkie okazy", plants.map { p -> p.id to listOfNotNull(garden.sectionOf(p)?.title, snapshot.placeOf(p)).joinToString(" · ") }, plant) { choice.plant = it }
            if (only != null) Text("Wyniki: ${photoCount(photos.size)}", color = Muted)
        }
    }
    if (photos.isEmpty()) wide("none") {
        Column {
            Text("Brak zdjęć", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            Text(if (all.isEmpty()) "Zrób pierwsze, albo dodaj stare z galerii: aplikacja odczyta, kiedy powstały." else "Żadne nie pasuje do wybranej strefy i okazu.", color = Muted)
        }
    }
    for ((year, taken) in byYear(photos)) {
        wide("year $year") {
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                Text("$year", fontWeight = FontWeight.Bold)
                Text(photoCount(taken.size), color = Muted)
            }
        }
        items(taken, { it.photo.id }) { shown ->
            val ui = LocalUi.current
            Column {
                Thumb(shown, Modifier.fillMaxWidth().aspectRatio(1f)) { ui.nav.open(Screen.Viewer(Subject(species.id), shown.photo.id, only = only)) }
                Text(shown.photo.takenOn.dayAndMonth(), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SubjectMenu(species: Species, plant: Plant?, planted: Int, photos: Int, section: GardenSection?) {
    val ui = LocalUi.current
    var open by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var archiving by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val archived = (if (plant != null) plant.archivedAt else species.archivedAt) != null
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
        DropdownMenu(open, { open = false }, containerColor = Card) {
            if (!archived) DropdownMenuItem({ Text("Pokaż na planie") }, { open = false; ui.nav.showOnPlan(Subject(species.id, plant?.id)) })
            if (plant != null && !archived) DropdownMenuItem({ Text(if (plant.toIdentify) "Zmień nazwę tymczasową" else "Oznacz do identyfikacji") }, { open = false; naming = true })
            if (!archived) DropdownMenuItem({ Text("Przenieś do archiwum") }, { open = false; archiving = true })
            if (plant != null || archived) DropdownMenuItem({ Text(if (plant == null) "Usuń na zawsze" else if (archived) "Usuń" else "Usuń z planu", color = MaterialTheme.colorScheme.error) }, { open = false; deleting = true })
        }
    }
    if (deleting && plant != null) {
        val kept = (if (photos > 0) if (species.sort == Sort.Thing) "Zdjęcia zostaną. " else "Zdjęcia zostaną przy gatunku. " else "") + if (section != null) "${if (species.sort == Sort.Thing) "Pozycja z listy" else "Gatunek"} zostanie w strefie „${section.title}”. " else ""
        val instead = if (archived) "" else " Jeśli chcesz zachować ${species.sort.them} z historią na stałe, przenieś ${species.sort.them} do archiwum."
        Confirm("Usunąć ${species.sort.whom}${if (archived) "" else " z planu"}?", kept + "Przez 30 dni można ${species.sort.them} przywrócić z kosza." + instead, "Usuń", { deleting = false }) {
            ui.act({ ui.say(species.sort.inTrash) }) { ui.app.gardens.deletePlant(plant.id) }
        }
    } else if (deleting) {
        Confirm(if (species.sort == Sort.Thing) "Usunąć z listy na zawsze?" else "Usunąć gatunek na zawsze?", "Tego nie da się cofnąć.", "Usuń", { deleting = false }) { ui.act { ui.app.gardens.deleteSpecies(species.id) } }
    }
    if (naming && plant != null) TemporaryNameSheet(plant.temporaryName.orEmpty(), "Zapisz", { naming = false }) { name ->
        ui.act({ naming = false }) { ui.app.gardens.updatePlant(plant.id, body("to_identify" to true, "temporary_name" to name)) }
    }
    if (archiving) {
        val what = if (plant != null) "Zniknie z planu i z listy." else if (planted > 0) "Z planu znikną wszystkie znaczniki ($planted)." else "Zniknie z listy."
        Confirm("Przenieść do archiwum?", "$what Zdjęcia i historia zostaną, a z archiwum można ${species.sort.them} przywrócić.", "Przenieś", { archiving = false }, lost = false) {
            ui.act({ ui.say("Przeniesiono do archiwum.") }) {
                if (plant != null) ui.app.gardens.archivePlants(listOf(plant.id), true) else ui.app.gardens.archiveSpecies(species.id, true)
            }
        }
    }
}

/** What is known about one plant, whose species can be corrected without changing the others. */
@Composable
fun EditPlant(snapshot: Snapshot, plant: Plant, species: Species, /** Over a photo of it, which stays the photo of this plant. */ fromPhoto: Boolean = false, onClose: () -> Unit) {
    val ui = LocalUi.current
    var now by remember { mutableStateOf(species) }
    var choosing by remember { mutableStateOf(false) }
    var spread by remember { mutableDoubleStateOf(plant.spread) }
    var plantedOn by remember { mutableStateOf(plant.plantedOn) }
    var variety by remember { mutableStateOf(plant.variety.orEmpty()) }
    var notes by remember { mutableStateOf(plant.notes.orEmpty()) }
    var count by remember { mutableStateOf(plant.plantCount?.toString().orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saving = Saving(isCount(count), problem = problem) {
        problem = null
        ui.act(onClose, { problem = it }) { 
            val other = listOfNotNull(("species_id" to now.id).takeIf { now.id != species.id }, ("spread" to spread).takeIf { spread != plant.spread }).toTypedArray()
            ui.app.gardens.updatePlant(plant.id, body("planted_on" to plantedOn, "notes" to notes.trim().ifEmpty { null }, "variety" to variety.trim().ifEmpty { null }, "plant_count" to count.toIntOrNull(), *other))
        }
    }
    EditSheet(species.sort.label, listOf(now.id, plantedOn, variety, notes, count, spread), onClose, saving) {
        // One nobody has recognised gets its name in another way.
        if (fromPhoto) WithCorrection(species.takeIf { !plant.toIdentify }) {
            Column(Modifier.weight(1f)) {
                Text(snapshot.labelOf(plant), style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(snapshot.garden.sectionOf(plant)?.title, snapshot.placeOf(plant)).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        } else if (!plant.toIdentify) {
            // Its name may have just been corrected.
            val named = snapshot.species[now.id] ?: now
            WithCorrection(named) { ChoiceField(if (species.sort == Sort.Thing) "Nazwa" else "Gatunek", "${named.emoji} ${named.name}", Icons.Rounded.ArrowDropDown, Modifier.weight(1f)) { choosing = true } }
            if (now.id != species.id) Text("Zmieni się tylko ten znacznik, razem ze swoimi zdjęciami i historią.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Labelled(species.came) { DayButton(plantedOn, "Ustaw datę", clearable = true) { plantedOn = it } }
        if (species.sort.plant) TextField(variety, { variety = it }, "Odmiana (opcjonalnie)", 100, "np. Szampion")
        GroupCountField(count, species.sort) { count = it }
        TextField(notes, { notes = it }, "Notatki", 4000, lines = 3)
        if (species.sort.plant) Details("Więcej szczegółów", listOf("docelowa średnica: ${metres(spread)}")) {
            Chips("Docelowa średnica rośliny", (SPREADS + spread).distinct().sorted().map { it to metres(it) }, spread) { if (it != null) spread = it }
        }
        if (fromPhoto) {
            Labelled("Tagi rośliny") { TagRow(snapshot, Marked(MarkKind.Plant, plant.id)) }
            // Leaving would lose what is not saved yet.
            if (listOf(plantedOn, variety, notes, count, spread) == listOf(plant.plantedOn, plant.variety.orEmpty(), plant.notes.orEmpty(), plant.plantCount?.toString().orEmpty(), plant.spread)) WholeCard(Subject(species.id, plant.id), onClose)
        }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }, title = if (species.sort == Sort.Thing) "Co to jest?" else "Jaki to gatunek?", things = species.sort == Sort.Thing) { now = it; choosing = false }
}

private val SPREADS = listOf(0.5, 1.0, 2.0, 3.0)

private fun metres(n: Double) = "${n.toString().removeSuffix(".0").replace('.', ',')} m"

/** Nothing, or a number of plants a mark can stand for. */
fun isCount(text: String) = text.isEmpty() || text.toIntOrNull() in 1..MOST_PLANTS

private const val MOST_PLANTS = 10_000

fun groupCount(sort: Sort) = "Liczba ${sort.ofMany} w tej grupie"

/** How many plants one mark on the plan stands for, which has nothing to do with the number given for a section. */
@Composable
fun GroupCountField(count: String, sort: Sort, onChange: (String) -> Unit) {
    val wrong = !isCount(count)
    OutlinedTextField(
        count, { onChange(it.filter(Char::isDigit).take(5)) }, Modifier.fillMaxWidth(), label = { Text("${groupCount(sort)} (opcjonalnie)") }, singleLine = true, isError = wrong,
        supportingText = { Text(if (wrong) "Wpisz liczbę od 1 do 10 000 albo zostaw puste." else "Od 2 w górę widać ją przy znaczniku na planie.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/** What to say under a photo about the plant's age. */
fun Snapshot.ageOf(shown: ShownPhoto): String? = plants[shown.photo.plantId]?.takeIf { species[it.speciesId]?.sort == Sort.Plant }?.let { ageAt(it.plantedOn, shown.photo.takenOn) }

/** Opens the card of a plant over a photo, to which going back leads. */
@Composable
private fun WholeCard(subject: Subject, onClose: () -> Unit) {
    val ui = LocalUi.current
    TextButton({ onClose(); ui.nav.open(Screen.Page(subject)) }, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) { Text("Cała karta: zdjęcia, prace i historia") }
}

/**
 * What can be corrected about the plant of a photo, without leaving the photo. A photo of a species with many plants says none of
 * them, so one is chosen first; that changes nothing about the photo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlantOfPhoto(snapshot: Snapshot, subject: Subject, onClose: () -> Unit) {
    val species = snapshot.species[subject.speciesId]
    LaunchedEffect(species == null) { if (species == null) onClose() }
    if (species == null) return
    val plants = remember(snapshot, species.id) { snapshot.garden.plants.filter { it.speciesId == species.id } }
    var chosen by rememberSaveable { mutableStateOf(subject.plantId ?: plants.singleOrNull()?.id) }
    val plant = snapshot.plants[chosen]
    if (plant != null) return EditPlant(snapshot, plant, species, fromPhoto = true, onClose)
    Sheet(species.sort.label, onClose) {
        WithCorrection(species) { Text("${species.emoji} ${species.name}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium) }
        if (plants.isEmpty()) Text("Nie ma znacznika na planie, więc nie ma też daty posadzenia.", color = Muted)
        else {
            Text("To zdjęcie pokazuje cały gatunek. Wybierz okaz, którego datę lub notatki chcesz zmienić:", color = Muted)
            for (one in plants) Fact(
                { Text(species.emoji, fontSize = 22.sp) }, listOfNotNull(snapshot.garden.sectionOf(one)?.title ?: snapshot.area(one.areaId)?.name, one.variety).joinToString(" · "),
                listOfNotNull(species.since(one.plantedOn) ?: "bez daty", snapshot.placeOf(one)).joinToString(" · "), Modifier, one.notes,
            ) { chosen = one.id }
        }
        Labelled("Tagi gatunku") { TagRow(snapshot, Marked(MarkKind.Species, species.id)) }
        WholeCard(Subject(species.id), onClose)
    }
}
