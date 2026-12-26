package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.BED_ICON
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.CropEntry
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Stage
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.cropEntries
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.line
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.offeredTo
import com.mwalczak.garden.data.plantsWithoutCrop
import com.mwalczak.garden.data.repeated
import java.time.LocalDate
import java.util.UUID

private const val YEARS_SHOWN = 4
private const val ENTRIES_OFFERED = 30

/** A new crop has no species yet, or is known from the plan. */
fun newCrop(bed: Bed, year: Int) = Crop(UUID.randomUUID().toString(), bed.id, "", year)

private fun List<Crop>.byYear() = groupBy { it.year }.toSortedMap(reverseOrder())

/** One of the beds with what grew there in the latest years; touching it opens its whole history. */
@Composable
fun BedCard(snapshot: Snapshot, bed: Bed) {
    val ui = LocalUi.current
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Card).clickable { ui.nav.open(Screen.BedHistory(bed.id)) }.padding(16.dp, 12.dp)) {
        Text("$BED_ICON ${bed.name}", style = MaterialTheme.typography.titleMedium)
        Text(snapshot.area(bed.areaId)?.name.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium)
        for ((year, crops) in bed.crops.byYear().entries.take(YEARS_SHOWN)) Text("$year: ${snapshot.line(crops)}", style = MaterialTheme.typography.bodyMedium)
        if (bed.crops.isEmpty()) Text("Nic jeszcze nie zapisano.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What grew in a bed by year, and what is planned there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BedScreen(snapshot: Snapshot, id: String) {
    val ui = LocalUi.current
    val bed = snapshot.beds.firstOrNull { it.id == id }
    LaunchedEffect(bed == null) { if (bed == null && ui.nav.current == Screen.BedHistory(id)) ui.nav.back() }
    if (bed == null) return
    val today = LocalDate.now()
    val plants = remember(snapshot, bed) { snapshot.plantsWithoutCrop(bed) }
    val entries = remember(snapshot) { snapshot.cropEntries() }
    var open by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("$BED_ICON ${bed.name}", ui.nav::back) {
                Box {
                    IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
                    DropdownMenu(open, { open = false }, containerColor = Card) {
                        DropdownMenuItem({ Text("Zmień nazwę") }, { open = false; ui.bed = bed })
                        DropdownMenuItem({ Text(if (bed.place == null) "Zaznacz na planie" else "Przesuń na planie") }, { open = false; ui.nav.placeBed(bed.id) })
                        DropdownMenuItem({ Text("Usuń miejsce") }, { open = false; deleting = true })
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton({ ui.crop = newCrop(bed, today.year) }, containerColor = Green, contentColor = Card) {
                Icon(Icons.Rounded.Add, null)
                Text("Dodaj uprawę", Modifier.padding(start = 8.dp))
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp)) {
            item("about") {
                Column {
                    Text(listOfNotNull(snapshot.area(bed.areaId)?.name, bed.place?.size ?: "nie zaznaczono na planie").joinToString(", "), color = Muted)
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ ui.crop = newCrop(bed, today.year + 1) }) { Text("Zaplanuj na ${today.year + 1}") }
                        if (bed.place == null) OutlinedButton({ ui.nav.placeBed(bed.id) }) { Text("Zaznacz na planie") }
                    }
                }
            }
            if (plants.isNotEmpty()) item("plants") {
                Column {
                    Section("Rosną tu na planie")
                    for ((crop, count) in plants) {
                        val species = snapshot.species[crop.speciesId]
                        Fact({ Text(species?.emoji.orEmpty()) }, species?.name.orEmpty() + if (count > 1) " × $count" else "", "${crop.days ?: "data posadzenia nieznana"} · dodaj do historii", Modifier) {
                            ui.crop = crop.copy(id = UUID.randomUUID().toString())
                        }
                    }
                }
            }
            if (bed.crops.isEmpty()) item("none") { Text("Zapisz, co tu rosło albo rośnie. Przy planowaniu kolejnych nasadzeń zobaczysz wcześniejsze uprawy.", Modifier.padding(top = 16.dp), color = Muted) }
            for ((year, crops) in bed.crops.byYear()) {
                item("year $year") { Section("$year") }
                items(crops, { it.id }) { crop ->
                    val species = snapshot.species[crop.speciesId]
                    Column {
                        Fact(
                            { Text(species?.emoji.orEmpty()) }, species?.name.orEmpty(),
                            listOfNotNull(crop.stage.label, "planowane".takeIf { crop.isPlanned(today) }, crop.days, crop.seasons).joinToString(" · "), Modifier, crop.notes, whole = true,
                        ) { ui.crop = crop }
                        for (entry in entries.of(crop)) TextButton(
                            { openEntry(ui, snapshot, entry) }, Modifier.padding(start = 52.dp), contentPadding = PaddingValues(0.dp),
                        ) { Text(entry.text) }
                    }
                }
            }
        }
    }
    if (deleting) Confirm("Usunąć miejsce?", if (bed.crops.isEmpty()) "Zniknie z listy i z planu." else "Zniknie razem z całą historią upraw. Tego nie da się cofnąć.", "Usuń", { deleting = false }) {
        ui.act { ui.app.gardens.deleteBed(bed.id) }
    }
}

