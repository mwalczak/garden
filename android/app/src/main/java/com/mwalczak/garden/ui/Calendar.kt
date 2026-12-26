package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.brief
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.entries
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.grid
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.open
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.title
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The pager's first month; as far back as days can be picked. */
private val START: YearMonth = YearMonth.of(1990, 1)
private fun monthAt(page: Int): YearMonth = START.plusMonths(page.toLong())
private fun pageOf(month: YearMonth) = ChronoUnit.MONTHS.between(START, month).toInt()

private val WEEKDAYS = listOf("pon.", "wt.", "śr.", "czw.", "pt.", "sob.", "niedz.")
private const val SHOWN_PER_DAY = 2

/** Work month by month: the month's list, or one day's after touching it. `onDay` tells which day new work is for. */
@Composable
fun CalendarView(snapshot: Snapshot, today: LocalDate, chosen: LocalDate?, onDay: (LocalDate?) -> Unit, onEdit: (Task) -> Unit) {
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pageOf(YearMonth.from(chosen ?: today))) { pageOf(YearMonth.of(today.year + 11, 1)) }
    val month = monthAt(pager.currentPage)
    val day = chosen?.takeIf { YearMonth.from(it) == month }
    var picking by remember { mutableStateOf(false) }
    fun turn(to: YearMonth) {
        scope.launch { pager.animateScrollToPage(pageOf(to).coerceIn(0, pager.pageCount - 1)) }
    }
    fun show(next: LocalDate) {
        onDay(next)
        turn(YearMonth.from(next))
    }
    // A day left behind in another month is no longer chosen.
    LaunchedEffect(pager.settledPage) { if (chosen != null && YearMonth.from(chosen) != monthAt(pager.settledPage)) onDay(null) }

    val listed = remember(snapshot, month, day, today) { if (day == null) ofMonth(snapshot, month, today) else ofDay(snapshot, day, today) }
    val ofTasks = photosOfTasks(snapshot)
    fun photos(entry: Entry) = (entry as? Entry.Work)?.let { ofTasks[it.task.id]?.size } ?: 0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("month") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picking = true }) {
                    Text(month.title(), style = MaterialTheme.typography.titleLarge, color = Ink)
                    Icon(Icons.Rounded.ArrowDropDown, "Wybierz dzień", tint = Ink)
                }
                Spacer(Modifier.weight(1f))
                if (month != YearMonth.from(today)) TextButton({ onDay(null); turn(YearMonth.from(today)) }) { Text("Dzisiaj") }
                IconButton({ turn(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni miesiąc") }
                IconButton({ turn(month.plusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny miesiąc") }
            }
        }
        item("works") { MonthWorks(snapshot, month.monthValue) }
        item("days") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clearAndSetSemantics {}) {
                for (name in WEEKDAYS) {
                    Text(name, Modifier.weight(1f), color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                }
            }
            // A day is too narrow for much larger text; the list below shows it in full size.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
                Months(pager, snapshot, ::photos, today, day) { if (it == day) onDay(null) else show(it) }
            }
        }
        if (day != null) {
            item("chosen") {
                Section(day.long().replaceFirstChar { it.uppercase() }, Modifier.padding(horizontal = 16.dp)) {
                    TextButton({ onDay(null) }) { Text("Cały miesiąc") }
                }
                DaySky(snapshot.garden, day, Modifier.padding(horizontal = 16.dp))
            }
        }
        if (day == null) item("gap") { Spacer(Modifier.height(8.dp)) }
        items(listed.todo, { it.key }) { EntryRow(snapshot, it, photos(it), day != null, Modifier.padding(horizontal = 16.dp).animateItem(), onEdit) }
        if (listed.todo.isEmpty()) {
            item("nothing") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(if (day == null) "Brak prac w tym miesiącu." else "Brak prac na ten dzień.", Modifier.padding(vertical = 8.dp), color = Muted)
                    val next = snapshot.tasks.filter { it.doneOn == null && it.dueOn > (day ?: month.atEndOfMonth()) }.minOfOrNull { it.dueOn }
                    if (next != null) {
                        TextButton({ show(next) }, contentPadding = PaddingValues(0.dp)) {
                            Text("Następna: ${if (next.year == today.year) next.dayAndMonth() else next.full()}")
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        }
                    }
                }
            }
        }
        if (day != null) item("signs") { DaySigns(snapshot.garden, day, Modifier.padding(horizontal = 16.dp)) }
        if (listed.past.isNotEmpty()) {
            item("past") { Section("Co się działo", Modifier.padding(horizontal = 16.dp)) }
            items(listed.past, { it.key }) { EntryRow(snapshot, it, photos(it), day != null, Modifier.padding(horizontal = 16.dp).animateItem(), onEdit) }
        }
    }
    if (picking) DayPicker(day ?: maxOf(today, month.atDay(1)).takeIf { YearMonth.from(it) == month } ?: month.atDay(1), false, false, { picking = false }) {
        picking = false
        if (it != null) show(it)
    }
}

