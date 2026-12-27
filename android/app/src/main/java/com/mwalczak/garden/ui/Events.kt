package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.NOTE_ICON
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.caption
import com.mwalczak.garden.data.cropsOf
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.picturesOf
import com.mwalczak.garden.data.firstSigns
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.abs

/** How many events to choose from are shown at once, the closest to the day first. */
private const val OFFERED = 20

/**
 * Whether photos taken on a `day` are shown in the calendar as an event, and which: one that is there already, or a new one,
 * of which only the name is asked for. The rest comes from the photos, see `filled`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventFields(snapshot: Snapshot, event: GardenEvent?, day: LocalDate?, onChange: (GardenEvent?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val known = snapshot.events.firstOrNull { it.id == event?.id }
    val offered = (snapshot.events.filter { it.day == day } + listOfNotNull(known)).distinctBy { it.id }
    fun new() = newEvent(day ?: LocalDate.now())
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(event != null, role = Role.Checkbox) { onChange(if (it) offered.firstOrNull() ?: new() else null) },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Checkbox(event != null, null)
            Text("Dodaj do kalendarza")
        }
        if (event == null) return@Column
        val elsewhere = snapshot.events.size > offered.size
        if (offered.isNotEmpty() || elsewhere) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in offered) {
                    FilterChip(one.id == event.id, { onChange(one) }, { Text("${one.icon} ${one.name}" + if (one.day == day) "" else ", ${one.day.full()}") })
                }
                FilterChip(known == null, { if (known != null) onChange(new()) }, { Text("Nowe wydarzenie") })
                if (elsewhere) FilterChip(false, { choosing = true }, { Text("Z innego dnia") })
            }
        }
        if (known == null) EventName(event.name) { onChange(event.copy(name = it)) }
    }
    if (choosing) EventPicker(snapshot.events, day ?: LocalDate.now(), { choosing = false }) { onChange(it); choosing = false }
}

/** One not in the calendar yet, without a name. */
fun newEvent(day: LocalDate, firstSign: Boolean = false) = GardenEvent(UUID.randomUUID().toString(), "", day, firstSign = firstSign)

/** An event that isn't in the calendar yet, with the rest of what its photos say; null for one that is. */
fun Snapshot.filled(event: GardenEvent?, day: LocalDate?, notes: String?, subject: Subject): GardenEvent? =
    event?.takeIf { e -> events.none { it.id == e.id } }?.about(subject)?.let { it.copy(name = it.name.trim(), day = day ?: it.day, notes = notes) }

/** Whether the choice made in `EventFields` can be saved. */
val GardenEvent?.ready get() = this == null || name.isNotBlank()

