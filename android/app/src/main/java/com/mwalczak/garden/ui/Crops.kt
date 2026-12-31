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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.BED_ICON
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.CropEntry
import com.mwalczak.garden.data.Days
import com.mwalczak.garden.data.NOTE_ICON
import com.mwalczak.garden.data.SeedStock
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Stage
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.cropEntries
import com.mwalczak.garden.data.free
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.learntAbout
import com.mwalczak.garden.data.line
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.movedTo
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.offeredTo
import com.mwalczak.garden.data.overlaps
import com.mwalczak.garden.data.plantsWithoutCrop
import com.mwalczak.garden.data.repeated
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.stateOf
import com.mwalczak.garden.data.taken
import java.time.LocalDate
import java.util.UUID

private const val YEARS_SHOWN = 4
private const val ENTRIES_OFFERED = 30

/** A new crop has no species yet, or is known from the plan. */
fun newCrop(bed: Bed, year: Int) = Crop(UUID.randomUUID().toString(), bed.id, "", year)

private fun List<Crop>.byYear() = groupBy { it.year }.toSortedMap(reverseOrder())

/** One of the beds with when it is taken, and what grew there in the latest years; touching it opens its whole history. */
@Composable
fun BedCard(snapshot: Snapshot, bed: Bed, period: Period) {
    val ui = LocalUi.current
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Card).clickable { ui.nav.open(Screen.BedHistory(bed.id)) }.padding(16.dp, 12.dp)) {
        Text(bed.title, style = MaterialTheme.typography.titleMedium)
        Text(snapshot.area(bed.areaId)?.name.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (bed.words.isEmpty()) TextButton({ ui.bed = bed }, contentPadding = PaddingValues(0.dp)) { Text("Dodaj nazwę") }
        BedTimeline(snapshot, bed, period)
        if (bed.crops.isEmpty()) Text("Nic jeszcze nie zapisano.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        for ((year, crops) in bed.crops.byYear().entries.take(YEARS_SHOWN)) Text("$year: ${snapshot.line(crops)}", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What grew in a bed by year, and what is planned there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BedScreen(snapshot: Snapshot, id: String) {
    val ui = LocalUi.current
    val bed = snapshot.beds.firstOrNull { it.id == id }
    LaunchedEffect(bed == null) { if (bed == null && ui.nav.current == Screen.BedHistory(id)) ui.nav.leave() }
    if (bed == null) return
    val today = LocalDate.now()
    val plants = remember(snapshot, bed) { snapshot.plantsWithoutCrop(bed) }
    val entries = remember(snapshot) { snapshot.cropEntries() }
    val period = rememberPeriod()
    var open by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(bed.title, ui.nav::back) {
                IconButton({ ui.bed = bed }) { Icon(Icons.Rounded.Edit, "Zmień nazwę") }
                Box {
                    IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
                    DropdownMenu(open, { open = false }, containerColor = Card) {
                        DropdownMenuItem({ Text(if (bed.place == null) "Zaznacz na planie" else "Przesuń na planie") }, { open = false; ui.nav.placeBed(bed.id) })
                        DropdownMenuItem({ Text("Usuń miejsce", color = MaterialTheme.colorScheme.error) }, { open = false; deleting = true })
                    }
                }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item("about") {
                Column {
                    Text(listOfNotNull(snapshot.area(bed.areaId)?.name, bed.place?.size ?: "nie zaznaczono na planie").joinToString(", "), color = Muted)
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AddAction("Dodaj uprawę", label = "Dodaj uprawę") { ui.crop = newCrop(bed, today.year) }
                        OutlinedButton({ ui.crop = newCrop(bed, today.year + 1) }) { Text("Zaplanuj na ${today.year + 1}") }
                        if (bed.words.isEmpty()) OutlinedButton({ ui.bed = bed }) { Text("Dodaj nazwę") }
                        if (bed.place == null) OutlinedButton({ ui.nav.placeBed(bed.id) }) { Text("Zaznacz na planie") }
                    }
                }
            }
            item("timeline") {
                Column {
                    Section("Oś czasu", info = "Pasek pokazuje, kiedy uprawa zajmuje miejsce. Dotknij go, żeby zmienić daty, a wolnego miejsca, żeby coś na nie zaplanować. Uprawa bez daty końca zajmuje miejsce do końca sezonu. Plan nie zmienia historii nasadzeń na planie ogrodu.")
                    PeriodBar(period)
                    BedTimeline(snapshot, bed, period, planned = true)
                }
            }
            if (plants.isNotEmpty()) item("plants") {
                Column {
                    Section("Rosną tu na planie")
                    for ((crop, count) in plants) {
                        val species = snapshot.species[crop.speciesId]
                        Fact({ Text(species?.emoji.orEmpty()) }, species?.name.orEmpty() + if (count > 1) " × $count" else "", listOfNotNull(crop.days, "dodaj do historii").joinToString(" · "), Modifier, end = { CorrectButton(species) }) {
                            ui.crop = crop.copy(id = UUID.randomUUID().toString())
                        }
                    }
                }
            }
            if (bed.crops.isEmpty()) item("none") { Text("Zapisz, co tu rosło albo rośnie. Przy planowaniu kolejnych nasadzeń zobaczysz wcześniejsze uprawy.", Modifier.padding(top = 16.dp), color = Muted) }
            for ((year, crops) in bed.crops.byYear()) {
                item("year $year") { Section("$year") }
                items(crops, { it.id }) { crop -> CropCard(snapshot, crop, entries.of(crop), today) }
            }
        }
    }
    if (deleting) Confirm("Usunąć miejsce?", if (bed.crops.isEmpty()) "Zniknie z listy i z planu." else "Zniknie razem z całą historią upraw. Tego nie da się cofnąć.", "Usuń", { deleting = false }) {
        ui.act { ui.app.gardens.deleteBed(bed.id) }
    }
}

