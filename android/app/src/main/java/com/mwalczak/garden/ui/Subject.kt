package com.mwalczak.garden.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.ageAt
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.byYear
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.plantCount
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.sectionsFromPhotos
import com.mwalczak.garden.data.sectionsOf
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
            PageBar("${species.emoji} ${species.name}", ui.nav::back) {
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
                    for ((i, label) in listOf("Roślina", "Galeria (${photos.size})").withIndex()) {
                        SegmentedButton(
                            gallery == (i == 1), { gallery = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2),
                            colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                        ) { Text(label, maxLines = 1) }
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
            if (gallery) {
                gallery(allPhotos, photos, subject, camera)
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
                        val planted = plant.plantedOn?.let { "posadzone ${it.full()}" } ?: "data posadzenia nieznana"
                        Text(listOfNotNull("pojedyncza roślina", planted, snapshot.area(plant.areaId)?.name.takeIf { archived != null }).joinToString(" · ").replaceFirstChar(Char::uppercase), color = Muted)
                        plant.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
                    } else {
                        Text("${species.kind.label} · ${if (plants.isEmpty()) "nie ma jej na planie" else plantCount(plants.size)}", color = Muted)
                    }
                    species.notes?.let { Text(it, Modifier.padding(top = 4.dp)) }
                }
            }
            wide("actions") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    camera()
                    if (plant != null) SpeciesPhotos(allPhotos, subject)
                    else if (photos.isNotEmpty()) OutlinedButton({ gallery = true }) { Text("Zdjęcia gatunku (${photos.size})") }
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
            wide("health") {
                Section("Zdrowie") {
                    if (plants.isNotEmpty() && archived == null) {
                        TextButton({ ui.form = HealthForm.Noticed(subject = if (plant != null) subject else Subject(species.id, plants.singleOrNull()?.id)) }) { Text("Dodaj") }
                    }
                }
            }
            val forecasts = snapshot.health.forecasts.filter { if (plant != null) it.plantId == plant.id else plants.any { p -> p.id == it.plantId } }
            for (f in forecasts) wide("forecast ${f.key}") { ForecastCard(snapshot, f) }
            for (r in records.take(3)) wide("record ${r.key}") { RecordRow(snapshot, r, showPlant = plant == null) }
            wide("health end") {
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
    if (editing && plant != null) EditPlant(plant) { editing = false }
}

/** Where a plant or its species grows. A species can be put in sections, and its places pointed out on the plan, each on its own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Where(snapshot: Snapshot, species: Species, plant: Plant?, plants: List<Plant>, photos: List<ShownPhoto>) = Column {
    val ui = LocalUi.current
    val garden = snapshot.garden
    val here = if (plant == null) plants else listOf(plant)
    val sections = if (plant == null) garden.sectionsOf(species) else garden.sectionsOf(here)
    var choosing by remember { mutableStateOf(false) }
    var pointing by remember { mutableStateOf(false) }
    Section("Gdzie rośnie") {
        if (here.isNotEmpty()) TextButton({ ui.nav.showOnPlan(Subject(species.id, plant?.id)) }) { Text("Pokaż na planie") }
    }
    for (section in sections) {
        Row(Modifier.padding(vertical = 3.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            SectionDot(section)
            Text(section.title)
        }
    }
    if (sections.isEmpty()) {
        val areas = here.mapNotNull { snapshot.area(it.areaId)?.name }.distinct()
        if (areas.isEmpty()) Text("Jeszcze nie wiadomo.", color = Muted) else Text(areas.joinToString(", "))
    }
    if (plant != null) {
        OutlinedButton({ ui.nav.open(Screen.Page(Subject(species.id))) }, Modifier.padding(top = 4.dp)) { Text("Strefy i miejsca gatunku") }
        return@Column
    }
    for (section in garden.sectionsFromPhotos(species, photos)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Są zdjęcia ze strefy „${section.title}”. Rośnie tam?", Modifier.weight(1f), color = Muted)
            TextButton({ ui.act { ui.app.gardens.putSpeciesInSections(species.id, species.sectionIds + section.id) } }, enabled = !ui.busy) { Text("Tak, dodaj") }
        }
    }
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (garden.sections.isNotEmpty()) OutlinedButton({ choosing = true }) { Text("Dodaj do strefy") }
        // Those with square metres on the plan.
        val marked = sections.filter { it.places.isNotEmpty() }
        if (garden.areas.isNotEmpty()) Box {
            OutlinedButton({ if (marked.size > 1) pointing = true else ui.nav.placeSpecies(species.id, marked.singleOrNull()?.id) }) { Text("Wskaż miejsce na planie") }
            DropdownMenu(pointing, { pointing = false }, containerColor = Card) {
                for (one in marked) DropdownMenuItem({ Text(one.title) }, { pointing = false; ui.nav.placeSpecies(species.id, one.id) }, leadingIcon = { SectionDot(one) })
            }
        }
    }
    if (choosing) SpeciesSectionsSheet(snapshot, species) { choosing = false }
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
            Text("Nie widać jej na planie ani na liście, a zdjęcia i historia zostają.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plant != null) {
                    Button({ ui.act({ ui.say("Roślina wróciła na plan.") }) { ui.app.gardens.archivePlants(listOf(plant.id), false) } }, enabled = !ui.busy) { Text("Przywróć") }
                } else {
                    Button({ ui.act({ ui.say("Gatunek wrócił na listę.") }) { ui.app.gardens.archiveSpecies(species.id, false) } }, enabled = !ui.busy) {
                        Text(if (kept.isEmpty()) "Przywróć" else "Przywróć sam gatunek")
                    }
                    if (kept.isNotEmpty()) OutlinedButton(
                        { ui.act({ ui.say("Rośliny wróciły na plan.") }) { ui.app.gardens.archivePlants(kept.map { it.id }, false) } }, enabled = !ui.busy,
                    ) { Text("Przywróć z roślinami (${kept.size})") }
                }
            }
        }
    }
}

@Composable
private fun NoPhotos(ofPlant: Boolean) = Text(if (ofPlant) "Brak zdjęć tego egzemplarza" else "Brak zdjęć", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)

/** From one plant to the photos of its whole species, also those of no plant in particular. */
@Composable
private fun SpeciesPhotos(all: List<ShownPhoto>, subject: Subject) {
    val ui = LocalUi.current
    val count = all.count { it.photo.speciesId == subject.speciesId }
    if (count > 0) OutlinedButton({ ui.nav.open(Screen.Page(Subject(subject.speciesId), gallery = true)) }) { Text("Zdjęcia gatunku ($count)") }
}

