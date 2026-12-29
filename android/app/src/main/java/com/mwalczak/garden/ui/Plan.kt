package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ScreenRotationAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.BED_ICON
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.Finding
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.PlanShown
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sort
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Spot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.UNKNOWN_SPECIES
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.findable
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.line
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.marked
import com.mwalczak.garden.data.placeAround
import com.mwalczak.garden.data.plantsText
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.since
import com.mwalczak.garden.data.snap
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.speciesRows
import com.mwalczak.garden.data.spotsOf
import java.time.LocalDate
import java.util.UUID

/** A new plant looking for its place. `pointed`: how many of a species that grows there already got theirs one after another. */
private data class Placing(
    val species: Species, /** Plants made so far, when it grows in many places already. */ val pointed: List<String>? = null,
    /** Nobody has recognised it yet; `species` is only what to show meanwhile. */ val unknown: Boolean = false, val name: String? = null,
    /** The mark this one is another of, which stays as it is. */ val copied: Plant? = null, val details: MarkDetails = MarkDetails(),
)

private class ShownSection(val id: String)

private const val EDIT_PLAN = "Edytuj plan"

/** Marks are put every quarter of a metre, up to the edge. */
private const val FINE = 0.5

/** What is said about a mark before it is put on the plan; only of a copy there is more than the number of plants. */
private data class MarkDetails(val count: String = "", val variety: String = "", val plantedOn: LocalDate? = null)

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
    val camera = rememberSaveable(area.id, area.width, area.height, turned, saver = PlanCamera.saver(PlanView(area, turned))) { PlanCamera(PlanView(area, turned)) }
    // The ground can change without the camera moving.
    val current = remember(camera, area) { if (camera.view.area == area) camera else PlanCamera(PlanView(area, turned)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var pointed by remember { mutableStateOf<Subject?>(null) }
    /** The species whose places are gone through, and what was on screen before that, until it is there again. */
    var finding by rememberSaveable(stateSaver = FindingSaver) { mutableStateOf(null) }
    var returning by remember { mutableStateOf<PlanShown?>(null) }
    val spots = remember(snapshot.garden, finding?.species) { finding?.let { snapshot.garden.spotsOf(it.species) }.orEmpty() }
    val spot = finding?.let { spots.getOrNull(it.at.coerceAtMost(spots.lastIndex)) }
    var choosing by remember { mutableStateOf(false) }
    /** Something is being looked for on the plan. */
    var searching by remember { mutableStateOf(false) }
    /** A plant nobody has recognised is getting its temporary name, before its place. */
    var namingUnknown by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf<Placing?>(null) }
    var selectedBed by rememberSaveable { mutableStateOf<String?>(null) }
    /** The bed looking for its place, with its size in metres. */
    var placingBed by remember { mutableStateOf<Bed?>(null) }
    var bedWidth by remember { mutableDoubleStateOf(1.2) }
    var bedHeight by remember { mutableDoubleStateOf(2.0) }
    var selectedSection by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionsShown by remember { mutableStateOf(!ui.app.session.sectionsHidden) }
    var choosingSection by remember { mutableStateOf(false) }
    /** The section to have all of on screen, above its panel; a new one each time that is asked for. */
    var shownSection by remember { mutableStateOf<ShownSection?>(null) }
    /** The section whose name and number are being given or changed. */
    var naming by remember { mutableStateOf<GardenSection?>(null) }
    /** The section being marked with a finger, with its cells on each area so far, and whether the finger adds or takes out. */
    var marking by remember { mutableStateOf<String?>(null) }
    var marks by remember { mutableStateOf<Map<String, Set<CellPosition>>>(emptyMap()) }
    var adding by remember { mutableStateOf(true) }
    /** The finger marks, and hasn't marked anything yet. */
    var beginning by remember { mutableStateOf(false) }
    val marksBefore = remember { Steps<Map<String, Set<CellPosition>>>() }
    val saved = snapshot.garden.sections
    val sections = remember(saved, marking, marks, sectionsShown) {
        val id = marking
        if (id != null) marks.entries.fold(saved) { all, (on, cells) -> all.marked(id, on, cells) } else if (sectionsShown) saved else emptyList()
    }
    val beds = snapshot.beds.filter { it.areaId == area.id && it.id != placingBed?.id }
    /** Water and power, shown over everything else, which is then only the background. */
    var water by rememberSaveable { mutableStateOf(false) }
    var power by rememberSaveable { mutableStateOf(false) }
    // A mark can be copied while editing, and what was moved until then waits.
    val editing = ui.nav.editingPlan && !water && !power && placing == null
    /** Plants moved so far while editing, where they are now. */
    var moved by remember { mutableStateOf<Map<String, Plant>>(emptyMap()) }
    val movedBefore = remember { Steps<Map<String, Plant>>() }
    /** The plant whose moving began the editing, chosen again after it. */
    var movedAlone by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    /** The plant whose mark can be moved, copied, or taken off the plan, while it is chosen. */
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    /** The plant whose form is open. */
    var describing by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Plant?>(null) }
    /** Where it is now; what else is known of it may have changed since it was moved. */
    fun Plant.now() = moved[id]?.let { copy(x = it.x, y = it.y) } ?: this
    val plants = remember(snapshot.garden.plants, area.id, moved) { snapshot.garden.plants.filter { it.areaId == area.id }.map { it.now() } }
    SideEffect { current.alone = ui.nav.planAlone }
    DisposableEffect(Unit) { onDispose { ui.nav.editingPlan = false } }

    fun stop() {
        placing = null
        placingBed = null
        marking = null
        marks = emptyMap()
        marksBefore.clear()
        current.free = false
    }
    fun clear() {
        selected = null
        selectedBed = null
        selectedSection = null
        pointed = null
        finding = null
        returning = null
    }
    fun showUtilities(waterShown: Boolean, powerShown: Boolean) {
        water = waterShown
        power = powerShown
    }
    LaunchedEffect(ui.nav.pointed, ui.nav.plantToAdd, ui.nav.unknownToAdd, ui.nav.bedToPlace, ui.nav.speciesToPlace, ui.nav.pointedSection) {
        // Something else is looked for on the plan.
        if (ui.nav.pointed != null || ui.nav.plantToAdd || ui.nav.unknownToAdd || ui.nav.bedToPlace != null || ui.nav.speciesToPlace != null || ui.nav.pointedSection != null) showUtilities(false, false)
    }
    /** Goes through the places of a species, beginning on the area that is on screen. */
    fun find(species: String) {
        val before = finding?.before ?: current.shown(water, power)
        stop()
        clear()
        showUtilities(false, false)
        returning = null
        finding = Finding(species, snapshot.garden.spotsOf(species).indexOfFirst { it.area == area.id }.coerceAtLeast(0), before)
    }
    fun endFinding() {
        returning = finding?.before
        finding = null
    }
    LaunchedEffect(finding, current) {
        val to = spot ?: return@LaunchedEffect
        // It begins again once its area is on screen.
        if (to.area != area.id) areaId = to.area
        else if (to.plant != null) current.centreOn(to.plant.x, to.plant.y)
        else to.section?.let { current.show(it.cellsOn(area.id)) }
    }
    LaunchedEffect(returning, current) {
        val to = returning ?: return@LaunchedEffect
        if (to.area != area.id && areas.any { it.id == to.area }) areaId = to.area
        else if (to.area == area.id && to.turned != turned) turned = to.turned
        else {
            if (to.area == area.id) current.put(to)
            showUtilities(to.water, to.power)
            returning = null
        }
    }
    LaunchedEffect(ui.nav.pointed) {
        val subject = ui.nav.pointed ?: return@LaunchedEffect
        ui.nav.pointed = null
        if (subject.plantId == null) {
            find(subject.speciesId)
            return@LaunchedEffect
        }
        finding = null
        snapshot.plants[subject.plantId]?.let { areaId = it.areaId }
        selected = subject.plantId
        pointed = subject
    }
    LaunchedEffect(ui.nav.plantToAdd) {
        if (ui.nav.plantToAdd) choosing = true
        ui.nav.plantToAdd = false
    }
    LaunchedEffect(ui.nav.unknownToAdd) {
        if (ui.nav.unknownToAdd) namingUnknown = true
        ui.nav.unknownToAdd = false
    }
    LaunchedEffect(pointed, current) {
        val plant = snapshot.plants[pointed?.plantId]
        if (plant != null && plant.areaId == area.id) current.centreOn(plant.x, plant.y)
    }
    fun start(what: Placing) {
        placing = what
        pointed = null
        selected = null
        current.free = true
        current.centre().let { (x, y) ->
            current.centreOn(x.coerceIn(0.0, area.width.toDouble()), y.coerceIn(0.0, area.height.toDouble()))
        }
    }
    LaunchedEffect(ui.nav.pointedSection) {
        val section = saved.firstOrNull { it.id == ui.nav.pointedSection }
        ui.nav.pointedSection = null
        if (section == null) return@LaunchedEffect
        stop()
        clear()
        section.places.firstOrNull { it.cells.isNotEmpty() }?.let { areaId = it.areaId }
        sectionsShown = true
        selectedSection = section.id
        shownSection = ShownSection(section.id)
    }
    LaunchedEffect(shownSection, current) {
        saved.firstOrNull { it.id == shownSection?.id }?.let { current.show(it.cellsOn(area.id)) }
    }
    LaunchedEffect(selectedSection) {
        if (shownSection == null || selectedSection == shownSection?.id) return@LaunchedEffect
        shownSection = null
        current.rest()
    }
    /** Unlocks moving plants, for the one given or for any. */
    fun edit(plant: String? = null) {
        stop()
        clear()
        moved = emptyMap()
        movedBefore.clear()
        selected = plant
        movedAlone = plant
        ui.nav.editingPlan = true
    }
    fun lock() {
        ui.nav.editingPlan = false
        moved = emptyMap()
        movedBefore.clear()
        clear()
        selected = movedAlone
        movedAlone = null
    }
    /** `first`: a new change begins, not the next moment of a gesture. */
    fun move(plant: Plant, first: Boolean) {
        if (first) movedBefore.keep(moved, area.id)
        val (x, y) = snap(plant.x, plant.y, FINE, area)
        moved = if (snapshot.plants[plant.id]?.let { it.x == x && it.y == y } == true) moved - plant.id else moved + (plant.id to plant.copy(x = x, y = y))
        selected = plant.id
    }
    /** Looks for a place for another plant like this one, beginning beside it. */
    fun copy(plant: Plant, details: MarkDetails) {
        placing = Placing(snapshot.species[plant.speciesId] ?: return, copied = plant, details = details)
        current.free = true
        val beside = if (plant.x + 1 <= area.width) plant.x + 1 else plant.x - 1
        current.centreOn(beside.coerceIn(0.0, area.width.toDouble()), plant.y)
    }
    fun endCopying(of: String?) {
        stop()
        selected = of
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
        placing = Placing(species, pointed = emptyList())
        current.free = true
        current.show(section?.cellsOn(area.id).orEmpty(), aimed = true)
    }
    fun newSection() {
        naming = GardenSection(UUID.randomUUID().toString(), generateSequence(1) { it + 1 }.first { n -> saved.none { it.number == n } })
    }
    BackHandler(ui.nav.wholePlan) { ui.nav.wholePlan = false }
    BackHandler(finding != null) { endFinding() }
    BackHandler(placing != null || placingBed != null || marking != null || selected != null || selectedBed != null || selectedSection != null || pointed != null) { stop(); clear() }
    // At once to where it was shown from, and the plan is as before.
    BackHandler(ui.nav.before != null && !ui.nav.wholePlan && !editing && placing == null && placingBed == null && marking == null) {
        finding?.before?.let {
            areaId = it.area
            if (it.area == area.id && it.turned == turned) current.put(it)
            showUtilities(it.water, it.power)
        }
        stop()
        clear()
        ui.nav.backFromPlan()
    }
    BackHandler(changing != null && changing == selected && placing == null && !editing) { changing = null }
    BackHandler(placing?.copied != null) { endCopying(placing?.copied?.id) }
    // Another area can be turned to for a copy.
    LaunchedEffect(current) { if (placing?.copied != null) current.free = true }
    BackHandler(editing) { if (moved.isEmpty()) lock() else leaving = true }

    Column(modifier.fillMaxSize()) {
        if (areas.size > 1 && !ui.nav.wholePlan) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (a in areas) {
                    FilterChip(a.id == area.id, {
                        // A section can go on from one area to another.
                        val there = spots.indexOfFirst { it.area == a.id }
                        if (there >= 0) finding = finding?.copy(at = there)
                        else if (marking == null && !editing && placing?.copied == null) { stop(); clear() }
                        areaId = a.id
                    }, { Text("${a.name}, ${a.width} × ${a.height} m") })
                }
            }
        }
        val tools = @Composable { edits: String, onEdit: () -> Unit ->
            PlanTools(
                { searching = true }, { choosingSection = true }, edits, onEdit, { showUtilities(false, false); choosing = true }, { current.fit() }, { turned = !turned },
            )
        }
        if (water || power) {
            UtilitiesPlan(snapshot, area, current, sections, water, power, { areaId = it }, { showUtilities(false, false) }) { tools("Edytuj wodę i prąd", it) }
            return@Column
        }
        val browsing = !editing && placing == null && placingBed == null && marking == null
        // What was said before has its own way back, easily taken for that of the plan.
        LaunchedEffect(browsing) { if (!browsing) ui.snackbar.currentSnackbarData?.dismiss() }
        if (browsing) tools(EDIT_PLAN) { edit() }
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
            val place = placing
            val looked = finding?.species
            val alone = spot?.takeIf { it.plant == null }?.section
            /** The section whose panel is open. */
            val outlined = saved.firstOrNull { it.id == selectedSection }?.takeIf { browsing && looked == null && selected == null && selectedBed == null }
            val here = alone ?: outlined
            PlanCanvas(
                current, plants, snapshot.species, selected = if (looked != null) spot?.plant?.id else selected,
                highlighted = looked?.let { id -> plants.filter { it.speciesId == id }.mapTo(HashSet()) { it.id } },
                beds = beds, selectedBed = selectedBed, sections = if (here != null && sections.isEmpty()) listOf(here) else sections, selectedSection = marking ?: alone?.id ?: selectedSection,
                outlined = outlined != null, faint = remember(outlined, plants) { if (outlined == null) emptySet() else plants.filter { snapshot.garden.sectionOf(it)?.id != outlined.id }.mapTo(HashSet()) { it.id } },
                lifted = editing, grouped = browsing && looked == null,
                onMark = marking?.let { id ->
                    { cells, first ->
                        val had = marks[area.id] ?: saved.firstOrNull { it.id == id }?.cellsOn(area.id).orEmpty().toSet()
                        if (first) beginning = true
                        if (cells.isNotEmpty()) {
                            if (beginning) {
                                marksBefore.keep(marks, area.id)
                                adding = cells[0] !in had
                                beginning = false
                            }
                            marks = marks + (area.id to if (adding) had + cells else had - cells.toSet())
                        }
                    }
                },
                onDrag = if (editing) { plant, first -> move(plant, first) } else null,
                // Also where plants cover the section, and when sections aren't drawn.
                onHold = if (editing || looked != null || place != null || placingBed != null) null else { x, y ->
                    val section = saved.at(area.id, x, y)
                    if (section != null) {
                        selected = null
                        selectedBed = null
                        selectedSection = section.id
                    }
                    section != null
                },
            ) { plant, bed, section ->
                if (editing) selected = plant?.id
                else if (looked != null) spots.indexOfFirst { it.plant != null && it.plant.id == plant?.id }.let { if (it >= 0) finding = finding?.copy(at = it) }
                else if (place == null && placingBed == null) {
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
                    val size = markSize(current.scale)
                    mark(center, size, place.species, paint)
                    drawCircle(Clay, size / 2, center, style = Stroke(3.dp.toPx()))
                    val arm = 10.dp.toPx()
                    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
                        drawLine(Clay, center + Offset(dx * size / 2, dy * size / 2), center + Offset(dx * (size / 2 + arm), dy * (size / 2 + arm)), 3.dp.toPx())
                    }
                }
            }
            // While something is being changed, there are no tools above the plan.
            if (!browsing) Column(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                FilledTonalIconButton({ current.fit() }) { Icon(Icons.Rounded.FitScreen, "Pokaż całość") }
                if (marking != null) FilledTonalIconButton({ turned = !turned }) { Icon(Icons.Rounded.ScreenRotationAlt, "Obróć plan") }
            }
            SnackbarHost(ui.snackbar, Modifier.align(Alignment.BottomCenter))
        }
        val plant = snapshot.plants[selected]?.takeIf { it.archivedAt == null }
        val bed = snapshot.beds.firstOrNull { it.id == selectedBed && it.areaId == area.id }
        val section = saved.firstOrNull { it.id == selectedSection }
        val marked = saved.firstOrNull { it.id == marking }
        when {
            editing -> EditingPanel(plant?.let(snapshot::labelOf), moved.size, { plant?.let { copy(it.now(), MarkDetails(variety = it.variety.orEmpty())) } }, { describing = plant?.id }, {
                UndoButton(movedBefore.any(moved) && !ui.busy) { movedBefore.back(moved)?.let { (before, on) -> moved = before; areaId = on } }
            }, {
                AssistChip({ lock(); choosing = true }, { Text("Dodaj na plan") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)) })
                if (sectionsShown) {
                    AssistChip({ lock(); newSection() }, { Text("Nowa strefa") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)) })
                    if (saved.isNotEmpty()) Pick("Granice strefy", null, saved.map { it to it.title }, null, { SectionDot(it) }) { if (it != null) { lock(); mark(it) } }
                }
            }, ::lock) {
                val changed = moved.values.toList()
                ui.act({ lock(); ui.say("Zapisano: ${markCount(changed.size)}.") }) { ui.app.gardens.movePlants(changed) }
            }
            marked != null -> MarkingPanel(marked, sections.first { it.id == marked.id }.places.sumOf { it.cells.size }, {
                UndoButton(marksBefore.any(marks) && !ui.busy) { marksBefore.back(marks)?.let { (before, on) -> marks = before; areaId = on } }
            }, ::stop) {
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
            placing != null -> PlacingPanel(placing!!, { placing = placing?.copy(details = it) }, { last ->
                ui.act({ placing = placing?.let { it.copy(pointed = it.pointed?.minus(last)) } }) { ui.app.gardens.deletePlant(last) }
            }, { placing?.copied.let { if (it != null) endCopying(it.id) else stop() } }) { another ->
                val what = placing!!
                val (x, y) = current.centre()
                if (x !in 0.0..area.width.toDouble() || y !in 0.0..area.height.toDouble()) {
                    ui.say("To miejsce jest poza ogrodem.")
                    return@PlacingPanel
                }
                val (sx, sy) = snap(x, y, FINE, area)
                // How far it grows can be told in its form.
                val spread = what.copied?.spread ?: 1.0
                var id: String? = null
                val count = what.details.count.toIntOrNull()
                ui.act({
                    if (what.pointed != null) placing = what.copy(pointed = what.pointed + listOfNotNull(id), details = MarkDetails())
                    else if (another && what.copied != null) {
                        ui.say("Dodano kopię. Wskaż miejsce następnej.")
                        copy(what.copied.copy(x = sx, y = sy), what.details.copy(count = ""))
                    } else if (what.copied != null) { endCopying(id); ui.say("Dodano kopię.") } else { stop(); selected = id }
                }) {
                    if (what.copied != null) {
                        id = ui.app.gardens.copyPlant(what.copied, area.id, sx, sy, spread, what.details.variety.trim().ifEmpty { null }, what.details.plantedOn, count).id
                    } else if (what.unknown) {
                        id = ui.app.gardens.createUnknownPlant(area.id, what.name, sx, sy, spread, count).id
                    } else if (what.pointed != null) {
                        // It has been growing there for who knows how long.
                        id = ui.app.gardens.createPlant(area.id, what.species.id, sx, sy, spread, null, count).id
                    } else {
                        // A thing or a mushroom put on the plan today may have been there before.
                        id = ui.app.gardens.createPlant(area.id, what.species.id, sx, sy, spread, LocalDate.now().takeIf { what.species.sort.plant }, count).id
                    }
                }
            }
            plant != null && changing == plant.id -> MarkPanel(
                snapshot, plant, { changing = null }, { edit(plant.id) }, { copy(plant, MarkDetails(variety = plant.variety.orEmpty())) }, { describing = plant.id }, { removing = plant },
            )
            plant != null -> PlantPanel(snapshot, plant, photos, { selected = null; pointed = null }, { describing = plant.id }) { changing = plant.id }
            bed != null -> BedPanel(snapshot, bed, section, { selectedBed = null; selectedSection = null }, { selectedBed = null }) { place(bed) }
            section != null -> SectionPanel(snapshot, section, all, { selectedSection = null }, { naming = section }) { mark(section) }
            else -> finding?.let { now ->
                FindingPanel(snapshot, now.species, spots, spot, { finding = now.copy(at = it) }, ::endFinding)
            }
        }
    }
    // Over the plan, which stays as it is behind them.
    snapshot.plants[describing]?.let { plant -> snapshot.species[plant.speciesId]?.let { EditPlant(snapshot, plant, it) { describing = null } } }
    removing?.let { plant ->
        val sort = snapshot.species[plant.speciesId]?.sort ?: Sort.Plant
        Confirm("Usunąć ${sort.whom} z planu?", "Zniknie tylko ten znacznik, a zdjęcia zostaną. Przez 30 dni można ${sort.them} przywrócić z kosza.", "Usuń", { removing = null }) {
            ui.act({ ui.say(sort.inTrash) }) { ui.app.gardens.deletePlant(plant.id) }
        }
    }
    if (searching) FindSheet(snapshot, { searching = false }) { searching = false; find(it) }
    if (choosingSection) {
        SectionsSheet(snapshot, sectionsShown, { ui.app.session.sectionsHidden = !it; sectionsShown = it; if (!it) selectedSection = null }, water to power, { w, p -> stop(); clear(); showUtilities(w, p) }, { choosingSection = false }, { choosingSection = false; showUtilities(false, false); newSection() }) {
            choosingSection = false
            showUtilities(false, false)
            show(it)
            // Without a place on the plan, all of the plan.
            if (it.places.any { place -> place.cells.isNotEmpty() }) shownSection = ShownSection(it.id) else current.fit()
        }
    }
    naming?.let { section ->
        SectionSheet(snapshot, section, { naming = null }) { mark(section) }
    }
    if (namingUnknown) TemporaryNameSheet("", "Wskaż miejsce na planie", { namingUnknown = false }) { name ->
        namingUnknown = false
        start(Placing(Species("", name ?: UNKNOWN_SPECIES, "❓", PlantKind.Flower), unknown = true, name = name))
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }, onUnknown = { choosing = false; namingUnknown = true }) { choosing = false; start(Placing(it)) }
    if (leaving) Confirm("Porzucić zmiany?", "Zmienione znaczniki (${moved.size}) będą takie jak przedtem.", "Porzuć", { leaving = false }) { lock() }
}

