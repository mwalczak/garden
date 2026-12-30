package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.StartPart
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.agenda
import com.mwalczak.garden.data.cropsOf
import com.mwalczak.garden.data.equipmentOf
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.thisTimeInEarlierYears
import com.mwalczak.garden.data.yearsAgo
import com.mwalczak.garden.data.yearsBetween
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/** What to do in the garden now, and how it looked at this time in earlier years. */
@Composable
fun TodayTab(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var calendar by remember { mutableStateOf(ui.app.session.calendar) }
    // The same in both views; null is today, also after midnight.
    var chosen by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val day = chosen ?: today
    /** The month the calendar shows without a chosen day. */
    var whole by rememberSaveable { mutableStateOf<YearMonth?>(null) }
    var month by remember { mutableStateOf(YearMonth.from(day)) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    fun choose(next: LocalDate) {
        chosen = next.takeIf { it != today }
        whole = null
    }

    LaunchedEffect(ui.nav.dayToShow) {
        ui.nav.dayToShow?.let(::choose)
        ui.nav.dayToShow = null
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            ViewSwitch(listOf("Lista", "Kalendarz"), if (calendar) 1 else 0, Modifier.weight(1f, fill = false).widthIn(max = 230.dp)) {
                calendar = it == 1
                ui.app.session.calendar = calendar
                whole = null
            }
            AddWork { editing = if (calendar) newWork(day.takeIf { whole == null }, month, today) else newWork(day, YearMonth.from(day), today) }
        }
        if (calendar) {
            CalendarView(snapshot, today, day.takeIf { whole == null }, { if (it == null) whole = month else choose(it) }, whole ?: YearMonth.from(day), { month = it }, { editing = newWork(day.takeIf { whole == null }, month, today).copy(monthly = false) }) { editing = TaskEdit(it, null) }
        } else {
            AgendaList(snapshot, photos, today, day, ::choose) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** New work of a day or a month; one button for both. */
@Composable
private fun AddWork(modifier: Modifier = Modifier, onClick: () -> Unit) = Button(onClick, modifier, contentPadding = TIGHT) {
    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
    Text("Praca", Modifier.padding(start = 4.dp), softWrap = false)
}

/** For the chosen day; without one, for today or the first day of another month. */
private fun newWork(day: LocalDate?, month: YearMonth, today: LocalDate) =
    TaskEdit(null, null, day ?: today.takeIf { YearMonth.from(it) == month } ?: month.atDay(1), month = month, monthly = day == null && YearMonth.from(today) != month)

/** The calendar opened at a month from elsewhere, to go back there. */
@Composable
fun MonthScreen(snapshot: Snapshot, first: LocalDate, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var day by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var month by remember { mutableStateOf(YearMonth.from(first)) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Kalendarz", ui.nav::back) { AddWork(Modifier.padding(end = 12.dp)) { editing = newWork(day, month, today) } } },
    ) { inside ->
        Box(Modifier.padding(inside).consumeWindowInsets(inside)) {
            CalendarView(snapshot, today, day, { day = it }, YearMonth.from(first), { month = it }, { editing = newWork(day, month, today).copy(monthly = false) }) { editing = TaskEdit(it, null) }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** So much work of the next two weeks is shown until the rest is opened. */
private const val SOON = 5

/** Today with what is ahead, or just another `day`. */
@Composable
private fun AgendaList(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate, day: LocalDate, onDay: (LocalDate) -> Unit, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    val plan = remember(snapshot.tasks, today) { agenda(snapshot.tasks, today) }
    val listed = remember(snapshot, day, today) { ofDay(snapshot, day, today) }
    val ofTasks = photosOfTasks(snapshot)
    val allPhotos = allPhotos(snapshot)
    var showSoon by rememberSaveable { mutableStateOf(false) }
    var showLater by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    val layout by ui.app.session.start.collectAsStateWithLifecycle()
    LaunchedEffect(ui.nav.workToShow, day) {
        if (!ui.nav.workToShow || ui.nav.dayToShow != null) return@LaunchedEffect
        // On other days the work is near the top anyway.
        if (day == today && layout.shows(StartPart.Today)) do {
            val works = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "works" }
            if (works != null) list.scrollToItem(works.index) else list.scrollBy(list.layoutInfo.viewportSize.height * 0.8f)
        } while (works == null && list.canScrollForward)
        ui.nav.workToShow = false
    }
    var arranging by remember { mutableStateOf(false) }
    if (arranging) StartSheet { arranging = false }

    LazyColumn(Modifier.fillMaxSize().onDaySwipe { onDay(day.plusDays(it)) }, list, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        val row: @Composable LazyItemScope.(Entry) -> Unit = {
            EntryRow(snapshot, it, (it as? Entry.Work)?.let { work -> ofTasks[work.task.id]?.size } ?: 0, true, Modifier.animateItem(), onEdit)
        }
        val now = day == today
        val blocks = layout.blocks
        /** Where the counters stand first, with what can be added below them. */
        val first = blocks.firstOrNull { StartPart.Today in it || StartPart.Problems in it }
        item("day") { DayTitle(snapshot, day, today, onDay) }
        if (now && first == null) item("adding") { StartAdding() }
        // What isn't a matter of choice keeps its place among the parts, also where they are hidden.
        for (part in layout.order) {
            val shown = layout.shows(part)
            val block = blocks.firstOrNull { it.first() == part }
            when (part) {
                StartPart.Weather, StartPart.Sky -> if (block != null) item("sky $part") { DayCard(snapshot, day, today, block, Modifier.padding(top = if (block == blocks[0]) 0.dp else 10.dp)) }

                StartPart.Today, StartPart.Problems -> {
                    if (now && block != null) {
                        item("counters $part") {
                            StartCounters(snapshot, plan, block) {
                                // The work begins right after these and what can be added.
                                val here = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "counters $part" }?.index
                                if (here != null) scope.launch { list.animateScrollToItem(here + if (block == first) 2 else 1) }
                            }
                        }
                        if (block == first) item("adding") { StartAdding() }
                    }
                    if (part == StartPart.Today) {
                        if (!now) {
                            if (listed.todo.isEmpty()) item("nothing") { Text("Brak prac na ten dzień.", Modifier.padding(vertical = 8.dp), color = Muted) }
                            items(listed.todo, { it.key }, itemContent = row)
                        } else {
                            if (shown) {
                                item("works") { Section("Do zrobienia") }
                                if (plan.overdue.isEmpty() && plan.today.isEmpty()) item("no works") { Text("Na dziś nic nie zaplanowano.", Modifier.padding(vertical = 8.dp), color = Muted) }
                                tasks(snapshot, plan.overdue + plan.today, ofTasks, onEdit)
                            }
                            forecasts(snapshot, snapshot.health.forecasts)
                        }
                        if (listed.sky.isNotEmpty()) {
                            item("sky events") { Section("Wydarzenia astronomiczne") }
                            items(listed.sky, { it.key }, itemContent = row)
                        }
                    }
                }

                StartPart.Soon -> if (now) {
                    if (shown && plan.soon.isNotEmpty()) {
                        item("soon") { Section("Najbliższe prace") }
                        tasks(snapshot, if (showSoon) plan.soon else plan.soon.take(SOON), ofTasks, onEdit)
                        if (plan.soon.size > SOON && !showSoon) item("more soon") { TextButton({ showSoon = true }) { Text("Całe dwa tygodnie (${plan.soon.size})") } }
                    }
                    if (shown && plan.later.isNotEmpty()) {
                        item("later") { TextButton({ showLater = !showLater }) { Text(if (showLater) "Ukryj późniejsze" else "Późniejsze (${plan.later.size})") } }
                        if (showLater) tasks(snapshot, plan.later, ofTasks, onEdit)
                    }
                    expiring(snapshot, allPhotos, today)
                    warranties(snapshot, allPhotos, today)
                }

                StartPart.LastYear -> {
                    if (listed.past.isNotEmpty()) {
                        item("past") { Section("Co się działo") }
                        items(listed.past, { it.key }, itemContent = row)
                    }
                    item("pictures") { DayPictures(snapshot, day) }
                    if (shown) item("last year") { LastYear(snapshot, day, onEdit = onEdit) }
                }

                StartPart.Photos -> if (now && shown) item("latest photos") { LatestPhotos(snapshot, allPhotos) }

                StartPart.Week -> if (shown) {
                    item("earlier weeks") { EarlierWeeks(snapshot, day, layout.shows(StartPart.LastYear), onEdit = onEdit) }
                    if (now) item("at this time") { AtThisTime(snapshot, photos, today) }
                }
            }
        }
        if (now) item("arrange") { TextButton({ arranging = true }, Modifier.padding(top = 12.dp)) { Text("Dostosuj widok Start") } }
    }
}

/** Photos of the same season in earlier years, but for those of the same week, which are shown with it; nothing when there are none. */
@Composable
private fun AtThisTime(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate) {
    val ui = LocalUi.current
    val earlier = remember(photos, today) { thisTimeInEarlierYears(photos, today).filter { yearsBetween(it.photo.takenOn, today) == null } }
    if (earlier.isEmpty()) return
    Column {
        Section("O tej porze")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(BESIDE), modifier = Modifier.padding(top = 4.dp)) {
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

private fun androidx.compose.foundation.lazy.LazyListScope.tasks(snapshot: Snapshot, tasks: List<Task>, photos: Map<String?, List<ShownPhoto>>, onEdit: (Task) -> Unit) =
    items(tasks, { it.id }) { TaskRow(snapshot, it, Modifier.animateItem(), photos = photos[it.id].orEmpty().size) { onEdit(it) } }

/**
 * Work: the circle marks it done or takes that back, the rest opens it. What is done stays where it was, crossed out; where it
 * doesn't, a message offers to take it back.
 */
@Composable
fun TaskRow(snapshot: Snapshot, task: Task, modifier: Modifier = Modifier, showPlace: Boolean = true, noteLines: Int = 2, photos: Int = 0, stays: Boolean = true, /** The place stands under the name, not beside it. */ placeBelow: Boolean = false, onEdit: () -> Unit) {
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
            Text(snapshot.name(task, showPlace && !placeBelow), color = if (done != null) Muted else Color.Unspecified, textDecoration = crossed, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val late = done == null && task.dueOn < today
                Text(
                    if (done != null) "zrobione ${done.relative()}" else if (late) "zaległe, ${task.dueOn.relative()}" else task.dueOn.relative(),
                    color = if (late) Clay else Muted, style = MaterialTheme.typography.bodyMedium,
                )
                task.repeatDays?.let { Text("· ${repeatLabel(it)}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
                PhotoCount(photos)
            }
            if (placeBelow) snapshot.placeOf(task)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
            task.heading().second?.let { Text(it, color = Muted, textDecoration = crossed, maxLines = noteLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
            snapshot.health.products.firstOrNull { it.id == task.productId }?.let { Text(it.name, color = Muted, style = MaterialTheme.typography.bodyMedium) }
            snapshot.equipmentOf(task)?.let { Text(it.title, color = Muted, style = MaterialTheme.typography.bodyMedium) }
            for (crop in snapshot.cropsOf(task.id)) Text(crop, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
