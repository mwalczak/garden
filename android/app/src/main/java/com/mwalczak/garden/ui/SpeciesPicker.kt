package com.mwalczak.garden.ui

import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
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
            fun list(rows: List<SpeciesRow>, key: String) = items(rows, { key + it.species.id }) { row -> SpeciesItem(row, onEdit = { editing = row.species.id }) { pick(row.species) } }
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
    snapshot.species[editing]?.let { EditSpeciesSheet(snapshot, it) { editing = null } }
}

private const val RECENT = 4

/** Adds something to the garden's list of plants, without a place on the plan. One that is there already can be taken instead. */
@Composable
fun NewSpeciesSheet(snapshot: Snapshot, name: String, onClose: () -> Unit, /** Which of them it is, when that is known. */ thing: Boolean? = null, onDone: (Species) -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(name) }
    // A mushroom is rarely known by more than that.
    var kind by remember { mutableStateOf(if (thing == true) PlantKind.Structure else if (matches(name, "grzyb")) PlantKind.Fungus else PlantKind.Flower) }
    var emoji by remember { mutableStateOf(kind.emoji) }
    var problem by remember { mutableStateOf<String?>(null) }
    val same = snapshot.garden.species.firstOrNull { it.archivedAt == null && sameName(it.name, text) }
    val saving = Saving(text.isNotBlank() && emoji.isNotBlank() && same == null, problem = problem) {
        problem = null
        var created: Species? = null
        ui.act({ created?.let(onDone) }, { problem = it }) { created = ui.app.gardens.createSpecies(text.trim(), emoji.trim(), kind) }
    }
    EditSheet(if (thing == null) "Nowa pozycja na liście" else if (thing) "Nowy obiekt" else "Nowa roślina", listOf(text, kind, emoji), onClose, saving, "Wystarczy ogólna nazwa. Miejsce na planie wskażesz, jeśli zechcesz.") {
        TextField(text, { text = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        if (same != null) {
            Mistake("Na liście jest już: ${same.emoji} ${same.name}.")
            OutlinedButton({ onDone(same) }) { Text("Wybierz tę, która już jest") }
        }
        KindAndIcon(kind, emoji) { k, e -> kind = k; emoji = e }
    }
}

/** Corrects the name, kind or icon of something on the garden's list, wherever it is shown. */
@Composable
fun EditSpeciesSheet(snapshot: Snapshot, species: Species, onClose: () -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(species.name) }
    var kind by remember { mutableStateOf(species.kind) }
    var emoji by remember { mutableStateOf(species.emoji) }
    var problem by remember { mutableStateOf<String?>(null) }
    val same = snapshot.garden.species.firstOrNull { it.id != species.id && sameName(it.name, text) }
    val saving = Saving(text.isNotBlank() && emoji.isNotBlank() && same == null, problem = problem) {
        problem = null
        ui.act(onClose, { problem = it }) { ui.app.gardens.updateSpecies(species.id, text.trim(), emoji.trim(), kind) }
    }
    EditSheet("Edytuj pozycję", listOf(text, kind, emoji), onClose, saving) {
        val marks = manyMarks(snapshot.garden.plants.count { it.speciesId == species.id })
        Text("To wspólna pozycja listy: zmiana będzie widoczna wszędzie, gdzie jest używana" + (marks?.let { " (na planie: $it)" } ?: "") + ".", color = Muted, style = MaterialTheme.typography.bodyMedium)
        TextField(text, { text = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        if (same != null) Mistake(if (same.archivedAt == null) "Na liście jest już: ${same.emoji} ${same.name}." else "Ta nazwa jest zajęta w archiwum: ${same.emoji} ${same.name}.")
        KindAndIcon(kind, emoji) { k, e -> kind = k; emoji = e }
    }
}

/** With another kind an icon that only stood for the former one changes too. */
@Composable
private fun KindAndIcon(kind: PlantKind, emoji: String, onChange: (PlantKind, String) -> Unit) {
    Chips("Rodzaj", PlantKind.entries.map { it to "${it.emoji} ${it.label}" }, kind) { if (it != null) onChange(it, if (emoji == kind.emoji) it.emoji else emoji) }
    val offered = kind.icons
    Chips("Ikona", (listOf(emoji).filter { it.isNotBlank() && it !in offered } + offered).map { it to it }, emoji) { if (it != null) onChange(kind, it) }
    TextField(emoji, { onChange(kind, it) }, "Inna ikona z klawiatury", 16, needed = "Podaj ikonę.")
}

private val PlantKind.icons get() = when (this) {
    PlantKind.Flower -> "🌸 🌷 🌹 🌺 🌻 🌼 🪻 🪷 💐"
    PlantKind.Tree -> "🌳 🌲 🌴 🍎 🍐 🍒 🍑 🌰"
    PlantKind.Shrub -> "🌿 🌳 🌹 🫐 🍇 🍃"
    PlantKind.Vegetable -> "🥬 🧅 🧄 🥕 🍅 🥒 🫑 🌶️ 🥔 🌽 🥦 🍆 🎃 🫛 🫘 🍠"
    PlantKind.Fruit -> "🍓 🫐 🍇 🍒 🍎 🍐 🍑 🍉 🍈 🥝"
    PlantKind.Herb -> "🌱 🌿 🍃 ☘️ 🪴 🌼"
    PlantKind.Grass -> "🌾 🌿 🎋 🍀"
    PlantKind.Fungus -> "🍄 🪵 🍂"
    PlantKind.Structure -> "🪨 🏡 🛖 🪵 🪑 ⛲ 🚿 💡 🪣 🗑️ 🐝 🐦"
}.split(' ').filter(Paint()::hasGlyph) // An older phone lacks the newest ones.
