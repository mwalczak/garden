package com.mwalczak.garden.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.CALENDAR
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.HARVEST
import com.mwalczak.garden.data.HARVEST_ICON
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.PictureLetter
import com.mwalczak.garden.data.SkyEvent
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.came
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.daysWithPhotos
import com.mwalczak.garden.data.entries
import com.mwalczak.garden.data.grid
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.inOrder
import com.mwalczak.garden.data.isOne
import com.mwalczak.garden.data.isSky
import com.mwalczak.garden.data.isWork
import com.mwalczak.garden.data.labels
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.open
import com.mwalczak.garden.data.overdue
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeatLabel
import com.mwalczak.garden.data.said
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.yearsWritten
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

/** The pager's first month; as far back as days can be picked. */
private val START: YearMonth = YearMonth.of(1990, 1)
private fun monthAt(page: Int): YearMonth = START.plusMonths(page.toLong())
private fun pageOf(month: YearMonth) = ChronoUnit.MONTHS.between(START, month).toInt()

private val WEEKDAYS = listOf("pon.", "wt.", "śr.", "czw.", "pt.", "sob.", "niedz.")
private const val SHOWN_PER_DAY = 2

/** Work month by month: one day's, or the month's list without a `day`. `onMonth` tells which month is looked at. */
@Composable
fun CalendarView(
    snapshot: Snapshot, today: LocalDate, day: LocalDate?, onDay: (LocalDate?) -> Unit, start: YearMonth = YearMonth.from(day ?: today), onMonth: (YearMonth) -> Unit = {}, /** New work for the chosen day, or for one of the month. */ onAdd: (() -> Unit)? = null, onEdit: (Task) -> Unit,
) {
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pageOf(start)) { pageOf(YearMonth.of(today.year + 11, 1)) }
    val month = monthAt(pager.currentPage)
    var picking by remember { mutableStateOf(false) }
    fun turn(to: YearMonth) {
        scope.launch { pager.animateScrollToPage(pageOf(to).coerceIn(0, pager.pageCount - 1)) }
    }
    fun show(next: LocalDate) {
        onDay(next)
        turn(YearMonth.from(next))
    }
    // A day left behind in another month is no longer chosen. Until the month has turned, it still is.
    LaunchedEffect(pager.settledPage) { if (day != null && YearMonth.from(day) != monthAt(pager.settledPage)) onDay(null) }

    LaunchedEffect(month) { onMonth(month) }

    val listed = remember(snapshot, month, day, today) { if (day == null) ofMonth(snapshot, month, today) else ofDay(snapshot, day, today) }
    val ofTasks = photosOfTasks(snapshot)
    fun photos(entry: Entry) = ((entry as? Entry.Work)?.task ?: (entry as? Entry.Sky)?.task)?.let { ofTasks[it.id]?.size } ?: 0
    val all = allPhotos(snapshot)
    val pictured = remember(snapshot, all) { snapshot.daysWithPhotos(all) }
    val swipe = if (day == null) Modifier else Modifier.onDaySwipe { show(day.plusDays(it)) }
    LazyColumn(Modifier.fillMaxSize().then(swipe), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("month") {
            // With larger letters the name of the month needs the room of the word, which becomes a picture.
            val tight = outdoor || LocalDensity.current.fontScale > 1.1f
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                MonthTitle(month, Modifier.weight(1f)) { picking = true }
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
                    IconButton({ turn(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni miesiąc") }
                    IconButton({ turn(month.plusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny miesiąc") }
                    // For a chosen day it stands beside its date; the arrows stay where they were.
                    val here = if (day == null) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}
                    if (tight) IconButton({ show(today) }, here, enabled = day == null) { Icon(Icons.Rounded.Today, "Dzisiaj", tint = Green) }
                    else TextButton({ show(today) }, here, enabled = day == null, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Dzisiaj", maxLines = 1, softWrap = false) }
                }
            }
        }
        item("works") { MonthWorks(snapshot, month) }
        item("days") {
            // A day is too narrow for much larger text; the list below shows it in full size.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
                Row(Modifier.fillMaxWidth().padding(horizontal = GRID).clearAndSetSemantics {}) {
                    for (name in WEEKDAYS) {
                        Text(name, Modifier.weight(1f), color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Months(pager, snapshot, ::photos, pictured, today, day) { if (it == day) onDay(null) else show(it) }
            }
        }
        if (day != null) {
            item("chosen") {
                DayPanel(snapshot, day, today, { show(it) }, Modifier.padding(horizontal = 16.dp))
            }
        }
        if (day == null) item("signs") { SignsMeaning(Modifier.padding(horizontal = 8.dp)) }
        if (listed.todo.isNotEmpty()) item("planned") {
            val work = listed.todo.filterIsInstance<Entry.Work>()
            // A day that was touched shows what it has.
            var folded by remember(day) { mutableStateOf(day == null && ui.app.session.plannedFolded) }
            FoldingCard(
                "Zaplanowane prace", GreenSoft, "zaplanowane prace", folded, { folded = it; if (day == null) ui.app.session.plannedFolded = it },
                done = (work.count { !it.open } to work.size).takeIf { work.isNotEmpty() }, add = onAdd?.let { "Zaplanuj pracę" to it },
            ) {
                for (entry in listed.todo) key(entry.key) {
                    Separator()
                    PlannedRow(snapshot, entry, photos(entry), day != null, onEdit)
                }
            }
        }
        if (listed.todo.isEmpty()) {
            item("nothing") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    // Work without a day is listed above.
                    val nothing = if (day != null) "Brak prac na ten dzień." else if (snapshot.worksOf(month).isEmpty()) "Brak zaplanowanych prac w tym miesiącu." else null
                    if (nothing != null) Text(nothing, Modifier.padding(vertical = 8.dp), color = Muted)
                    val next = snapshot.tasks.filter { it.doneOn == null && it.dueOn > (day ?: month.atEndOfMonth()) }.minOfOrNull { it.dueOn }
                    if (next != null) {
                        TextButton({ show(next) }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) {
                            Text("Następna: ${next.short(today)}")
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        }
                    }
                }
            }
        }
        if (listed.sky.isNotEmpty()) item("sky") {
            var folded by remember(day) { mutableStateOf(day == null && ui.app.session.skyFolded) }
            FoldingCard("Wydarzenia astronomiczne", Lavender, "wydarzenia astronomiczne", folded, { folded = it; if (day == null) ui.app.session.skyFolded = it }) {
                for (entry in listed.sky) key(entry.key) {
                    Separator()
                    EntryRow(snapshot, entry, photos(entry), day != null, Modifier.padding(start = NEAR, end = BESIDE), onEdit)
                }
            }
        }
        if (listed.past.isNotEmpty()) {
            item("past") { Section("Co się działo", Modifier.padding(horizontal = 16.dp)) }
            items(listed.past, { it.key }) { EntryRow(snapshot, it, photos(it), day != null, Modifier.padding(horizontal = 16.dp).animateItem(), onEdit) }
        }
        if (day != null) item("add event") {
            FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) {
                TextButton({ ui.event = newEvent(day) }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Dodaj wydarzenie") }
                TextButton({ ui.yearlyDate = newYearlyDate(day) }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Dodaj coroczną datę") }
            }
        }
        if (day != null) item("pictures") { DayPictures(snapshot, day, Modifier.padding(horizontal = 16.dp)) }
        if (day != null) item("last year") { LastYear(snapshot, day, Modifier.padding(horizontal = 16.dp), onEdit) }
        if (day != null) item("signs") { SignsMeaning(Modifier.padding(horizontal = 8.dp)) }
    }
    if (picking) MonthPicker(month, minOf(FIRST_YEAR, remember(snapshot) { snapshot.yearsWritten(today).last() })..today.year + 10, { picking = false }) {
        picking = false
        onDay(null)
        turn(it)
    }
}

/** The years offered begin with this one, or with the first one there is something about. */
private const val FIRST_YEAR = 2022

/** A month of any year: the year with arrows and in a row of years, and its months below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthPicker(month: YearMonth, years: IntRange, onClose: () -> Unit, onPick: (YearMonth) -> Unit) = Sheet("Wybierz miesiąc", onClose, gap = BESIDE) {
    var year by remember { mutableIntStateOf(month.year.coerceIn(years)) }
    val row = rememberLazyListState((year - years.first - 1).coerceAtLeast(0))
    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        items(years.toList(), { it }) { FilterChip(it == year, { year = it }, { Text("$it") }) }
    }
    for (three in (1..12).chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        for (number in three) {
            val chosen = month == YearMonth.of(year, number)
            OutlinedButton(
                { onPick(YearMonth.of(year, number)) }, Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = chosen }, contentPadding = PaddingValues(4.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if (chosen) GreenSoft else Color.Transparent, contentColor = Green),
                border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) Green else MaterialTheme.colorScheme.outline),
            ) { Text(MONTHS[number - 1], maxLines = 1, softWrap = false) }
        }
    }
}

private val MONTHS = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")

/** The month, in letters small enough for the longest name to fit, so that they are the same in every month. */
@Composable
private fun MonthTitle(month: YearMonth, modifier: Modifier, onClick: () -> Unit) = BoxWithConstraints(modifier) {
    val names = remember(month.year) { (1..12).map { YearMonth.of(month.year, it).title() } }
    val style = fitting(names, constraints.maxWidth - with(LocalDensity.current) { (8.dp + 24.dp).roundToPx() })
    TextButton(onClick, contentPadding = PaddingValues(start = 8.dp)) {
        Text(month.title(), color = Ink, maxLines = 1, softWrap = false, style = style)
        Icon(Icons.Rounded.ArrowDropDown, "Wybierz miesiąc i rok", Modifier.size(24.dp), tint = Ink)
    }
}

/** `todo` also has work that is done; `sky` is what happens there, and `past` what else happened. */
class Listed(val todo: List<Entry>, val sky: List<Entry>, val past: List<Entry>)

val Entry.key get() = when (this) {
    is Entry.Work -> task.id
    is Entry.Repeat -> "repeat ${task.id}"
    is Entry.Sky -> "sky ${task.id}"
    is Entry.Warranty -> "warranty ${equipment.id}"
    is Entry.Planting -> "planted $day ${species.id}"
    is Entry.Event -> "event $id"
    is Entry.Picked -> "harvest ${harvest.id}"
    is Entry.Occasion -> "occasion ${event.id}"
}

private fun late(snapshot: Snapshot, before: LocalDate, today: LocalDate) =
    snapshot.tasks.overdue(before, today).inOrder().map { Entry.Work(it.dueOn, it) }

/** Work left from earlier belongs to today. */
fun ofDay(snapshot: Snapshot, day: LocalDate, today: LocalDate): Listed {
    val (todo, others) = snapshot.entries(day, day, today).partition { it.isWork }
    val (sky, past) = others.partition(snapshot::isSky)
    return Listed(if (day == today) late(snapshot, today, today) + todo else todo, sky, past)
}

/** Work repeated many times in a month is listed once. */
private fun ofMonth(snapshot: Snapshot, month: YearMonth, today: LocalDate): Listed {
    val (todo, others) = snapshot.entries(month.atDay(1), month.atEndOfMonth(), today).partition { it.isWork }
    val (sky, past) = others.partition(snapshot::isSky)
    val left = if (month == YearMonth.from(today)) late(snapshot, month.atDay(1), today) else emptyList()
    val once = (left + todo).distinctBy { if (it is Entry.Repeat) it.task.id else it.key }
    return Listed(once, sky, past.sortedByDescending { it.day })
}

/** What is left beside the days, which need the room where everything is larger. */
private val GRID get() = if (outdoor) 4.dp else 8.dp

/** Months side by side, as tall as the one shown: four to six weeks. */
@Composable
private fun Months(pager: PagerState, snapshot: Snapshot, photos: (Entry) -> Int, pictured: Set<LocalDate>, today: LocalDate, chosen: LocalDate?, onChoose: (LocalDate) -> Unit) {
    val week = with(LocalDensity.current) { 72.sp.toDp() }
    fun weeks(page: Int) = monthAt(page).grid().size / 7f
    val offset = pager.currentPageOffsetFraction
    val beside = (pager.currentPage + if (offset < 0) -1 else 1).coerceIn(0, pager.pageCount - 1)
    val phases by LocalUi.current.app.session.phases.collectAsStateWithLifecycle()
    val height = week * lerp(weeks(pager.currentPage), weeks(beside), kotlin.math.abs(offset))
    val words = rememberTextMeasurer(64)
    // What is left for words in a day, without what is around them.
    BoxWithConstraints {
        val room = (maxWidth - GRID * 2) / 7 - 5.dp
        HorizontalPager(pager, Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.Top) { page ->
            val month = monthAt(page)
            val days = remember(month) { month.grid() }
            val entries = remember(snapshot, month, today) { snapshot.entries(days.first(), days.last(), today).groupBy { it.day } }
            Column(Modifier.padding(horizontal = GRID)) {
                for (row in days.chunked(7)) {
                    Row(Modifier.height(week)) {
                        for (day in row) {
                            DayCell(snapshot, day, entries[day].orEmpty(), photos, day in pictured, phases, today, YearMonth.from(day) != month, day == chosen, words, room) { onChoose(day) }
                        }
                    }
                }
            }
    }
    }
}

@Composable
private fun RowScope.DayCell(
    snapshot: Snapshot, day: LocalDate, entries: List<Entry>, photos: (Entry) -> Int, pictured: Boolean, phases: Boolean, today: LocalDate, outside: Boolean, chosen: Boolean, words: TextMeasurer, room: Dp, onChoose: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val garden = snapshot.garden
    val sky = rememberSky(garden, day)
    val rest = phases && sky.rest
    val signs = listOfNotNull(sky.quarter) + garden.yearlyDates.on(day).map { date -> date.sign.let { if (date.anniversary) it.copy(icon = CALENDAR) else it } }
    val about = signs.map { it.name } + listOfNotNull(sky.phase.name.takeIf { phases }) + listOfNotNull("dzień odpoczynku".takeIf { rest })
    val said = "${day.long()}, ${about.joinToString()}, ${if (entries.isEmpty()) "nic" else count(entries.size, "wpis", "wpisy", "wpisów")}" + if (pictured) ", są zdjęcia" else ""
    Column(
        Modifier.weight(1f).fillMaxSize().padding(1.dp).alpha(if (!outside) 1f else if (outdoor) 0.75f else 0.55f).clip(shape).background(if (chosen) GreenSoft else if (outside && outdoor) Paper else Card)
            // In full sun the shade of the background isn't enough.
            .then(if (outdoor && !chosen && !pictured) Modifier.border(1.dp, Line, shape) else Modifier)
            // Days with photos have a thin frame; the chosen one keeps its thick frame around it.
            .then(if (chosen) Modifier.border(2.dp, Green, shape) else Modifier)
            .then(if (pictured) Modifier.padding(if (chosen) 3.5.dp else 0.dp).border(if (outdoor) 1.5.dp else 1.dp, Green, if (chosen) RoundedCornerShape(5.dp) else shape) else Modifier)
            .clickable(onClick = onChoose).semantics { contentDescription = said; selected = chosen }.padding(if (chosen && pictured) 1.dp else 2.dp),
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
        val phase = sky.phase.takeIf { phases && it.icon != null }
        if (phase != null || hidden > 0) Row(
            Modifier.fillMaxWidth().then(if (rest) Modifier.background(RestColor, RoundedCornerShape(3.dp)) else Modifier)
                .padding(horizontal = 1.dp).clearAndSetSemantics {},
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            // With both, the time of the phase has no room; it is shown below after touching the day.
            val time = phase?.time.takeIf { hidden <= 0 }
            // The letters are smaller only where the hour wouldn't fit whole.
            BasicText(
                "${phase?.icon.orEmpty()}${time?.let { " $it" }.orEmpty()}", Modifier.weight(1f),
                LocalTextStyle.current.copy(color = if (rest) OnRestColor else Muted, lineHeight = 13.sp, letterSpacing = 0.sp),
                maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(6.sp, 9.sp, 0.25.sp),
            )
            if (hidden > 0) Text("+$hidden", color = Muted, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
        }
        Column(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(1.dp)) {
            for (entry in entries.take(SHOWN_PER_DAY)) Chip(photos(entry).let { n -> snapshot.labels(entry).map { if (n > 0) "📷$n $it" else it } }, entry, snapshot.isSky(entry), today, alone = entries.size == 1, words, room - if (chosen && pictured) 9.dp else 4.dp)
        }
    }
}

/**
 * The first of the names that fits in so many lines, whole or cut after a word, which three dots tell; with its size in `sp`.
 * Where not even a word fits, the last one, to be cut anywhere.
 */
private fun TextMeasurer.fitting(names: List<String>, lines: Int, room: Int, /** What the mark takes of the first line. */ mark: Int, sizes: List<Float>, style: TextStyle): Triple<String, Float, Int> {
    for (size in sizes) {
        val sized = style.copy(fontSize = size.sp)
        fun wide(text: String) = measure(PictureLetter.spoken(text), sized, softWrap = false, maxLines = 1).size.width
        fun fits(text: String): Boolean {
            // The indent isn't in the measured width.
            if (wide(text) + mark <= room) return true
            // A word is never broken between lines.
            return lines > 1 && wide(text.substringBefore(' ')) + mark <= room && text.split(' ').all { wide(it) <= room } && !measure(PictureLetter.spoken(text), sized, maxLines = lines, constraints = Constraints(maxWidth = room)).hasVisualOverflow
        }
        for (name in names) {
            if (fits(name)) return Triple(name, size, if (wide(name) + mark <= room) 1 else lines)
            val parts = name.split(' ')
            for (n in parts.size - 1 downTo 1) {
                // "Rozsada i…" says no more than "Rozsada…".
                if (parts[n - 1].count(Char::isLetter) < 3) continue
                val cut = parts.take(n).joinToString(" ").trimEnd(',', '.', ':') + "…"
                if (fits(cut)) return Triple(cut, size, if (wide(cut) + mark <= room) 1 else lines)
            }
        }
    }
    return Triple(names.last(), sizes.last(), 1)
}

/** An entry in a day of the month; alone, it has room for two lines. */
@Composable
private fun Chip(names: List<String>, entry: Entry, sky: Boolean, today: LocalDate, alone: Boolean, words: TextMeasurer, room: Dp) {
    val done = entry is Entry.Work && !entry.open
    val late = entry.open && entry.day < today
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(3.dp)
    val color = when {
        late -> colors.onErrorContainer
        done || entry is Entry.Repeat -> Muted
        else -> Ink
    }
    // A circle for work, as in the list; a mark in the colour of its kind for what isn't to be done.
    val mark = entry.colour
    // The sky has a colour of its own, and long names.
    val wide = if (sky) 0.sp else 8.sp
    // Only the first line makes room for the mark.
    val style = LocalTextStyle.current.copy(lineHeight = 13.sp, letterSpacing = 0.sp, textIndent = TextIndent(firstLine = wide))
    val density = LocalDensity.current
    val (text, size, lines) = remember(names, alone, room, density, style) { with(density) { words.fitting(names, if (alone) 2 else 1, room.roundToPx(), wide.roundToPx(), /* With larger letters there are smaller ones still as large as the usual. */ if (fontScale > 1.1f) listOf(10f, 9f, 8f) else listOf(10f, 9f), style) } }
    Text(
        text,
        Modifier.fillMaxWidth().then(
            when {
                done -> Modifier
                late -> Modifier.background(colors.errorContainer, shape)
                entry is Entry.Repeat -> Modifier.border(1.dp, Line, shape)
                entry is Entry.Work -> Modifier.background(GreenSoft, shape)
                sky -> Modifier.background(Lavender, shape)
                else -> Modifier.background(colors.surfaceVariant, shape)
            },
                ).padding(start = 2.dp, end = 1.dp).drawBehind {
            if (sky) return@drawBehind
            val r = 3.sp.toPx()
            val filled = mark ?: Green.takeIf { done }
            drawCircle(filled ?: color, r, Offset(r + 0.5.dp.toPx(), 6.5.sp.toPx()), style = if (filled != null) Fill else Stroke(1.dp.toPx()))
        }.padding(start = if (lines > 1) 0.dp else with(density) { wide.toDp() }),
        color = if (sky) OnRestColor else color, fontSize = size.sp,
        textDecoration = if (done) TextDecoration.LineThrough else null,
        maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Ellipsis, style = if (lines > 1) style else style.copy(textIndent = null),
    )
}

private val PlantingColor = Color(0xFF6A9A3B)
private val HealthColor = Color(0xFFC0563A)
private val WarrantyColor = Color(0xFF4F7390)

/** Of what is not to be done; work has a circle instead. */
private val Entry.colour get() = when (this) {
    is Entry.Work, is Entry.Repeat -> null
    is Entry.Occasion -> Gold
    is Entry.Planting, is Entry.Picked -> PlantingColor
    is Entry.Event -> HealthColor
    is Entry.Warranty -> WarrantyColor
    is Entry.Sky -> SkyColor
}

/** The picture of something that happened, on the colour of its kind, so that it doesn't look like work. */
@Composable
fun Marker(icon: String, colour: Color) = Box(Modifier.size(36.dp).background(colour.copy(alpha = 0.22f), CircleShape).border(1.5.dp, colour, CircleShape), Alignment.Center) {
    Text(icon, Modifier.clearAndSetSemantics {}, fontSize = 18.sp)
}

/** What the marks of the calendar mean, told when asked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignsMeaning(modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }, modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(Icons.Outlined.Info, null, Modifier.size(20.dp))
        Text("Oznaczenia", Modifier.padding(start = 6.dp))
    }
    if (open) Sheet("Oznaczenia w kalendarzu", { open = false }, gap = 10.dp) {
        @Composable
        fun meaning(name: String, about: String, picture: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), Alignment.Center) { picture() }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        meaning("Praca", "Dotknij kółka, aby ją odhaczyć.") { Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(28.dp), tint = Green) }
        meaning("Praca, która się powtórzy", "Odhaczysz ją, gdy zrobisz poprzednią.") { Icon(Icons.Rounded.Repeat, null, tint = Muted) }
        meaning("Wydarzenie", "Coś, co zapisano, by pamiętać.") { Marker("📌", Gold) }
        meaning("Wydarzenie astronomiczne", "Np. zaćmienie albo równonoc. To nie jest praca.") { Marker("🌕", SkyColor) }
        meaning("Nowa roślina", "Dzień, w którym pojawiła się na planie ogrodu.") { Marker("🌱", PlantingColor) }
        meaning(HARVEST, "Co zebrano tego dnia i jak smakowało.") { Marker(HARVEST_ICON, PlantingColor) }
        meaning("Zdrowie roślin", "Zauważony problem, zabieg albo kontrola.") { Marker("🐛", HealthColor) }
        meaning("Koniec gwarancji", "Ostatni dzień gwarancji sprzętu.") { Marker("🛡️", WarrantyColor) }
        meaning("Informacja sezonowa", "Np. zimni ogrodnicy. Dotknij jej nazwy, aby przeczytać opis. To nie jest praca.") { Text("❄️", fontSize = 22.sp) }
        meaning("Rocznica", "Twoja coroczna data.") { Icon(Icons.Rounded.Event, null, tint = Green) }
        meaning("Ramka wokół dnia", "Są z niego zdjęcia.") { Box(Modifier.size(28.dp).border(1.5.dp, Green, RoundedCornerShape(8.dp))) }
    }
}

/** Work with a day, or a tool's warranty, on the card of the calendar. */
@Composable
private fun PlannedRow(snapshot: Snapshot, entry: Entry, photos: Int, whole: Boolean, onEdit: (Task) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    val task = (entry as? Entry.Work)?.task ?: (entry as? Entry.Repeat)?.task
    val inside = Modifier.weight(1f).padding(start = NEAR)
    if (entry is Entry.Work) TaskRow(snapshot, entry.task, inside, noteLines = if (whole) Int.MAX_VALUE else 2, photos = photos, placeBelow = true) { onEdit(entry.task) }
    else EntryRow(snapshot, entry, photos, whole, inside, onEdit)
    if (task != null) IconButton({ onEdit(task) }) { Icon(Icons.Rounded.Edit, "Zmień: ${task.heading().first}", Modifier.size(20.dp), tint = Muted) }
}

/** Something in the sky, with its hours; nothing to tick off. */
@Composable
fun SkyRow(day: LocalDate, event: SkyEvent, modifier: Modifier, photos: Int = 0, whole: Boolean = false, onClick: () -> Unit) = Fact(
    { Marker(event.icon, SkyColor) }, event.name, listOfNotNull(day.relative(), event.place, event.hours.takeIf { !whole || event.notes == null }, "📷 $photos".takeIf { photos > 0 }).joinToString(" · "), modifier,
    event.notes.takeIf { whole || event.hours == null }, whole, onClick = onClick,
)

@Composable
fun EntryRow(snapshot: Snapshot, entry: Entry, photos: Int, whole: Boolean, modifier: Modifier, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    when (entry) {
        is Entry.Work -> TaskRow(snapshot, entry.task, modifier, noteLines = if (whole) Int.MAX_VALUE else 2, photos = photos) { onEdit(entry.task) }
        is Entry.Repeat -> Fact(
            { Icon(Icons.Rounded.Repeat, null, tint = Muted) }, snapshot.name(entry.task),
            "${entry.day.relative()} · powtórzy się ${repeatLabel(entry.task.repeatDays!!)}", modifier, entry.task.heading().second, whole,
        ) { onEdit(entry.task) }
        is Entry.Sky -> SkyRow(entry.day, entry.event, modifier, photos, whole) { onEdit(entry.task) }
        is Entry.Warranty -> Fact(
            { Marker("🛡️", WarrantyColor) }, "Koniec gwarancji: ${entry.equipment.name}", listOfNotNull(entry.day.relative(), entry.equipment.make).joinToString(" · "), modifier,
        ) { ui.nav.open(Screen.EquipmentCard(entry.equipment.id)) }
        is Entry.Planting -> Fact(
            { Marker(entry.species.emoji, PlantingColor) }, "${entry.species.came}: ${entry.species.name}",
            listOfNotNull(entry.day.relative(), manyMarks(entry.plants.size)).joinToString(" · "), modifier, end = { CorrectButton(entry.species) },
        ) { ui.nav.open(entry.screen) }
        is Entry.Picked -> Fact(
            { Marker(HARVEST_ICON, PlantingColor) }, "$HARVEST: ${listOfNotNull(entry.species.name, entry.harvest.variety).joinToString(", ")}",
            listOf(if (entry.harvest.days.isOne) entry.day.relative() else entry.harvest.time, entry.harvest.said()).filter { it.isNotEmpty() }.joinToString(" · "), modifier, entry.harvest.notes, whole,
        ) { ui.form = HealthForm.OfHarvest(entry.harvest) }
        is Entry.Occasion -> EventRow(snapshot, entry.event, modifier)
        is Entry.Event -> Fact(
            { Marker(entry.icon, HealthColor) }, "${entry.problem}: ${entry.what}", "${entry.day.relative()} · ${entry.place}", modifier,
        ) { ui.nav.open(entry.screen) }
    }
}

/** Where to read more. */
val Entry.Planting.screen get() = Screen.Page(Subject(species.id, plants.singleOrNull()?.id))
val Entry.Event.screen get() = occurrenceId?.let { Screen.Occurrence(it) } ?: productId?.let { Screen.ProductCard(it) } ?: Screen.History(HistoryFilter(subject))

/** What a task is called in a list, e.g. "💧 Podlewanie · 🍅 Pomidor". */
fun Snapshot.name(task: Task, showPlace: Boolean = true): String =
    "${task.icon} ${task.heading().first}" + if (showPlace) placeOf(task)?.let { " · $it" }.orEmpty() else ""

/** Something in the calendar that can't be ticked off. */
@Composable
fun Fact(
    icon: @Composable () -> Unit, title: String, details: String, modifier: Modifier, notes: String? = null, whole: Boolean = false, /** What else can be done with it. */ end: @Composable () -> Unit = {}, onClick: (() -> Unit)? = null,
) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp), Alignment.Center) { icon() }
    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (details.isNotEmpty()) Text(details, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (notes != null) Text(notes, color = Muted, maxLines = if (whole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
    end()
}
