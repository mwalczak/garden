package com.mwalczak.garden.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.REPEATS
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.repeatLabel
import java.time.LocalDate

/** Work being changed, or new work, about `subject` and for `day` when there are any. */
data class TaskEdit(val task: Task?, val subject: Subject?, val day: LocalDate? = null)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskSheet(snapshot: Snapshot, edit: TaskEdit, onClose: () -> Unit) {
    val ui = LocalUi.current
    val task = edit.task
    var kind by remember { mutableStateOf(task?.kind ?: TaskKind.Watering) }
    var due by remember { mutableStateOf(task?.dueOn ?: edit.day ?: LocalDate.now()) }
    var repeat by remember { mutableStateOf(task?.repeatDays) }
    var notes by remember { mutableStateOf(task?.notes.orEmpty()) }
    var subject by remember { mutableStateOf(edit.subject) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
            Arrangement.spacedBy(12.dp),
        ) {
            Text(if (task == null) "Zaplanuj pracę" else "Zmień pracę", style = MaterialTheme.typography.titleLarge)
            val check = task?.let(snapshot::checkOf)
            if (check != null) {
                Button({ onClose(); ui.form = check }, Modifier.fillMaxWidth()) { Text("Zapisz wynik kontroli") }
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in TaskKind.entries) FilterChip(kind == k, { kind = k }, { Text("${k.icon} ${k.label}") })
            }
            if (task != null) {
                Text("Dotyczy: ${snapshot.placeOf(task) ?: "cały ogród"}", color = Muted)
            } else {
                OutlinedButton({ choosing = true }) {
                    Text(subject?.let { snapshot.species[it.speciesId] }?.let { "${it.emoji} ${it.name}" } ?: "Cały ogród (wybierz roślinę)")
                }
            }
            DayButton(due, "Kiedy") { if (it != null) due = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                FilterChip(repeat == null, { repeat = null }, { Text("jednorazowo") })
                val choices = (REPEATS.map { it.first } + listOfNotNull(task?.repeatDays)).distinct().sorted()
                for (days in choices) FilterChip(repeat == days, { repeat = days }, { Text(repeatLabel(days)) })
            }
            OutlinedTextField(notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Notatka") })
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button(
                    {
                        val fields = arrayOf(
                            "kind" to kind.name.lowercase(), "due_on" to due, "repeat_days" to repeat, "notes" to notes.trim().ifEmpty { null },
                        )
                        val about = if (task != null) emptyArray() else arrayOf(
                            "plant_id" to subject?.plantId,
                            "species_id" to subject?.speciesId.takeIf { subject?.plantId == null },
                        )
                        ui.act(onClose) { ui.app.gardens.saveTask(task?.id, body(*fields, *about)) }
                    },
                    enabled = !ui.busy,
                ) { Text("Zapisz") }
                if (task != null) TextButton({ deleting = true }) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (choosing) SubjectPicker(snapshot, "Czego dotyczy praca?", { choosing = false }) { subject = it; choosing = false }
    if (deleting && task != null) {
        Confirm("Usunąć pracę?", if (task.repeatDays != null) "Nie będzie się już powtarzać." else "Zniknie z kalendarza.", "Usuń", { deleting = false }) {
            ui.act(onClose) { ui.app.gardens.deleteTask(task.id) }
        }
    }
}
