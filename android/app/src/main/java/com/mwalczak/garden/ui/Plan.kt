package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ScreenRotationAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.BED_ICON
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.line
import com.mwalczak.garden.data.marked
import com.mwalczak.garden.data.placeAround
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.snap
import com.mwalczak.garden.data.speciesRows
import java.time.LocalDate
import java.util.UUID

/** A plant looking for its place: new, or already on the plan. `pointed`: how many of a species that grows there already got theirs one after another. */
private data class Placing(val species: Species, val plant: Plant?, val pointed: Int? = null)

private val SPREADS = listOf(0.5 to "0,5 m", 1.0 to "1 m", 2.0 to "2 m", 3.0 to "3 m")

/**
 * The plan for a phone: upright, moved with a finger. To put a plant somewhere, the plan slides under a mark in the
 * middle of the screen, like in taxi apps, so a finger never covers the spot.
 */
@Composable
fun PlanTab(snapshot: Snapshot, photos: List<ShownPhoto>, all: List<ShownPhoto>, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val areas = snapshot.garden.areas
    if (areas.isEmpty()) {
        Empty("Ten ogród nie ma jeszcze żadnej części. Dodaj ją w przeglądarce, w ustawieniach ogrodu.", modifier)
        return
    }
    var areaId by rememberSaveable { mutableStateOf(areas[0].id) }
    val area = areas.firstOrNull { it.id == areaId } ?: areas[0]
    var turned by rememberSaveable(area.id) { mutableStateOf(area.width > area.height) }
    val camera = remember(area.id, area.width, area.height, turned) { PlanCamera(PlanView(area, turned)) }
    // The ground can change without the camera moving.
    val current = remember(camera, area) { if (camera.view.area == area) camera else PlanCamera(PlanView(area, turned)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var pointed by remember { mutableStateOf<Subject?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf<Placing?>(null) }
    var spread by remember { mutableDoubleStateOf(1.0) }
    var selectedBed by rememberSaveable { mutableStateOf<String?>(null) }
    /** The bed looking for its place, with its size in metres. */
    var placingBed by remember { mutableStateOf<Bed?>(null) }
    var bedWidth by remember { mutableDoubleStateOf(1.2) }
    var bedHeight by remember { mutableDoubleStateOf(2.0) }
    var selectedSection by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionsShown by remember { mutableStateOf(!ui.app.session.sectionsHidden) }
    var choosingSection by remember { mutableStateOf(false) }
    /** The section whose name and number are being given or changed. */
    var naming by remember { mutableStateOf<GardenSection?>(null) }
    /** The section being marked with a finger, with its cells on each area so far, and whether the finger adds or takes out. */
    var marking by remember { mutableStateOf<String?>(null) }
    var marks by remember { mutableStateOf<Map<String, Set<CellPosition>>>(emptyMap()) }
    var adding by remember { mutableStateOf(true) }
    val saved = snapshot.garden.sections
    val sections = remember(saved, marking, marks, sectionsShown) {
        val id = marking
        if (id != null) marks.entries.fold(saved) { all, (on, cells) -> all.marked(id, on, cells) } else if (sectionsShown) saved else emptyList()
    }
    val beds = snapshot.beds.filter { it.areaId == area.id && it.id != placingBed?.id }
    val plants = remember(snapshot.garden.plants, area.id) { snapshot.garden.plants.filter { it.areaId == area.id } }

    LaunchedEffect(ui.nav.pointed) {
        val subject = ui.nav.pointed ?: return@LaunchedEffect
        ui.nav.pointed = null
        val plant = snapshot.plants[subject.plantId] ?: snapshot.garden.plants.firstOrNull { it.speciesId == subject.speciesId }
        if (plant != null) areaId = plant.areaId
        selected = subject.plantId
        pointed = subject
    }
    LaunchedEffect(pointed, current) {
        val plant = snapshot.plants[pointed?.plantId]
        if (plant != null && plant.areaId == area.id) current.centreOn(plant.x, plant.y)
    }
    fun stop() {
        placing = null
        placingBed = null
        marking = null
        marks = emptyMap()
        current.free = false
    }
    fun start(what: Placing) {
        placing = what
        pointed = null
        selected = null
        current.free = true
        what.plant?.let { current.centreOn(it.x, it.y) } ?: current.centre().let { (x, y) ->
            current.centreOn(x.coerceIn(0.0, area.width.toDouble()), y.coerceIn(0.0, area.height.toDouble()))
        }
    }
    fun clear() {
        selected = null
        selectedBed = null
        selectedSection = null
        pointed = null
    }
    fun mark(section: GardenSection) {
        stop()
        clear()
        marking = section.id
        // On an area where there is some of it already.
        if (section.places.isNotEmpty() && section.cellsOn(area.id).isEmpty()) areaId = section.places[0].areaId
    }
    fun show(section: GardenSection) {
        stop()
        clear()
        ui.app.session.sectionsHidden = false
        sectionsShown = true
        selectedSection = section.id
        if (section.places.isNotEmpty() && section.cellsOn(area.id).isEmpty()) areaId = section.places[0].areaId
    }
    fun place(bed: Bed) {
        stop()
        placingBed = bed
        selected = null
        selectedBed = null
        pointed = null
        current.free = true
        bed.place?.let {
            bedWidth = it.width
            bedHeight = it.height
            current.centreOn(it.x + it.width / 2, it.y + it.height / 2)
        }
    }
    LaunchedEffect(ui.nav.bedToPlace, current) {
        val bed = snapshot.beds.firstOrNull { it.id == ui.nav.bedToPlace } ?: return@LaunchedEffect
        // It begins again once its area is on screen.
        if (bed.areaId != area.id && areas.any { it.id == bed.areaId }) {
            areaId = bed.areaId
            return@LaunchedEffect
        }
        ui.nav.bedToPlace = null
        place(bed)
    }
    LaunchedEffect(ui.nav.speciesToPlace, current) {
        val (id, sectionId) = ui.nav.speciesToPlace ?: return@LaunchedEffect
        val section = saved.firstOrNull { it.id == sectionId }
        // It begins again once an area with the section is on screen.
        val there = section?.places?.map { it.areaId }.orEmpty()
        if (there.isNotEmpty() && area.id !in there && areas.any { it.id == there[0] }) {
            areaId = there[0]
            return@LaunchedEffect
        }
        ui.nav.speciesToPlace = null
        val species = snapshot.species[id] ?: return@LaunchedEffect
        if (section != null) show(section) else { stop(); clear() }
        spread = 1.0
        placing = Placing(species, null, pointed = 0)
        current.free = true
        current.show(section?.cellsOn(area.id).orEmpty())
    }
    BackHandler(placing != null || placingBed != null || marking != null || selected != null || selectedBed != null || selectedSection != null || pointed != null) { stop(); clear() }

    Column(modifier.fillMaxSize()) {
        if (areas.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (a in areas) {
                    FilterChip(a.id == area.id, {
                        // A section can go on from one area to another.
                        if (marking == null) { stop(); clear() }
                        areaId = a.id
                    }, { Text("${a.name}, ${a.width} × ${a.height} m") })
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
            val place = placing
            val shown = if (place?.plant == null) plants else plants.filter { it.id != place.plant.id }
            val species = pointed?.takeIf { it.plantId == null }
            PlanCanvas(
                current, shown, snapshot.species, selected = selected,
                highlighted = species?.let { s -> plants.filter { it.speciesId == s.speciesId }.mapTo(HashSet()) { it.id } },
                beds = beds, selectedBed = selectedBed, sections = sections, selectedSection = marking ?: selectedSection,
                onMark = marking?.let { id ->
                    { cells, first ->
                        val had = marks[area.id] ?: saved.firstOrNull { it.id == id }?.cellsOn(area.id).orEmpty().toSet()
                        if (first && cells.isNotEmpty()) adding = cells[0] !in had
                        marks = marks + (area.id to if (adding) had + cells else had - cells.toSet())
                    }
                },
            ) { plant, bed, section ->
                if (place == null && placingBed == null) {
                    selected = plant?.id
                    selectedBed = bed?.id
                    selectedSection = section?.id
                }
            }
            if (placingBed != null) Canvas(Modifier.fillMaxSize()) {
                val (w, h) = if (current.view.turned) bedHeight to bedWidth else bedWidth to bedHeight
                val size = Size((w * current.scale).toFloat(), (h * current.scale).toFloat())
                bedAt(center - Offset(size.width / 2, size.height / 2), size, Clay)
            }
            if (place != null) {
                val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER } }
                Canvas(Modifier.fillMaxSize()) {
                    val size = (spread * current.scale).toFloat()
                    mark(center, size, place.species, paint)
                    drawCircle(Clay, size / 2, center, style = Stroke(3.dp.toPx()))
                    val arm = 10.dp.toPx()
                    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
                        drawLine(Clay, center + Offset(dx * size / 2, dy * size / 2), center + Offset(dx * (size / 2 + arm), dy * (size / 2 + arm)), 3.dp.toPx())
                    }
                }
            }
            Column(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                FilledTonalIconButton({ current.fit() }) { Icon(Icons.Rounded.FitScreen, "Pokaż całość") }
                if (place == null && placingBed == null) {
                    FilledTonalIconButton({ turned = !turned }) { Icon(Icons.Rounded.ScreenRotationAlt, "Obróć plan") }
                    if (marking == null) FilledTonalIconButton({ choosingSection = true }) { Icon(Icons.Rounded.Layers, "Strefy") }
                    if (marking == null) FilledTonalIconButton({ choosing = true }) { Icon(Icons.Rounded.Add, "Posadź roślinę") }
                }
            }
        }
        val plant = snapshot.plants[selected]?.takeIf { it.archivedAt == null }
        val bed = snapshot.beds.firstOrNull { it.id == selectedBed && it.areaId == area.id }
        val section = saved.firstOrNull { it.id == selectedSection }
        val marked = saved.firstOrNull { it.id == marking }
        when {
            marked != null -> MarkingPanel(marked, sections.first { it.id == marked.id }.places.sumOf { it.cells.size }, ::stop) {
                val cells = marks
                ui.act({ show(marked.copy(places = sections.first { it.id == marked.id }.places)) }) { ui.app.gardens.markSection(marked.id, cells) }
            }
            placingBed != null -> BedPlacingPanel(placingBed!!, bedWidth to bedHeight, { (w, h) -> bedWidth = w; bedHeight = h }, ::stop) {
                val what = placingBed!!
                val (x, y) = current.centre()
                if (x !in 0.0..area.width.toDouble() || y !in 0.0..area.height.toDouble()) {
                    ui.say("To miejsce jest poza ogrodem.")
                    return@BedPlacingPanel
                }
                ui.act({ stop(); selectedBed = what.id }) {
                    ui.app.gardens.saveBed(what.copy(areaId = area.id, place = placeAround(x, y, bedWidth, bedHeight, area)), new = false)
                }
            }
            placing != null -> PlacingPanel(placing!!, spread, { spread = it }, ::stop) {
                val what = placing!!
                val (x, y) = current.centre()
                if (x !in 0.0..area.width.toDouble() || y !in 0.0..area.height.toDouble()) {
                    ui.say("To miejsce jest poza ogrodem.")
                    return@PlacingPanel
                }
                val (sx, sy) = snap(x, y, spread, area)
                var id = what.plant?.id
                ui.act({ if (what.pointed != null) placing = what.copy(pointed = what.pointed + 1) else { stop(); selected = id } }) {
                    if (what.pointed != null) {
                        // It has been growing there for who knows how long.
                        ui.app.gardens.createPlant(area.id, what.species.id, sx, sy, spread, null)
                    } else if (what.plant == null) {
                        id = ui.app.gardens.createPlant(area.id, what.species.id, sx, sy, spread, LocalDate.now()).id
                    } else {
                        ui.app.gardens.updatePlant(what.plant.id, body("x" to sx, "y" to sy, "spread" to spread))
                    }
                }
            }
            plant != null -> PlantPanel(snapshot, plant, photos, { selected = null; pointed = null }) {
                val species = snapshot.species[plant.speciesId] ?: return@PlantPanel
                spread = plant.spread
                start(Placing(species, plant))
            }
            bed != null -> BedPanel(snapshot, bed, section, { selectedBed = null; selectedSection = null }, { selectedBed = null }) { place(bed) }
            section != null -> SectionPanel(snapshot, section, all, { selectedSection = null }, { naming = section }) { mark(section) }
            else -> pointed?.let { subject ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val s = snapshot.species[subject.speciesId]
                        Text("Zaznaczone: ${s?.emoji} ${s?.name}", Modifier.weight(1f))
                        TextButton({ pointed = null }) { Text("Wyczyść") }
                    }
                }
            }
        }
    }
    if (choosingSection) {
        val new = { choosingSection = false; naming = GardenSection(UUID.randomUUID().toString(), generateSequence(1) { it + 1 }.first { n -> saved.none { it.number == n } }) }
        SectionsSheet(snapshot, sectionsShown, { ui.app.session.sectionsHidden = !it; sectionsShown = it; if (!it) selectedSection = null }, { choosingSection = false }, new) {
            choosingSection = false
            show(it)
            // It may be off the screen.
            current.fit()
        }
    }
    naming?.let { section ->
        SectionSheet(snapshot, section, { naming = null }) { mark(section) }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }) { choosing = false; spread = 1.0; start(Placing(it, null)) }
}

