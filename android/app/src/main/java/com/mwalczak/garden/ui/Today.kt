package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.cropsOf
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.agenda
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.equipmentOf
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.thisTimeInEarlierYears
import com.mwalczak.garden.data.yearsAgo
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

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
                    ) { Text(label, maxLines = shortText, overflow = TextOverflow.Ellipsis) }
                }
            }
            TextButton({ editing = TaskEdit(null, null, day) }) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Text("Praca", Modifier.padding(start = 4.dp), softWrap = false)
            }
        }
        if (calendar) {
            CalendarView(snapshot, today, day, { day = it }) { editing = TaskEdit(it, null) }
        } else {
            AgendaList(snapshot, photos, today, day ?: today, { day = it.takeIf { it != today } }, { editing = TaskEdit(null, null, today) }) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** The calendar opened at a month from elsewhere, to go back there. */
@Composable
fun MonthScreen(snapshot: Snapshot, first: LocalDate, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var day by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Kalendarz", ui.nav::back) }) { inside ->
        Box(Modifier.padding(inside).consumeWindowInsets(inside)) {
            CalendarView(snapshot, today, day, { day = it }, YearMonth.from(first)) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** So much work of the next two weeks is shown until the rest is opened. */
private const val SOON = 5

/** Today with what is ahead, or just another `day`. */
@Composable
private fun AgendaList(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate, day: LocalDate, onDay: (LocalDate) -> Unit, onNewTask: () -> Unit, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    val plan = remember(snapshot.tasks, today) { agenda(snapshot.tasks, today) }
    val listed = remember(snapshot, day, today) { ofDay(snapshot, day, today) }
    val earlier = remember(photos, today) { thisTimeInEarlierYears(photos, today) }
    val ofTasks = photosOfTasks(snapshot)
    val allPhotos = allPhotos(snapshot)
    val garden = snapshot.garden
    val sky = rememberSky(garden, day)
    val signs = listOfNotNull(sky.quarter) + garden.yearlyDates.on(day).map { it.sign }
    var showSky by rememberSaveable { mutableStateOf(false) }
    var showSoon by rememberSaveable { mutableStateOf(false) }
    var showLater by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    LazyColumn(Modifier.fillMaxSize().onDaySwipe { onDay(day.plusDays(it)) }, list, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item("day") {
            DayHeader(day, today, onDay)
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                if (day != today) TextButton({ onDay(today) }) { Text("Dzisiaj") }
                TextButton({ showSky = !showSky }, Modifier.semantics { contentDescription = (signs.map { it.name } + sky.phase.name).joinToString() }) {
                    Text((signs.map { "${it.drawable} ${it.name}" } + listOfNotNull(sky.phase.icon)).joinToString("  "), Modifier.clearAndSetSemantics {})
                }
            }
            if (showSky) {
                DaySky(garden, day)
                DaySigns(garden, day)
            } else if (sky.rest) {
                Text("${sky.phase.name}: ${garden.moonAdvice.restDay}", color = OnRestColor)
            }
        }
        val row: @Composable LazyItemScope.(Entry) -> Unit = {
            EntryRow(snapshot, it, (it as? Entry.Work)?.let { work -> ofTasks[work.task.id]?.size } ?: 0, true, Modifier.animateItem(), onEdit)
        }
        fun past() {
            if (listed.past.isNotEmpty()) {
                item("past") { Section("Co się działo") }
                items(listed.past, { it.key }, itemContent = row)
            }
            item("pictures") { DayPictures(snapshot, day) }
            item("last year") { LastYear(snapshot, day, onEdit = onEdit) }
        }
        if (day != today) {
            if (listed.todo.isEmpty()) item("nothing") { Text("Brak prac na ten dzień.", Modifier.padding(vertical = 8.dp), color = Muted) }
            items(listed.todo, { it.key }, itemContent = row)
            past()
            return@LazyColumn
        }
        item("overview") {
            // The list begins with the day and this, then comes the work.
            StartOverview(snapshot, plan, { scope.launch { list.animateScrollToItem(2) } }, onNewTask)
        }
        item("works") { Section("Do zrobienia") }
        if (plan.overdue.isEmpty() && plan.today.isEmpty()) {
            item { Text("Na dziś nic nie zaplanowano.", Modifier.padding(vertical = 8.dp), color = Muted) }
        }
        tasks(snapshot, plan.overdue + plan.today, ofTasks, onEdit)
        forecasts(snapshot, snapshot.health.forecasts)
        if (plan.soon.isNotEmpty()) {
            item { Section("Najbliższe prace") }
            tasks(snapshot, if (showSoon) plan.soon else plan.soon.take(SOON), ofTasks, onEdit)
            if (plan.soon.size > SOON && !showSoon) item("more soon") { TextButton({ showSoon = true }) { Text("Całe dwa tygodnie (${plan.soon.size})") } }
        }
        if (plan.later.isNotEmpty()) {
            item { TextButton({ showLater = !showLater }) { Text(if (showLater) "Ukryj późniejsze" else "Późniejsze (${plan.later.size})") } }
            if (showLater) tasks(snapshot, plan.later, ofTasks, onEdit)
        }
        expiring(snapshot, allPhotos, today)
        warranties(snapshot, allPhotos, today)
        past()
        item("latest photos") { LatestPhotos(snapshot, allPhotos) }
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
                                snapshot.species[shown.photo.speciesId]?.name.orEmpty(), color = Muted, maxLines = shortText,
                                style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tasks(snapshot: Snapshot, tasks: List<Task>, photos: Map<String?, List<ShownPhoto>>, onEdit: (Task) -> Unit) =
    items(tasks, { it.id }) { TaskRow(snapshot, it, Modifier.animateItem(), photos = photos[it.id].orEmpty().size) { onEdit(it) } }

/**
 * Work: the circle marks it done or takes that back, the rest opens it. What is done stays where it was, crossed out; where it
 * doesn't, a message offers to take it back.
 */
@Composable
fun TaskRow(snapshot: Snapshot, task: Task, modifier: Modifier = Modifier, showPlace: Boolean = true, noteLines: Int = 2, photos: Int = 0, stays: Boolean = true, onEdit: () -> Unit) {
    val ui = LocalUi.current
    val today = LocalDate.now()
    val check = remember(snapshot, task) { snapshot.checkOf(task) }
    val done = task.doneOn
    val crossed = if (done != null) TextDecoration.LineThrough else null
    Row(modifier.fillMaxWidth().clickable(onClick = onEdit).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            {
                // A check is done once it is known what was seen.
                if (done != null) ui.act { ui.app.gardens.reopen(task) } else if (check != null) ui.form = check else ui.act({
                    if (!stays) ui.say("Zrobione: ${task.kind.label.lowercase()}", "Cofnij") { ui.act { ui.app.gardens.reopen(task) } }
                }) { ui.app.gardens.complete(task) }
            },
            enabled = !ui.busy,
        ) {
            val action = if (done != null) "Cofnij wykonanie: ${task.kind.label}" else if (check != null) "Zapisz wynik: ${task.heading().first}" else "Oznacz jako zrobione: ${task.kind.label}"
            Icon(if (done != null) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, action, Modifier.size(28.dp), tint = Green)
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(snapshot.name(task, showPlace), color = if (done != null) Muted else Color.Unspecified, textDecoration = crossed, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val late = done == null && task.dueOn < today
                Text(
                    if (done != null) "zrobione ${done.relative()}" else if (late) "zaległe, ${task.dueOn.relative()}" else task.dueOn.relative(),
                    color = if (late) Clay else Muted, style = MaterialTheme.typography.bodyMedium,
                )
                task.repeatDays?.let { Text("· ${repeatLabel(it)}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
                PhotoCount(photos)
            }
            task.heading().second?.let { Text(it, color = Muted, textDecoration = crossed, maxLines = noteLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
            snapshot.equipmentOf(task)?.let { Text(it.title, color = Muted, style = MaterialTheme.typography.bodyMedium) }
            for (crop in snapshot.cropsOf(task.id)) Text(crop, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
