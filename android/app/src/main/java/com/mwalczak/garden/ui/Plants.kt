package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.SpeciesRow
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.archiveRows
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.speciesRows
import com.mwalczak.garden.data.toIdentify

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Szukaj rośliny") = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), placeholder = { Text(hint) }, singleLine = true,
    leadingIcon = { Icon(Icons.Rounded.Search, null) },
    trailingIcon = { if (value.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Wyczyść") } },
    shape = MaterialTheme.shapes.large,
    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Card, unfocusedContainerColor = Card, unfocusedBorderColor = Line),
)

/** Everything that grows in the garden, with its latest photo, and the archive of what no longer does. */
@Composable
fun PlantsTab(snapshot: Snapshot, photos: List<ShownPhoto>) {
    var archive by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    Column {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            for ((i, label) in listOf("Moje rośliny", "Archiwum roślin").withIndex()) {
                SegmentedButton(
                    archive == (i == 1), { archive = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2),
                    colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                ) { Text(label, maxLines = shortText) }
            }
        }
        if (archive) Archive(snapshot, photos, search) { search = it } else Growing(snapshot, photos, search) { search = it }
    }
}

@Composable
private fun Archive(snapshot: Snapshot, photos: List<ShownPhoto>, search: String, onSearch: (String) -> Unit) {
    val ui = LocalUi.current
    val rows = remember(snapshot, photos, search) { archiveRows(snapshot, photos, search) }
    LazyColumn(
        Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (rows.isNotEmpty() || search.isNotEmpty()) item { SearchField(search, onSearch) }
        if (rows.isEmpty()) {
            item {
                Empty(
                    if (search.isNotEmpty()) "Nie ma takiej rośliny w archiwum."
                    else "Archiwum jest puste. Roślinę, której już nie masz, przeniesiesz tu z jej menu, razem ze zdjęciami i całą historią.",
                )
            }
        }
        for (row in rows) {
            row.species.archivedAt?.let { since ->
                item(row.species.id) {
                    ArchiveItem(row.species, "cały gatunek", "W archiwum od ${since.full()}", row.photos.lastOrNull()) {
                        ui.nav.open(Screen.Page(Subject(row.species.id)))
                    }
                }
            }
            items(row.plants, { it.id }) { plant ->
                val life = listOfNotNull(plant.plantedOn?.let { "Posadzona ${it.full()}" }, plant.archivedAt?.let { "w archiwum od ${it.full()}" })
                ArchiveItem(
                    row.species, snapshot.area(plant.areaId)?.name.orEmpty(), life.joinToString(", "),
                    row.photos.lastOrNull { it.photo.plantId == plant.id },
                ) { ui.nav.open(Screen.Page(Subject(row.species.id, plant.id))) }
            }
        }
    }
}

