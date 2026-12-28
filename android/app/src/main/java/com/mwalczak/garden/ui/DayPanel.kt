package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mwalczak.garden.data.Coming
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.Sign
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.StartPart
import com.mwalczak.garden.data.about
import com.mwalczak.garden.data.describe
import com.mwalczak.garden.data.moment
import com.mwalczak.garden.data.moonTimes
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.sunTimes
import com.mwalczak.garden.data.whole
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/** The chosen day under the calendar: all that is above the list on the first screen. */
@Composable
fun DayPanel(snapshot: Snapshot, day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier) = Column(modifier) {
    DayTitle(snapshot, day, today, onDay)
    DayCard(snapshot, day, today, listOf(StartPart.Weather, StartPart.Sky))
}

/** The town looked at instead of the garden's, which stays as it is. */
@Composable
private fun elsewhereThan(garden: Garden): Location? {
    val seen by LocalUi.current.app.weather.elsewhere.collectAsStateWithLifecycle()
    return seen?.takeIf { it.garden == garden.id && it.place != garden.location }?.place
}

/** Its date, what it is good for, explained when touched, and whose weather and sky are shown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayTitle(snapshot: Snapshot, day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) = Column {
    val ui = LocalUi.current
    val garden = snapshot.garden
    val elsewhere = elsewhereThan(garden)
    val location = elsewhere ?: garden.location
    val sky = rememberSky(if (elsewhere == null) garden else garden.copy(location = elsewhere), day)
    val dates = garden.yearlyDates.on(day).map { Sign(it.icon, it.name, snapshot.about(it, day)) }
    var choosingPlace by remember { mutableStateOf(false) }

    DayHeader(day, today, onDay)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), itemVerticalAlignment = Alignment.CenterVertically) {
        sky.quarter?.let { SignName(it, day) }
        for (sign in dates) SignName(sign, day)
        if (location != null) Row(
            Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Zmień miejscowość", role = Role.Button) { choosingPlace = true }.padding(vertical = 8.dp),
            Arrangement.spacedBy(2.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocationOn, null, Modifier.size(18.dp), tint = Green)
            Text(if (elsewhere == null) location.place else "${location.place} (podgląd)", Modifier.weight(1f, fill = false), color = Green, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp), tint = Green)
        }
        if (elsewhere != null) TextButton({ ui.app.weather.back() }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(garden.location?.let { "Wróć do: ${it.place}" } ?: "Zakończ podgląd") }
        // On a background, as it changes the day and isn't another name of a place.
        if (day != today) TextButton({ onDay(today) }, colors = ButtonDefaults.textButtonColors(GreenSoft, Green), contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Dzisiaj") }
    }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(elsewhere, lifecycle) { if (elsewhere != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { ui.app.weather.keepElsewhereFresh() } }
    if (choosingPlace) SkySheet(garden, day, today) { choosingPlace = false }
}

/** The weather of the day, its moon and sun, in the order of `parts`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayCard(snapshot: Snapshot, day: LocalDate, today: LocalDate, parts: List<StartPart>, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val garden = snapshot.garden
    val elsewhere = elsewhereThan(garden)
    val location = elsewhere ?: garden.location
    val sky = rememberSky(if (elsewhere == null) garden else garden.copy(location = elsewhere), day)
    val phases by ui.app.session.phases.collectAsStateWithLifecycle()
    var choosingPlace by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    val weather = StartPart.Weather in parts
    val ofSky = StartPart.Sky in parts
    Column(modifier.fillMaxWidth().background(Card, MaterialTheme.shapes.medium).padding(14.dp, 12.dp), Arrangement.spacedBy(6.dp)) {
        if (location == null) TextButton({ choosingPlace = true }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) {
            Text(if (!ofSky) "Wybierz miejscowość, żeby widzieć pogodę" else if (!weather) "Wybierz miejscowość, żeby widzieć wschody i zachody" else "Wybierz miejscowość, żeby widzieć wschody, zachody i pogodę")
        }
        for (part in parts) if (part == StartPart.Weather) {
            if (location != null) WeatherOf(garden, location, day, today)
        } else {
            if (phases) Text("${sky.phase.icon ?: "🌙"} ${sky.phase.name}${sky.phase.time?.let { ", $it" }.orEmpty()}")
            if (location != null) {
                val (sun, moon) = remember(location, day) { sunTimes(day, location) to moonTimes(day, location) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Times("☀️", "Słońce", sun)
                    Times("🌙", "Księżyc", moon)
                }
            }
            if (sky.rest) {
                Text(
                    garden.moonAdvice.restDay, Modifier.fillMaxWidth().background(RestColor, RoundedCornerShape(8.dp)).padding(12.dp, 8.dp),
                    color = OnRestColor, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        // The weather of other years can be compared once there is any of this one.
        val history = weather && location != null && elsewhere == null && day < today
        if (more) {
            if (ofSky) YearlyDates(garden, day)
            if (history) TextButton({ comparing = true }, contentPadding = PaddingValues(0.dp)) { Text("Pogoda w innych latach") }
        }
        if (ofSky && garden.yearlyDates.on(day).isNotEmpty() || history) TextButton({ more = !more }, contentPadding = PaddingValues(0.dp)) { Text(if (more) "Ukryj szczegóły dnia" else "Szczegóły dnia") }
    }
    if (choosingPlace) SkySheet(garden, day, today) { choosingPlace = false }
    if (comparing) WeatherSheet(garden, day) { comparing = false }
}

/** Named with the data, as their licence asks. */
private const val SOURCE = "Open-Meteo.com"

