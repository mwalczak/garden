package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.NOTE_ICON
import com.mwalczak.garden.data.SeasonNote
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.compared
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.firstSigns
import com.mwalczak.garden.data.nameOf
import java.time.LocalDate
import java.util.UUID

private const val SIGNS_HINT = "Zapisuj, kiedy coś zdarzyło się po raz pierwszy w roku: zakwitł krokus, przyleciała pszczoła, dojrzał pomidor, przyszedł przymrozek. " +
    "Wpisy o tej samej nazwie porównają się między latami."
private const val NOTES_HINT = "Uwagi, do których warto zajrzeć, planując kolejny sezon. Dodasz je tutaj, przy roślinie albo w wydarzeniu kalendarza. " +
    "Nie mają terminu, więc nigdy nie są zaległe."

private const val CROPS_HINT = "Nazwij skrzynię, grządkę albo część szklarni i zapisuj, co w niej rosło. Przy planowaniu kolejnych nasadzeń zobaczysz wcześniejsze uprawy."
private val SeasonsPart.hint get() = when (this) {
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
    val found = remember(snapshot.events) { firstSigns(snapshot.events) }
    val others = remember(snapshot.events) { snapshot.events.filter { !it.firstSign } }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Sezony", ui.nav::back) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                {
                    when (part) {
                        SeasonsPart.Signs -> ui.event = newEvent(LocalDate.now(), firstSign = true)
                        SeasonsPart.Notes -> ui.note = newNote()
                        SeasonsPart.Crops -> {
                            val area = snapshot.garden.areas.firstOrNull()
                            if (area == null) ui.say("Najpierw dodaj część ogrodu w przeglądarce.") else ui.bed = Bed(UUID.randomUUID().toString(), area.id, "")
                        }
                    }
                }, containerColor = Green, contentColor = Card,
            ) {
                Icon(Icons.Rounded.Add, null)
                Text(part.add, Modifier.padding(start = 8.dp))
            }
        },
    ) { inside ->
        // The last ones can be moved from under the button.
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp)) {
            item("tabs") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    for ((i, one) in SeasonsPart.entries.withIndex()) {
                        SegmentedButton(
                            part == one, { part = one }, SegmentedButtonDefaults.itemShape(i, SeasonsPart.entries.size),
                            colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                        ) { Text(one.label, maxLines = shortText) }
                    }
                }
            }
            item("hint") { Text(part.hint, Modifier.padding(vertical = 8.dp), color = Muted, style = MaterialTheme.typography.bodyMedium) }
            if (part == SeasonsPart.Crops) {
                items(snapshot.beds, { it.id }) { Box(Modifier.padding(vertical = 4.dp)) { BedCard(snapshot, it) } }
            } else if (part == SeasonsPart.Notes) {
                for ((year, ofYear) in snapshot.seasonNotes.groupBy { it.year }.toSortedMap(reverseOrder())) {
                    item("year $year") { Section("Z sezonu $year") }
                    items(ofYear, { it.id }) { NoteRow(snapshot, it, linked = true) }
                }
            } else {
                if (others.isNotEmpty()) item("mark") {
                    TextButton({ marking = true }, contentPadding = PaddingValues(0.dp)) { Text("Oznacz wydarzenie z kalendarza") }
                }
                for (sign in found) {
                    item("sign ${sign.name}") { Section(sign.name) }
                    items(sign.years, { it.event.id }) { (event, shift) ->
                        val before = sign.years.getOrNull(sign.years.indexOfFirst { it.event.id == event.id } + 1)?.event
                        val details = listOfNotNull(if (shift != null && before != null) compared(shift, before.day.year) else null, snapshot.nameOf(event.subject))
                        Fact({ Text("${event.day.year}", fontWeight = FontWeight.Bold) }, event.day.dayAndMonth(), details.joinToString(" · "), Modifier, event.notes) { ui.event = event }
                    }
                }
            }
        }
    }
    if (marking) EventPicker(others, LocalDate.now(), { marking = false }) { ui.event = it.copy(firstSign = true); marking = false }
}

fun newNote(subject: Subject = Subject(""), event: GardenEvent? = null) =
    SeasonNote(UUID.randomUUID().toString(), LocalDate.now().year, "", subject.speciesId.ifEmpty { null }, subject.plantId, event?.id)

/** Touching it opens it to change. `linked`: with what it is about, and a way there. */
@Composable
private fun NoteRow(snapshot: Snapshot, note: SeasonNote, linked: Boolean) {
    val ui = LocalUi.current
    val event = snapshot.events.firstOrNull { it.id == note.eventId }
    Column {
        Fact({ Text(NOTE_ICON) }, note.text, if (linked) "" else "z sezonu ${note.year}", Modifier) { ui.note = note }
        if (linked) {
            val about = event?.let { "${it.icon} ${it.name}, ${it.day.full()}" } ?: snapshot.nameOf(note.subject)
            if (about == null) {
                Text(WHOLE_GARDEN, Modifier.padding(start = 52.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
            } else {
                TextButton({ if (event != null) ui.event = event else ui.nav.open(Screen.Page(note.subject)) }, Modifier.padding(start = 52.dp), contentPadding = PaddingValues(0.dp)) { Text(about) }
            }
        }
    }
}

/** The conclusions about a plant, a species or an event, and a place for another one. */
@Composable
fun SeasonNotes(snapshot: Snapshot, notes: List<SeasonNote>, new: () -> SeasonNote) {
    val ui = LocalUi.current
    Column {
        Section("Wnioski na przyszły sezon") { TextButton({ ui.note = new() }) { Text("Dodaj") } }
        if (notes.isEmpty()) Text("Co zrobić inaczej za rok? Uwagi zbiorą się w menu „Sezony”.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        for (note in notes) NoteRow(snapshot, note, linked = false)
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
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("Wniosek na przyszły sezon", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                text, { text = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Wniosek") }, placeholder = { Text("Np. Posadzić pomidory w większych odstępach") },
                minLines = 2, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (note.eventId == null) SubjectField(snapshot, "Czego dotyczy", subject) { choosing = true }
            else if (event != null) Text("${event.icon} ${event.name}, ${event.day.full()}", color = Muted)
            OutlinedTextField(
                year, { year = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Z sezonu") }, singleLine = true, isError = from == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button(
                    {
                        problem = null
                        val changed = note.copy(year = from!!, text = text.trim(), speciesId = subject.speciesId.ifEmpty { null }, plantId = subject.plantId)
                        ui.act(onClose, { problem = it }) { ui.app.gardens.saveNote(changed, new = !known) }
                    },
                    enabled = !ui.busy && text.isNotBlank() && from != null,
                ) { Text("Zapisz") }
                if (known) TextButton({ ui.act(onClose, { problem = it }) { ui.app.gardens.deleteNote(note.id) } }, enabled = !ui.busy) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy wniosek?", { choosing = false }, none = true) { subject = it; choosing = false }
}
