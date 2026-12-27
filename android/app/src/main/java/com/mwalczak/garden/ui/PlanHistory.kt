package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.PlanContent
import com.mwalczak.garden.data.PlanVersion
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.names
import com.mwalczak.garden.data.plan
import com.mwalczak.garden.data.planChanges
import com.mwalczak.garden.data.toCompareWith
import java.time.LocalDate

/** The saved versions of the plan. Nothing here changes the plan itself. */
@Composable
fun PlanHistoryScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    var changes by remember { mutableIntStateOf(0) }
    val asked = ask(snapshot.garden.id to changes) { ui.app.api.planVersions(snapshot.garden.id) }
    /** Shown until the list is loaded anew. */
    var last by remember { mutableStateOf<List<PlanVersion>?>(null) }
    if (asked.answer != null) last = asked.answer
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PlanVersion?>(null) }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Historia planu", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item {
                Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Plan zapisuje się sam, raz w każdym miesiącu, w którym coś się na nim zmieniło. Możesz go też zapisać teraz. Oglądanie historii nie zmienia planu.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.nav.open(Screen.ComparePlans()) }, enabled = !last.isNullOrEmpty()) { Text("Porównaj lata") }
                        OutlinedButton({ saving = true }) { Text("Zapisz dzisiejszy") }
                    }
                }
            }
            val versions = last
            when {
                versions == null && asked.problem != null -> item { Text(asked.problem) }
                versions == null -> item { Text("Wczytuję historię…", color = Muted) }
                versions.isEmpty() -> item { Empty("Nie ma jeszcze zapisanych wersji.") }
            }
            items(versions.orEmpty(), { it.id }) { version ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Porównaj z dzisiejszym") { ui.nav.open(Screen.ComparePlans(version.id)) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(version.title, style = MaterialTheme.typography.titleMedium)
                        Text("${markCount(version.plants)} · ${if (version.automatic) "zapisany sam" else "zapisany ręcznie"}", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton({ deleting = version }) { Icon(Icons.Rounded.Delete, "Usuń wersję z ${version.savedOn.full()}", tint = Muted) }
                }
                HorizontalDivider(color = Line)
            }
        }
    }
    if (saving) SaveSheet({ saving = false }) { name ->
        ui.act({ saving = false; changes++; ui.say("Zapisano dzisiejszy plan.") }) { ui.app.api.savePlan(snapshot.garden.id, name) }
    }
    deleting?.let { version ->
        Confirm("Usunąć wersję z historii?", "${version.title}. Obecny plan się nie zmieni. Tego nie da się cofnąć.", "Usuń", { deleting = null }) {
            ui.act({ changes++ }) { ui.app.api.deletePlanVersion(snapshot.garden.id, version.id) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaveSheet(onClose: () -> Unit, onSave: (String?) -> Unit) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text("Zapisz dzisiejszy plan", style = MaterialTheme.typography.titleLarge)
            TextField(name, { name = it }, "Opis (opcjonalnie)", 100, "np. Przed przesadzaniem róż")
            Button({ onSave(name.trim().ifEmpty { null }) }, enabled = !ui.busy) { Text("Zapisz") }
        }
    }
}

/** The plan as it is now, among the versions to choose from. */
private const val NOW = ""