/** An item as wide as the screen. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

/** The photos of a plant or species by year. A plant's gallery leads to that of its whole species. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyGridScope.gallery(all: List<ShownPhoto>, photos: List<ShownPhoto>, subject: Subject, camera: @Composable () -> Unit) {
    wide("whose") { Section(if (subject.plantId != null) "Zdjęcia tego egzemplarza" else "Zdjęcia całego gatunku") }
    wide("gallery actions") {
        val ui = LocalUi.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            camera()
            if (subject.plantId != null) SpeciesPhotos(all, subject)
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
    val archived = (if (plant != null) plant.archivedAt else species.archivedAt) != null
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
        DropdownMenu(open, { open = false }, containerColor = Card) {
            if (!archived) DropdownMenuItem({ Text("Pokaż na planie") }, { open = false; ui.nav.showOnPlan(Subject(species.id, plant?.id)) })
            if (plant != null) DropdownMenuItem({ Text("Zmień datę i notatki") }, { open = false; onEdit() })
            if (!archived) DropdownMenuItem({ Text("Przenieś do archiwum") }, { open = false; archiving = true })
            if (plant != null || archived) DropdownMenuItem({ Text(if (archived) "Usuń na zawsze" else "Usuń z planu") }, { open = false; deleting = true })
        }
    }
    if (deleting && plant != null) {
        val kept = (if (photos > 0) "Zdjęcia zostaną przy gatunku. " else "") + if (section != null) "Gatunek zostanie w strefie „${section.title}”. " else ""
        val instead = if (archived) "" else " Jeśli chcesz zachować historię, przenieś ją do archiwum."
        Confirm(if (archived) "Usunąć roślinę na zawsze?" else "Usunąć roślinę z planu?", kept + "Tego nie da się cofnąć." + instead, "Usuń", { deleting = false }) {
            ui.act { ui.app.gardens.deletePlant(plant.id) }
        }
    } else if (deleting) {
        Confirm("Usunąć gatunek na zawsze?", "Tego nie da się cofnąć.", "Usuń", { deleting = false }) { ui.act { ui.app.gardens.deleteSpecies(species.id) } }
    }
    if (archiving) {
        val what = if (plant != null) "Zniknie z planu i z listy." else if (planted > 0) "Z planu znikną wszystkie jej sztuki ($planted)." else "Zniknie z listy."
        Confirm("Przenieść do archiwum?", "$what Zdjęcia i historia zostaną, a z archiwum można ją przywrócić.", "Przenieś", { archiving = false }) {
            ui.act({ ui.say("Przeniesiono do archiwum.") }) {
                if (plant != null) ui.app.gardens.archivePlants(listOf(plant.id), true) else ui.app.gardens.archiveSpecies(species.id, true)
            }
        }
    }
}

@Composable
private fun EditPlant(plant: Plant, onClose: () -> Unit) {
    val ui = LocalUi.current
    var plantedOn by remember { mutableStateOf(plant.plantedOn) }
    var notes by remember { mutableStateOf(plant.notes.orEmpty()) }
    AlertDialog(
        onClose,
        title = { Text("Roślina") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DayButton(plantedOn, "Kiedy posadzona", clearable = true) { plantedOn = it }
                OutlinedTextField(notes, { notes = it.take(4000) }, label = { Text("Notatki") }, minLines = 3)
            }
        },
        confirmButton = {
            Button(
                {
                    ui.act(onClose) {
                        ui.app.gardens.updatePlant(plant.id, body("planted_on" to plantedOn, "notes" to notes.trim().ifEmpty { null }))
                    }
                },
                enabled = !ui.busy,
            ) { Text("Zapisz") }
        },
        dismissButton = { TextButton(onClose) { Text("Anuluj") } },
    )
}

/** What to say under a photo about the plant's age. */
fun Snapshot.ageOf(shown: ShownPhoto): String? = plants[shown.photo.plantId]?.let { ageAt(it.plantedOn, shown.photo.takenOn) }
