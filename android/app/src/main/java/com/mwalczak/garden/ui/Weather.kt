package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.WeatherForecast
import com.mwalczak.garden.data.WeatherSpan
import com.mwalczak.garden.data.WeatherYears
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.title
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private const val AHEAD = 7L

/** The week from today in one town, day by day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastSheet(garden: Garden, place: Location, today: LocalDate, onClose: () -> Unit) {
    val got = forecastOf(garden, place)
    val days = got?.forecast?.days.orEmpty().associateBy { it.day }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Prognoza na 7 dni", style = MaterialTheme.typography.titleLarge)
            Text(place.place, color = Muted)
            if (got?.at == null) Text(if (got?.failed == true) "Nie udało się pobrać prognozy." else "Wczytuję pogodę…", Modifier.padding(vertical = 12.dp), color = Muted)
            else for (ahead in 0 until AHEAD) {
                val day = today.plusDays(ahead)
                if (ahead > 0) HorizontalDivider(color = Line)
                ForecastRow(day, today, days[day])
            }
            if (got?.at != null && got.failed) Text("Nie udało się pobrać nowszej prognozy.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            ForecastAge(garden, place, got)
        }
    }
}

@Composable
private fun ForecastRow(day: LocalDate, today: LocalDate, known: WeatherForecast.Day?) = Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
    Text(known?.conditions?.icon ?: "❔", Modifier.widthIn(min = 32.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
    Column(Modifier.weight(1f)) {
        val name = when (day) { today -> "Dziś, "; today.plusDays(1) -> "Jutro, "; else -> "" } + day.format(WEEKDAY)
        Text(listOfNotNull(name.replaceFirstChar(Char::uppercase), known?.conditions?.label).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        if (known == null) Text("Brak prognozy na ten dzień.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        else for (line in known.details()) Text(line, style = MaterialTheme.typography.bodyMedium)
        if (known?.frost == true) Text(
            "🥶 Możliwy przymrozek", Modifier.padding(top = 4.dp).background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small).padding(10.dp, 4.dp),
            color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val WEEKDAY = DateTimeFormatter.ofPattern("EEE d MMM", POLISH)

/** The weather around a day in the latest years. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WeatherSheet(garden: Garden, day: LocalDate, onClose: () -> Unit) {
    val ui = LocalUi.current
    var span by remember { mutableStateOf(WeatherSpan.Month) }
    var years by remember { mutableIntStateOf(5) }
    val (from, to) = span.around(day)
    val asked = ask(Triple(from, to, years)) { ui.app.api.weatherYears(garden.id, from, to, years) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Pogoda w innych latach", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in WeatherSpan.entries) FilterChip(span == one, { span = one }, { Text(one.label) })
                FilterChip(years == 10, { years = if (years == 10) 5 else 10 }, { Text("10 lat") })
            }
            Text(
                when (span) {
                    WeatherSpan.Month -> YearMonth.from(day).title().substringBefore(' ')
                    WeatherSpan.Week -> "${from.dayAndMonth()} – ${to.dayAndMonth()}"
                    WeatherSpan.One -> day.dayAndMonth()
                },
                style = MaterialTheme.typography.titleMedium,
            )
            when {
                asked.problem != null -> Text(asked.problem, color = MaterialTheme.colorScheme.error)
                asked.answer == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Table(asked.answer, to)
            }
            Text(
                "Mróz to dni z temperaturą poniżej zera, śnieg to dni z pokrywą co najmniej 1 cm. „brak” znaczy, że nie ma danych. " +
                    "Pogoda jest wyliczona z pomiarów w okolicy, nie zmierzona w ogrodzie. Źródło: ${asked.answer?.source ?: "Open-Meteo.com"}, CC BY 4.0.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Table(found: WeatherYears, to: LocalDate) = Column {
    Line(listOf("Rok" to null, "Śred." to "°C", "Min." to "°C", "Maks." to "°C", "Opady" to "mm", "Mróz" to "dni", "Śnieg" to "dni"), head = true)
    for (p in found.periods) {
        HorizontalDivider(color = Line)
        val until = "do ${p.to.dayOfMonth}.${"%02d".format(p.to.monthValue)}".takeIf { p.to.dayOfYear != to.withYear(p.to.year).dayOfYear }
        fun said(n: Number?) = (if (n == null) "brak" else decimal(n.toFloat())) to null
        Line(listOf("${p.from.year}" to until, said(p.tempMean), said(p.tempMin), said(p.tempMax), said(p.precipitation), said(p.frostDays), said(p.snowDays)))
    }
}

/** Texts side by side, with a small one below some. */
@Composable
private fun Line(cells: List<Pair<String, String?>>, head: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    for ((i, cell) in cells.withIndex()) Column(Modifier.weight(if (i == 0) 1.2f else 1f)) {
        Text(cell.first, fontWeight = if (head || i == 0) FontWeight.SemiBold else null, softWrap = false, style = MaterialTheme.typography.bodySmall)
        cell.second?.let { Text(it, color = Muted, softWrap = false, style = MaterialTheme.typography.labelSmall) }
    }
}
