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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import com.mwalczak.garden.data.byYear
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.historyOf
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plantsText
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.sectionsFromPhotos
import com.mwalczak.garden.data.sectionsOf
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.workOn
import java.time.LocalDate

private const val COLUMNS = 3

/** One plant, or a species with its plants: photos through the years, and care. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubjectScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, subject: Subject, startInGallery: Boolean = false) {
    val ui = LocalUi.current
    val species = snapshot.species[subject.speciesId]
    val plant = subject.plantId?.let { snapshot.plants[it] }
    // Deleted in the meantime, here or by someone else.
    val gone = species == null || (subject.plantId != null && plant == null)
    LaunchedEffect(gone) { if (gone) ui.nav.back() }
    if (gone) return

    val photos = remember(allPhotos, subject) { allPhotos.filter { it.photo.isOf(subject) } }
    val plants = remember(snapshot, subject) { snapshot.garden.plants.filter { it.speciesId == subject.speciesId } }
    val archived = if (plant != null) plant.archivedAt else species.archivedAt
    val tasks = remember(snapshot, subject) { snapshot.workOn(subject) }
    val records = remember(snapshot, subject) { snapshot.health.history(HistoryFilter(subject)) }
    var editingTask by remember { mutableStateOf<TaskEdit?>(null) }
    var editing by remember { mutableStateOf(false) }
    var gallery by rememberSaveable { mutableStateOf(startInGallery) }

    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(if (plant != null) snapshot.labelOf(plant) else "${species.emoji} ${species.name}", ui.nav::back) {
                StarButton(snapshot, Marked(MarkKind.Species, species.id))
                SubjectMenu(species, plant, plants.size, photos.size, snapshot.garden.sectionOf(plant)) { editing = true }
            }
        },
    ) { inside ->
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS), Modifier.padding(inside), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            wide("tabs") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    for ((i, label) in listOf(species.sort.label, "Galeria (${photos.size})").withIndex()) {
                        SegmentedButton(
                            gallery == (i == 1), { gallery = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2),
                            colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                        ) { Text(label, maxLines = shortText) }
                    }
                }
            }
            val camera = @Composable {
                Button({ ui.nav.open(Screen.Camera(subject)) }) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
                    Text(if (photos.isEmpty()) "Dodaj zdjęcie" else "Zdjęcie", Modifier.padding(start = 8.dp))
                }
            }
            if (archived != null) wide("archived") { Archived(snapshot, species, plant, archived) }
            if (plant?.toIdentify == true && archived == null) wide("to identify") { ToIdentify(snapshot, plant) }
            if (gallery) {
                gallery(allPhotos, photos, subject, species.sort, camera)
                return@LazyVerticalGrid
            }
            val latest = photos.lastOrNull()
            if (latest == null) {
                wide("latest") { NoPhotos(plant != null) }
            } else {
                wide("latest") {
                    Box(Modifier.clip(MaterialTheme.shapes.large)) {
                        Thumb(latest, Modifier.fillMaxWidth().aspectRatio(4 / 3f), small = false) { ui.nav.open(Screen.Viewer(subject, latest.photo.id)) }
                    }
                }
            }
            wide("facts") {
                Column {
                    if (plant != null) {
                        Text(listOfNotNull(species.sort.single, species.sort.since(plant.plantedOn)?.replaceFirstChar(Char::lowercase), snapshot.area(plant.areaId)?.name.takeIf { archived != null }).joinToString(" · ").replaceFirstChar(Char::uppercase), color = Muted)
                        if (!plant.toIdentify) plant.temporaryName?.let { Text("Przed rozpoznaniem: $it", color = Muted) }
                        plant.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
                    } else {
                        Text("${species.kind.label} · ${if (plants.isEmpty()) "nie ma na planie" else markCount(plants.size)}" + if (archived == null && (plants.isNotEmpty() || species.sectionIds.isNotEmpty())) " · ${snapshot.garden.plantsText(species)}" else "", color = Muted)
                    }
                    species.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
                    TagRow(snapshot, if (plant != null) Marked(MarkKind.Plant, plant.id) else Marked(MarkKind.Species, species.id))
                }
            }
            wide("actions") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    camera()
                    if (plant != null) SpeciesPhotos(allPhotos, subject, species.sort)
                    else if (photos.isNotEmpty()) OutlinedButton({ gallery = true }) { Text("Zdjęcia (${photos.size})") }
                }
            }
            if (archived == null) wide("where") { Where(snapshot, species, plant, plants, photos) }
            wide("care") {
                Section("Prace") { if (archived == null) TextButton({ editingTask = TaskEdit(null, subject) }) { Text("Zaplanuj") } }
            }
            val open = tasks.filter { it.doneOn == null }.sortedBy { it.dueOn }
            for (task in open) wide("task ${task.id}") {
                TaskRow(snapshot, task, showPlace = false, stays = false) { editingTask = TaskEdit(task, null) }
            }
            wide("done") {
                Column {
                    val done = tasks.filter { it.doneOn != null }.sortedByDescending { it.doneOn }.take(if (archived == null) 3 else tasks.size)
                    for (t in done) Text("✓ ${t.kind.label}, ${t.doneOn!!.relative()}", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    if (open.isEmpty() && done.isEmpty()) Text(if (archived == null) "Nic nie zaplanowano." else "Nie zapisano żadnych prac.", color = Muted)
                }
            }
            // A tap or a mower gets no diseases.
            if (species.sort != Sort.Thing || records.isNotEmpty()) wide("health") {
                Section("Zdrowie") {
                    if (plants.isNotEmpty() && archived == null) {
                        TextButton({ ui.form = HealthForm.Noticed(subject = if (plant != null) subject else Subject(species.id, plants.singleOrNull()?.id)) }) { Text("Dodaj") }
                    }
                }
            }
            val forecasts = snapshot.health.forecasts.filter { if (plant != null) it.plantId == plant.id else plants.any { p -> p.id == it.plantId } }
            for (f in forecasts) wide("forecast ${f.key}") { ForecastCard(snapshot, f) }
            for (r in records.take(3)) wide("record ${r.id}") { RecordRow(snapshot, r, showPlant = plant == null) }
            if (species.sort != Sort.Thing || records.isNotEmpty()) wide("health end") {
                if (records.isEmpty()) {
                    Text("Bez szkodników i chorób w historii.", color = Muted)
                } else {
                    TextButton({ ui.nav.open(Screen.History(HistoryFilter(subject))) }) { Text("Cała historia zdrowia (${records.size})") }
                }
            }
            wide("season notes") { SeasonNotes(snapshot, snapshot.seasonNotes.filter { it.isOf(subject) }) { newNote(subject) } }
        }
    }
    editingTask?.let { TaskSheet(snapshot, it) { editingTask = null } }
    if (editing && plant != null) EditPlant(plant, species.sort) { editing = false }
}

/**
 * Where a plant or its species grows. A species has one row for each section, which opens to show its places. It can be put in
 * sections, and its places pointed out on the plan, each on its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Where(snapshot: Snapshot, species: Species, plant: Plant?, plants: List<Plant>, photos: List<ShownPhoto>) = Column {
    val ui = LocalUi.current
    val garden = snapshot.garden
    Section(species.sort.where) {
        if (plant != null || plants.isNotEmpty()) TextButton({ ui.nav.showOnPlan(Subject(species.id, plant?.id)) }) { Text("Pokaż na planie") }
    }
    if (plant != null) {
        garden.sectionOf(plant)?.let {
            Row(Modifier.padding(vertical = 3.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                SectionDot(it)
                Text(it.title)
            }
            Text("${if (species.sort == Sort.Thing) "Wszystkie w tej strefie" else "Cały gatunek w tej strefie"}: ${markCount(plants.count { p -> garden.sectionOf(p) == it })}, ${species.plantsText(it)}", color = Muted)
        }
        Text(snapshot.placeOf(plant), color = Muted)
        OutlinedButton({ ui.nav.open(Screen.Page(Subject(species.id))) }, Modifier.padding(top = 4.dp)) { Text(if (species.sort == Sort.Thing) "Wszystkie strefy i miejsca" else "Strefy i miejsca gatunku") }
        return@Column
    }
    val sections = garden.sectionsOf(species)
    val bySection = remember(garden, plants) { plants.groupBy { garden.sectionOf(it)?.id } }
    var choosing by remember { mutableStateOf(false) }
    for (section in sections) key(section.id) { Places(snapshot, species, section, bySection[section.id].orEmpty()) }
    bySection[null]?.let { Places(snapshot, species, null, it) }
    if (sections.isEmpty() && plants.isEmpty()) Text("Jeszcze nie wiadomo.", color = Muted)
    for (section in garden.sectionsFromPhotos(species, photos)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Są zdjęcia ze strefy „${section.title}”. ${species.sort.isThere}", Modifier.weight(1f), color = Muted)
            TextButton({ ui.act { ui.app.gardens.putSpeciesInSections(species.id, species.sectionIds + section.id) } }, enabled = !ui.busy) { Text("Tak, dodaj") }
        }
    }
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (garden.sections.isNotEmpty()) OutlinedButton({ choosing = true }) { Text("Dodaj do strefy") }
        // A section has a button of its own.
        if (garden.areas.isNotEmpty() && sections.isEmpty()) OutlinedButton({ ui.nav.placeSpecies(species.id, null) }) { Text("Wskaż miejsce na planie") }
    }
    if (choosing) SpeciesSectionsSheet(snapshot, species) { choosing = false }
}

/** One section of a species, or its places outside sections (null), with how much of it grows there; opens to show each place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Places(snapshot: Snapshot, species: Species, section: GardenSection?, plants: List<Plant>) {
    val ui = LocalUi.current
    var open by rememberSaveable { mutableStateOf(false) }
    var counting by remember { mutableStateOf(false) }
    // One without square metres on the plan is still somewhere in the garden.
    val point = { ui.nav.placeSpecies(species.id, section?.id?.takeIf { section.places.isNotEmpty() }) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Zwiń" else "Rozwiń") { open = !open }.padding(vertical = 6.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            if (section != null) SectionDot(section)
            Column(Modifier.weight(1f)) {
                Text(section?.title ?: if (snapshot.garden.sections.isEmpty()) "Na planie" else "Poza strefami", style = MaterialTheme.typography.titleMedium)
                val marks = if (plants.isEmpty()) "bez miejsca na planie" else markCount(plants.size)
                Text(listOfNotNull(marks, section?.let(species::plantsText)).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (plants.isEmpty() && !open) TextButton(point) { Text("Wskaż miejsce") }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Zwiń" else "Rozwiń", tint = Muted)
        }
        if (open) Column(Modifier.padding(start = 24.dp, bottom = 8.dp)) {
            for (plant in plants) Place(snapshot, plant, species.sort)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (section != null) OutlinedButton({ counting = true }) { Text(if (species.plantsIn(section) == null) "Podaj liczbę ${species.sort.ofMany}" else "Zmień liczbę ${species.sort.ofMany}") }
                if (section != null) OutlinedButton(point) { Text(if (plants.isEmpty()) "Wskaż miejsce" else "Wskaż kolejne miejsce") }
            }
        }
    }
    if (counting && section != null) PlantCountSheet(species, section) { counting = false }
}

/** One place on the plan: where exactly, since when, and what was done or seen there. */
@Composable
private fun Place(snapshot: Snapshot, plant: Plant, sort: Sort) {
    val ui = LocalUi.current
    val history = remember(snapshot, plant) { snapshot.historyOf(plant) }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Otwórz") { ui.nav.open(Screen.Page(Subject(plant.speciesId, plant.id))) }.padding(vertical = 6.dp)) {
        Text(snapshot.placeOf(plant))
        sort.since(plant.plantedOn)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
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
    EditSheet(if (species.sort.plant) "Ile roślin tu rośnie?" else "Ile sztuk tu jest?", count, onClose, saving) {
        Text("${species.emoji} ${species.name}, ${section.title}")
        OutlinedTextField(
            count, { count = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Liczba ${species.sort.ofMany}") }, singleLine = true,
            isError = number == 0, supportingText = if (number == 0) ({ Text("Wpisz co najmniej 1 albo zostaw puste.") }) else null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Text("Zostaw puste, jeśli nie wiesz. Znaczniki na planie nie zmieniają tej liczby.", color = Muted, style = MaterialTheme.typography.bodyMedium)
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
            Text("W archiwum od ${since.full()}", fontWeight = FontWeight.Bold)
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

@Composable
private fun NoPhotos(ofPlant: Boolean) = Text(if (ofPlant) "Brak zdjęć tego egzemplarza" else "Brak zdjęć", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)

/** From one plant to the photos of its whole species, also those of no plant in particular. */
@Composable
private fun SpeciesPhotos(all: List<ShownPhoto>, subject: Subject, sort: Sort) {
    val ui = LocalUi.current
    val count = all.count { it.photo.speciesId == subject.speciesId }
    if (count > 0) OutlinedButton({ ui.nav.open(Screen.Page(Subject(subject.speciesId), gallery = true)) }) { Text(if (sort == Sort.Thing) "Wszystkie zdjęcia ($count)" else "Zdjęcia gatunku ($count)") }
}

/** An item as wide as the screen. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

/** The photos of a plant or species by year. A plant's gallery leads to that of its whole species. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyGridScope.gallery(all: List<ShownPhoto>, photos: List<ShownPhoto>, subject: Subject, sort: Sort, camera: @Composable () -> Unit) {
    wide("whose") { Section(if (subject.plantId != null) "Zdjęcia tego egzemplarza" else if (sort == Sort.Thing) "Wszystkie zdjęcia" else "Zdjęcia całego gatunku") }
    wide("gallery actions") {
        val ui = LocalUi.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            camera()
            if (subject.plantId != null) SpeciesPhotos(all, subject, sort)
            OutlinedButton({ ui.nav.open(Screen.Import(subject)) }) { Text("Importuj z telefonu") }
            if (photos.size > 1) {
                OutlinedButton({ ui.nav.open(Screen.Compare(subject)) }) {
                    Icon(Icons.Rounded.Compare, null, Modifier.size(20.dp))
                    Text("Porównaj", Modifier.padding(start = 8.dp))
                }
                OutlinedButton({ ui.nav.open(Screen.Viewer(subject, photos.first().photo.id)) }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Text("Od początku", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
    if (photos.isEmpty()) {
        wide("none") {
            Column {
                NoPhotos(subject.plantId != null)
                Text("Zrób pierwsze, albo dodaj stare z galerii: aplikacja odczyta, kiedy powstały.", color = Muted)
            }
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
                Thumb(shown, Modifier.fillMaxWidth().aspectRatio(3 / 4f)) { ui.nav.open(Screen.Viewer(subject, shown.photo.id)) }
                Text(shown.photo.takenOn.dayAndMonth(), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SubjectMenu(species: Species, plant: Plant?, planted: Int, photos: Int, section: GardenSection?, onEdit: () -> Unit) {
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
            if (plant != null) DropdownMenuItem({ Text("Zmień datę i notatki") }, { open = false; onEdit() })
            if (plant != null && !archived) DropdownMenuItem({ Text(if (plant.toIdentify) "Zmień nazwę tymczasową" else "Oznacz do identyfikacji") }, { open = false; naming = true })
            if (!archived) DropdownMenuItem({ Text("Przenieś do archiwum") }, { open = false; archiving = true })
            if (plant != null || archived) DropdownMenuItem({ Text(if (plant == null) "Usuń na zawsze" else if (archived) "Usuń" else "Usuń z planu") }, { open = false; deleting = true })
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
        Confirm("Przenieść do archiwum?", "$what Zdjęcia i historia zostaną, a z archiwum można ${species.sort.them} przywrócić.", "Przenieś", { archiving = false }) {
            ui.act({ ui.say("Przeniesiono do archiwum.") }) {
                if (plant != null) ui.app.gardens.archivePlants(listOf(plant.id), true) else ui.app.gardens.archiveSpecies(species.id, true)
            }
        }
    }
}

@Composable
private fun EditPlant(plant: Plant, sort: Sort, onClose: () -> Unit) {
    val ui = LocalUi.current
    var plantedOn by remember { mutableStateOf(plant.plantedOn) }
    var notes by remember { mutableStateOf(plant.notes.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saving = Saving(true, problem = problem) {
        problem = null
        ui.act(onClose, { problem = it }) { ui.app.gardens.updatePlant(plant.id, body("planted_on" to plantedOn, "notes" to notes.trim().ifEmpty { null })) }
    }
    EditSheet(sort.label, listOf(plantedOn, notes), onClose, saving) {
        Labelled(if (sort.plant) "Posadzona" else "W ogrodzie od") { DayButton(plantedOn, "Ustaw datę", clearable = true) { plantedOn = it } }
        TextField(notes, { notes = it }, "Notatki", 4000, lines = 3)
    }
}

/** What to say under a photo about the plant's age. */
fun Snapshot.ageOf(shown: ShownPhoto): String? = plants[shown.photo.plantId]?.takeIf { species[it.speciesId]?.sort == Sort.Plant }?.let { ageAt(it.plantedOn, shown.photo.takenOn) }
