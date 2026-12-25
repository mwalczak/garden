package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.agenda
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.thisTimeInEarlierYears
import com.mwalczak.garden.data.yearsAgo
import java.time.LocalDate

/** What to do in the garden now, and how it looked at this time in earlier years. */
@Composable
fun TodayTab(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    val plan = remember(snapshot.tasks, today) { agenda(snapshot.tasks, today) }
    val earlier = remember(photos, today) { thisTimeInEarlierYears(photos, today) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    var showLater by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item {
            Section(today.long().replaceFirstChar { it.uppercase() }) {
                TextButton({ editing = TaskEdit(null, null) }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                    Text("Praca", Modifier.padding(start = 4.dp))
                }
            }
        }
        if (plan.overdue.isEmpty() && plan.today.isEmpty()) {
            item { Text("Na dziś nic nie zaplanowano.", Modifier.padding(vertical = 8.dp), color = Muted) }
        }
        tasks(snapshot, plan.overdue + plan.today) { editing = TaskEdit(it, null) }
        if (earlier.isNotEmpty()) {
            item {
                Section("O tej porze")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    items(earlier, { it.photo.id }) { shown ->
                        Column(Modifier.size(150.dp, 236.dp)) {
                            Thumb(shown, Modifier.size(150.dp, 190.dp)) {
                                ui.nav.open(Screen.Viewer(Subject(shown.photo.speciesId, shown.photo.plantId), shown.photo.id))
                            }
                            Text(yearsAgo(shown.photo.takenOn, today), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                            Text(
                                snapshot.species[shown.photo.speciesId]?.name.orEmpty(), color = Muted, maxLines = 1,
                                style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (plan.soon.isNotEmpty()) {
            item { Section("Najbliższe dwa tygodnie") }
            tasks(snapshot, plan.soon) { editing = TaskEdit(it, null) }
        }
        if (plan.later.isNotEmpty()) {
            item { TextButton({ showLater = !showLater }) { Text(if (showLater) "Ukryj późniejsze" else "Późniejsze (${plan.later.size})") } }
            if (showLater) tasks(snapshot, plan.later) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tasks(snapshot: Snapshot, tasks: List<Task>, onEdit: (Task) -> Unit) =
    items(tasks, { it.id }) { TaskRow(snapshot, it, Modifier.animateItem()) { onEdit(it) } }

/** Open work: the circle marks it done, the rest opens it. */
@Composable
fun TaskRow(snapshot: Snapshot, task: Task, modifier: Modifier = Modifier, showPlace: Boolean = true, onEdit: () -> Unit) {
    val ui = LocalUi.current
    val today = LocalDate.now()
    Row(modifier.fillMaxWidth().clickable(onClick = onEdit).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            {
                ui.act({
                    ui.say("Zrobione: ${task.kind.label.lowercase()}", "Cofnij") { ui.act { ui.app.gardens.reopen(task) } }
                }) { ui.app.gardens.complete(task) }
            },
            enabled = !ui.busy,
        ) { Icon(Icons.Rounded.RadioButtonUnchecked, "Oznacz jako zrobione: ${task.kind.label}", Modifier.size(28.dp), tint = Green) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            val place = if (showPlace) snapshot.placeOf(task)?.let { " · $it" }.orEmpty() else ""
            Text("${task.kind.icon} ${task.kind.label}$place", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val late = task.dueOn < today
                Text(
                    if (late) "zaległe, ${task.dueOn.relative()}" else task.dueOn.relative(),
                    color = if (late) Clay else Muted, style = MaterialTheme.typography.bodyMedium,
                )
                task.repeatDays?.let { Text("· ${repeatLabel(it)}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
            }
            task.notes?.let { Text(it, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