/** The weather of the chosen day and no other: now and forecast, or as it was. */
@Composable
private fun WeatherOf(garden: Garden, place: Location, day: LocalDate, today: LocalDate) {
    val ui = LocalUi.current
    var ahead by remember { mutableStateOf(false) }
    if (ahead) ForecastSheet(garden, place, today) { ahead = false }
    Column {
        if (day < today) {
            val month = YearMonth.from(day)
            val asked = ask(Triple(garden.id, place, month)) { ui.app.weather.month(garden, place, month) }
            Ahead({ ahead = true }) {
                Said(asked.answer != null, asked.problem) {
                    Text(asked.answer?.firstOrNull { it.day == day }?.describe()?.joinToString(" · ") ?: "Brak danych o pogodzie tego dnia.")
                }
            }
            Text(SOURCE, color = Muted, style = MaterialTheme.typography.bodySmall)
        } else {
            val got = forecastOf(garden, place)
            if (got?.at == null) Text(if (got?.failed == true) "Nie udało się pobrać prognozy." else "Wczytuję pogodę…", color = Muted) else Ahead({ ahead = true }) {
                val forecast = got.forecast
                val coming = forecast?.days?.firstOrNull { it.day == day }
                // What was long ago isn't now.
                val now = forecast?.now?.takeIf { day == today && !got.olderThan(Duration.ofHours(2)) }
                val title = if (now != null) listOfNotNull(now.conditions?.icon, now.temperature?.let { "${whole(it)} °C" }, now.conditions?.label)
                else listOfNotNull(coming?.conditions?.icon, coming?.conditions?.label)
                if (title.isNotEmpty()) Text(title.joinToString(" "), style = MaterialTheme.typography.titleMedium)
                val name = when (day) { today -> "Dziś "; today.plusDays(1) -> "Jutro "; else -> "" }
                Text(coming?.describe()?.takeIf { it.isNotEmpty() }?.let { "$name$it".replaceFirstChar(Char::uppercase) } ?: "Brak prognozy na ten dzień.", style = MaterialTheme.typography.bodyMedium)
                if (got.failed) Text("Nie udało się pobrać nowszej prognozy.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            ForecastAge(garden, place, got)
        }
    }
}

/** The forecast of the garden's town, or of the one looked at; null when it isn't known yet. */
@Composable
fun forecastOf(garden: Garden, place: Location): Coming? {
    val weather = LocalUi.current.app.weather
    val known by (if (place == garden.location) weather.coming else weather.elsewhere).collectAsStateWithLifecycle()
    return known?.takeIf { it.garden == garden.id && it.place == place }
}

/** Whose the forecast is, when it was got, and a button to get a newer one. */
@Composable
fun ForecastAge(garden: Garden, place: Location, got: Coming?) {
    val weather = LocalUi.current.app.weather
    val scope = rememberCoroutineScope()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(listOfNotNull(SOURCE, got?.got?.let { "pobrano ${it.moment()}" }).joinToString(), Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodySmall)
        TextButton({ scope.launch { if (place == garden.location) weather.refresh() else weather.refreshElsewhere() } }, enabled = got?.asking == false, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (got?.asking == true) "Pobieram…" else "Odśwież") }
    }
}

/** What is said about the day; touched, it opens the week ahead. */
@Composable
private fun Ahead(onClick: () -> Unit, content: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Prognoza na 7 dni", role = Role.Button, onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { content() }
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Prognoza na 7 dni", Modifier.size(24.dp), tint = Green)
}

@Composable
private fun Said(answered: Boolean, problem: String?, content: @Composable () -> Unit) = when {
    problem != null -> Text("Pogoda jest teraz niedostępna.", color = Muted)
    !answered -> Text("Wczytuję pogodę…", color = Muted)
    else -> content()
}
