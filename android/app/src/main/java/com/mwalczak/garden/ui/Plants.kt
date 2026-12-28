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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.FAVOURITES
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantFilter
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sort
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.SpeciesRow
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.archiveRows
import com.mwalczak.garden.data.fits
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.sameName
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.since
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.speciesRows
import com.mwalczak.garden.data.toIdentify

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Szukaj rośliny") {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (value.isEmpty()) null else ({ IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Wyczyść") } }),
        // What fits is shown while typing, so the key only takes the keyboard away from it.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Card, unfocusedContainerColor = Card, unfocusedBorderColor = Line),
    )
}

private val PlantFilterSaver = Saver<PlantFilter, String>(save = { json.encodeToString(PlantFilter.serializer(), it) }, restore = { json.decodeFromString(PlantFilter.serializer(), it) })

/** Everything that grows in the garden, with its latest photo, and the archive of what no longer does. */
@Composable
fun PlantsTab(snapshot: Snapshot, photos: List<ShownPhoto>) {
    var archive by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    Column {
        ViewSwitch(listOf("Moje rośliny", "Archiwum roślin"), if (archive) 1 else 0, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { archive = it == 1 }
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
        if (rows.isNotEmpty() || search.isNotEmpty()) item {
            SearchField(search, onSearch)
            Found(rows.size, ::positions, search.isNotBlank())
        }
        if (rows.isEmpty()) item {
            if (search.isNotEmpty()) NothingFits({ onSearch("") }, "Nie ma takiej rośliny w archiwum.")
            else EmptyList("Archiwum jest puste. Roślinę, której już nie masz, przeniesiesz tu z jej menu, razem ze zdjęciami i całą historią.")
        }
        for (row in rows) {
            row.species.archivedAt?.let { since ->
                item(row.species.id) {
                    ArchiveItem(row.species, "cały gatunek", "W archiwum od ${since.short()}", row.photos.lastOrNull()) {
                        ui.nav.open(Screen.Page(Subject(row.species.id)))
                    }
                }
            }
            items(row.plants, { it.id }) { plant ->
                val life = listOfNotNull(plant.plantedOn?.let { row.species.since(it) }, plant.archivedAt?.let { "w archiwum od ${it.short()}" })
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
    var wanted by rememberSaveable(stateSaver = PlantFilterSaver) { mutableStateOf(PlantFilter()) }
    val filter = wanted.copy(area = wanted.area?.takeIf { snapshot.area(it) != null }, section = wanted.section?.takeIf { snapshot.section(it) != null }, tags = wanted.tags.filter { id -> snapshot.tags.any { it.id == id } })
    val rows = remember(snapshot, photos, filter, search) { speciesRows(snapshot, photos, filter.area, search).filter { snapshot.fits(it.species, filter) } }
    val (growing, unused) = rows.partition { it.grows }
    LazyColumn(
        Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The group stands above the list by itself.
        fun clear(words: Boolean) {
            wanted = PlantFilter(sort = filter.sort)
            if (words) onSearch("")
        }
        item("groups") {
            Groups(filter.sort) { wanted = filter.copy(sort = it, kind = filter.kind?.takeIf { kind -> it == null || kind.sort == it }) }
        }
        item("filters") {
            val criteria = listOfNotNull(
                filter.kind?.let { Criterion(it.label) { wanted = filter.copy(kind = null) } },
                snapshot.area(filter.area)?.let { Criterion(it.name) { wanted = filter.copy(area = null) } },
                snapshot.section(filter.section)?.let { Criterion(it.title) { wanted = filter.copy(section = null) } },
                Criterion(FAVOURITES) { wanted = filter.copy(favourite = false) }.takeIf { filter.favourite },
            ) + snapshot.tags.filter { it.id in filter.tags }.map { Criterion("#${it.name}") { wanted = filter.copy(tags = filter.tags - it.id) } }
            FilterBar(search, onSearch, criteria, ::clear, rows.size, hint = "Szukaj rośliny", title = "Filtry roślin", narrowed = filter.sort != null) {
                val kinds = snapshot.garden.species.filter { it.archivedAt == null }.map { it.kind }.toSet()
                Chips("Rodzaj", PlantKind.entries.filter { it in kinds && (filter.sort == null || it.sort == filter.sort) }.map { it to it.label }, filter.kind, clearable = true) { wanted = filter.copy(kind = it) }
                if (snapshot.garden.areas.size > 1) Chips("Część ogrodu", snapshot.garden.areas.map { it.id to it.name }, filter.area, clearable = true) { wanted = filter.copy(area = it) }
                SectionPick(snapshot, filter.section) { wanted = filter.copy(section = it) }
                MarkFilters(snapshot, filter.favourite, { wanted = filter.copy(favourite = it) }, filter.tags) { wanted = filter.copy(tags = it) }
            }
        }
        val waiting = snapshot.toIdentify.size
        // Whatever is looked for, as these may be under any name.
        if (waiting > 0) item("waiting") {
            OutlinedButton({ ui.nav.open(Screen.ToIdentify) }, Modifier.fillMaxWidth()) { Text("❓ Do identyfikacji: $waiting") }
        }
        if (rows.isEmpty()) item {
            if (search.isNotBlank() || filter != PlantFilter()) NothingFits({ wanted = PlantFilter(); onSearch("") }) else EmptyList("Nie ma tu jeszcze roślin. Pierwszą dodasz na planie albo na ekranie „Start”.")
        }
        items(growing, { it.species.id }) { SpeciesItem(it, snapshot) { ui.nav.open(Screen.Page(it.subject)) } }
        if (unused.isNotEmpty()) {
            item { Section("Jeszcze nieposadzone") }
            items(unused, { it.species.id }) { SpeciesItem(it, snapshot) { ui.nav.open(Screen.Page(it.subject)) } }
        }
    }
}

/** What the list is of: everything, or only plants, mushrooms or things. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Groups(chosen: Sort?, onChoose: (Sort?) -> Unit) {
    val groups = listOf(null to "Wszystkie", Sort.Plant to "Rośliny", Sort.Fungus to "Grzyby", Sort.Thing to "Obiekty")
    // Larger letters wouldn't fit side by side.
    if (outdoor || LocalDensity.current.fontScale > 1.1f) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((sort, label) in groups) FilterChip(sort == chosen, { onChoose(sort) }, { Text(label, softWrap = false) })
    } else ViewSwitch(groups.map { it.second }, groups.indexOfFirst { it.first == chosen }, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) { onChoose(groups[it].first) }
}

/** With `marks`, its star and tags are shown too. */
@Composable
fun SpeciesItem(row: SpeciesRow, marks: Snapshot? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val latest = row.photos.lastOrNull()
    SpeciesMark(row.species, latest, 60.dp)
    Column(Modifier.weight(1f)) {
        Text((if (latest != null) "${row.species.emoji} " else "") + row.species.name, style = MaterialTheme.typography.titleMedium)
        val facts = listOfNotNull(
            row.species.kind.label.takeIf { row.plants.isEmpty() },
            manyMarks(row.plants.size) ?: "bez miejsca na planie".takeIf { row.plants.isEmpty() && row.species.sectionIds.isNotEmpty() },
            row.known,
            // Several may share one temporary name.
            row.plants.count { it.toIdentify }.takeIf { it > 0 }?.let { "do identyfikacji: $it" },
            latest?.let { "${photoCount(row.photos.size)}, ostatnie ${it.photo.takenOn.relative()}" },
        )
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        marks?.tagLine(Marked(MarkKind.Species, row.species.id))?.let { Text(it, color = Green, style = MaterialTheme.typography.bodyMedium) }
    }
    if (marks != null) StarButton(marks, Marked(MarkKind.Species, row.species.id))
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
    var adding by remember { mutableStateOf(false) }
    val rows = remember(snapshot, search) {
        speciesRows(snapshot, emptyList(), null, search).filter { !onePlant || it.plants.isNotEmpty() }.sortedByDescending { it.plants.isNotEmpty() }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            val chosen = species
            if (chosen == null) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                SearchField(search, { search = it })
                // Only what isn't on the list yet is offered by its name. A place on the plan is asked for elsewhere.
                if (!onePlant) AddButton(if (search.isBlank() || rows.any { sameName(it.species.name, search) }) "Dodaj nową pozycję" else "Dodaj „${search.trim()}”") { adding = true }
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
                    if (rows.isEmpty()) item { EmptyList("Nie ma takiej pozycji na liście.") }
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
    // Given up, it leads back to the form that asked for a plant.
    if (adding) NewSpeciesSheet(snapshot, if (rows.any { sameName(it.species.name, search) }) "" else search.trim(), onClose) { onPick(Subject(it.id)) }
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

private val PlantKind.emoji get() = when (this) {
    PlantKind.Flower -> "🌸"
    PlantKind.Tree -> "🌳"
    PlantKind.Shrub -> "🌿"
    PlantKind.Vegetable -> "🥬"
    PlantKind.Fruit -> "🍓"
    PlantKind.Herb -> "🌱"
    PlantKind.Grass -> "🌾"
    PlantKind.Fungus -> "🍄"
    PlantKind.Structure -> "🪨"
}

/** Adds something to the garden's list of plants, without a place on the plan. One that is there already can be taken instead. */
@Composable
fun NewSpeciesSheet(snapshot: Snapshot, name: String, onClose: () -> Unit, onDone: (Species) -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(name) }
    // A mushroom is rarely known by more than that.
    var kind by remember { mutableStateOf(if (matches(name, "grzyb")) PlantKind.Fungus else PlantKind.Flower) }
    var problem by remember { mutableStateOf<String?>(null) }
    val same = snapshot.garden.species.firstOrNull { it.archivedAt == null && sameName(it.name, text) }
    val saving = Saving(text.isNotBlank() && same == null, problem = problem) {
        problem = null
        var created: Species? = null
        ui.act({ created?.let(onDone) }, { problem = it }) { created = ui.app.gardens.createSpecies(text.trim(), kind.emoji, kind) }
    }
    EditSheet("Nowa pozycja na liście", listOf(text, kind), onClose, saving) {
        TextField(text, { text = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        if (same != null) {
            Mistake("Na liście jest już: ${same.emoji} ${same.name}.")
            OutlinedButton({ onDone(same) }) { Text("Wybierz tę, która już jest") }
        }
        Chips("Rodzaj", PlantKind.entries.map { it to "${it.emoji} ${it.label}" }, kind) { if (it != null) kind = it }
        Text("Wystarczy ogólna nazwa. Miejsce na planie wskażesz, jeśli zechcesz.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}