private val FindingSaver = Saver<Finding?, String>(save = { json.encodeToString(it) }, restore = { json.decodeFromString<Finding?>(it) })

/** Which of the places of a species is shown, with arrows to the others. */
@Composable
private fun FindingPanel(snapshot: Snapshot, speciesId: String, spots: List<Spot>, spot: Spot?, onSpot: (Int) -> Unit, onClose: () -> Unit) = Panel {
    val ui = LocalUi.current
    val species = snapshot.species[speciesId]
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(spot?.plant?.let(snapshot::labelOf) ?: "${species?.emoji.orEmpty()} ${species?.name.orEmpty()}", style = MaterialTheme.typography.titleMedium)
            val put = snapshot.garden.sections.filter { it.id in species?.sectionIds.orEmpty() }
            val where = when {
                spot?.plant != null -> listOfNotNull(snapshot.area(spot.area)?.name, spot.section?.title).joinToString(" · ")
                spot?.section != null -> "Nie ma znacznika na planie. ${if (put.size > 1) "Strefy" else "Strefa"}: ${put.joinToString { it.title }}"
                put.isNotEmpty() -> "Nie ma znacznika na planie. Strefa bez zaznaczonego miejsca: ${put.joinToString { it.title }}"
                else -> "Nie ma znacznika na planie ani przypisanej strefy."
            }
            Text(where, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zakończ szukanie") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        val at = spots.indexOf(spot)
        if (at >= 0) Row(verticalAlignment = Alignment.CenterVertically) {
            // From the last one it goes to the first.
            IconButton({ onSpot((at - 1).mod(spots.size)) }, enabled = spots.size > 1) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzednie miejsce") }
            Text("${at + 1}/${spots.size}", Modifier.says("Miejsce ${at + 1} z ${spots.size}"), style = MaterialTheme.typography.titleMedium)
            IconButton({ onSpot((at + 1).mod(spots.size)) }, enabled = spots.size > 1) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następne miejsce") }
        }
        Button({ ui.nav.open(Screen.Page(Subject(speciesId, spot?.plant?.id))) }) { Text("Otwórz") }
    }
}