private class Listed(val todo: List<Entry>, val past: List<Entry>)

/** A task that is done moves from one list to the other, so its key stays. */
private val Entry.key get() = when (this) {
    is Entry.Work -> task.id
    is Entry.Repeat -> "repeat ${task.id}"
    is Entry.Planting -> "planted $day ${species.id}"
    is Entry.Event -> "event $id"
}

private fun late(snapshot: Snapshot, before: LocalDate) =
    snapshot.tasks.filter { it.doneOn == null && it.dueOn < before }.sortedBy { it.dueOn }.map { Entry.Work(it.dueOn, it) }

/** Work left from earlier belongs to today. */
private fun ofDay(snapshot: Snapshot, day: LocalDate, today: LocalDate): Listed {
    val (todo, past) = snapshot.entries(day, day, today).partition { it.open }
    return Listed(if (day == today) late(snapshot, today) + todo else todo, past)
}

/** Work repeated many times in a month is listed once. */
private fun ofMonth(snapshot: Snapshot, month: YearMonth, today: LocalDate): Listed {
    val (todo, past) = snapshot.entries(month.atDay(1), month.atEndOfMonth(), today).partition { it.open }
    val left = if (month == YearMonth.from(today)) late(snapshot, month.atDay(1)) else emptyList()
    val once = (left + todo).distinctBy { if (it is Entry.Repeat) it.task.id else (it as Entry.Work).task.id }
    return Listed(once, past.sortedByDescending { it.day })
}

