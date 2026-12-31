package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.CropState
import com.mwalczak.garden.data.Days
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.free
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.isOne
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.stateOf
import com.mwalczak.garden.data.taken
import com.mwalczak.garden.data.takenUntil
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.undated
import com.mwalczak.garden.data.withYear
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
/** How much time is shown at once. */
enum class Span(val label: String, /** What the arrows move by. */ val months: Long) { Ahead("12 miesięcy od dziś", 0), Year("Cały rok", 12), Month("Miesiąc", 1) }

/** What time the beds are shown in: from today on, a whole year, or a month. */
class Period(month: YearMonth, span: Span) {
    var month by mutableStateOf(month)
    var span by mutableStateOf(span)
    val whole get() = span != Span.Month

    fun days(today: LocalDate) = when (span) {
        Span.Ahead -> Days(today, today.plusYears(1).minusDays(1))
        Span.Year -> Days(LocalDate.of(month.year, 1, 1), LocalDate.of(month.year, 12, 31))
        Span.Month -> Days(month.atDay(1), month.atEndOfMonth())
    }

    companion object {
        val Saver = listSaver<Period, Any>({ listOf(it.month.toString(), it.span.name) }, { Period(YearMonth.parse(it[0] as String), Span.valueOf(it[1] as String)) })
    }
}

@Composable
fun rememberPeriod(): Period = rememberSaveable(saver = Period.Saver) { Period(YearMonth.now(), Span.Ahead) }

/** Chooses the time shown, and tells what the bars mean. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodBar(period: Period) = Column {
    ViewSwitch(Span.entries.map { it.label }, period.span.ordinal, Modifier.fillMaxWidth()) { period.span = Span.entries[it] }
    if (period.span == Span.Ahead) Text(
        fullTimeOf(period.days(LocalDate.now())), Modifier.fillMaxWidth().padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
    ) else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val year = period.span == Span.Year
        IconButton({ period.month = period.month.minusMonths(period.span.months) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, if (year) "Poprzedni rok" else "Poprzedni miesiąc") }
        Text(if (year) "${period.month.year}" else period.month.title(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        IconButton({ period.month = period.month.plusMonths(period.span.months) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, if (year) "Następny rok" else "Następny miesiąc") }
    }
    FlowRow(Modifier.padding(bottom = BESIDE), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(NEAR)) {
        for (state in CropState.entries) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp, 14.dp).bar(state))
            Text(state.label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Planned is only an outline, what grows is filled, and what ended is grey. */
private fun Modifier.bar(state: CropState): Modifier {
    val shape = RoundedCornerShape(6.dp)
    return when (state) {
        CropState.Planned -> background(Paper, shape).drawBehind {
            drawRoundRect(Green, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))))
        }
        CropState.Growing -> background(GreenSoft, shape).border(1.5.dp, Green, shape)
        CropState.Finished -> background(Line.copy(alpha = 0.55f), shape).border(1.dp, Muted.copy(alpha = 0.6f), shape)
    }
}

/** The narrowest bar has room for the picture of the plant. */
private val NARROWEST = 30.dp

/**
 * When the place is taken in the time of `period`: a bar for each crop, one below another where they share days, and what is free
 * in words. Touching a bar opens its crop; `onFree` plans something for the free time.
 */