/** Chooses what to look for on the plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FindSheet(snapshot: Snapshot, onClose: () -> Unit, onPick: (String) -> Unit) {
    val nav = LocalUi.current.nav
    var search by remember { mutableStateOf("") }
    val rows = remember(snapshot, search) { snapshot.findable(search) }
    Sheet("Szukaj na planie", onClose, tall = true) {
        SearchField(search, { search = it }, hint = "Roślina, grzyb lub obiekt")
        LazyColumn(Modifier.weight(1f).imePadding()) {
            items(rows, { it.species.id }) { row -> SpeciesItem(row) { onPick(row.species.id) } }
            if (rows.isEmpty()) item { EmptyList("Nie ma takiej pozycji na liście.") }
            item { TextButton({ onClose(); nav.open(Screen.Search) }) { Text("Szukaj w całym ogrodzie") } }
        }
    }
}

/** The three things done most while looking at the plan; the rest is in the menu. `edits`: what editing changes, by the layer shown. */
@Composable
private fun PlanTools(onSearch: () -> Unit, onLayers: () -> Unit, edits: String, onEdit: () -> Unit, onAdd: () -> Unit, onFit: () -> Unit, onTurn: () -> Unit) = Surface(color = Card) {
    val nav = LocalUi.current.nav
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = BESIDE), verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Rounded.Search, "Szukaj", "Szukaj na planie", Modifier.weight(1f), onSearch)
        Tool(Icons.Rounded.Layers, "Warstwy", "Warstwy", Modifier.weight(1f), onLayers)
        Tool(Icons.Rounded.Edit, if (edits == EDIT_PLAN) edits else "Edytuj", edits, Modifier.weight(1f), onEdit)
        if (nav.wholePlan) IconButton({ nav.wholePlan = false }) { Icon(Icons.Rounded.FullscreenExit, "Zamknij pełny ekran") }
        Box {
            IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Więcej narzędzi planu") }
            DropdownMenu(open, { open = false }, containerColor = Card) {
                @Composable
                fun item(icon: ImageVector, text: String, onClick: () -> Unit) = DropdownMenuItem({ Text(text) }, { open = false; onClick() }, leadingIcon = { Icon(icon, null) })
                item(Icons.Rounded.Add, "Dodaj na plan", onAdd)
                item(Icons.Rounded.FitScreen, "Pokaż całość", onFit)
                item(Icons.Rounded.ScreenRotationAlt, "Obróć plan", onTurn)
                if (!nav.wholePlan) item(Icons.Rounded.Fullscreen, "Pełny ekran") { nav.wholePlan = true }
                item(Icons.Rounded.History, "Historia planu") { nav.open(Screen.PlanHistory) }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, what: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = what }.heightIn(min = 52.dp).padding(2.dp, NEAR),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(22.dp), tint = Green)
    Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
}

