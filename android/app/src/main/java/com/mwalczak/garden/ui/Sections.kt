package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.inSection
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.plantsText
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.sectionsOf
import com.mwalczak.garden.data.withoutPlace

/** Photos shown under the plan; the gallery has the rest. */
private const val PHOTOS_SHOWN = 12

@Composable
fun SectionDot(section: GardenSection) = Box(Modifier.size(16.dp).background(Color(section.color), CircleShape))

/** Where a photo was taken; nothing to choose in a garden without sections. */
@Composable
fun SectionField(snapshot: Snapshot, value: String?, onChange: (String?) -> Unit) {
    val sections = snapshot.garden.sections
    if (sections.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        ChoiceField("Strefa", sections.firstOrNull { it.id == value }?.title ?: WHOLE_GARDEN, Icons.Rounded.ArrowDropDown) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Card) {
            DropdownMenuItem({ Text(WHOLE_GARDEN) }, { open = false; onChange(null) })
            for (one in sections) DropdownMenuItem({ Text(one.title) }, { open = false; onChange(one.id) }, leadingIcon = { SectionDot(one) })
        }
    }
}

/** The sections of the garden: whether the plan shows them, one to look at, and a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionsSheet(
    snapshot: Snapshot, shown: Boolean, onShown: (Boolean) -> Unit, /** Whether water and power are shown. */ utilities: Pair<Boolean, Boolean>, onUtilities: (Boolean, Boolean) -> Unit,
    onClose: () -> Unit, onNew: () -> Unit, onPick: (GardenSection) -> Unit,
) {
    val sections = snapshot.garden.sections
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Warstwy planu", style = MaterialTheme.typography.titleLarge)
            Text("Woda i prąd", style = MaterialTheme.typography.titleMedium)
            val (water, power) = utilities
            Toggle("Woda: krany, zbiorniki, zraszacze i linie kroplujące", water) { onUtilities(it, power) }
            Toggle("Prąd: punkty zasilania", power) { onUtilities(water, it) }
            if (water || power) Button(onClose) { Text("Pokaż na planie") }
            Text("Strefy ogrodu", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            if (sections.isEmpty()) {
                Text("Strefa to dowolna grupa pól planu z numerem i nazwą, np. „1. Warzywnik”. Możesz potem przypisywać do niej zdjęcia. Teren i rośliny się nie zmieniają.", color = Muted)
            } else {
                Toggle("Pokaż strefy na planie", shown, onShown)
                Text("Przytrzymaj palec na planie, żeby otworzyć strefę pod nim, także na znaczniku rośliny.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            for (section in sections) {
                Row(Modifier.fillMaxWidth().clickable { onPick(section) }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SectionDot(section)
                    Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (section.places.isEmpty()) Text("niezaznaczona", color = Muted)
                }
            }
            Button(onNew) { Text("Nowa strefa") }
        }
    }
}

@Composable
private fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(on, null)
    }

