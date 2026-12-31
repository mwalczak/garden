package com.mwalczak.garden.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.NOTE_ICON
import com.mwalczak.garden.data.SeasonNote
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.compared
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.firstSigns
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.summaryOf
import com.mwalczak.garden.data.yearsWritten
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

private const val SIGNS_HINT = "Zapisuj, kiedy coś zdarzyło się po raz pierwszy w roku: zakwitł krokus, przyleciała pszczoła, dojrzał pomidor, przyszedł przymrozek. " +
    "Wpisy o tej samej nazwie porównają się między latami."
private const val NOTES_HINT = "Zapisz, co warto powtórzyć lub zmienić w kolejnym sezonie."

private const val CROPS_HINT = "Nazwij skrzynię, grządkę albo część szklarni i zapisuj, co w niej rosło. Przy planowaniu kolejnych nasadzeń zobaczysz wcześniejsze uprawy."
private val SeasonsPart.hint get() = when (this) {
    SeasonsPart.Year -> null
    SeasonsPart.Signs -> SIGNS_HINT
    SeasonsPart.Notes -> NOTES_HINT
    SeasonsPart.Crops -> CROPS_HINT
}

/** What is learnt from one season for the next: when nature started, what to do otherwise, and what grew where. */
@Composable
fun SeasonsScreen(snapshot: Snapshot, screen: Screen.Seasons) {
    val ui = LocalUi.current
    var part by rememberSaveable { mutableStateOf(screen.part) }
    var marking by remember { mutableStateOf(false) }
    var year by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    /** The result of the year that is open. */
    var shown by rememberSaveable { mutableStateOf<YearPart?>(null) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    val years = remember(snapshot) { snapshot.yearsWritten() }
    val (now, before) = remember(snapshot, year) { snapshot.summaryOf(year) to snapshot.summaryOf(year - 1) }
    val found = remember(snapshot.events) { firstSigns(snapshot.events) }
    val photos = allPhotos(snapshot)
    val period = rememberPeriod()
    val others = remember(snapshot.events) { snapshot.events.filter { !it.firstSign } }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("Sezony", ui.nav::back) {
                part.add?.let { add ->
                    BarAction(add) {
                        when (part) {
                            SeasonsPart.Year -> {}
                            SeasonsPart.Signs -> ui.event = newEvent(LocalDate.now(), firstSign = true)
                            SeasonsPart.Notes -> ui.note = newNote()
                            SeasonsPart.Crops -> {
                                val area = snapshot.garden.areas.firstOrNull()
                                if (area == null) ui.say("Najpierw dodaj część ogrodu w przeglądarce.") else ui.bed = Bed(UUID.randomUUID().toString(), area.id, "")
                            }
                        }
                    }
                }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item("tabs") {
                ViewSwitch(SeasonsPart.entries.map { it.label }, part.ordinal, Modifier.fillMaxWidth()) { part = SeasonsPart.entries[it] }
            }
            part.hint?.let { hint -> item("hint") { Text(hint, Modifier.padding(vertical = 8.dp), color = Muted, style = MaterialTheme.typography.bodyMedium) } }
            if (part == SeasonsPart.Year) {
                yearSummary(snapshot, years, now, before, shown, { year = it }, { shown = it }) { editing = TaskEdit(it, null) }
            } else if (part == SeasonsPart.Crops) {
                if (snapshot.beds.isNotEmpty()) item("period") { PeriodBar(period) }
                items(snapshot.beds, { it.id }) { Box(Modifier.padding(vertical = 4.dp)) { BedCard(snapshot, it, period) } }
            } else if (part == SeasonsPart.Notes) {
                val (pinned, rest) = snapshot.seasonNotes.sortedByDescending { it.year }.partition { it.pinned }
                val groups = listOfNotNull(("Przypięte" to pinned).takeIf { pinned.isNotEmpty() }) + rest.groupBy { it.year }.map { (year, notes) -> "Z sezonu $year" to notes }
                for (group in groups) {
                    item(group.first) { Section(group.first, first = group == groups.first()) }
                    items(group.second, { it.id }) {
                        NoteCard(snapshot, it) {
                            period.span = Span.Year
                            period.month = YearMonth.of(it.year + 1, 1)
                            part = SeasonsPart.Crops
                        }
                    }
                }
            } else {
                if (others.isNotEmpty()) item("mark") {
                    TextButton({ marking = true }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Oznacz wydarzenie z kalendarza") }
                }
                for (sign in found) {
                    item("sign ${sign.name}") {
                        val today = LocalDate.now()
                        Section(sign.name, first = sign == found.first()) {
                            if (sign.years.first().event.day.year < today.year) TextButton({ ui.event = newEvent(today, firstSign = true).copy(name = sign.name).about(sign.years.first().event.subject) }) { Text("Dodaj w ${today.year}") }
                        }
                    }
                    items(sign.years, { it.event.id }) { (event, shift) ->
                        val before = sign.years.getOrNull(sign.years.indexOfFirst { it.event.id == event.id } + 1)?.event
                        val details = listOfNotNull(if (shift != null && before != null) compared(shift, before.day.year) else null, snapshot.nameOf(event.subject))
                        Fact({ Text("${event.day.year}", fontWeight = FontWeight.Bold) }, event.day.dayAndMonth(), details.joinToString(" · "), Modifier, event.notes, whole = true, { photos.firstOrNull { it.photo.eventId == event.id }?.let { Thumb(it, Modifier.size(48.dp)) } }) { ui.event = event }
                    }
                }
            }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
    if (marking) EventPicker(others, LocalDate.now(), { marking = false }) { ui.event = it.copy(firstSign = true); marking = false }
}

fun newNote(subject: Subject = Subject(""), event: GardenEvent? = null) =
    SeasonNote(UUID.randomUUID().toString(), LocalDate.now().year, "", subject.speciesId.ifEmpty { null }, subject.plantId, event?.id)

/** A conclusion with what it is about, and a way there. `onPlan` leads to the beds in the season after it. */
@Composable
private fun NoteCard(snapshot: Snapshot, note: SeasonNote, onPlan: () -> Unit) {
    val ui = LocalUi.current
    val event = snapshot.events.firstOrNull { it.id == note.eventId }
    val species = snapshot.species[note.speciesId ?: snapshot.plants[note.plantId]?.speciesId]
    val name = aboutOf(snapshot, note)
    val about: (() -> Unit)? = if (event != null) ({ ui.event = event }) else if (species != null) ({ ui.nav.open(Screen.Page(note.subject)) }) else null
    Surface(Modifier.fillMaxWidth().padding(bottom = 12.dp), MaterialTheme.shapes.large, Card, border = if (note.pinned) BorderStroke(1.5.dp, Green) else null) {
        Column(Modifier.padding(start = 16.dp, top = NEAR, bottom = NEAR)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(species?.emoji ?: event?.icon ?: NOTE_ICON, fontSize = 28.sp)
                Text(
                    if (about == null) name else "$name ›", Modifier.weight(1f).heightIn(min = 48.dp).then(if (about == null) Modifier else Modifier.clickable(role = Role.Button, onClick = about)).wrapContentHeight(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Menu("Menu wniosku") { close ->
                    DropdownMenuItem({ Text(if (note.pinned) "Odepnij" else "Przypnij") }, { close(); ui.act { ui.app.gardens.saveNote(note.copy(pinned = !note.pinned), new = false) } })
                    DropdownMenuItem({ Text("Edytuj") }, { close(); ui.note = note })
                }
            }
            Column(Modifier.padding(end = 16.dp)) {
                LongText(note.text, Modifier.padding(vertical = NEAR), lines = 6)
                TextButton(onPlan, contentPadding = PaddingValues(0.dp)) { Text("Sezon ${note.year} → Plan na ${note.year + 1}") }
            }
        }
    }
}

/** The name of what a conclusion is about. */
fun aboutOf(snapshot: Snapshot, note: SeasonNote): String {
    val species = snapshot.species[note.speciesId ?: snapshot.plants[note.plantId]?.speciesId]
    return snapshot.events.firstOrNull { it.id == note.eventId }?.let { "${it.name}, ${it.day.short()}" } ?: snapshot.nameOf(note.subject)?.removePrefix(species?.emoji.orEmpty())?.trim() ?: WHOLE_GARDEN
}

/** On the page of what it is about, or with its name; touching it opens it to change. */
@Composable
fun NoteRow(note: SeasonNote, about: String? = null) {
    val ui = LocalUi.current
    Fact({ Text(NOTE_ICON) }, note.text, listOfNotNull(about, "z sezonu ${note.year}").joinToString(" · "), Modifier) { ui.note = note }
}

/** The conclusions about a plant, a species or an event, and a place for another one. */
@Composable
fun SeasonNotes(snapshot: Snapshot, notes: List<SeasonNote>, new: () -> SeasonNote) {
    val ui = LocalUi.current
    Column {
        Section("Wnioski na przyszły sezon", info = "Co zrobić inaczej za rok? Uwagi zbiorą się w menu „Sezony”.") { TextButton({ ui.note = new() }) { Text("Dodaj") } }
        for (note in notes) NoteRow(note)
    }
}

/** Adds a conclusion for the next season, or changes one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteSheet(snapshot: Snapshot, note: SeasonNote, onClose: () -> Unit) {
    val ui = LocalUi.current
    val known = snapshot.seasonNotes.any { it.id == note.id }
    val event = snapshot.events.firstOrNull { it.id == note.eventId }
    var text by remember { mutableStateOf(note.text) }
    var year by remember { mutableStateOf("${note.year}") }
    var subject by remember { mutableStateOf(note.subject) }
    var choosing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val from = year.toIntOrNull()?.takeIf { it in 1900..2200 }
    val deletion = if (known) "Usuń" to {
        problem = null
        ui.act({ onClose(); ui.undoable("Usunięto wniosek.") { ui.app.gardens.saveNote(note, new = true) } }, { problem = it }) { ui.app.gardens.deleteNote(note.id) }
    } else null
    val saving = Saving(text.isNotBlank() && from != null, problem = problem, deletion = deletion) {
        problem = null
        val changed = note.copy(year = from!!, text = text.trim(), speciesId = subject.speciesId.ifEmpty { null }, plantId = subject.plantId)
        ui.act(onClose, { problem = it }) { ui.app.gardens.saveNote(changed, new = !known) }
    }
    EditSheet("Wniosek na przyszły sezon", listOf(text, year, subject), onClose, saving) {
        TextField(text, { text = it }, "Wniosek", 4000, "Np. Posadzić pomidory w większych odstępach", lines = 2, needed = "Napisz, co wynika z tego sezonu.")
        if (note.eventId == null) SubjectField(snapshot, "Czego dotyczy", subject) { choosing = true }
        else if (event != null) Text("${event.icon} ${event.name}, ${event.day.short()}", color = Muted)
        OutlinedTextField(
            year, { year = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Z sezonu") }, singleLine = true, isError = from == null, supportingText = notYear(from),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy wniosek?", { choosing = false }, none = true) { subject = it; choosing = false }
}