@Composable
fun Panel(content: @Composable () -> Unit) = BottomPanel {
    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) { content() }
}

/** How to move plants, what else can be done with the chosen one, and the buttons that end it. */
@Composable
private fun EditingPanel(chosen: String?, moved: Int, onCopy: () -> Unit, onDescribe: () -> Unit, undo: @Composable () -> Unit, /** What else can be changed on this layer, until something is moved. */ others: @Composable () -> Unit, onCancel: () -> Unit, onSave: () -> Unit) = Panel {
    val ui = LocalUi.current
    Text("Przeciągnij znacznik jednym palcem. Aby przesunąć plan, użyj dwóch palców.")
    if (chosen != null) {
        Text(chosen, style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            OutlinedButton(onCopy, enabled = !ui.busy) { Text("Duplikuj") }
            OutlinedButton(onDescribe, enabled = !ui.busy) { Text("Edytuj dane") }
        }
    } else if (moved == 0) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) { others() }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Button(onSave, enabled = moved > 0 && !ui.busy) { Text("Zapisz") }
        undo()
        TextButton(onCancel) { Text("Anuluj") }
        if (moved > 0) Text("Zmieniono: ${markCount(moved)}", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What can be done with a mark on the plan. */
@Composable
private fun MarkPanel(snapshot: Snapshot, plant: Plant, onClose: () -> Unit, onMove: () -> Unit, onCopy: () -> Unit, onDescribe: () -> Unit, onRemove: () -> Unit) = Panel {
    val ui = LocalUi.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Edytuj znacznik", style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(snapshot.labelOf(plant), snapshot.garden.sectionOf(plant)?.title).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zakończ edycję znacznika") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        Button(onMove, enabled = !ui.busy) { Icon(Icons.Rounded.OpenWith, null, Modifier.size(20.dp)); Text("Przesuń", Modifier.padding(start = 8.dp)) }
        Button(onCopy, enabled = !ui.busy) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(20.dp)); Text("Duplikuj", Modifier.padding(start = 8.dp)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        OutlinedButton(onDescribe, enabled = !ui.busy) { Text("Edytuj dane") }
        TextButton(onRemove, enabled = !ui.busy) { Text("Usuń z planu", color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun PlacingPanel(placing: Placing, onDetails: (MarkDetails) -> Unit, onUndo: (String) -> Unit, onCancel: () -> Unit, /** `Boolean`: and then another one. */ onPlace: (Boolean) -> Unit) = Panel {
    val ui = LocalUi.current
    val name = "${placing.species.emoji} ${placing.species.name}"
    Text(
        if (placing.copied != null) "Kopia: $name. Przesuń plan tak, żeby trafiła na nowe miejsce."
        else if (placing.pointed.isNullOrEmpty()) "Przesuń plan tak, żeby $name trafiło na swoje miejsce."
        else "$name: wskazane miejsca: ${placing.pointed.size}. Przesuń plan na następne albo dotknij „Gotowe”.",
    )
    val (sort, details, copy) = Triple(placing.species.sort, placing.details, placing.copied != null)
    var telling by remember { mutableStateOf(false) }
    val title = if (copy) "Dane kopii" else groupCount(sort)
    val told = listOfNotNull(details.variety.trim().ifEmpty { null }, placing.species.since(details.plantedOn), details.count.ifEmpty { null }?.let { if (copy) "${sort.ofMany}: $it" else it })
    ChoiceField(title, told.joinToString(" · ").ifEmpty { "Nie podano" }, Icons.Rounded.Edit) { telling = true }
    if (telling) DetailsSheet(title, sort, details, copy, { telling = false }) { telling = false; onDetails(it) }
    if (copy) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ onPlace(false) }, enabled = !ui.busy) { Text("Zapisz") }
        OutlinedButton({ onPlace(true) }, enabled = !ui.busy) { Text("Zapisz i dodaj kolejną") }
        TextButton(onCancel) { Text("Anuluj") }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ onPlace(false) }, enabled = !ui.busy) { Text(if (placing.pointed != null || placing.unknown) placing.species.sort.isHere else placing.species.sort.putHere) }
        if (placing.pointed != null) UndoButton(placing.pointed.isNotEmpty() && !ui.busy) { onUndo(placing.pointed.last()) }
        TextButton(onCancel) { Text(if (placing.pointed.isNullOrEmpty()) "Anuluj" else "Gotowe") }
    }
}

