package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.UNKNOWN_SPECIES
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.nextToIdentify
import com.mwalczak.garden.data.numbered
import com.mwalczak.garden.data.sameName
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.toIdentify

/** Plants nobody has recognised yet, on a list and on the plan, with the same numbers. */
@Composable
fun ToIdentifyScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    val plants = remember(snapshot) { snapshot.toIdentify }
    var onPlan by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    Scaffold(
        containerColor = Paper,
        // On the plan it stands above the panel, whose buttons are needed at once.
        snackbarHost = { if (!onPlan || plants.isEmpty()) SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Do identyfikacji", ui.nav::back) { if (snapshot.garden.areas.isNotEmpty()) BarAction("Dodaj nieznaną roślinę", ui.nav::addUnknown) } },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            if (plants.isEmpty()) {
                Empty("Nic nie czeka na rozpoznanie.")
                return@Column
            }
            Column(Modifier.padding(16.dp, 0.dp, 16.dp, BESIDE), Arrangement.spacedBy(BESIDE)) {
                ViewSwitch(listOf("Lista", "Plan"), if (onPlan) 1 else 0, Modifier.fillMaxWidth()) { onPlan = it == 1 }
                Text("Zostało: ${count(plants.size, "okaz", "okazy", "okazów")}", color = Muted)
            }
            if (onPlan) WaitingOnPlan(snapshot, plants, photos, plants.firstOrNull { it.id == chosen }, { chosen = it?.id }) { naming = it.id }
            else LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
                for ((section, there) in plants.groupBy { snapshot.garden.sectionOf(it) }) {
                    item("section ${section?.id}") { Section("${section?.title ?: "Poza strefami"} (${there.size})") }
                    items(there, { it.id }) { plant ->
                        WaitingRow(snapshot, plant, photos, plant.id == chosen, { chosen = plant.id; onPlan = true }) { chosen = plant.id; naming = plant.id }
                    }
                }
            }
        }
    }
    plants.firstOrNull { it.id == naming }?.let { plant ->
        NameSheet(snapshot, plant, { naming = null }) { next ->
            chosen = next.id
            onPlan = true
        }
    }
}

@Composable
private fun WaitingRow(snapshot: Snapshot, plant: Plant, photos: List<ShownPhoto>, chosen: Boolean, onShow: () -> Unit, onName: () -> Unit) {
    val ui = LocalUi.current
    val subject = Subject(plant.speciesId, plant.id)
    val name = snapshot.numbered(plant)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (chosen) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClickLabel = "Otwórz") { ui.nav.open(Screen.Page(subject)) }.padding(vertical = NEAR),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        SpeciesMark(snapshot.species[plant.speciesId], photos.lastOrNull { it.photo.isOf(subject) }, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            snapshot.guessOf(plant)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
            OutlinedButton(onName, enabled = !ui.busy) { Text("Nadaj nazwę") }
        }
        IconButton(onShow) { Icon(Icons.Rounded.Map, "Pokaż na planie: $name", tint = Green) }
    }
}

/** What it is called or taken for until somebody recognises it. */
private fun Snapshot.guessOf(plant: Plant): String? = plant.temporaryName ?: species[plant.speciesId]?.name?.takeIf { it != UNKNOWN_SPECIES }

/** The plan with only those that wait bright and numbered; touching one says what it is and lets it be named. */
@Composable
private fun WaitingOnPlan(snapshot: Snapshot, plants: List<Plant>, photos: List<ShownPhoto>, chosen: Plant?, onChoose: (Plant?) -> Unit, onName: (Plant) -> Unit) = Column(Modifier.fillMaxSize()) {
    val garden = snapshot.garden
    val areas = garden.areas.filter { a -> a.id == chosen?.areaId || plants.any { it.areaId == a.id } }
    var areaId by rememberSaveable { mutableStateOf(chosen?.areaId) }
    LaunchedEffect(chosen?.id) { chosen?.let { areaId = it.areaId } }
    val area = areas.firstOrNull { it.id == areaId } ?: areas.first()
    if (areas.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(BESIDE)) {
        for (a in areas) FilterChip(a.id == area.id, { areaId = a.id; if (chosen?.areaId != a.id) onChoose(null) }, { Text("${a.name} (${plants.count { it.areaId == a.id }})") })
    }
    val camera = remember(area) { PlanCamera(PlanView(area, area.width > area.height)) }
    LaunchedEffect(camera, chosen?.id) { chosen?.takeIf { it.areaId == area.id }?.let { camera.centreOn(it.x, it.y) } }
    Box(Modifier.weight(1f)) {
        PlanCanvas(
            camera, garden.plants.filter { it.areaId == area.id }, snapshot.species, selected = chosen?.id,
            highlighted = remember(plants) { plants.mapTo(HashSet()) { it.id } }, numbered = remember(plants) { plants.mapNotNull { p -> p.identifyNumber?.let { p.id to it } }.toMap() },
            sections = garden.sections,
        ) { plant, _, _ -> onChoose(plant) }
        SnackbarHost(LocalUi.current.snackbar, Modifier.align(Alignment.BottomCenter))
    }
    BottomPanel {
        if (chosen == null) Text("Dotknij numeru na planie.", Modifier.padding(16.dp, 12.dp), color = Muted)
        else Column(Modifier.padding(16.dp, BESIDE), Arrangement.spacedBy(BESIDE)) { WaitingPanel(snapshot, chosen, photos, { onChoose(null) }) { onName(chosen) } }
    }
}