@Composable
fun Panel(content: @Composable () -> Unit) = Surface(color = Card, shadowElevation = 8.dp) {
    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun PlacingPanel(placing: Placing, spread: Double, onSpread: (Double) -> Unit, onCancel: () -> Unit, onPlace: () -> Unit) = Panel {
    val ui = LocalUi.current
    val name = "${placing.species.emoji} ${placing.species.name}"
    Text(
        if ((placing.pointed ?: 0) == 0) "Przesuń plan tak, żeby $name trafiło na swoje miejsce."
        else "$name: wskazane miejsca: ${placing.pointed}. Przesuń plan na następne albo dotknij „Gotowe”.",
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        val sizes = if (SPREADS.any { it.first == spread }) SPREADS else SPREADS + (spread to "${spread.toString().replace('.', ',')} m")
        for ((metres, label) in sizes) FilterChip(spread == metres, { onSpread(metres) }, { Text(label) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onPlace, enabled = !ui.busy) { Text(if (placing.pointed != null) "Rośnie tutaj" else if (placing.plant == null) "Posadź tutaj" else "Przenieś tutaj") }
        TextButton(onCancel) { Text(if ((placing.pointed ?: 0) > 0) "Gotowe" else "Anuluj") }
    }
}

/** Where a bed goes, and how large it is. */
@Composable
private fun BedPlacingPanel(bed: Bed, size: Pair<Double, Double>, onSize: (Pair<Double, Double>) -> Unit, onCancel: () -> Unit, onPlace: () -> Unit) = Panel {
    val ui = LocalUi.current
    var width by remember { mutableStateOf(decimal(size.first.toFloat())) }
    var height by remember { mutableStateOf(decimal(size.second.toFloat())) }
    fun metres(text: String) = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.2..200.0 }
    Text("Przesuń plan tak, żeby ramka trafiła na: ${bed.name}.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val numbers = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        OutlinedTextField(
            width, { width = it.take(6); metres(it)?.let { w -> onSize(w to size.second) } }, Modifier.weight(1f), label = { Text("Szerokość, m") }, singleLine = true,
            isError = metres(width) == null, keyboardOptions = numbers,
        )
        OutlinedTextField(
            height, { height = it.take(6); metres(it)?.let { h -> onSize(size.first to h) } }, Modifier.weight(1f), label = { Text("Długość, m") }, singleLine = true,
            isError = metres(height) == null, keyboardOptions = numbers,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onPlace, enabled = !ui.busy && metres(width) != null && metres(height) != null) { Text("Zaznacz tutaj") }
        TextButton(onCancel) { Text("Anuluj") }
    }
}

