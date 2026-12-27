package com.mwalczak.garden.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.title
import java.time.YearMonth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.REPEATS
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.isCheck
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.subject
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate

/** Photos of each task by its id, also those still waiting on the phone. */
@Composable
fun photosOfTasks(snapshot: Snapshot): Map<String?, List<ShownPhoto>> {
    val all = allPhotos(snapshot)
    return remember(all) { all.groupBy { it.photo.taskId } - null }
}

/** Those of plants, work and health, also not sent yet. */
@Composable
fun allPhotos(snapshot: Snapshot): List<ShownPhoto> {
    val pending by LocalUi.current.app.uploads.pending.collectAsStateWithLifecycle()
    return remember(snapshot, pending) { shownPhotos(snapshot, pending) }
}

/** How many photos work in the calendar has. */
@Composable
fun PhotoCount(n: Int) {
    if (n > 0) Text("📷 $n", Modifier.clearAndSetSemantics { contentDescription = photoCount(n) }, color = Muted, style = MaterialTheme.typography.bodyMedium)
}

/** Work being changed, or new work, about `subject` and for `day` when there are any. */
data class TaskEdit(
    val task: Task?, val subject: Subject?, val day: LocalDate? = null, /** The tool to be serviced. */ val equipmentId: String? = null, val notes: String = "",
    /** Offers work of a whole month too, first of this one. */ val month: YearMonth? = null,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskSheet(snapshot: Snapshot, edit: TaskEdit, onClose: () -> Unit) {
    val ui = LocalUi.current
    val task = edit.task
    val done = task?.doneOn
    val photos = task?.let { photosOfTasks(snapshot)[it.id] }.orEmpty()
    var kind by remember { mutableStateOf(task?.kind ?: if (edit.equipmentId != null) TaskKind.Other else TaskKind.Watering) }
    var due by remember { mutableStateOf(task?.dueOn ?: edit.day ?: LocalDate.now()) }
    var repeat by remember { mutableStateOf(task?.repeatDays) }
    var notes by remember { mutableStateOf(if (task != null) task.notes.orEmpty() else edit.notes) }
    var subject by remember { mutableStateOf(edit.subject) }
    var equipment by remember { mutableStateOf(task?.equipmentId ?: edit.equipmentId) }
    var cost by remember { mutableStateOf(task?.cost?.plain().orEmpty()) }
    var monthly by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(edit.month ?: YearMonth.from(due)) }
    var problem by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    fun fields(): JsonObject {
        val fields = arrayOf(
            "kind" to kind.name.lowercase(), "due_on" to due, "repeat_days" to repeat, "notes" to notes.trim().ifEmpty { null },
            "equipment_id" to equipment, "cost" to amountOf(cost).takeIf { equipment != null },
        )
        val about = if (task != null) emptyArray() else arrayOf(
            "plant_id" to subject?.plantId,
            "species_id" to subject?.speciesId.takeIf { subject?.plantId == null },
        )
        return body(*fields, *about)
    }
    val opened = remember { fields() }
    fun addPhoto() {
        var id = task?.id
        problem = null
        ui.act({ onClose(); ui.nav.open(Screen.Camera((if (task == null) subject else snapshot.subject(task)) ?: Subject(""), About(taskId = id))) }, { problem = it }) {
            if (task == null || fields() != opened) id = ui.app.gardens.saveTask(task?.id, fields()).id
        }
    }
    fun save() {
        problem = null
        if (!monthly) return ui.act(onClose, { problem = it }) { ui.app.gardens.saveTask(task?.id, fields()) }
        val works = snapshot.worksOf(month.monthValue).works
        val new = notes.lines().map { it.trim() }.filter { it.isNotEmpty() && it !in works }.distinct()
        ui.act({ onClose(); ui.say("Dodano do prac na ${monthName(month.monthValue)}.") }, { problem = it }) { ui.app.gardens.setMonth(month.monthValue, works + new) }
    }
    val withPhoto: @Composable ((() -> Unit) -> Unit) -> Unit = { submit ->
        OutlinedButton({ submit(::addPhoto) }, enabled = !ui.busy) { Text(if (task == null) "Zapisz i dodaj zdjęcie" else "Dodaj zdjęcie") }
    }
    val saving = Saving(
        if (monthly) notes.isNotBlank() else amountIsValid(cost), problem = problem, other = withPhoto.takeIf { !monthly },
        deletion = if (task != null) "Usuń" to { deleting = true } else null,
    ) { save() }

    EditSheet(if (task == null) "Zaplanuj pracę" else "Zmień pracę", listOf(kind, due, repeat, notes, subject, equipment, cost), onClose, saving) {
        if (edit.month != null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            for ((i, label) in listOf("Na dzień", "Na miesiąc").withIndex()) SegmentedButton(
                monthly == (i == 1), { monthly = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2), colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
            ) { Text(label, maxLines = shortText, overflow = TextOverflow.Ellipsis) }
        }
        if (monthly) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Wcześniejszy miesiąc pracy") }
                Text(month.title(), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton({ month = month.plusMonths(1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Późniejszy miesiąc pracy") }
            }
            Text(MONTH_WORKS, color = Muted, style = MaterialTheme.typography.bodyMedium)
            MonthWorksField(notes) { notes = it }
            Lacking(notes.isBlank(), "Napisz, co jest do zrobienia.")
            return@EditSheet
        }
        // Under the switch, so that it is clear which day the work is for.
        if (done != null) Text("Zrobione ${done.relative()}", color = Muted) else DayButton(due, "Kiedy") { if (it != null) due = it }
        if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(photos, { it.photo.id }) { photo ->
                Thumb(photo, Modifier.size(84.dp, 108.dp)) {
                    onClose()
                    ui.nav.open(Screen.Viewer(Subject(""), photo.photo.id, About(taskId = task?.id)))
                }
            }
        }
        val check = task?.takeIf { done == null }?.let(snapshot::checkOf)
        if (check != null) {
            Button({ onClose(); ui.form = check }, Modifier.fillMaxWidth()) { Text("Zapisz wynik kontroli") }
        } else if (task == null || !task.isCheck) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in TaskKind.entries) FilterChip(kind == k, { kind = k }, { Text("${k.icon} ${k.label}") })
        }
        if (task != null) {
            Text("Dotyczy: ${snapshot.placeOf(task) ?: "cały ogród"}", color = Muted)
        } else {
            OutlinedButton({ choosing = true }) {
                Text(subject?.let { snapshot.species[it.speciesId] }?.let { "${it.emoji} ${it.name}" } ?: "Cały ogród (wybierz roślinę)")
            }
        }
        if (done == null) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            FilterChip(repeat == null, { repeat = null }, { Text("jednorazowo") })
            val choices = (REPEATS.map { it.first } + listOfNotNull(task?.repeatDays)).distinct().sorted()
            for (days in choices) FilterChip(repeat == days, { repeat = days }, { Text(repeatLabel(days)) })
        }
        OutlinedTextField(
            notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Notatka") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        val tools = snapshot.equipment.filter { it.status != EquipmentStatus.Retired || it.id == equipment }
        if (tools.isNotEmpty()) Labelled("Sprzęt") { Pick("Wybierz", "Bez sprzętu", tools.map { it.id to it.title }, equipment) { equipment = it } }
        if (equipment != null) MoneyField(cost, "Koszt (zł, opcjonalnie)") { cost = it }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy praca?", { choosing = false }) { subject = it; choosing = false }
    if (deleting && task != null) {
        val loss = if (task.repeatDays != null && done == null) "Nie będzie się już powtarzać." else "Zniknie z kalendarza."
        Confirm("Usunąć pracę?", if (photos.isEmpty()) loss else if (photos.all { it.photo.ofPlant }) "$loss Zdjęcia zostaną przy roślinach." else "$loss Jej zdjęcia, poza zdjęciami roślin, trafią do kosza.", "Usuń", { deleting = false }) {
            ui.act(onClose) { ui.app.gardens.deleteTask(task.id) }
        }
    }
}
