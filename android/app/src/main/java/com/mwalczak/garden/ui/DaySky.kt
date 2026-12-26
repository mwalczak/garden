package com.mwalczak.garden.ui

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.MoonPhase
import com.mwalczak.garden.data.Place
import com.mwalczak.garden.data.RiseAndSet
import com.mwalczak.garden.data.Sign
import com.mwalczak.garden.data.Sky
import com.mwalczak.garden.data.moonTimes
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.sunTimes
import java.time.LocalDate

/** The shovel came with Unicode 16 (2024), so phones before Android 16 can't draw it and get an older tool. */
private val shovel by lazy { if (Paint().hasGlyph("🪏")) "🪏" else "⛏️" }
val Sign.drawable get() = if (icon == "🪏") shovel else icon

val RestColor = Color(0xFFECD9F0)
val OnRestColor = Color(0xFF54305F)

@Composable
fun rememberSky(garden: Garden, day: LocalDate): Sky = remember(day, garden.location, garden.restPhases, garden.moonAdvice) { skyOf(day, garden) }

/** The day's moon phase, whether to rest, and when the sun and the moon rise and set. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DaySky(garden: Garden, day: LocalDate, modifier: Modifier = Modifier) {
    val location = garden.location
    val sky = rememberSky(garden, day)
    var choosing by remember { mutableStateOf(false) }
    Column(modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${sky.phase.icon?.let { "$it " }.orEmpty()}${sky.phase.name}${sky.phase.time?.let { ", $it" }.orEmpty()}", Modifier.weight(1f))
            if (location != null) {
                Text(
                    location.place, Modifier.clickable(onClickLabel = "Zmień miejscowość") { choosing = true }.padding(vertical = 6.dp),
                    color = Green, style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (sky.rest) {
            Text(
                garden.moonAdvice.restDay, Modifier.fillMaxWidth().background(RestColor, RoundedCornerShape(8.dp)).padding(12.dp, 8.dp),
                color = OnRestColor, fontWeight = FontWeight.SemiBold,
            )
        }
        if (location == null) {
            TextButton({ choosing = true }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Wybierz miejscowość, żeby widzieć wschody, zachody i pogodę") }
        } else {
            val (sun, moon) = remember(location, day) { sunTimes(day, location) to moonTimes(day, location) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Times("☀️", "Słońce", sun)
                Times("🌙", "Księżyc", moon)
            }
            if (day < LocalDate.now()) DayWeather(garden, location, day)
        }
    }
    if (choosing) SkySheet(garden) { choosing = false }
}

/** What to know about a day: the gardening quarter and the dates of every year. */
@Composable
fun DaySigns(garden: Garden, day: LocalDate, modifier: Modifier = Modifier) {
    val sky = rememberSky(garden, day)
    Column(modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        sky.quarter?.let { SignRow(it) }
        YearlyDates(garden, day)
    }
}

/** What the calendar reminds of on this day of every year; touching one opens it. */
@Composable
fun YearlyDates(garden: Garden, day: LocalDate, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    for (date in garden.yearlyDates.on(day)) SignRow(date.sign, modifier.fillMaxWidth().clickable(onClickLabel = "Zmień") { ui.yearlyDate = date }.padding(vertical = 4.dp))
}

@Composable
fun SignRow(sign: Sign, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(12.dp)) {
    Text(sign.drawable, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
    Column {
        Text(sign.name, style = MaterialTheme.typography.titleMedium)
        if (sign.about.isNotEmpty()) Text(sign.about, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Times(icon: String, name: String, times: RiseAndSet) = Text(
    "$icon ↑ ${times.rise ?: "–"} ↓ ${times.set ?: "–"}",
    Modifier.clearAndSetSemantics { contentDescription = "$name: wschód ${times.rise ?: "brak"}, zachód ${times.set ?: "brak"}" },
    softWrap = false,
)

/** Where the garden is and when it rests; every change is saved at once. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SkySheet(garden: Garden, onClose: () -> Unit) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    // A message behind the sheet would not be seen.
    fun save(change: suspend () -> Unit) = ui.act(onProblem = { problem = it }) { problem = null; change() }
    fun search() {
        if (name.trim().length >= 2) save { found = ui.app.api.places(name.trim()) }
    }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Słońce i Księżyc", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClose) { Text("Gotowe") }
            }
            Text(
                garden.location?.let { "Miejscowość ogrodu: ${it.place}. Według niej liczone są wschody, zachody i godziny faz." }
                    ?: "Wybierz miejscowość ogrodu albo większą w pobliżu.",
                color = Muted,
            )
            OutlinedTextField(
                name, { name = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Nazwa miejscowości") }, singleLine = true,
                trailingIcon = { TextButton({ search() }, enabled = !ui.busy) { Text("Szukaj") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            found?.let { places ->
                if (places.isEmpty()) Text("Nie ma takiej miejscowości. Sprawdź pisownię albo wpisz większą w pobliżu.", color = Muted)
                for (place in places) {
                    TextButton(
                        {
                            save {
                                ui.app.gardens.move(Location(place.name, place.latitude, place.longitude, place.timeZone))
                                found = null
                                name = ""
                            }
                        },
                        Modifier.fillMaxWidth(), enabled = !ui.busy, contentPadding = PaddingValues(4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(place.name, color = Ink)
                            Text(listOfNotNull(place.region, place.country).joinToString(), color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("Źródło: Open-Meteo, GeoNames", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Text("Dni odpoczynku, bez siewu i sadzenia", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (phase in MoonPhase.entries) {
                    val on = phase in garden.restPhases
                    FilterChip(
                        on, { save { ui.app.gardens.restOn(MoonPhase.entries.filter { if (it == phase) !on else it in garden.restPhases }) } },
                        { Text("${phase.icon} ${phase.label}") }, enabled = !ui.busy,
                    )
                }
            }
        }
    }
}