/** One that waits, chosen on a plan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaitingPanel(snapshot: Snapshot, plant: Plant, photos: List<ShownPhoto>, onClose: () -> Unit, more: @Composable () -> Unit = {}, onName: () -> Unit) {
    val ui = LocalUi.current
    val subject = Subject(plant.speciesId, plant.id)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SpeciesMark(snapshot.species[plant.speciesId], photos.lastOrNull { it.photo.isOf(subject) }, 56.dp)
        Column(Modifier.weight(1f).clickable(onClickLabel = "Otwórz") { ui.nav.open(Screen.Page(subject)) }) {
            Text(snapshot.numbered(plant), style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(snapshot.guessOf(plant), snapshot.garden.sectionOf(plant)?.title ?: "Poza strefami").joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        Button(onName, enabled = !ui.busy) { Text("Nadaj nazwę") }
        OutlinedButton({ ui.nav.open(Screen.Camera(subject)) }) { Text("Dodaj zdjęcie") }
        more()
    }
}

/** On the page of a plant that waits: says so, and gives it a name once somebody knows it. */
@Composable
fun ToIdentify(snapshot: Snapshot, plant: Plant) {
    val ui = LocalUi.current
    var naming by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(NEAR)) {
            Text("❓ Do identyfikacji: ${snapshot.numbered(plant)}", fontWeight = FontWeight.Bold)
            Button({ naming = true }, enabled = !ui.busy) { Text("Nadaj nazwę") }
        }
    }
    if (naming) NameSheet(snapshot, plant, { naming = false }) { ui.nav.showOnPlan(Subject(it.speciesId, it.id)) }
}

/**
 * Says what a plant is: something of the garden's list or a new name, and its variety. Only this plant changes; it keeps its
 * place, photos and history. `onNext` is given the one to name after it.
 */
@Composable
fun NameSheet(snapshot: Snapshot, plant: Plant, onClose: () -> Unit, onNext: (Plant) -> Unit) {
    val ui = LocalUi.current
    var name by rememberSaveable { mutableStateOf("") }
    var variety by rememberSaveable { mutableStateOf(plant.variety.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(snapshot.species[plant.speciesId]?.takeIf { it.name != UNKNOWN_SPECIES }?.kind ?: PlantKind.Flower) }
    var problem by remember { mutableStateOf<String?>(null) }
    val listed = snapshot.garden.species.filter { it.archivedAt == null && it.name != UNKNOWN_SPECIES }
    val known = listed.firstOrNull { sameName(it.name, name) }
    val next = remember(snapshot, plant.id) { snapshot.nextToIdentify(plant) }
    val number = snapshot.numbered(plant)
    fun save(then: () -> Unit) {
        problem = null
        var added: Species? = null
        var species = known
        ui.act({
            onClose()
            // Its page is that of its species.
            fun follow(from: String, to: String) = (ui.nav.current as? Screen.Page)?.takeIf { it.subject == Subject(from, plant.id) }?.let { ui.nav.replace(it.copy(subject = Subject(to, plant.id))) }
            val now = species!!
            follow(plant.speciesId, now.id)
            then()
            ui.say("$number to ${listOfNotNull(now.emoji, now.name, variety.trim().ifEmpty { null }).joinToString(" ")}.", "Cofnij") {
                ui.act({ follow(now.id, plant.speciesId); ui.say("$number znów czeka na nazwę.") }) { ui.app.gardens.unrecognise(plant, added?.id) }
            }
        }, { problem = it }) {
            val of = species ?: ui.app.gardens.createSpecies(name.trim(), kind.emoji, kind).also { added = it; species = it }
            ui.app.gardens.recognise(plant.id, of.id, variety.trim().ifEmpty { null })
        }
    }
    val another: (@Composable ((() -> Unit) -> Unit) -> Unit)? = next?.let {
        { submit -> OutlinedButton({ submit { save { onNext(it) } } }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Zapisz i przejdź dalej") } }
    }
    EditSheet("Nadaj nazwę", listOf(name.trim(), variety), onClose, Saving(name.isNotBlank(), problem = problem, other = another) { save {} }, "Zmieni się tylko ten okaz. Zostanie na swoim miejscu, ze zdjęciami i historią.") {
        Text(listOf(number, snapshot.garden.sectionOf(plant)?.title ?: "Poza strefami").joinToString(" · "), color = Muted)
        TextField(name, { name = it }, "Nazwa rośliny", 200, "np. Jabłoń", needed = "Podaj nazwę.")
        if (name.isNotBlank() && known == null) {
            val like = remember(snapshot, name) { listed.filter { matches(it.name, name) }.take(6) }
            if (like.isNotEmpty()) Offered(like) { name = it.name }
            Chips("Tej nazwy nie ma na liście. Jeśli to nowa, wybierz rodzaj:", PlantKind.entries.filter { it != PlantKind.Structure }.map { it to "${it.emoji} ${it.label}" }, kind) { if (it != null) kind = it }
        }
        TextField(variety, { variety = it }, "Odmiana (opcjonalnie)", 100, "np. Szampion")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Offered(species: List<Species>, onPick: (Species) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
    for (one in species) FilterChip(false, { onPick(one) }, { Text("${one.emoji} ${one.name}") })
}

/** The temporary name of a plant nobody has recognised. It can be left out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemporaryNameSheet(name: String, save: String, onClose: () -> Unit, onSave: (String?) -> Unit) {
    var text by remember { mutableStateOf(name) }
    EditSheet("Roślina do identyfikacji", text, onClose, Saving(true, save) { onSave(text.trim().ifEmpty { null }) }) {
        TextField(text, { text = it }, "Nazwa tymczasowa (opcjonalnie)", 100, "np. Różowe przy płocie")
    }
}
