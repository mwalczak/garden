package com.mwalczak.garden.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.notices.Mode
import com.mwalczak.garden.notices.NoticeKind
import com.mwalczak.garden.notices.Reminder
import com.mwalczak.garden.notices.Repeat
import com.mwalczak.garden.notices.clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.launch
/** What the user wants to be reminded of, in the order it comes. */
@Composable
fun RemindersScreen(snapshot: Snapshot, zone: ZoneId = ZoneId.systemDefault()) {
    val ui = LocalUi.current
    val garden = snapshot.garden.id
    val all = ui.notices.reminders.collectAsStateWithLifecycle().value.filter { it.garden == garden }
    val settings = ui.notices.settings.collectAsStateWithLifecycle().value
    val permission = rememberPermission()
    val now = System.currentTimeMillis()
    var editing by remember { mutableStateOf<Reminder?>(null) }
    fun new() = Reminder(UUID.randomUUID().toString(), garden, "", LocalDate.now(), 8 * 60)
    fun change(id: String, update: (Reminder) -> Reminder) {
        ui.notices.change(id, update)
        ui.app.background.launch { ui.app.notifier.run() }
    }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Moje przypomnienia", ui.nav::back) { BarAction("Dodaj przypomnienie") { editing = new() } } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (all.isEmpty()) item("nothing") { Empty("Przypomnij sobie o czymkolwiek w ogrodzie, na przykład „Sprawdź wilgotność w skrzyniach” co 3 dni o 8:00. Przypomnienia są tylko na tym telefonie i działają bez internetu.") { Button({ editing = new() }) { Text("Dodaj przypomnienie") } } }
            else if (!settings.on || settings.choice(garden, NoticeKind.Own).mode == Mode.Off || !permission.allowed) item("off") {
                Column(Modifier.padding(vertical = BESIDE), Arrangement.spacedBy(BESIDE)) {
                    Mistake("Przypomnienia są teraz wyłączone w ustawieniach powiadomień.")
                    Button({ ui.wants(garden, NoticeKind.Own); permission.ask(); if (!ui.app.notifier.allowed) ui.nav.open(Screen.NoticeSettings) }) { Text("Włącz") }
                }
            }
            val (ahead, over) = all.map { it to it.next(now, zone) }.partition { it.second != null }
            items(ahead.sortedBy { it.second!!.second }, { it.first.id }) { (one, next) -> ReminderRow(snapshot, one, next, zone, Modifier.animateItem(), ::change) { editing = one } }
            if (over.isNotEmpty()) item("over") { Section("Wstrzymane i zakończone") }
            items(over, { it.first.id }) { (one) -> ReminderRow(snapshot, one, null, zone, Modifier.animateItem(), ::change) { editing = one } }
        }
    }
    editing?.let { old ->
        key(old.id) {
            ReminderSheet(snapshot, old, all.any { it.id == old.id }, { editing = null }) {
                ui.wants(garden, NoticeKind.Own)
                permission.ask()
            }
        }
    }
}

/** What a reminder is about, by the names of the garden; null for the garden itself. */
private fun Snapshot.nameOf(one: Reminder): String? = placeOf(Task("", TaskKind.Other, dueOn = one.first, speciesId = one.speciesId, plantId = one.plantId, sectionId = one.sectionId)) ?: equipment.firstOrNull { it.id == one.equipmentId }?.title

@Composable
private fun ReminderRow(snapshot: Snapshot, one: Reminder, next: Pair<LocalDate, Long>?, zone: ZoneId, modifier: Modifier, onChange: (String, (Reminder) -> Reminder) -> Unit, onEdit: () -> Unit) {
    val ui = LocalUi.current
    var open by remember { mutableStateOf(false) }
    val at = next?.let { Instant.ofEpochMilli(it.second).atZone(zone) }
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onEdit).padding(vertical = NEAR), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(one.text, style = MaterialTheme.typography.titleMedium)
            val when_ = when {
                one.paused -> "Wstrzymane"
                at == null -> "Zakończone"
                else -> "${at.toLocalDate().relative().replaceFirstChar { it.uppercase() }} o ${clock(at.hour * 60 + at.minute)}" + if (one.moved[next.first] != null) ", odłożone" else ""
            }
            Text(listOfNotNull(when_, one.describe().takeIf { one.repeat != Repeat.Once }, snapshot.nameOf(one)).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Box {
            IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Działania: ${one.text}") }
            DropdownMenu(open, { open = false }, containerColor = Card) {
                @Composable
                fun Item(name: String, action: () -> Unit) = DropdownMenuItem({ Text(name) }, { open = false; action() })
                if (next != null) {
                    val (day, moment) = next
                    Item("Wykonano") { onChange(one.id) { it.copy(done = it.done + day) }; ui.undoable("Zaznaczono jako wykonane.") { onChange(one.id) { it.copy(done = it.done - day) } } }
                    Item("Odłóż o godzinę") { onChange(one.id) { it.copy(moved = it.moved + (day to maxOf(moment, System.currentTimeMillis()) + 3_600_000)) } }
                    Item("Odłóż o dzień") { onChange(one.id) { it.copy(moved = it.moved + (day to Instant.ofEpochMilli(moment).atZone(zone).plusDays(1).toInstant().toEpochMilli())) } }
                    if (one.repeat != Repeat.Once) Item("Pomiń tylko to") { onChange(one.id) { it.copy(skipped = it.skipped + day) }; ui.undoable("Pominięto ${day.relative()}.") { onChange(one.id) { it.copy(skipped = it.skipped - day) } } }
                }
                if (one.paused) Item("Wznów") { onChange(one.id) { it.copy(paused = false, since = System.currentTimeMillis()) } } else if (next != null) Item("Wstrzymaj") { onChange(one.id) { it.copy(paused = true) } }
                Item("Usuń") {
                    ui.notices.delete(one.id)
                    ui.app.background.launch { ui.app.notifier.run() }
                    ui.undoable("Usunięto przypomnienie.") { ui.notices.save(one); ui.app.notifier.run() }
                }
            }
        }
    }
}