@Composable
private fun ArchiveItem(species: Species, what: String, since: String, latest: ShownPhoto?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    SpeciesMark(species, latest, 60.dp)
    Column(Modifier.weight(1f)) {
        Text((if (latest != null) "${species.emoji} " else "") + species.name + ", " + what, style = MaterialTheme.typography.titleMedium)
        Text(since, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Growing(snapshot: Snapshot, photos: List<ShownPhoto>, search: String, onSearch: (String) -> Unit) {
    val ui = LocalUi.current
    var area by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = remember(snapshot, photos, area, search) { speciesRows(snapshot, photos, area, search) }
    val (growing, unused) = rows.partition { it.grows }
    LazyColumn(
        Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { SearchField(search, onSearch) }
        if (snapshot.garden.areas.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    FilterChip(area == null, { area = null }, { Text("Wszędzie") })
                    for (a in snapshot.garden.areas) FilterChip(area == a.id, { area = a.id }, { Text(a.name) })
                }
            }
        }
        val waiting = snapshot.toIdentify.size
        if (waiting > 0 && search.isEmpty()) item {
            OutlinedButton({ ui.nav.open(Screen.ToIdentify) }, Modifier.fillMaxWidth()) { Text("❓ Do identyfikacji: $waiting") }
        }
        if (rows.isEmpty()) item { Empty("Nie ma takiej rośliny.") }
        items(growing, { it.species.id }) { SpeciesItem(it) { ui.nav.open(Screen.Page(it.subject)) } }
        if (unused.isNotEmpty()) {
            item { Section("Jeszcze nieposadzone") }
            items(unused, { it.species.id }) { SpeciesItem(it) { ui.nav.open(Screen.Page(it.subject)) } }
        }
    }
}

@Composable
fun SpeciesItem(row: SpeciesRow, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val latest = row.photos.lastOrNull()
    SpeciesMark(row.species, latest, 60.dp)
    Column(Modifier.weight(1f)) {
        Text((if (latest != null) "${row.species.emoji} " else "") + row.species.name, style = MaterialTheme.typography.titleMedium)
        val facts = listOfNotNull(
            row.species.kind.label.takeIf { row.plants.isEmpty() },
            markCount(row.plants.size).takeIf { row.plants.isNotEmpty() } ?: "bez miejsca na planie".takeIf { row.species.sectionIds.isNotEmpty() },
            row.known.takeIf { row.plants.isNotEmpty() || row.species.sectionIds.isNotEmpty() },
            latest?.let { "${photoCount(row.photos.size)}, ostatnie ${it.photo.takenOn.relative()}" },
        )
        Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Chooses a plant: first the species, then, when it has several plants, which one of them on the plan. "The whole
 * species" suits a row of carrots; with `onePlant` it can't be chosen. `first` is the species to start with. With `none`,
 * no plant can be chosen too, which gives a subject without a species.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectPicker(
    snapshot: Snapshot, title: String, onClose: () -> Unit, recent: List<Subject> = emptyList(), onePlant: Boolean = false,
    first: Species? = null, none: Boolean = false, onPick: (Subject) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var species by remember { mutableStateOf(first) }
    val rows = remember(snapshot, search) {
        speciesRows(snapshot, emptyList(), null, search).filter { !onePlant || it.plants.isNotEmpty() }.sortedByDescending { it.plants.isNotEmpty() }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            val chosen = species
            if (chosen == null) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                SearchField(search, { search = it })
                if (none) OutlinedButton({ onPick(Subject("")) }, Modifier.fillMaxWidth()) { Text(WHOLE_GARDEN) }
                LazyColumn(Modifier.weight(1f).imePadding()) {
                    val recent = recent.filter { snapshot.species[it.speciesId]?.archivedAt == null && snapshot.plants[it.plantId]?.archivedAt == null }
                    if (search.isBlank() && recent.isNotEmpty()) {
                        item { Text("Ostatnio", color = Muted, style = MaterialTheme.typography.labelLarge) }
                        items(recent, { "recent ${it.speciesId} ${it.plantId}" }) { subject ->
                            val s = snapshot.species[subject.speciesId] ?: return@items
                            SpeciesItem(SpeciesRow(s, listOfNotNull(snapshot.plants[subject.plantId]), emptyList())) { onPick(subject) }
                        }
                        item { Text("Wszystkie", Modifier.padding(top = 8.dp), color = Muted, style = MaterialTheme.typography.labelLarge) }
                    }
                    items(rows, { it.species.id }) { row ->
                        SpeciesItem(row) {
                            if (row.plants.size > 1) species = row.species else onPick(Subject(row.species.id, row.plants.singleOrNull()?.id))
                        }
                    }
                    if (rows.isEmpty()) item { Empty("Nie ma takiej rośliny na liście.") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Która: ${chosen.emoji} ${chosen.name}?", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ species = null }) { Text("Inna") }
                }
                Text("Dotknij jej na planie.", color = Muted)
                SpeciesOnPlan(snapshot, chosen.id, Modifier.weight(1f)) { onPick(Subject(chosen.id, it.id)) }
                if (!onePlant) OutlinedButton({ onPick(Subject(chosen.id)) }, Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                    Text("Cały gatunek, bez wskazywania")
                }
            }
        }
    }
}

/** The plants of one species, pointed out on the plan of the areas they grow in. */
@Composable
fun SpeciesOnPlan(snapshot: Snapshot, speciesId: String, modifier: Modifier = Modifier, onPick: (Plant) -> Unit) {
    val plants = remember(snapshot, speciesId) { snapshot.garden.plants.filter { it.speciesId == speciesId } }
    val areas = snapshot.garden.areas.filter { a -> plants.any { it.areaId == a.id } }
    var areaId by rememberSaveable { mutableStateOf<String?>(null) }
    val area = areas.firstOrNull { it.id == areaId } ?: areas.firstOrNull() ?: return
    Column(modifier) {
        if (areas.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                for (a in areas) FilterChip(a.id == area.id, { areaId = a.id }, { Text(a.name) })
            }
        }
        val camera = remember(area) { PlanCamera(PlanView(area, area.width > area.height)) }
        PlanCanvas(
            camera, snapshot.garden.plants.filter { it.areaId == area.id }, snapshot.species, Modifier.weight(1f),
            highlighted = plants.mapTo(HashSet()) { it.id }, sections = snapshot.garden.sections,
        ) { plant, _, _ -> if (plant != null) onPick(plant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewSpeciesDialog(name: String, onClose: () -> Unit, onCreated: (Species) -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(name) }
    var kind by remember { mutableStateOf(PlantKind.Flower) }
    val emojis = remember { mapOf(
        PlantKind.Flower to "🌸", PlantKind.Tree to "🌳", PlantKind.Shrub to "🌿", PlantKind.Vegetable to "🥬",
        PlantKind.Fruit to "🍓", PlantKind.Herb to "🌱", PlantKind.Grass to "🌾", PlantKind.Structure to "🪨",
    ) }
    AlertDialog(
        onClose,
        title = { Text("Nowa roślina na liście") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, { text = it.take(100) }, label = { Text("Nazwa") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in PlantKind.entries) FilterChip(kind == k, { kind = k }, { Text("${emojis[k]} ${k.label}") })
                }
            }
        },
        confirmButton = {
            Button(
                {
                    var created: Species? = null
                    ui.act({ onClose(); created?.let(onCreated) }) {
                        created = ui.app.gardens.createSpecies(text.trim(), emojis.getValue(kind), kind)
                    }
                },
                enabled = text.isNotBlank() && !ui.busy,
            ) { Text("Dodaj") }
        },
        dismissButton = { TextButton(onClose) { Text("Anuluj") } },
    )
}
