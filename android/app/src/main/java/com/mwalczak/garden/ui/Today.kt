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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.REST_DAY
import com.mwalczak.garden.data.agenda
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.thisTimeInEarlierYears
import com.mwalczak.garden.data.yearsAgo
import java.time.LocalDate

/** What to do in the garden now, and how it looked at this time in earlier years. */
@Composable
fun TodayTab(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var calendar by remember { mutableStateOf(ui.app.session.calendar) }
    var day by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f, fill = false)) {
                for ((i, label) in listOf("Lista", "Kalendarz").withIndex()) {
                    val shown = calendar == (i == 1)
                    SegmentedButton(
                        shown, { calendar = i == 1; ui.app.session.calendar = calendar }, SegmentedButtonDefaults.itemShape(i, 2),
                        colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                    ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            TextButton({ editing = TaskEdit(null, null, day.takeIf { calendar }) }) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Text("Praca", Modifier.padding(start = 4.dp), softWrap = false)
            }
        }
        if (calendar) {
            CalendarView(snapshot, today, day, { day = it }) { editing = TaskEdit(it, null) }
        } else {
            AgendaList(snapshot, photos, today) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

@Composable
private fun AgendaList(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    val plan = remember(snapshot.tasks, today) { agenda(snapshot.tasks, today) }
    val earlier = remember(photos, today) { thisTimeInEarlierYears(photos, today) }
    val ofTasks = photosOfTasks(snapshot)
    val garden = snapshot.garden
    val sky = remember(today, garden.location, garden.restPhases) { skyOf(today, garden.location, garden.restPhases) }
    val signs = listOfNotNull(sky.quarter, sky.saint)
    var showSky by rememberSaveable { mutableStateOf(false) }
    var showLater by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item {
            Section(today.long().replaceFirstChar { it.uppercase() }) {
                TextButton({ showSky = !showSky }, Modifier.semantics { contentDescription = (signs.map { it.name } + sky.phase.name).joinToString() }) {
                    Text((signs.map { it.drawable } + listOfNotNull(sky.phase.icon)).joinToString(" "), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
                }
            }
            if (showSky) {
                DaySky(garden, today)
                DaySigns(garden, today)
            } else if (sky.rest) {
                Text("${sky.phase.name}: $REST_DAY", color = OnRestColor)
            }
        }
        if (plan.overdue.isEmpty() && plan.today.isEmpty()) {
            item { Text("Na dziś nic nie zaplanowano.", Modifier.padding(vertical = 8.dp), color = Muted) }
        }
        tasks(snapshot, plan.overdue + plan.today, ofTasks, onEdit)
        forecasts(snapshot, snapshot.health.forecasts)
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
            tasks(snapshot, plan.soon, ofTasks, onEdit)
        }
        if (plan.later.isNotEmpty()) {
            item { TextButton({ showLater = !showLater }) { Text(if (showLater) "Ukryj późniejsze" else "Późniejsze (${plan.later.size})") } }
            if (showLater) tasks(snapshot, plan.later, ofTasks, onEdit)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tasks(snapshot: Snapshot, tasks: List<Task>, photos: Map<String?, List<ShownPhoto>>, onEdit: (Task) -> Unit) =
    items(tasks, { it.id }) { TaskRow(snapshot, it, Modifier.animateItem(), photos = photos[it.id].orEmpty().size) { onEdit(it) } }

/** Open work: the circle marks it done, the rest opens it. */
@Composable
fun TaskRow(snapshot: Snapshot, task: Task, modifier: Modifier = Modifier, showPlace: Boolean = true, noteLines: Int = 2, photos: Int = 0, onEdit: () -> Unit) {
    val ui = LocalUi.current
    val today = LocalDate.now()
    val check = remember(snapshot, task) { snapshot.checkOf(task) }
    Row(modifier.fillMaxWidth().clickable(onClick = onEdit).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            {
                // A check is done once it is known what was seen.
                if (check != null) ui.form = check else ui.act({
                    ui.say("Zrobione: ${task.kind.label.lowercase()}", "Cofnij") { ui.act { ui.app.gardens.reopen(task) } }
                }) { ui.app.gardens.complete(task) }
            },
            enabled = !ui.busy,
        ) { Icon(Icons.Rounded.RadioButtonUnchecked, if (check != null) "Zapisz wynik: ${task.heading().first}" else "Oznacz jako zrobione: ${task.kind.label}", Modifier.size(28.dp), tint = Green) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(snapshot.name(task, showPlace), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val late = task.dueOn < today
                Text(
                    if (late) "zaległe, ${task.dueOn.relative()}" else task.dueOn.relative(),
                    color = if (late) Clay else Muted, style = MaterialTheme.typography.bodyMedium,
                )
                task.repeatDays?.let { Text("· ${repeatLabel(it)}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
                PhotoCount(photos)
            }
            task.heading().second?.let { Text(it, color = Muted, maxLines = noteLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
