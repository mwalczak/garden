package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.WeatherSpan
import com.mwalczak.garden.data.WeatherYears
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.describe
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.whole
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.YearMonth

/** An answer with the question it is for; without either it is still on its way. */
private data class Asked<K, V>(val question: K? = null, val answer: V? = null, val problem: String? = null)

/** Asks each time the question changes. */
@Composable
private fun <K, V> ask(question: K, answer: suspend () -> V): Asked<K, V> {
    val asked by produceState(Asked<K, V>(), question) {
        value = try {
            Asked(question, answer())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Asked(question, problem = e.message ?: "Pogoda jest teraz niedostępna.")
        }
    }
    return if (asked.question == question) asked else Asked()
}

/** The weather now, today and tomorrow. */
@Composable
fun WeatherNow(garden: Garden, place: Location, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val asked = ask(garden.id to place) { listOfNotNull(ui.app.weather.forecast(garden.id, place)) }
    val forecast = asked.answer?.firstOrNull()
    Column(modifier) {
        if (forecast == null) {
            Text(if (asked.answer == null && asked.problem == null) "Wczytuję pogodę…" else "Pogoda jest teraz niedostępna.", color = Muted)
            return@Column
        }
        val now = forecast.now
        Text(
            listOfNotNull(now.conditions?.icon, now.temperature?.let { "${whole(it)} °C" }, now.conditions?.label).joinToString(" "),
            style = MaterialTheme.typography.titleMedium,
        )
        val today = LocalDate.now()
        for (day in forecast.days) {
            val name = when (day.day) { today -> "Dziś"; today.plusDays(1) -> "Jutro"; else -> continue }
            Text("$name ${day.describe()}", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Open-Meteo.com", color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

/** What the weather was on a past day, and how the same time was in other years. */
@Composable
fun DayWeather(garden: Garden, place: Location, day: LocalDate) {
    val ui = LocalUi.current
    var comparing by remember { mutableStateOf(false) }
    val month = YearMonth.from(day)
    val asked = ask(Triple(garden.id, place, month)) { ui.app.weather.month(garden.id, place, month) }
    Column {
        Text(
            when {
                asked.problem != null -> "Pogoda: ${asked.problem}"
                asked.answer == null -> "Wczytuję pogodę…"
                else -> asked.answer.firstOrNull { it.day == day }?.describe()?.joinToString(" · ") ?: "Brak danych o pogodzie tego dnia."
            },
            color = if (asked.answer == null) Muted else Ink,
        )
        TextButton({ comparing = true }, contentPadding = PaddingValues(0.dp)) { Text("Pogoda w innych latach") }
    }
    if (comparing) WeatherSheet(garden, day) { comparing = false }
}

/** The weather around a day in the latest years. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WeatherSheet(garden: Garden, day: LocalDate, onClose: () -> Unit) {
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