/** One crop with when it grows, what stage it is and its entries in the calendar; touching it opens the form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CropCard(snapshot: Snapshot, crop: Crop, entries: List<CropEntry>, today: LocalDate) {
    val ui = LocalUi.current
    val species = snapshot.species[crop.speciesId]
    Surface({ ui.crop = crop }, Modifier.fillMaxWidth().padding(bottom = 12.dp), shape = MaterialTheme.shapes.large, color = Card) {
        Column(Modifier.padding(start = 16.dp, top = NEAR, end = NEAR, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(species?.emoji ?: "🌱", fontSize = 28.sp)
                Text(species?.name ?: "Roślina", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                CorrectButton(species)
            }
            Column(Modifier.padding(end = 12.dp), Arrangement.spacedBy(NEAR)) {
                Text(crop.fullDays ?: "Bez dat")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp, 6.dp).stage(crop.stage))
                        Text(crop.stage.label, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(snapshot.stateOf(crop, today).label, color = Muted, style = MaterialTheme.typography.bodyMedium)
                    if (crop.companion) Text("🤝 współuprawa", style = MaterialTheme.typography.bodyMedium)
                }
                crop.notes?.let { LongText(it) }
            }
            // One link needs no name of what it leads to.
            for (entry in entries) TextButton({ openEntry(ui, snapshot, entry) }, contentPadding = PaddingValues(0.dp)) {
                Text(if (entries.size == 1) "Zobacz wpis w kalendarzu" else "Zobacz w kalendarzu: ${entry.what}")
            }
        }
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
    var name by remember { mutableStateOf(bed.words) }
    var area by remember { mutableStateOf(bed.areaId) }
    var problem by remember { mutableStateOf<String?>(null) }
    // A place may keep only its picture, as it did before.
    val pictured = bed.name.isNotEmpty() && bed.icon != BED_ICON
    val saving = Saving(name.isNotBlank() || pictured, problem = problem) {
        problem = null
        ui.act({ onClose(); if (!known) ui.nav.open(Screen.BedHistory(bed.id)) }, { problem = it }) {
            ui.app.gardens.saveBed(bed.named(name).copy(areaId = area, place = bed.place.takeIf { area == bed.areaId }), new = !known)
        }
    }
    EditSheet(if (known) "Zmień miejsce" else "Nowe miejsce na uprawy", listOf(name, area), onClose, saving) {
        TextField(name, { name = it }, "Nazwa skrzyni lub grządki", 100, "Np. Skrzynia przy tarasie", needed = "Podaj nazwę.".takeUnless { pictured })
        if (pictured) Text("Ikona ${bed.icon} zostanie przed nazwą.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (snapshot.garden.areas.size > 1) {
            Text("Część ogrodu", color = Muted, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in snapshot.garden.areas) FilterChip(one.id == area, { area = one.id }, { Text(one.name) })
            }
        }
        if (known && area != bed.areaId && bed.place != null) Text("W nowej części trzeba będzie zaznaczyć miejsce na planie od nowa.", color = Clay)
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
    // As the first day of the crop until another one is chosen.
    var workOn by remember { mutableStateOf<LocalDate?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val season = year.toIntOrNull()?.takeIf { it in 1900..2200 }
    val now = crop.copy(year = season ?: first.year)
    val others = bed.crops.filter { it.id != crop.id }
    val wrong = now.grownFrom != null && now.grownTo != null && now.grownFrom > now.grownTo
    val deletion = if (known) "Usuń" to {
        problem = null
        ui.act({ onClose(); ui.undoable("Usunięto uprawę.") { ui.app.gardens.saveCrop(crop) } }, { problem = it }) { ui.app.gardens.deleteCrop(crop) }
    } else null
    val clashes = bed.overlaps(now)
    fun save(then: () -> Unit) {
        problem = null
        val saved = now.copy(notes = now.notes?.trim()?.ifEmpty { null })
        ui.act({ onClose(); then() }, { problem = it }) {
            ui.app.gardens.saveCrop(saved)
            val from = workOn ?: saved.grownFrom
            if (from != null) work?.let { kind ->
                val task = ui.app.gardens.workOfCrop(bed, saved, kind, from)
                // It isn't added again when linking it failed.
                work = null
                crop = crop.copy(taskIds = crop.taskIds + task.id)
                ui.app.gardens.saveCrop(saved.copy(taskIds = saved.taskIds + task.id))
            }
        }
    }
    // One crop after another: the next one begins when this one ends.
    val withNext: @Composable ((() -> Unit) -> Unit) -> Unit = { submit ->
        val end = now.grownTo
        OutlinedButton({ submit { save { if (end != null) ui.crop = newCrop(bed, end.plusDays(1).year).copy(grownFrom = end.plusDays(1)) } } }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Zapisz i zaplanuj następną") }
    }
    val saving = Saving(crop.speciesId.isNotEmpty() && season != null && !wrong, problem = problem, other = withNext.takeIf { now.grownTo != null && !wrong }, deletion = deletion) { save {} }
    EditSheet(bed.title, listOf(crop, year, work, workOn), onClose, saving) {
        WithCorrection(snapshot.species[crop.speciesId]) { ChoiceField("Co rośnie", snapshot.nameOf(Subject(crop.speciesId)) ?: "Wybierz roślinę", Icons.Rounded.ArrowDropDown, Modifier.weight(1f)) { choosing = true } }
        Lacking(crop.speciesId.isEmpty(), "Wybierz, co rośnie.")
        Learnt(snapshot, crop.speciesId, now.year)
        OutlinedTextField(
            year, { year = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Sezon") }, singleLine = true, isError = season == null, supportingText = notYear(season),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        val again = if (crop.speciesId.isEmpty()) emptyList() else bed.repeated(now, snapshot.garden.cropRestYears)
        if (again.isNotEmpty()) Column {
            Text("Ta sama uprawa była tu w ${again.joinToString()}.", color = Clay, fontWeight = FontWeight.Bold)
            val rest = snapshot.garden.cropRestYears
            Text("W płodozmianie warto odczekać ${count(rest, "rok", "lata", "lat")}, więc najwcześniej w ${again.first() + rest + 1}. Możesz zmienić sezon albo zapisać mimo to.", style = MaterialTheme.typography.bodyMedium)
        }
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(GreenSoft).padding(12.dp)) {
            Text("Co rosło tu wcześniej", fontWeight = FontWeight.Bold)
            val before = others.filter { it.year < now.year }.byYear().entries.take(YEARS_SHOWN)
            for ((past, crops) in before) Text("$past: ${snapshot.line(crops)}")
            if (before.isEmpty()) Text("Nie zapisano wcześniejszych upraw.")
            others.filter { it.year == now.year }.takeIf { it.isNotEmpty() }?.let { Text("W tym samym sezonie: ${snapshot.line(it)}") }
            // Without this crop, so that its own time is free too.
            val whole = Days(LocalDate.of(now.year, 1, 1), LocalDate.of(now.year, 12, 31))
            val free = remember(bed, now.year) { bed.copy(crops = others).free(whole) }
            if (others.any { it.taken != null }) Text(if (free.isEmpty()) "W ${now.year} nie ma wolnego czasu." else "Wolne w ${now.year}: ${free.joinToString { it.said(whole) }}")
        }
        snapshot.seeds.filter { it.speciesId == crop.speciesId && it.stock != SeedStock.UsedUp }.takeIf { it.isNotEmpty() }?.let { seeds ->
            Text("W banku nasion: ${seeds.joinToString { listOf(it.variety ?: "bez odmiany", it.stock.label.lowercase()).joinToString(", ") }}", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (stage in Stage.entries) FilterChip(crop.stage == stage, { crop = crop.copy(stage = stage) }, { Text(stage.label) })
        }
        snapshot.garden.growingHints.of(crop.stage)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
        // Over the winter the year is said in both, also when one of them is this year.
        val winter = now.grownFrom != null && now.grownTo != null && now.grownFrom.year != now.grownTo.year
        ClearableDayField("Początek uprawy", crop.grownFrom, "Wybierz datę", withYear = winter) {
            crop = crop.copy(grownFrom = it)
            // A new one is of the season it begins in.
            if (!known && it != null) year = "${it.year}"
        }
        ClearableDayField("Planowany koniec uprawy", crop.grownTo, "Wybierz datę", withYear = winter) { crop = crop.copy(grownTo = it) }
        if (wrong) Mistake("Koniec jest przed początkiem.")
        for (clash in clashes) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(NEAR)) {
            val end = clash.other.grownTo
            Text("Miejsce jest wtedy zajęte: ${snapshot.line(listOf(clash.other))}, ${clash.other.days}.", color = Clay, fontWeight = FontWeight.Bold)
            Text(
                "Wspólne dni: ${clash.days.said()} (${clash.days.count})." + if (end == null) " Tamta uprawa nie ma daty końca, więc liczy się do końca sezonu." else " Zmień daty albo zaznacz współuprawę, jeśli mają rosnąć razem.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (end != null && now.grownFrom != null) OutlinedButton({
                crop = crop.movedTo(end.plusDays(1))
                if (!known) year = "${end.plusDays(1).year}"
            }) { Text("Zacznij ${end.plusDays(1).short()}") }
        }
        if (clashes.isNotEmpty() || crop.companion) Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(crop.companion, role = Role.Checkbox) { crop = crop.copy(companion = it) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Checkbox(crop.companion, null)
            Column {
                Text("Współuprawa")
                Text("Celowo rośnie razem z inną, bez ostrzeżeń o wspólnych datach", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedTextField(
            crop.notes.orEmpty(), { crop = crop.copy(notes = it.take(4000).ifEmpty { null }) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        val linked = entries.of(crop)
        // Work that is linked already isn't offered again.
        val offered = listOf(TaskKind.Sowing, TaskKind.Planting).filter { kind -> snapshot.tasks.none { it.id in crop.taskIds && it.kind == kind } }
        val adding: @Composable () -> Unit = {
            if (entries.isNotEmpty()) OutlinedButton({ linking = true }) { Text(if (linked.isEmpty()) "Połącz z wpisem z kalendarza" else "Połącz z innym wpisem") }
            crop.grownFrom?.takeIf { offered.isNotEmpty() }?.let { from ->
                Text(if (linked.isEmpty()) "Wpisz też do kalendarza (opcjonalnie):" else "Wpisz do kalendarza coś nowego:", color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (kind in offered) FilterChip(work == kind, { work = if (work == kind) null else kind }, { Text("${kind.icon} ${kind.label}") })
                }
                if (work != null) DayField("Dzień: ${work?.label?.lowercase()}", workOn ?: from) { workOn = it }
            }
        }
        if (linked.isEmpty()) adding() else {
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Paper).padding(12.dp)) {
                Text("Połączono z kalendarzem", fontWeight = FontWeight.Bold)
                for (entry in linked) {
                    Text("${entry.what}, ${entry.day.full()}", Modifier.padding(top = NEAR))
                    TextButton({ crop = crop.copy(taskIds = crop.taskIds - entry.id, eventIds = crop.eventIds - entry.id) }, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Rounded.Close, null, Modifier.padding(end = NEAR).size(18.dp))
                        Text("Odłącz wpis")
                    }
                }
                Text("Po odłączeniu wpis zostaje w kalendarzu.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            Details("Dodaj inną czynność", listOf(work?.label)) { adding() }
        }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }) { crop = crop.copy(speciesId = it.id); choosing = false }
    if (linking) EntryPicker(entries.offeredTo(now), { linking = false }) {
        // Linked by hand, it isn't added once more.
        if (work != null && snapshot.tasks.any { task -> task.id == it.id && task.kind == work }) work = null
        crop = if (it.isTask) crop.copy(taskIds = crop.taskIds + it.id) else crop.copy(eventIds = crop.eventIds + it.id)
        linking = false
    }
}

/** What was learnt about the plant in an earlier season, only to be read. */
@Composable
private fun Learnt(snapshot: Snapshot, species: String, year: Int) {
    val notes = remember(snapshot.seasonNotes, species, year) { snapshot.learntAbout(species, year) }
    if (notes.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Paper).padding(12.dp), Arrangement.spacedBy(NEAR)) {
        for (note in notes.take(3)) {
            Text("$NOTE_ICON Wniosek z sezonu ${note.year}", color = Muted, style = MaterialTheme.typography.bodyMedium)
            LongText(note.text, lines = 3)
        }
    }
}

/** Work and events of the calendar, in the given order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryPicker(entries: List<CropEntry>, onClose: () -> Unit, onPick: (CropEntry) -> Unit) {
    var search by remember { mutableStateOf("") }
    val found = remember(entries, search) { entries.filter { matches(it.text, search) }.take(ENTRIES_OFFERED) }
    Sheet("Wybierz pracę albo wydarzenie", onClose) {
        SearchField(search, { search = it }, hint = "Szukaj w kalendarzu")
        for (one in found) Text(one.text, Modifier.fillMaxWidth().clickable { onPick(one) }.padding(vertical = 12.dp))
    }
}