@Composable
private fun BedPanel(snapshot: Snapshot, bed: Bed, section: GardenSection?, onClose: () -> Unit, onSection: () -> Unit, onMove: () -> Unit) = Panel {
    val ui = LocalUi.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$BED_ICON ${bed.name}", style = MaterialTheme.typography.titleMedium)
            val latest = bed.crops.firstOrNull { !it.isPlanned(LocalDate.now()) }?.year
            Text(if (latest == null) "Nic jeszcze nie zapisano." else "$latest: ${snapshot.line(bed.crops.filter { it.year == latest })}", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ ui.nav.open(Screen.BedHistory(bed.id)) }) { Text("Historia upraw") }
        OutlinedButton(onMove) { Text("Przesuń") }
        if (section != null) TextButton(onSection) { Text(section.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun PlantPanel(snapshot: Snapshot, plant: Plant, photos: List<ShownPhoto>, onClose: () -> Unit, onMove: () -> Unit) = Panel {
    val ui = LocalUi.current
    val subject = Subject(plant.speciesId, plant.id)
    val species = snapshot.species[plant.speciesId]
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SpeciesMark(species, photos.lastOrNull { it.photo.isOf(subject) }, 60.dp)
        Column(Modifier.weight(1f)) {
            Text(species?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(plant.plantedOn?.let { "Posadzone ${it.full()}" } ?: "Data posadzenia nieznana", snapshot.garden.sectionOf(plant)?.title).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button({ ui.nav.open(Screen.Page(subject)) }) { Text("Otwórz") }
        OutlinedButton(onMove) { Text("Przesuń") }
        IconButton({ ui.nav.open(Screen.Page(subject, gallery = true)) }) { Icon(Icons.Rounded.PhotoLibrary, "Galeria") }
        IconButton({ ui.nav.open(Screen.Camera(subject)) }) { Icon(Icons.Rounded.PhotoCamera, "Zrób zdjęcie") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeciesPicker(snapshot: Snapshot, onClose: () -> Unit, onPick: (Species) -> Unit) {
    var search by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val rows = remember(snapshot, search) { speciesRows(snapshot, emptyList(), null, search) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Co sadzisz?", style = MaterialTheme.typography.titleLarge)
            SearchField(search, { search = it })
            LazyColumn(Modifier.weight(1f).imePadding()) {
                items(rows, { it.species.id }) { row -> SpeciesItem(row) { onPick(row.species) } }
                if (rows.none { it.species.name.equals(search.trim(), ignoreCase = true) }) {
                    item { OutlinedButton({ adding = true }) { Text(if (search.isBlank()) "Nowa roślina na liście" else "Dodaj „${search.trim()}”") } }
                }
            }
        }
    }
    if (adding) NewSpeciesDialog(search.trim(), { adding = false }, onPick)
}