/** An event opens over the screen, work in its month. */
private fun openEntry(ui: Ui, snapshot: Snapshot, entry: CropEntry) {
    val event = snapshot.events.firstOrNull { it.id == entry.id }
    if (event != null) ui.event = event else ui.nav.open(Screen.Month(entry.day.withDayOfMonth(1)))
}

/** Names a bed. Where it is on the plan is shown there. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BedSheet(snapshot: Snapshot, bed: Bed, onClose: () -> Unit) {
    val ui = LocalUi.current
    val known = snapshot.beds.any { it.id == bed.id }
    var name by remember { mutableStateOf(bed.name) }
    var area by remember { mutableStateOf(bed.areaId) }
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (known) "Zmień miejsce" else "Nowe miejsce na uprawy", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                name, { name = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Nazwa skrzyni lub grządki") }, placeholder = { Text("Np. Skrzynia przy tarasie") },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (snapshot.garden.areas.size > 1) {
                Text("Część ogrodu", color = Muted, style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (one in snapshot.garden.areas) FilterChip(one.id == area, { area = one.id }, { Text(one.name) })
                }
            }
            if (known && area != bed.areaId && bed.place != null) Text("W nowej części trzeba będzie zaznaczyć miejsce na planie od nowa.", color = Clay)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                {
                    problem = null
                    ui.act({ onClose(); if (!known) ui.nav.open(Screen.BedHistory(bed.id)) }, { problem = it }) {
                        ui.app.gardens.saveBed(bed.copy(name = name.trim(), areaId = area, place = bed.place.takeIf { area == bed.areaId }), new = !known)
                    }
                },
                enabled = !ui.busy && name.isNotBlank(),
            ) { Text("Zapisz") }
        }
    }
}

/** Writes down or plans a crop, or changes one, next to what grew in the bed before. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CropSheet(snapshot: Snapshot, first: Crop, onClose: () -> Unit) {
    val ui = LocalUi.current
    val bed = snapshot.beds.firstOrNull { it.id == first.bedId } ?: return
    val known = bed.crops.any { it.id == first.id }
    val entries = remember(snapshot) { snapshot.cropEntries() }
    var crop by remember { mutableStateOf(first) }
    var year by remember { mutableStateOf("${first.year}") }
    var work by remember { mutableStateOf<TaskKind?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val season = year.toIntOrNull()?.takeIf { it in 1900..2200 }
    val now = crop.copy(year = season ?: first.year)
    val others = bed.crops.filter { it.id != crop.id }
    val wrong = now.grownFrom != null && now.grownTo != null && now.grownFrom > now.grownTo
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("$BED_ICON ${bed.name}", style = MaterialTheme.typography.titleLarge)
            ChoiceField("Co rośnie", snapshot.nameOf(Subject(crop.speciesId)) ?: "Wybierz roślinę", Icons.Rounded.ArrowDropDown) { choosing = true }
            OutlinedTextField(
                year, { year = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Sezon") }, singleLine = true, isError = season == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            val again = if (crop.speciesId.isEmpty()) emptyList() else bed.repeated(now, snapshot.garden.cropRestYears)
            if (again.isNotEmpty()) Text("Ta sama uprawa była tu w ${again.joinToString()}.", color = Clay, fontWeight = FontWeight.SemiBold)
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(GreenSoft).padding(12.dp)) {
                Text("Co rosło tu wcześniej", fontWeight = FontWeight.Bold)
                val before = others.filter { it.year < now.year }.byYear().entries.take(YEARS_SHOWN)
                for ((past, crops) in before) Text("$past: ${snapshot.line(crops)}")
                if (before.isEmpty()) Text("Nie zapisano wcześniejszych upraw.")
                others.filter { it.year == now.year }.takeIf { it.isNotEmpty() }?.let { Text("W tym samym sezonie: ${snapshot.line(it)}") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (stage in Stage.entries) FilterChip(crop.stage == stage, { crop = crop.copy(stage = stage) }, { Text(stage.label) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayButton(crop.grownFrom, "Od kiedy", clearable = true) { crop = crop.copy(grownFrom = it) }
                DayButton(crop.grownTo, "Do kiedy", clearable = true) { crop = crop.copy(grownTo = it) }
            }
            if (wrong) Text("Koniec jest przed początkiem.", color = MaterialTheme.colorScheme.error)
            OutlinedTextField(
                crop.notes.orEmpty(), { crop = crop.copy(notes = it.take(4000).ifEmpty { null }) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            for (entry in entries.of(crop)) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.text, Modifier.weight(1f))
                IconButton({ crop = crop.copy(taskIds = crop.taskIds - entry.id, eventIds = crop.eventIds - entry.id) }) { Icon(Icons.Rounded.Close, "Odłącz") }
            }
            if (entries.isNotEmpty()) OutlinedButton({ linking = true }) { Text("Połącz z wpisem z kalendarza") }
            crop.grownFrom?.let { from ->
                Text("Wpisz też do kalendarza na ${from.dayAndMonth()}:", color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (kind in listOf(TaskKind.Sowing, TaskKind.Planting)) FilterChip(work == kind, { work = if (work == kind) null else kind }, { Text("${kind.icon} ${kind.label}") })
                }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button(
                    {
                        problem = null
                        val saved = now.copy(notes = now.notes?.trim()?.ifEmpty { null })
                        ui.act(onClose, { problem = it }) {
                            ui.app.gardens.saveCrop(saved)
                            val from = saved.grownFrom
                            work?.takeIf { from != null }?.let { kind ->
                                val task = ui.app.gardens.workOfCrop(bed, saved, kind)
                                // It isn't added again when linking it failed.
                                work = null
                                crop = crop.copy(taskIds = crop.taskIds + task.id)
                                ui.app.gardens.saveCrop(saved.copy(taskIds = saved.taskIds + task.id))
                            }
                        }
                    },
                    enabled = !ui.busy && crop.speciesId.isNotEmpty() && season != null && !wrong,
                ) { Text("Zapisz") }
                if (known) TextButton({ ui.act(onClose, { problem = it }) { ui.app.gardens.deleteCrop(crop) } }, enabled = !ui.busy) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }) { crop = crop.copy(speciesId = it.id); choosing = false }
    if (linking) EntryPicker(entries.offeredTo(now), { linking = false }) {
        crop = if (it.isTask) crop.copy(taskIds = crop.taskIds + it.id) else crop.copy(eventIds = crop.eventIds + it.id)
        linking = false
    }
}

/** Work and events of the calendar, in the given order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryPicker(entries: List<CropEntry>, onClose: () -> Unit, onPick: (CropEntry) -> Unit) {
    var search by remember { mutableStateOf("") }
    val found = remember(entries, search) { entries.filter { matches(it.text, search) }.take(ENTRIES_OFFERED) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp)) {
            Text("Wybierz pracę albo wydarzenie", style = MaterialTheme.typography.titleLarge)
            SearchField(search, { search = it }, hint = "Szukaj w kalendarzu")
            for (one in found) Text(one.text, Modifier.fillMaxWidth().clickable { onPick(one) }.padding(vertical = 12.dp))
        }
    }
}