private val EVERY = listOf(Repeat.Once to "raz", Repeat.Days to "co kilka dni", Repeat.Weeks to "co tydzień", Repeat.Months to "co miesiąc", Repeat.Years to "co rok")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderSheet(snapshot: Snapshot, old: Reminder, known: Boolean, onClose: () -> Unit, onSaved: () -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(old.text) }
    var first by remember { mutableStateOf(old.first) }
    var at by remember { mutableIntStateOf(old.at) }
    /** Every day is every one day. */
    var repeat by remember { mutableStateOf(old.repeat) }
    var every by remember { mutableStateOf("${if (old.repeat == Repeat.Days) old.every else 1}") }
    var subject by remember { mutableStateOf(if (old.speciesId == null && old.plantId == null) null else Subject(old.speciesId.orEmpty(), old.plantId)) }
    var section by remember { mutableStateOf(old.sectionId) }
    var tool by remember { mutableStateOf(old.equipmentId) }
    var choosing by remember { mutableStateOf(false) }
    val days = every.toIntOrNull()?.takeIf { it in 1..365 }
    val soon = LocalDateTime.of(first, LocalTime.of(at / 60, at % 60)) > LocalDateTime.now()
    val ready = text.isNotBlank() && (repeat != Repeat.Days || days != null) && (repeat != Repeat.Once || soon)
    val saving = Saving(ready) {
        val new = old.copy(
            text = text.trim(), first = first, at = at, repeat = repeat, every = if (repeat == Repeat.Days) days!! else 1,
            speciesId = subject?.speciesId?.ifEmpty { null }, plantId = subject?.plantId, sectionId = section, equipmentId = tool, paused = false, since = System.currentTimeMillis(),
        )
        // With other days, what was said of the old ones means nothing.
        ui.notices.save(if (new.first == old.first && new.repeat == old.repeat && new.every == old.every && new.at == old.at) new else new.copy(done = emptySet(), skipped = emptySet(), moved = emptyMap()))
        onClose()
        onSaved()
    }
    EditSheet(if (known) "Zmień przypomnienie" else "Nowe przypomnienie", listOf(text, first, at, repeat, every, subject, section, tool), onClose, saving) {
        OutlinedTextField(
            text, { text = it.take(300) }, Modifier.fillMaxWidth(), label = { Text("O czym przypomnieć?") }, isError = text.isBlank() && LocalTried.current,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            DayField(if (repeat == Repeat.Once) "Dzień" else "Od dnia", first, Modifier.weight(1f)) { first = it }
            TimeField("Godzina", at, Modifier.weight(1f)) { at = it }
        }
        Lacking(repeat == Repeat.Once && !soon, "Ta chwila już minęła. Wybierz późniejszą.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            FilterChip(repeat == Repeat.Once, { repeat = Repeat.Once }, { Text("raz") })
            FilterChip(repeat == Repeat.Days && every == "1", { repeat = Repeat.Days; every = "1" }, { Text("codziennie") })
            FilterChip(repeat == Repeat.Days && every != "1", { if (repeat != Repeat.Days || every == "1") every = "3"; repeat = Repeat.Days }, { Text("co kilka dni") })
            for ((kind, name) in EVERY.drop(2)) FilterChip(repeat == kind, { repeat = kind }, { Text(name) })
        }
        if (repeat == Repeat.Days && every != "1") OutlinedTextField(
            every, { every = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(), label = { Text("Co ile dni") }, singleLine = true, isError = days == null && LocalTried.current, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        val about = Reminder("", "", "", first, 0, speciesId = subject?.speciesId?.ifEmpty { null }, plantId = subject?.plantId, sectionId = section, equipmentId = tool)
        Details("Czego dotyczy", listOf(snapshot.nameOf(about) ?: "Roślina, strefa lub sprzęt, jeśli chcesz")) {
            // It is about one thing at most, which opens from the notification.
            ChoiceField("Roślina", subject?.let { s -> snapshot.plants[s.plantId]?.let(snapshot::labelOf) ?: snapshot.species[s.speciesId]?.let { "${it.emoji} ${it.name}" } } ?: "Dowolna", Icons.Rounded.ArrowDropDown) { choosing = true }
            SectionField(snapshot, section) { section = it; if (it != null) { subject = null; tool = null } }
            val tools = snapshot.equipment.filter { it.status != EquipmentStatus.Retired || it.id == tool }
            if (tools.isNotEmpty()) Labelled("Sprzęt") { Pick("Wybierz", "Bez sprzętu", tools.map { it.id to it.title }, tool) { tool = it; if (it != null) { subject = null; section = null } } }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy przypomnienie?", { choosing = false }) {
        subject = it.takeIf { s -> s.speciesId.isNotEmpty() }
        if (subject != null) { section = null; tool = null }
        choosing = false
    }
}