/** What is said about a mark; nothing is saved yet. */
@Composable
private fun DetailsSheet(title: String, sort: Sort, details: MarkDetails, copy: Boolean, onClose: () -> Unit, onDone: (MarkDetails) -> Unit) {
    var now by remember { mutableStateOf(details) }
    EditSheet(title, now, onClose, Saving(isCount(now.count), "Gotowe") { onDone(now) }, "Kopia nie dostaje zdjęć, notatek ani historii pierwszej rośliny.".takeIf { copy }) {
        if (copy) {
            if (sort.plant) TextField(now.variety, { now = now.copy(variety = it) }, "Odmiana (opcjonalnie)", 100, "np. Szampion")
            Labelled(if (sort.plant) "Data posadzenia" else "Od kiedy") { DayButton(now.plantedOn, "Ustaw datę", clearable = true) { now = now.copy(plantedOn = it) } }
        }
        GroupCountField(now.count, sort) { now = now.copy(count = it) }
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
        if (section != null) TextButton(onSection) { Text(section.title, maxLines = shortText, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun PlantPanel(snapshot: Snapshot, plant: Plant, photos: List<ShownPhoto>, onClose: () -> Unit, onDescribe: () -> Unit, onEdit: () -> Unit) = Panel {
    val ui = LocalUi.current
    if (plant.toIdentify) {
        var naming by rememberSaveable(plant.id) { mutableStateOf(false) }
        WaitingPanel(snapshot, plant, photos, onClose, { TextButton(onDescribe) { Text("Edytuj dane") }; TextButton(onEdit) { Text("Edytuj znacznik") } }) { naming = true }
        if (naming) NameSheet(snapshot, plant, { naming = false }) { ui.nav.showOnPlan(Subject(it.speciesId, it.id)) }
        return@Panel
    }
    val subject = Subject(plant.speciesId, plant.id)
    val species = snapshot.species[plant.speciesId]
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SpeciesMark(species, photos.lastOrNull { it.photo.isOf(subject) }, 60.dp)
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(species?.name, plant.variety).joinToString(" "), style = MaterialTheme.typography.titleMedium)
            val facts = listOfNotNull(species?.since(plant.plantedOn), plant.plantCount?.let { "${species?.sort?.ofMany ?: "sztuk"} w tej grupie: $it" }, snapshot.garden.sectionOf(plant)?.title)
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
    }
    val section = snapshot.garden.sectionOf(plant)
    if (section != null && species != null) {
        val marks = snapshot.garden.plants.count { it.speciesId == plant.speciesId && snapshot.garden.sectionOf(it) == section }
        val numbers = listOfNotNull(manyMarks(marks), species.plantsText(section))
        if (numbers.isNotEmpty()) Text("${species.name} w tej strefie: ${numbers.joinToString()}", style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Button({ ui.nav.open(Screen.Page(subject)) }) { Text("Otwórz") }
        OutlinedButton(onDescribe) { Text("Edytuj dane") }
        OutlinedButton(onEdit) { Text("Edytuj znacznik") }
        IconButton({ ui.nav.open(Screen.Page(subject, gallery = true)) }) { Icon(Icons.Rounded.PhotoLibrary, "Galeria") }
        IconButton({ ui.nav.open(Screen.Camera(subject)) }) { Icon(Icons.Rounded.PhotoCamera, "Zrób zdjęcie") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeciesPicker(
    snapshot: Snapshot, onClose: () -> Unit, /** Offers a plant nobody has recognised. */ onUnknown: (() -> Unit)? = null, title: String = "Co dodajesz na plan?", onPick: (Species) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val rows = remember(snapshot, search) { speciesRows(snapshot, emptyList(), null, search).filter { it.species.name != UNKNOWN_SPECIES } }
    Sheet(title, onClose, tall = true) {
        SearchField(search, { search = it })
        if (onUnknown != null) OutlinedButton(onUnknown, Modifier.fillMaxWidth()) { Text("❓ Nie wiem, co to za roślina") }
        LazyColumn(Modifier.weight(1f).imePadding()) {
            items(rows, { it.species.id }) { row -> SpeciesItem(row) { onPick(row.species) } }
            if (rows.none { it.species.name.equals(search.trim(), ignoreCase = true) }) {
                item { OutlinedButton({ adding = true }) { Text(if (search.isBlank()) "Nowa pozycja na liście" else "Dodaj „${search.trim()}”") } }
            }
        }
    }
    if (adding) NewSpeciesSheet(snapshot, search.trim(), { adding = false }, onPick)
}