/** Names and numbers a section, or changes the one with its id; `onNew` once it is there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionSheet(snapshot: Snapshot, section: GardenSection, onClose: () -> Unit, onNew: () -> Unit) {
    val ui = LocalUi.current
    val known = snapshot.garden.sections.any { it.id == section.id }
    var number by remember { mutableStateOf("${section.number}") }
    var name by remember { mutableStateOf(section.name.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val wanted = number.toIntOrNull()?.takeIf { it in 1..999 }
    val taken = snapshot.garden.sections.any { it.number == wanted && it.id != section.id }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (known) "Zmień strefę" else "Nowa strefa", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    number, { number = it.filter(Char::isDigit).take(3) }, Modifier.width(96.dp), label = { Text("Numer") }, singleLine = true, isError = wanted == null || taken,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    name, { name = it.take(100) }, Modifier.weight(1f), label = { Text("Nazwa (opcjonalnie)") }, placeholder = { Text("Np. Warzywnik") },
                    singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            if (taken) Text("Strefa z tym numerem już jest.", color = Clay)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Button(
                    {
                        problem = null
                        ui.act({ onClose(); if (!known) onNew() }, { problem = it }) { ui.app.gardens.saveSection(section.copy(number = wanted!!, name = name.trim().ifEmpty { null }), new = !known) }
                    },
                    enabled = !ui.busy && wanted != null && !taken,
                ) { Text(if (known) "Zapisz" else "Dalej: zaznacz na planie") }
                if (known) TextButton({ deleting = true }, enabled = !ui.busy) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (deleting) Confirm("Usunąć strefę?", "${section.title}. Teren, rośliny i zdjęcia zostaną.", "Usuń", { deleting = false }) {
        ui.act(onClose, { problem = it }) { ui.app.gardens.deleteSection(section.id) }
    }
}

/** Says in which sections a species grows, without a place on the plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeciesSectionsSheet(snapshot: Snapshot, species: Species, onClose: () -> Unit) {
    val ui = LocalUi.current
    var chosen by remember { mutableStateOf(species.sectionIds) }
    var problem by remember { mutableStateOf<String?>(null) }
    val standing = remember(snapshot, species) { snapshot.garden.sectionsOf(snapshot.garden.plants.filter { it.speciesId == species.id }) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("W których strefach rośnie?", style = MaterialTheme.typography.titleLarge)
            Text("Miejsce na planie wskażesz osobno, kiedy zechcesz.", Modifier.padding(vertical = 4.dp), color = Muted)
            for (section in snapshot.garden.sections) {
                // Where its plants stand it grows anyway.
                val planted = section in standing
                val on = planted || section.id in chosen
                Row(
                    Modifier.fillMaxWidth().toggleable(on, enabled = !planted, role = Role.Checkbox) { chosen = if (it) chosen + section.id else chosen - section.id }.padding(vertical = 4.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    Checkbox(on, null, Modifier.padding(8.dp), enabled = !planted)
                    SectionDot(section)
                    Column {
                        Text(section.title)
                        if (planted) Text("rośnie tam na planie", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({ problem = null; ui.act(onClose, { problem = it }) { ui.app.gardens.putSpeciesInSections(species.id, chosen) } }, Modifier.padding(top = 8.dp), enabled = !ui.busy) { Text("Zapisz") }
        }
    }
}

/** What grows in a section and its photos, the newest first. */
@Composable
fun SectionPanel(snapshot: Snapshot, section: GardenSection, all: List<ShownPhoto>, onClose: () -> Unit, onChange: () -> Unit, onMark: () -> Unit) = Panel {
    val ui = LocalUi.current
    val plants = remember(snapshot, section) { snapshot.garden.plants.filter { snapshot.garden.sectionOf(it)?.id == section.id } }
    val unplaced = remember(snapshot, section) { snapshot.garden.withoutPlace(section) }
    val photos = remember(all, section.id) { all.inSection(section.id).asReversed() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionDot(section)
        Column(Modifier.weight(1f)) {
            Text(section.title, style = MaterialTheme.typography.titleMedium)
            val what = listOfNotNull(markCount(plants.size).takeIf { plants.isNotEmpty() }, "bez miejsca na planie: ${unplaced.size}".takeIf { unplaced.isNotEmpty() })
                .joinToString(" · ").ifEmpty { "Nic tu jeszcze nie rośnie" }.replaceFirstChar(Char::uppercase)
            Text("$what · ${if (photos.isEmpty()) "bez zdjęć" else photoCount(photos.size)}", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
    }
    if (plants.isNotEmpty() || unplaced.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for ((id, same) in plants.groupBy { it.speciesId }.toList().sortedByDescending { it.second.size }) {
            val species = snapshot.species[id] ?: continue
            AssistChip({ ui.nav.open(Screen.Page(Subject(id, same.singleOrNull()?.id))) }, { Text("${species.emoji} ${species.name}: ${markCount(same.size)}, ${species.plantsText(section)}") })
        }
        for (species in unplaced) AssistChip({ ui.nav.open(Screen.Page(Subject(species.id))) }, { Text("${species.emoji} ${species.name}: ${species.plantsText(section)}") })
    }
    if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(photos.take(PHOTOS_SHOWN), { it.photo.id }) { shown ->
            Thumb(shown, Modifier.size(72.dp)) { ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, filter = PhotoFilter(section = section.id))) }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Button({ ui.nav.open(Screen.Photos(section.id)) }) { Text("Zdjęcia") }
        OutlinedButton(onMark) { Text("Zmień granice") }
        OutlinedButton(onChange) { Text("Nazwa i numer") }
    }
}

/** How to mark a section with a finger, and the buttons that end it. */
@Composable
fun MarkingPanel(section: GardenSection, count: Int, onCancel: () -> Unit, onSave: () -> Unit) = Panel {
    val ui = LocalUi.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionDot(section)
        Text("${section.title}: $count m²", style = MaterialTheme.typography.titleMedium)
    }
    Text("Dotykaj pól albo przeciągaj po nich palcem. Zaznaczone pole dotknięte jeszcze raz wypada ze strefy. Dwoma palcami przesuniesz i powiększysz plan.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onSave, enabled = !ui.busy) { Text("Zapisz strefę") }
        TextButton(onCancel) { Text("Anuluj") }
    }
}