/** Two versions of an area one above the other. They move and zoom together, so the scale is always the same. */
@Composable
fun ComparePlansScreen(snapshot: Snapshot, first: String?) {
    val ui = LocalUi.current
    val garden = snapshot.garden
    val listed = ask(garden.id) { ui.app.api.planVersions(garden.id) }
    val versions = listed.answer.orEmpty()
    var chosen by rememberSaveable { mutableStateOf(first) }
    val before = chosen ?: versions.toCompareWith(LocalDate.now().year)?.id
    var after by rememberSaveable { mutableStateOf(NOW) }
    var areaId by rememberSaveable { mutableStateOf<String?>(null) }
    var pointing by rememberSaveable { mutableStateOf(false) }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Porównaj plany", ui.nav::back) }) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            if (before == null) {
                Text(listed.problem ?: if (listed.answer == null) "Wczytuję historię…" else "Nie ma jeszcze zapisanych wersji.", Modifier.padding(16.dp), color = Muted)
                return@Column
            }
            val options = listOf(NOW to "Dzisiaj") + versions.map { it.id to it.title }
            val old = planOf(snapshot, before)
            val new = planOf(snapshot, after)
            val areas = (new.content?.areas.orEmpty() + old.content?.areas.orEmpty()).distinctBy { it.id }
            val area = areas.firstOrNull { it.id == areaId } ?: areas.firstOrNull()
            if (areas.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (a in areas) FilterChip(a.id == area?.id, { areaId = a.id }, { Text(a.name) })
            }
            // As large as in either of them, so that a metre is the same in both.
            val both = remember(area?.id, old.content, new.content) {
                val sizes = listOfNotNull(old.content, new.content).flatMap { it.areas }.filter { it.id == area?.id }
                area?.copy(width = sizes.maxOf { it.width }, height = sizes.maxOf { it.height }, zones = emptyList())
            }
            // Each has half of the screen, which is wider than it is tall.
            val camera = remember(both) { both?.let { PlanCamera(PlanView(it, it.height > it.width)).also { camera -> camera.alone = true } } }
            val changes = remember(area?.id, old.content, new.content) { if (area == null || old.content == null || new.content == null) null else planChanges(old.content, new.content, area.id) }
            val highlighted = changes?.changed?.takeIf { pointing }
            for ((plan, version, choose) in listOf(Triple(old, before) { id: String -> chosen = id }, Triple(new, after) { id: String -> after = id })) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pick("Wczytuję…", null, options, version) { if (it != null) choose(it) }
                }
                Version(plan, area?.id, camera, highlighted, Modifier.weight(1f))
            }
            if (changes != null) Surface(color = Card, shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState()).padding(16.dp, 8.dp), Arrangement.spacedBy(2.dp)) {
                    if (changes.none) Text("Na tej części ogrodu nic się nie zmieniło.")
                    else if (changes.changed.isNotEmpty()) FilterChip(pointing, { pointing = !pointing }, { Text("Wyróżnij zmienione rośliny") })
                    @Composable
                    fun line(label: String, content: PlanContent?, plants: List<Plant>) {
                        if (content != null && plants.isNotEmpty()) Text("$label: ${content.names(plants)}", style = MaterialTheme.typography.bodyMedium)
                    }
                    line("Przybyło", new.content, changes.added)
                    line("Ubyło", old.content, changes.removed)
                    line("Inne miejsce lub rozmiar", new.content, changes.moved)
                    line("Inny gatunek", new.content, changes.renamed)
                    if (changes.sections.isNotEmpty()) Text("Strefy: ${changes.sections.joinToString("; ")}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** A plan that is being loaded, or could not be. */
private data class Loaded(val content: PlanContent?, val problem: String? = null)

@Composable
private fun planOf(snapshot: Snapshot, version: String): Loaded {
    val ui = LocalUi.current
    val now = remember(snapshot.garden) { snapshot.garden.plan() }
    val asked = ask(snapshot.garden.id to version) { if (version == NOW) emptyList() else listOf(ui.app.api.planVersion(snapshot.garden.id, version)) }
    return if (version == NOW) Loaded(now) else Loaded(asked.answer?.firstOrNull(), asked.problem)
}

@Composable
private fun Version(plan: Loaded, areaId: String?, camera: PlanCamera?, highlighted: Set<String>?, modifier: Modifier) {
    var touched by remember(plan.content) { mutableStateOf<String?>(null) }
    Box(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val content = plan.content
        val area = content?.areas?.firstOrNull { it.id == areaId }
        when {
            content == null -> Text(plan.problem ?: "Wczytuję plan…", Modifier.align(Alignment.Center).padding(16.dp), color = Muted)
            area == null || camera == null -> Text("Tej części ogrodu wtedy nie było na planie.", Modifier.align(Alignment.Center).padding(16.dp), color = Muted)
            else -> {
                val species = remember(content) { content.species.associateBy { it.id } }
                val plants = remember(content, areaId) { content.plants.filter { it.areaId == areaId } }
                PlanCanvas(
                    camera, plants, species, selected = touched, zones = area.zones,
                    highlighted = highlighted, sections = content.sections,
                ) { plant, _, _ -> touched = plant?.id }
                plants.firstOrNull { it.id == touched }?.let { plant ->
                    Surface(Modifier.align(Alignment.BottomStart).padding(8.dp), MaterialTheme.shapes.medium, Ink, Paper) {
                        val name = plant.temporaryName?.takeIf { plant.toIdentify } ?: species[plant.speciesId]?.name.orEmpty()
                        Text(listOfNotNull(name, plant.plantedOn?.let { "posadzone ${it.full()}" }).joinToString(", "), Modifier.padding(12.dp, 6.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
