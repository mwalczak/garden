package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.EVENT_ICON
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.caption
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.picturesOf
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.abs

/** How many events to choose from are shown at once, the closest to the day first. */
private const val OFFERED = 20

/** Whether photos are shown in the calendar as an event, and which; touching it changes that. `day` is that of the photos. */
@Composable
fun EventButton(snapshot: Snapshot, event: GardenEvent?, day: LocalDate?, onChange: (GardenEvent?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) {
        Text(event?.let { "$EVENT_ICON ${it.name}, ${it.day.full()}" } ?: "Pokaż w kalendarzu", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (choosing) EventPicker(snapshot, event, day ?: LocalDate.now(), { choosing = false }) { onChange(it); choosing = false }
}

/** A new event, or one that is in the calendar already. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventPicker(snapshot: Snapshot, event: GardenEvent?, near: LocalDate, onClose: () -> Unit, onPick: (GardenEvent?) -> Unit) {
    // One described here before, but not saved with any photo yet, can still be corrected.
    val draft = event?.takeIf { e -> snapshot.events.none { it.id == e.id } }
    var name by remember { mutableStateOf(draft?.name.orEmpty()) }
    var day by remember { mutableStateOf(draft?.day ?: near) }
    var notes by remember { mutableStateOf(draft?.notes.orEmpty()) }
    var search by remember { mutableStateOf("") }
    val events = remember(snapshot, near, search) {
        snapshot.events.filter { matches("${it.name} ${it.notes.orEmpty()}", search) }.sortedBy { abs(ChronoUnit.DAYS.between(it.day, near)) }.take(OFFERED)
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp),
        ) {
            Text("Wydarzenie w kalendarzu", style = MaterialTheme.typography.titleLarge)
            if (event != null) OutlinedButton({ onPick(null) }, Modifier.fillMaxWidth()) { Text("Nie pokazuj w kalendarzu") }
            EventTexts(name, { name = it }, day, { day = it }, notes) { notes = it }
            Button(
                { onPick(GardenEvent(draft?.id ?: UUID.randomUUID().toString(), name.trim(), day, notes.trim().ifEmpty { null })) },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank(),
            ) { Text(if (draft == null) "Nowe wydarzenie" else "Gotowe") }
            if (snapshot.events.isNotEmpty()) {
                Section("Albo wybierz istniejące")
                if (snapshot.events.size > OFFERED) SearchField(search, { search = it }, hint = "Szukaj wydarzenia")
                for (one in events) Column(Modifier.fillMaxWidth().clickable { onPick(one) }.padding(vertical = 6.dp)) {
                    Text("$EVENT_ICON ${one.name}", style = MaterialTheme.typography.titleMedium)
                    Text(one.day.full(), color = Muted)
                }
            }
        }
    }
}

@Composable
private fun EventTexts(name: String, onName: (String) -> Unit, day: LocalDate, onDay: (LocalDate) -> Unit, notes: String, onNotes: (String) -> Unit) {
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    OutlinedTextField(
        name, { onName(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text("Nazwa wydarzenia") }, placeholder = { Text("Np. Pierwszy śnieg") },
        singleLine = true, keyboardOptions = sentences,
    )
    DayButton(day, "Kiedy") { if (it != null) onDay(it) }
    OutlinedTextField(notes, { onNotes(it.take(4000)) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") }, keyboardOptions = sentences)
}

/** An event of the calendar with its photos, to look at and to change. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventSheet(snapshot: Snapshot, event: GardenEvent, onClose: () -> Unit) {
    val ui = LocalUi.current
    val photos = photosOf(snapshot, event)
    var name by remember { mutableStateOf(event.name) }
    var day by remember { mutableStateOf(event.day) }
    var notes by remember { mutableStateOf(event.notes.orEmpty()) }
    var subject by remember { mutableStateOf(event.subject) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun save(then: () -> Unit) {
        problem = null
        val changed = event.about(subject).copy(name = name.trim(), day = day, notes = notes.trim().ifEmpty { null })
        // Without changes, a photo can be added without a connection too.
        if (changed == event) {
            onClose()
            return then()
        }
        val about = if (subject.plantId != null) "plant_id" to subject.plantId else "species_id" to subject.speciesId.ifEmpty { null }
        ui.act({ onClose(); then() }, { problem = it }) {
            ui.app.gardens.updateEvent(event, body("name" to changed.name, "day" to day, "notes" to changed.notes, about))
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("Wydarzenie", style = MaterialTheme.typography.titleLarge)
            Pictures(snapshot, photos, About(eventId = event.id), onOpen = onClose)
            EventTexts(name, { name = it }, day, { day = it }, notes) { notes = it }
            SubjectButton(snapshot, subject) { choosing = true }
            OutlinedButton({ save { ui.nav.open(Screen.Camera(subject, About(eventId = event.id))) } }, enabled = !ui.busy && name.isNotBlank()) { Text("Dodaj zdjęcie") }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button({ save {} }, enabled = !ui.busy && name.isNotBlank()) { Text("Zapisz") }
                // One with photos still to be sent would come back with them.
                if (photos.none { it.pending != null }) TextButton({ deleting = true }) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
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
            { Text(EVENT_ICON) }, event.name, listOfNotNull(event.day.full(), snapshot.nameOf(event.subject)).joinToString(" · "), Modifier, event.notes, whole = true,
        ) { ui.event = event }
        Pictures(snapshot, photos, About(eventId = event.id), Modifier.padding(start = 52.dp))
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

/** Photos side by side with what is said about each. They open among those of `about`, or among all of the garden. */
@Composable
private fun Pictures(snapshot: Snapshot, photos: List<ShownPhoto>, about: About?, modifier: Modifier = Modifier, onOpen: () -> Unit = {}) {
    val ui = LocalUi.current
    if (photos.isNotEmpty()) LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, { it.photo.id }) { shown ->
            Column(Modifier.width(96.dp)) {
                Thumb(shown, Modifier.size(96.dp, 112.dp)) {
                    onOpen()
                    ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, about, general = if (about == null) false else null))
                }
                Text(
                    if (about != null) shown.photo.notes.orEmpty() else snapshot.caption(shown.photo), Modifier.padding(top = 2.dp), color = Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
