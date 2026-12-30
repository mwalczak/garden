package com.mwalczak.garden.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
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
import com.mwalczak.garden.data.kindIn
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.subject
import com.mwalczak.garden.data.subjectOf
import com.mwalczak.garden.data.title
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.json.JsonObject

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
    /** Work of a whole month is first of this one. */ val month: YearMonth? = null, /** It opens as work of the month, not of a day. */ val monthly: Boolean = false,
    /** The section new work is for. */ val sectionId: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskSheet(snapshot: Snapshot, edit: TaskEdit, onClose: () -> Unit) {
    val ui = LocalUi.current
    val task = edit.task
    val done = task?.doneOn
    val photos = task?.let { photosOfTasks(snapshot)[it.id] }.orEmpty()
    /** Until it is chosen, it follows from what is written. */
    var kind by remember { mutableStateOf(task?.kind) }
    var due by remember { mutableStateOf(task?.dueOn ?: edit.day ?: LocalDate.now()) }
    var repeat by remember { mutableStateOf(task?.repeatDays) }
    var notes by remember { mutableStateOf(if (task != null) task.notes.orEmpty() else edit.notes) }
    var subject by remember { mutableStateOf(edit.subject) }
    var equipment by remember { mutableStateOf(task?.equipmentId ?: edit.equipmentId) }
    var cost by remember { mutableStateOf(task?.cost?.plain().orEmpty()) }
    var section by remember { mutableStateOf(task?.sectionId ?: edit.sectionId) }
    var product by remember { mutableStateOf(task?.productId) }
    var monthly by remember { mutableStateOf(edit.monthly) }
    /** Work of the month comes back every year. */
    var yearly by remember { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(task != null && (task.repeatDays != null || task.cost != null || task.equipmentId != null || task.productId != null)) }
    var month by remember { mutableStateOf(edit.month ?: YearMonth.from(due)) }
    var problem by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    /** What new work is called by its words; what was saved once doesn't change by itself. */
    val told = kind ?: remember(notes) { kindIn(notes) }.takeIf { task == null }
    fun fields(): JsonObject {
        val fields = arrayOf(
            "kind" to (told ?: TaskKind.Other).name.lowercase(), "due_on" to due, "repeat_days" to repeat, "notes" to notes.trim().ifEmpty { null },
            "equipment_id" to equipment, "cost" to amountOf(cost), "product_id" to product,
        )
        val about = if (task != null) emptyArray() else arrayOf(
            "plant_id" to subject?.plantId,
            "species_id" to subject?.speciesId.takeIf { subject?.plantId == null }, "section_id" to section,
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
        val works = snapshot.worksOf(month).map { it.work }
        val about = snapshot.nameOf(subject, section)
        val new = notes.ifBlank { told!!.label }.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { if (about == null) it else "$it – $about" }.filter { it !in works }.distinct()
        ui.act({ onClose(); ui.say("Dodano do prac na ${monthName(month.monthValue)}.") }, { problem = it }) { for (work in new) ui.app.gardens.addMonthWork(month, work.take(200), yearly) }
    }
    val withPhoto: @Composable ((() -> Unit) -> Unit) -> Unit = { submit ->
        OutlinedButton({ submit(::addPhoto) }, enabled = !ui.busy) { Text(if (task == null) "Zapisz i dodaj zdjęcie" else "Dodaj zdjęcie") }
    }
    val said = notes.isNotBlank() || told != null
    val saving = Saving(
        said && (monthly || amountIsValid(cost)), problem = problem, other = withPhoto.takeIf { !monthly && (task != null || more) },
        deletion = if (task != null) "Usuń" to { deleting = true } else null,
    ) { save() }

    EditSheet(if (task == null) "Zaplanuj pracę" else "Zmień pracę", listOf(kind, due, repeat, notes, subject, section, equipment, product, cost), onClose, saving) {
        val check = task?.takeIf { done == null }?.let(snapshot::checkOf)
        if (check != null) Button({ onClose(); ui.form = check }, Modifier.fillMaxWidth()) { Text("Zapisz wynik kontroli") }
        if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            items(photos, { it.photo.id }) { photo ->
                Thumb(photo, Modifier.size(84.dp, 108.dp)) {
                    onClose()
                    ui.nav.open(Screen.Viewer(Subject(""), photo.photo.id, About(taskId = task?.id)))
                }
            }
        }
        OutlinedTextField(
            notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text(if (task?.isCheck == true) "Notatka" else "Co chcesz zrobić?") }, isError = !said && LocalTried.current,
            supportingText = if (!said && LocalTried.current) ({ Text("Napisz, co jest do zrobienia, albo wybierz pracę.") }) else null, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (check == null && task?.isCheck != true) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(BESIDE)) {
            for (k in TaskKind.entries) if (k != TaskKind.Other) FilterChip(told == k, { kind = if (told == k) TaskKind.Other else k }, { Text("${k.icon} ${k.label}") })
        }
        if (task == null) (snapshot.nameOf(subject, section) ?: snapshot.equipment.firstOrNull { it.id == edit.equipmentId }?.name)?.let { WithCorrection(snapshot.species[subject?.speciesId].takeIf { snapshot.plants[subject?.plantId]?.toIdentify != true }) { Text("Dotyczy: $it", Modifier.weight(1f), color = Muted) } }
        else WithCorrection(snapshot.subjectOf(task).takeIf { snapshot.plants[task.plantId]?.toIdentify != true }) { Text("Dotyczy: ${snapshot.placeOf(task) ?: "cały ogród"}", Modifier.weight(1f), color = Muted) }
        if (done != null) Text("Zrobione ${done.relative()}", color = Muted) else {
            Text("Kiedy?", style = MaterialTheme.typography.titleMedium)
            WhenChips(due, monthly, month.takeIf { task == null }, { due = it; monthly = false }) { monthly = true }
        }
        if (monthly) {
            HowOften(month, yearly) { yearly = it }
            Text(MONTH_WORKS, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        val named = listOfNotNull(
            repeat?.let(::repeatLabel), product?.let { id -> snapshot.health.products.firstOrNull { it.id == id }?.name }, snapshot.equipment.firstOrNull { it.id == equipment }?.title, amountOf(cost)?.let(::money),
        )
        Folding("Więcej opcji", named.joinToString(" · ").ifEmpty { if (monthly) "Roślina lub strefa" else "Powtarzanie, roślina, strefa, preparat, sprzęt i koszt" }, more, { more = it }) {
            Column(Modifier.padding(top = NEAR), Arrangement.spacedBy(12.dp)) {
                if (task == null) {
                    ChoiceField("Roślina", subject?.let { snapshot.nameOf(it, null) } ?: "Dowolna", Icons.Rounded.ArrowDropDown) { choosing = true }
                    // Work is for a plant or for a section.
                    SectionField(snapshot, section) { section = it; if (it != null) subject = null }
                }
                if (monthly) return@Column
                if (done == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
                    FilterChip(repeat == null, { repeat = null }, { Text("jednorazowo") })
                    val choices = (REPEATS.map { it.first } + listOfNotNull(task?.repeatDays)).distinct().sorted()
                    for (days in choices) FilterChip(repeat == days, { repeat = days }, { Text(repeatLabel(days)) })
                }
                val products = snapshot.health.products.filter { it.usedUpOn == null || it.id == product }
                if (products.isNotEmpty()) Labelled("Preparat") { Pick("Wybierz", "Bez preparatu", products.map { it.id to it.name }, product) { product = it } }
                val tools = snapshot.equipment.filter { it.status != EquipmentStatus.Retired || it.id == equipment }
                if (tools.isNotEmpty()) Labelled("Sprzęt") { Pick("Wybierz", "Bez sprzętu", tools.map { it.id to it.title }, equipment) { equipment = it } }
                MoneyField(cost, "Koszt (zł, opcjonalnie)") { cost = it }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy praca?", { choosing = false }) { subject = it.takeIf { s -> s.speciesId.isNotEmpty() }; if (subject != null) section = null; choosing = false }
    if (deleting && task != null) {
        val loss = if (task.repeatDays != null && done == null) "Nie będzie się już powtarzać." else "Zniknie z kalendarza."
        Confirm("Usunąć pracę?", if (photos.isEmpty()) loss else if (photos.all { it.photo.ofPlant }) "$loss Zdjęcia zostaną przy roślinach." else "$loss Jej zdjęcia, poza zdjęciami roślin, trafią do kosza.", "Usuń", { deleting = false }) {
            ui.act(onClose, { problem = it }) { ui.app.gardens.deleteTask(task.id) }
        }
    }
}

/** What new work is for, e.g. "🍅 Pomidor"; null for the whole garden. */
private fun Snapshot.nameOf(subject: Subject?, section: String?): String? =
    plants[subject?.plantId]?.let(::labelOf) ?: species[subject?.speciesId]?.let { "${it.emoji} ${it.name}" } ?: section(section)?.title

/** The day of the work, or, when there is a `month`, that month as a whole. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhenChips(due: LocalDate, monthly: Boolean, month: YearMonth?, onDay: (LocalDate) -> Unit, onMonth: () -> Unit) {
    val today = LocalDate.now()
    var picking by remember { mutableStateOf(false) }
    val other = !monthly && due != today && due != today.plusDays(1)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        FilterChip(!monthly && due == today, { onDay(today) }, { Text("Dzisiaj") })
        FilterChip(!monthly && due == today.plusDays(1), { onDay(today.plusDays(1)) }, { Text("Jutro") })
        FilterChip(other, { picking = true }, { Text(if (other) due.short() else "Wybierz datę") }, leadingIcon = { Icon(Icons.Rounded.Event, null, Modifier.size(20.dp)) })
        if (month != null) FilterChip(monthly, onMonth, { Text(if (month == YearMonth.from(today)) "W tym miesiącu" else "W miesiącu: ${month.title().lowercase()}") })
    }
    if (picking) DayPicker(due, false, false, { picking = false }) { picking = false; if (it != null) onDay(it) }
}