/** Months side by side, as tall as the one shown: four to six weeks. */
@Composable
private fun Months(pager: PagerState, snapshot: Snapshot, photos: (Entry) -> Int, today: LocalDate, chosen: LocalDate?, onChoose: (LocalDate) -> Unit) {
    val week = with(LocalDensity.current) { 72.sp.toDp() }
    fun weeks(page: Int) = monthAt(page).grid().size / 7f
    val offset = pager.currentPageOffsetFraction
    val beside = (pager.currentPage + if (offset < 0) -1 else 1).coerceIn(0, pager.pageCount - 1)
    val height = week * lerp(weeks(pager.currentPage), weeks(beside), kotlin.math.abs(offset))
    HorizontalPager(pager, Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.Top) { page ->
        val month = monthAt(page)
        val days = remember(month) { month.grid() }
        val entries = remember(snapshot, month, today) { snapshot.entries(days.first(), days.last(), today).groupBy { it.day } }
        Column(Modifier.padding(horizontal = 8.dp)) {
            for (row in days.chunked(7)) {
                Row(Modifier.height(week)) {
                    for (day in row) {
                        DayCell(snapshot, day, entries[day].orEmpty(), photos, today, YearMonth.from(day) != month, day == chosen) { onChoose(day) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.DayCell(
    snapshot: Snapshot, day: LocalDate, entries: List<Entry>, photos: (Entry) -> Int, today: LocalDate, outside: Boolean, chosen: Boolean, onChoose: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val garden = snapshot.garden
    val sky = remember(day, garden.location, garden.restPhases) { skyOf(day, garden.location, garden.restPhases) }
    val signs = listOfNotNull(sky.quarter, sky.saint)
    val about = signs.map { it.name } + sky.phase.name + listOfNotNull("dzień odpoczynku".takeIf { sky.rest })
    val said = "${day.long()}, ${about.joinToString()}, ${if (entries.isEmpty()) "nic" else count(entries.size, "wpis", "wpisy", "wpisów")}"
    Column(
        Modifier.weight(1f).fillMaxSize().padding(1.dp).alpha(if (outside) 0.45f else 1f).clip(shape).background(Card)
            .then(if (chosen) Modifier.border(2.dp, Green, shape) else Modifier)
            .clickable(onClick = onChoose).semantics { contentDescription = said; selected = chosen }.padding(3.dp),
        Arrangement.spacedBy(1.dp),
    ) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            val now = day == today
            Text(
                "${day.dayOfMonth}",
                Modifier.background(if (now) Green else Color.Transparent, CircleShape).padding(horizontal = 3.dp),
                color = if (now) Card else Ink, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium,
            )
            Text(signs.joinToString("") { it.drawable }, fontSize = 9.sp, lineHeight = 17.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
        }
        val hidden = entries.size - SHOWN_PER_DAY
        if (sky.phase.icon != null || hidden > 0) Row(
            Modifier.fillMaxWidth().then(if (sky.rest) Modifier.background(RestColor, RoundedCornerShape(3.dp)) else Modifier)
                .padding(horizontal = 1.dp).clearAndSetSemantics {},
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            // With both, the time of the phase has no room; it is shown below after touching the day.
            val time = sky.phase.time.takeIf { hidden <= 0 }
            Text(
                "${sky.phase.icon.orEmpty()}${time?.let { " $it" }.orEmpty()}", color = if (sky.rest) OnRestColor else Muted,
                fontSize = 9.sp, lineHeight = 13.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false,
            )
            if (hidden > 0) Text("+$hidden", color = Muted, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
        }
        Column(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(1.dp)) {
            for (entry in entries.take(SHOWN_PER_DAY)) Chip(photos(entry).let { if (it > 0) "📷$it " else "" } + snapshot.brief(entry), entry, today, alone = entries.size == 1)
        }
    }
}

/** An entry in a day of the month; alone, it has room for two lines. */
@Composable
private fun Chip(text: String, entry: Entry, today: LocalDate, alone: Boolean) {
    val done = entry is Entry.Work && !entry.open
    val late = entry.open && entry.day < today
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(3.dp)
    Text(
        text,
        Modifier.fillMaxWidth().then(
            when {
                done -> Modifier
                late -> Modifier.background(colors.errorContainer, shape)
                entry is Entry.Repeat -> Modifier.border(1.dp, Line, shape)
                entry is Entry.Planting || entry is Entry.Event -> Modifier.background(colors.surfaceVariant, shape)
                else -> Modifier.background(GreenSoft, shape)
            },
        ).padding(horizontal = 2.dp),
        color = when {
            late -> colors.onErrorContainer
            done || entry is Entry.Repeat -> Muted
            else -> Ink
        },
        fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.sp,
        textDecoration = if (done) TextDecoration.LineThrough else null,
        maxLines = if (alone) 2 else 1, softWrap = alone, overflow = TextOverflow.Clip,
    )
}

@Composable
private fun EntryRow(snapshot: Snapshot, entry: Entry, photos: Int, whole: Boolean, modifier: Modifier, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    when (entry) {
        is Entry.Work -> if (entry.open) {
            TaskRow(snapshot, entry.task, modifier, noteLines = if (whole) Int.MAX_VALUE else 2, photos = photos) { onEdit(entry.task) }
        } else {
            Fact({ Icon(Icons.Rounded.Check, null, tint = Muted) }, snapshot.name(entry.task), "zrobione ${entry.day.relative()}", modifier, entry.task.heading().second, whole, photos) { onEdit(entry.task) }
        }
        is Entry.Repeat -> Fact(
            { Icon(Icons.Rounded.Repeat, null, tint = Muted) }, snapshot.name(entry.task),
            "${entry.day.relative()} · powtórzy się ${repeatLabel(entry.task.repeatDays!!)}", modifier, entry.task.heading().second, whole,
        ) { onEdit(entry.task) }
        is Entry.Planting -> Fact(
            { Text(entry.species.emoji, fontSize = 22.sp) }, "Posadzono: ${entry.species.name}",
            "${entry.day.relative()} · ${count(entry.plants.size, "sztuka", "sztuki", "sztuk")}", modifier,
        ) { ui.nav.open(Screen.Page(Subject(entry.species.id, entry.plants.singleOrNull()?.id))) }
        is Entry.Event -> Fact(
            { Text(entry.icon, fontSize = 22.sp) }, "${entry.problem}: ${entry.what}", "${entry.day.relative()} · ${snapshot.plantName(entry.subject)}", modifier,
        ) { ui.nav.open(entry.occurrenceId?.let { Screen.Occurrence(it) } ?: Screen.History(HistoryFilter(entry.subject))) }
    }
}

/** What a task is called in a list, e.g. "💧 Podlewanie · 🍅 Pomidor". */
fun Snapshot.name(task: Task, showPlace: Boolean = true): String =
    "${task.icon} ${task.heading().first}" + if (showPlace) placeOf(task)?.let { " · $it" }.orEmpty() else ""

/** Something in the calendar that can't be ticked off. */
@Composable
private fun Fact(
    icon: @Composable () -> Unit, title: String, details: String, modifier: Modifier, notes: String? = null, whole: Boolean = false, photos: Int = 0, onClick: (() -> Unit)? = null,
) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp), Alignment.Center) { icon() }
    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(details, Modifier.weight(1f, fill = false), color = Muted, style = MaterialTheme.typography.bodyMedium)
            PhotoCount(photos)
        }
        if (notes != null) Text(notes, color = Muted, maxLines = if (whole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}
