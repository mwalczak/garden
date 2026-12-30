package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.mwalczak.garden.data.PictureLetter
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Sort
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.SpeciesRow
import com.mwalczak.garden.data.UNKNOWN_SPECIES
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.recentSpecies
import com.mwalczak.garden.data.sameName
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.speciesRows
/** Whether something belongs to the list of things rather than to that of plants and mushrooms. */
private val Species.thing get() = sort == Sort.Thing

/** Chooses from the garden's list of plants and things, which can be added to and corrected here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeciesPicker(
    snapshot: Snapshot, onClose: () -> Unit, /** Offers a plant nobody has recognised. */ onUnknown: (() -> Unit)? = null, title: String = "Co dodajesz na plan?",
    /** Begins with things. */ things: Boolean = false, onPick: (Species) -> Unit,
) {
    val session = LocalUi.current.app.session
    val garden = snapshot.garden.id
    var search by rememberSaveable { mutableStateOf("") }
    var thing by rememberSaveable { mutableStateOf(things) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val all = remember(snapshot) { speciesRows(snapshot, emptyList(), null, "").filter { it.species.name != UNKNOWN_SPECIES } }
    val (rows, others) = remember(all, search, thing) { all.filter { matches(it.species.name, search) }.partition { it.species.thing == thing } }
    val recent = remember(all, thing) {
        val byId = all.associateBy { it.species.id }
        snapshot.recentSpecies(session.recentSpecies(garden)).filter { it.thing == thing }.take(RECENT).mapNotNull { byId[it.id] }
    }
    val typed = search.trim()
    val pick = { species: Species -> session.usedSpecies(garden, species.id); onPick(species) }
    Sheet(title, onClose, tall = true) {
        ViewSwitch(listOf("Rośliny", "Obiekty"), if (thing) 1 else 0, Modifier.fillMaxWidth()) { thing = it == 1 }
        SearchField(search, { search = it }, hint = if (thing) "Szukaj obiektu" else "Szukaj rośliny")
        Button({ adding = true }, Modifier.fillMaxWidth()) { Text(if (thing) "+ Nowy obiekt" else "+ Nowa roślina") }
        // Each list begins at its top, and stays where it was while something in it is corrected.
        val places = listOf(rememberLazyListState(), rememberLazyListState())
        LazyColumn(Modifier.weight(1f).imePadding(), places[if (thing) 1 else 0], PaddingValues(bottom = GROUPS)) {
            fun list(rows: List<SpeciesRow>, key: String) = items(rows, { key + it.species.id }) { row -> SpeciesItem(row) { pick(row.species) } }
            if (typed.isEmpty()) {
                if (onUnknown != null && !thing) item("unknown") { TextButton(onUnknown) { Text("❓ Nie wiem, co to za roślina") } }
                if (recent.isNotEmpty()) {
                    item("recent") { Section("Ostatnio używane", first = true) }
                    list(recent, "recent ")
                }
                item("all") { Section(if (thing) "Wszystkie obiekty" else "Wszystkie rośliny", first = recent.isEmpty()) }
            }
            list(rows, "")
            if (rows.isEmpty()) item("none") {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(BESIDE)) {
                    Text(if (typed.isEmpty()) "Lista jest jeszcze pusta." else "Nie ma tu „$typed”.", color = Muted)
                    if (typed.isNotEmpty() && others.none { sameName(it.species.name, typed) }) OutlinedButton({ adding = true }, Modifier.fillMaxWidth()) { Text("Dodaj „$typed”") }
                }
            }
            // What was typed may be on the other list.
            if (typed.isNotEmpty() && others.isNotEmpty()) {
                item("others") { Section(if (thing) "Rośliny" else "Obiekty", first = rows.isEmpty()) }
                list(others, "")
            }
        }
    }
    if (adding) NewSpeciesSheet(snapshot, typed, { adding = false }, thing, pick)
}

private const val RECENT = 4

/** Adds something to the garden's list of plants, without a place on the plan. One that is there already can be taken instead. */
@Composable
fun NewSpeciesSheet(snapshot: Snapshot, name: String, onClose: () -> Unit, /** Which of them it is, when that is known. */ thing: Boolean? = null, onDone: (Species) -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(name) }
    // A mushroom is rarely known by more than that.
    var look by remember { mutableStateOf((if (thing == true) PlantKind.Structure else if (matches(name, "grzyb")) PlantKind.Fungus else PlantKind.Flower).let { Look(it, it.emoji) }) }
    var problem by remember { mutableStateOf<String?>(null) }
    val same = snapshot.garden.species.firstOrNull { it.archivedAt == null && sameName(it.name, text) }
    val saving = Saving(text.isNotBlank() && same == null, problem = problem) {
        problem = null
        var created: Species? = null
        ui.act({ created?.let { onDone(ui.app.icons.shown(snapshot, it)) } }, { problem = it }) { created = ui.app.gardens.createSpecies(text.trim(), look.emoji, look.kind, look.icon) }
    }
    EditSheet(if (thing == null) "Nowa pozycja na liście" else if (thing) "Nowy obiekt" else "Nowa roślina", listOf(text, look), onClose, saving, "Wystarczy ogólna nazwa. Miejsce na planie wskażesz, jeśli zechcesz.") {
        TextField(text, { text = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        if (same != null) {
            Mistake("Na liście jest już: ${same.emoji} ${same.name}.")
            OutlinedButton({ onDone(same) }) { Text("Wybierz tę, która już jest") }
        }
        KindAndIcon(snapshot, text, look) { look = it }
    }
}

/** Opens the form below from wherever a species is named. */
@Composable
fun CorrectButton(species: Species?, tint: Color = Green) {
    val ui = LocalUi.current
    // One that nobody has recognised gets its name in another way.
    if (species != null && species.name != UNKNOWN_SPECIES) IconButton({ ui.correcting = species.id }) { Icon(Icons.Rounded.Edit, "Zmień nazwę i ikonę: ${species.name}", tint = tint) }
}

/** What chooses a plant, with a way to correct the one that is chosen. */
@Composable
fun WithCorrection(species: Species?, content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    content()
    CorrectButton(species)
}

/** Corrects the name, kind or icon of something on the garden's list, wherever it is shown. */
@Composable
fun EditSpeciesSheet(snapshot: Snapshot, species: Species, onClose: () -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(species.name) }
    var look by remember { mutableStateOf(Look(species.kind, PictureLetter.spoken(species.emoji), species.iconKey)) }
    var problem by remember { mutableStateOf<String?>(null) }
    val same = snapshot.garden.species.firstOrNull { it.id != species.id && sameName(it.name, text) }
    val saving = Saving(text.isNotBlank() && same == null, problem = problem) {
        problem = null
        ui.act(onClose, { problem = it }) { ui.app.gardens.updateSpecies(species.id, text.trim(), look.emoji, look.kind, look.icon) }
    }
    EditSheet("Edytuj ${species.sort.whom}", listOf(text, look), onClose, saving) {
        val marks = manyMarks(snapshot.garden.plants.count { it.speciesId == species.id })
        Text("To wspólna pozycja katalogu tego ogrodu. Zmiana obejmie wszystkie jej okazy" + (marks?.let { " (na planie: $it)" } ?: "") + ", zdjęcia i prace. Treść Twoich notatek zostanie bez zmian.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        TextField(text, { text = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        if (same != null) Mistake(if (same.archivedAt == null) "Na liście jest już: ${same.emoji} ${same.name}." else "Ta nazwa jest zajęta w archiwum: ${same.emoji} ${same.name}.")
        KindAndIcon(snapshot, text, look) { look = it }
    }
}