/** One of the events in the calendar, the closest to a day first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventPicker(events: List<GardenEvent>, near: LocalDate, onClose: () -> Unit, onPick: (GardenEvent) -> Unit) {
    var search by remember { mutableStateOf("") }
    val found = remember(events, near, search) {
        events.filter { matches("${it.name} ${it.notes.orEmpty()}", search) }.sortedBy { abs(ChronoUnit.DAYS.between(it.day, near)) }.take(OFFERED)
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp)) {
            Text("Wybierz wydarzenie", style = MaterialTheme.typography.titleLarge)
            if (events.size > OFFERED) SearchField(search, { search = it }, hint = "Szukaj wydarzenia")
            for (one in found) Column(Modifier.fillMaxWidth().clickable { onPick(one) }.padding(vertical = 8.dp)) {
                Text("${one.icon} ${one.name}", style = MaterialTheme.typography.titleMedium)
                Text(one.day.full(), color = Muted)
            }
        }
    }
}

@Composable
private fun EventName(name: String, onName: (String) -> Unit) = OutlinedTextField(
    name, { onName(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text("Nazwa wydarzenia") }, placeholder = { Text("Np. Pierwszy śnieg") },
    singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
private fun EventTexts(name: String, onName: (String) -> Unit, day: LocalDate, onDay: (LocalDate) -> Unit, notes: String, onNotes: (String) -> Unit) {
    EventName(name, onName)
    DayField("Data wydarzenia", day) { onDay(it) }
    OutlinedTextField(
        notes, { onNotes(it.take(4000)) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** An event of the calendar with its photos, to look at and to change, or a new one. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventSheet(snapshot: Snapshot, event: GardenEvent, onClose: () -> Unit) {
    val ui = LocalUi.current
    val photos = photosOf(snapshot, event)
    // It may be opened with a change already made in it.
    val stored = snapshot.events.firstOrNull { it.id == event.id }
    var firstSign by remember { mutableStateOf(event.firstSign) }
    var name by remember { mutableStateOf(event.name) }
    var day by remember { mutableStateOf(event.day) }
    var notes by remember { mutableStateOf(event.notes.orEmpty()) }
    var subject by remember { mutableStateOf(event.subject) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun save(then: () -> Unit) {
        problem = null
        val changed = event.about(subject).copy(name = name.trim(), day = day, notes = notes.trim().ifEmpty { null }, firstSign = firstSign)
        // Without changes, a photo can be added without a connection too.
        if (changed == stored) {
            onClose()
            return then()
        }
        val about = if (subject.plantId != null) "plant_id" to subject.plantId else "species_id" to subject.speciesId.ifEmpty { null }
        ui.act({ onClose(); then() }, { problem = it }) {
            if (stored == null) ui.app.gardens.createEvent(changed)
            else ui.app.gardens.updateEvent(event, body("name" to changed.name, "day" to day, "notes" to changed.notes, "first_sign" to firstSign, about))
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text(if (stored != null) "Wydarzenie" else if (event.firstSign) "Pierwsza oznaka sezonu" else "Nowe wydarzenie", style = MaterialTheme.typography.titleLarge)
            Pictures(snapshot, photos, About(eventId = event.id), said = event.notes, onOpen = onClose)
            EventTexts(name, { name = it }, day, { day = it }, notes) { notes = it }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(firstSign, role = Role.Checkbox) { firstSign = it },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Checkbox(firstSign, null)
                Column {
                    Text("Pierwsza oznaka sezonu")
                    Text("Porówna się z tą samą nazwą w innych latach", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            val known = remember(snapshot.events) { firstSigns(snapshot.events).map { it.name } }.filter { it != name }
            if (firstSign && known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in known) FilterChip(false, { name = one }, { Text(one) })
            }
            SubjectField(snapshot, "Czego dotyczy", subject) { choosing = true }
            OutlinedButton({ save { ui.nav.open(Screen.Camera(subject, About(eventId = event.id))) } }, enabled = !ui.busy && name.isNotBlank()) { Text("Dodaj zdjęcie") }
            // The server must have the event first.
            if (stored != null) SeasonNotes(snapshot, snapshot.seasonNotes.filter { it.eventId == event.id }) { newNote(event = event) }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button({ save {} }, enabled = !ui.busy && name.isNotBlank()) { Text("Zapisz") }
                // One with photos still to be sent would come back with them.
                if (stored != null && photos.none { it.pending != null }) TextButton({ deleting = true }) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy wydarzenie?", { choosing = false }, none = true) { subject = it; choosing = false }
    if (deleting) Confirm("Usunąć wydarzenie?", "Zniknie z kalendarza, a jego zdjęcia zostaną w ogrodzie.", "Usuń", { deleting = false }) {
        ui.act(onClose) { ui.app.gardens.deleteEvent(event.id) }
    }
}

@Composable
private fun photosOf(snapshot: Snapshot, event: GardenEvent): List<ShownPhoto> {
    val all = allPhotos(snapshot)
    return remember(all, event.id) { all.filter { it.photo.eventId == event.id } }
}

/** An event in a day or a month, with its photos; touching it opens it. */
@Composable
fun EventRow(snapshot: Snapshot, event: GardenEvent, modifier: Modifier) {
    val ui = LocalUi.current
    val photos = photosOf(snapshot, event)
    Column(modifier) {
        Fact(
            { Text(event.icon) }, event.name, listOfNotNull(event.day.full(), "pierwsza oznaka sezonu".takeIf { event.firstSign }, snapshot.nameOf(event.subject)).joinToString(" · "), Modifier, event.notes, whole = true,
        ) { ui.event = event }
        for (crop in snapshot.cropsOf(event.id)) Text(crop, Modifier.padding(start = 52.dp, bottom = 4.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
        for (note in snapshot.seasonNotes) if (note.eventId == event.id) {
            Text("$NOTE_ICON Na przyszły sezon: ${note.text}", Modifier.padding(start = 52.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium)
        }
        Pictures(snapshot, photos, About(eventId = event.id), Modifier.padding(start = 52.dp), said = event.notes)
    }
}

/** The photos taken on a day and those of its work, but for those shown with its events. */
@Composable
fun DayPictures(snapshot: Snapshot, day: LocalDate, modifier: Modifier = Modifier) {
    val all = allPhotos(snapshot)
    val photos = remember(snapshot, all, day) { snapshot.picturesOf(day, all) }
    if (photos.isEmpty()) return
    Column(modifier) {
        Section("Zdjęcia")
        Pictures(snapshot, photos, null)
    }
}

/** Photos side by side with what is said about each, unless it was `said` above them. They open among those of `about`, or among all of the garden. */
@Composable
private fun Pictures(snapshot: Snapshot, photos: List<ShownPhoto>, about: About?, modifier: Modifier = Modifier, said: String? = null, onOpen: () -> Unit = {}) {
    val ui = LocalUi.current
    if (photos.isNotEmpty()) LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, { it.photo.id }) { shown ->
            Column(Modifier.width(96.dp)) {
                Thumb(shown, Modifier.size(96.dp, 112.dp)) {
                    onOpen()
                    ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, about, filter = if (about == null) PhotoFilter() else null))
                }
                Text(
                    if (about != null) shown.photo.notes?.takeIf { it != said }.orEmpty() else snapshot.caption(shown.photo), Modifier.padding(top = 2.dp), color = Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
