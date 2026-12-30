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
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.stateOf
import com.mwalczak.garden.data.taken
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.undated
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
/** What time the beds are shown in: a month, or its whole year. */
class Period(month: YearMonth, whole: Boolean) {
    var month by mutableStateOf(month)
    var whole by mutableStateOf(whole)

    val days get() = if (whole) Days(LocalDate.of(month.year, 1, 1), LocalDate.of(month.year, 12, 31)) else Days(month.atDay(1), month.atEndOfMonth())

    companion object {
        val Saver = listSaver<Period, Any>({ listOf(it.month.toString(), it.whole) }, { Period(YearMonth.parse(it[0] as String), it[1] as Boolean) })
    }
}

@Composable
fun rememberPeriod(): Period = rememberSaveable(saver = Period.Saver) { Period(YearMonth.now(), true) }

/** Chooses the time shown, and tells what the bars mean. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodBar(period: Period) = Column {
    ViewSwitch(listOf("Cały rok", "Miesiąc"), if (period.whole) 0 else 1, Modifier.fillMaxWidth()) { period.whole = it == 0 }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val step = if (period.whole) 12L else 1L
        IconButton({ period.month = period.month.minusMonths(step) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, if (period.whole) "Poprzedni rok" else "Poprzedni miesiąc") }
        Text(if (period.whole) "${period.month.year}" else period.month.title(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        IconButton({ period.month = period.month.plusMonths(step) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, if (period.whole) "Następny rok" else "Następny miesiąc") }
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
    val time = period.days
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
            Box(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                val marks = if (period.whole) (1..12).map { LocalDate.of(time.from.year, it, 1) to monthName(it).take(1).uppercase(POLISH) } else listOf(1, 5, 10, 15, 20, 25).map { time.from.withDayOfMonth(it) to "$it" }
                for ((day, text) in marks) Text(text, Modifier.offset(at(day)), color = Muted, softWrap = false, style = MaterialTheme.typography.labelSmall)
            }
            Box(Modifier.fillMaxWidth().height(ROW * maxOf(rows.size, 1)).clip(MaterialTheme.shapes.small).background(Paper).drawBehind {
                val parts = if (period.whole) (2..12).map { LocalDate.of(time.from.year, it, 1) } else listOf(5, 10, 15, 20, 25).map { time.from.withDayOfMonth(it) }
                for (day in parts) at(day).toPx().let { drawLine(Line, Offset(it, 0f), Offset(it, size.height), 1.dp.toPx()) }
            }) {
                for (bar in bars) CropBar(snapshot, bar, today) { ui.crop = bar.crop }
                if (today in time.from..time.to) Box(Modifier.offset(at(today)).width(2.dp).height(ROW * maxOf(rows.size, 1)).background(Clay))
            }
        }
    }
    val free = remember(bed, time) { bed.free(time) }
    // What is over can't be used.
    val ahead = free.filter { it.to >= today }.map { Days(maxOf(it.from, today), it.to) }
    Column(Modifier.padding(top = NEAR)) {
        val undated = if (period.whole) bed.undated(time.from.year) else emptyList()
        if (undated.isNotEmpty()) Text("Bez dat: ${undated.joinToString { snapshot.species[it.speciesId]?.name ?: "Roślina" }}. Dopisz je, żeby zobaczyć wolny czas.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (onFree == null) Text(if (ahead.isEmpty()) if (time.to < today) "" else "Brak wolnego czasu" else "Wolne: ${ahead.joinToString { it.said(time) }}", style = MaterialTheme.typography.bodyMedium)
        else for (days in ahead) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
            Text("Wolne: ${days.said(time)}", Modifier.weight(1f))
            TextButton({ onFree(days) }) { Text("Zaplanuj") }
        }
    }
}

/** E.g. "21 czerwca – 31 grudnia", or "cały rok". */
fun Days.said(within: Days? = null): String =
    if (this == within) if (count > 31) "cały rok" else "cały miesiąc" else "${if (from.year == to.year) from.dayAndMonth() else from.short()} – ${if (within != null) to.dayAndMonth() else to.short()}"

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