@Composable
fun BedTimeline(snapshot: Snapshot, bed: Bed, period: Period, today: LocalDate = LocalDate.now(), onFree: ((Days) -> Unit)? = null) {
    val ui = LocalUi.current
    val time = period.days(today)
    val shown = remember(bed, time) { bed.crops.mapNotNull { crop -> crop.taken?.shared(time)?.let { crop to it } }.sortedBy { it.second.from } }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = BESIDE)) {
        val width = maxWidth
        fun at(day: LocalDate): Dp = width * ChronoUnit.DAYS.between(time.from, day).toInt() / time.count
        // Crops that touch each other on the screen go to separate rows.
        val rows = ArrayList<Dp>()
        val bars = shown.map { (crop, days) ->
            val long = maxOf(at(days.to.plusDays(1)) - at(days.from), NARROWEST)
            val start = at(days.from).coerceAtMost(width - long)
            val row = rows.indexOfFirst { it <= start }.let { if (it >= 0) it else rows.size.also { rows += 0.dp } }
            rows[row] = start + long
            Bar(crop, days, start, long, row)
        }
        Column {
            // Letters of the months, or every fifth day.
            val parts = if (period.whole) generateSequence(time.from.withDayOfMonth(1)) { it.plusMonths(1) }.takeWhile { it <= time.to }.map { maxOf(it, time.from) }.toList()
            else listOf(1, 5, 10, 15, 20, 25).map { time.from.withDayOfMonth(it) }
            val newYear = LocalDate.of(time.to.year, 1, 1).takeIf { it > time.from }
            // Which year begins where, when there are two; the first one only when its part is long enough.
            if (newYear != null) Box(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                if (at(newYear) > 40.dp) Text("${time.from.year}", color = Ink, softWrap = false, style = MaterialTheme.typography.labelMedium)
                Text("${newYear.year}", Modifier.offset(minOf(at(newYear), width - 40.dp)), color = Ink, softWrap = false, style = MaterialTheme.typography.labelMedium)
            }
            Box(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                for ((i, day) in parts.withIndex()) {
                    // The rest of a month may be too short for its letter.
                    val room = (parts.getOrNull(i + 1)?.let(::at) ?: width) - at(day)
                    if (room >= 14.dp) Text(if (period.whole) monthName(day.monthValue).take(1).uppercase(POLISH) else "${day.dayOfMonth}", Modifier.offset(at(day)), color = Muted, softWrap = false, style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(Modifier.fillMaxWidth().height(ROW * maxOf(rows.size, 1)).clip(MaterialTheme.shapes.small).background(Paper).drawBehind {
                for (day in parts.drop(1)) at(day).toPx().let { if (day == newYear) drawLine(Ink, Offset(it, 0f), Offset(it, size.height), 2.dp.toPx()) else drawLine(Line, Offset(it, 0f), Offset(it, size.height), 1.dp.toPx()) }
            }) {
                for (bar in bars) CropBar(snapshot, bar, today) { ui.crop = bar.crop }
                if (today in time.from..time.to) Box(Modifier.offset(at(today)).width(2.dp).height(ROW * maxOf(rows.size, 1)).background(Clay))
            }
        }
    }
    val free = remember(bed, time) { bed.free(time) }
    // What is over can't be used.
    val ahead = free.filter { it.to >= today }.map { Days(maxOf(it.from, today), it.to) }
    val until = remember(bed, time) { if (time.to < today) null else bed.takenUntil(maxOf(time.from, today)) }
    Column(Modifier.padding(top = NEAR)) {
        val undated = if (period.whole) (time.from.year..time.to.year).flatMap { bed.undated(it) } else emptyList()
        if (undated.isNotEmpty()) Text("Bez dat: ${undated.map { snapshot.species[it.speciesId]?.name ?: "Roślina" }.distinct().joinToString()}. Dopisz je, żeby zobaczyć wolny czas.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (until != null) Text("Grządka zajęta do ${until.full()}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        if (onFree == null) { if (ahead.isNotEmpty()) Text("Wolne: ${ahead.joinToString { it.said(time) }}", style = MaterialTheme.typography.bodyMedium) }
        else for (days in ahead) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
            Text("Wolne: ${days.said(time)}", Modifier.weight(1f))
            TextButton({ onFree(days) }) { Text("Zaplanuj") }
        }
    }
}

private fun fullTimeOf(days: Days) = "${days.from.withYear()} – ${days.to.withYear()}"

/** E.g. "21 cze – 31 gru", or "cały rok"; with years when it goes over the winter, or when the time shown does. */
fun Days.said(within: Days? = null): String {
    val years = from.year != to.year || within != null && within.from.year != within.to.year
    fun LocalDate.text() = if (years) withYear() else if (within != null) dayAndMonth() else short()
    return when {
        this == within -> if (count > 31) if (from.dayOfYear == 1) "cały rok" else "całe 12 miesięcy" else "cały miesiąc"
        isOne -> from.text()
        else -> "${if (!years) from.dayAndMonth() else from.withYear()} – ${to.text()}"
    }
}

private val ROW = 48.dp

private class Bar(val crop: Crop, val days: Days, val start: Dp, val long: Dp, val row: Int)

@Composable
private fun CropBar(snapshot: Snapshot, bar: Bar, today: LocalDate, onClick: () -> Unit) {
    val state = snapshot.stateOf(bar.crop, today)
    val species = snapshot.species[bar.crop.speciesId]
    val said = listOfNotNull(species?.name ?: "Roślina", state.label, bar.crop.days).joinToString(", ")
    Box(Modifier.offset(bar.start, ROW * bar.row).size(bar.long, ROW).clickable(onClickLabel = "Zmień uprawę", role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick { onClick(); true } }) {
        Row(Modifier.fillMaxSize().padding(1.dp, 5.dp).bar(state).padding(horizontal = NEAR), Arrangement.spacedBy(NEAR), Alignment.CenterVertically) {
            Text(species?.emoji ?: "🌱", maxLines = 1, softWrap = false, fontSize = 16.sp)
            // The whole name or none: a few letters of it tell nothing.
            val name = species?.name ?: "Roślina"
            val room = with(LocalDensity.current) { (bar.long - 16.dp - 24.sp.toDp()).toPx() }
            val measurer = rememberTextMeasurer()
            val style = listOf(MaterialTheme.typography.bodySmall, MaterialTheme.typography.labelSmall).firstOrNull { measurer.measure(name, it, maxLines = 1, softWrap = false).size.width <= room }
            if (style != null) Text(name, color = if (state == CropState.Finished) Muted else Ink, maxLines = 1, softWrap = false, style = style)
        }
    }
}
