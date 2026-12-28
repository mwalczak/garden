package com.mwalczak.garden.ui

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.CALENDAR
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.MoonPhase
import com.mwalczak.garden.data.Place
import com.mwalczak.garden.data.RiseAndSet
import com.mwalczak.garden.data.Sign
import com.mwalczak.garden.data.Sky
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.phasesFrom
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.skyOf
import java.time.LocalDate

/** The shovel came with Unicode 16 (2024), so phones before Android 16 can't draw it and get an older tool. */
private val shovel by lazy { if (Paint().hasGlyph("🪏")) "🪏" else "⛏️" }
val Sign.drawable get() = if (icon == "🪏") shovel else icon

val RestColor = Color(0xFFECD9F0)
val OnRestColor = Color(0xFF54305F)

@Composable
fun rememberSky(garden: Garden, day: LocalDate): Sky = remember(day, garden.location, garden.restPhases, garden.moonAdvice) { skyOf(day, garden) }

/** What the calendar reminds of on this day of every year; touching one opens it. */
@Composable
fun YearlyDates(garden: Garden, day: LocalDate, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    for (date in garden.yearlyDates.on(day)) SignRow(date.sign, modifier.fillMaxWidth().clickable(onClickLabel = "Zmień") { ui.yearlyDate = date }.padding(vertical = 4.dp))
}

/** What a day is, by the moon or by custom; touching it tells more in a bubble below, over what is there. */
@Composable
fun SignName(sign: Sign, day: LocalDate) {
    if (sign.about.isEmpty()) return Row(Modifier.padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = sign.name }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        SignIcon(sign)
        Text(sign.name, fontWeight = FontWeight.SemiBold)
    }
    // Each day begins without it.
    var told by remember(day, sign.name) { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Pokaż opis", role = Role.Button) { told = true }.padding(8.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            SignIcon(sign)
            Text(sign.name, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = Green)
        }
        // Touching anything while it is open, also the name, closes it.
        if (told) Popup(remember { BelowInside() }, { told = false }, PopupProperties(focusable = true)) {
            Surface(Modifier.padding(12.dp, 4.dp).widthIn(max = 360.dp), MaterialTheme.shapes.medium, Ink, Card, shadowElevation = 6.dp) {
                Text(sign.about, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(16.dp, 12.dp))
            }
        }
    }
}

/** An anniversary has the picture of a calendar, with its own beside it if it is another one. */
@Composable
private fun SignIcon(sign: Sign) {
    if (sign.anniversary) Icon(Icons.Rounded.Event, null, Modifier.size(20.dp), tint = Green)
    if (!sign.anniversary || sign.icon != CALENDAR) Text(sign.drawable, Modifier.clearAndSetSemantics {})
}

/** Below what was touched, or above it where there is more room, and never past the edges of the screen. */
private class BelowInside : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val below = anchorBounds.bottom + popupContentSize.height <= windowSize.height
        val y = if (below) anchorBounds.bottom else anchorBounds.top - popupContentSize.height
        return IntOffset(x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
    }
}

@Composable
fun SignRow(sign: Sign, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(12.dp)) {
    SignIcon(sign)
    Column {
        Text(sign.name, style = MaterialTheme.typography.titleMedium)
        if (sign.about.isNotEmpty()) Text(sign.about, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Times(icon: String, name: String, times: RiseAndSet) = Text(
    "$icon ↑ ${times.rise ?: "–"} ↓ ${times.set ?: "–"}",
    Modifier.clearAndSetSemantics { contentDescription = "$name: wschód ${times.rise ?: "brak"}, zachód ${times.set ?: "brak"}" },
    softWrap = false,
)

/** Whose weather, sun and moon are shown for a while, where the garden is, the phases around `day`, and when it rests; every change is saved at once. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SkySheet(garden: Garden, day: LocalDate, today: LocalDate, onClose: () -> Unit) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    // A message behind the sheet would not be seen.
    fun save(change: suspend () -> Unit) = ui.act(onProblem = { problem = it }) { problem = null; change() }
    /** Those with a star, besides the garden's town. */
    var favourites by remember { mutableStateOf(ui.app.session.places) }
    fun star(place: Place) {
        favourites = if (place in favourites) favourites - place else favourites + place
        ui.app.session.places = favourites
    }
    val seen by ui.app.weather.elsewhere.collectAsStateWithLifecycle()
    val elsewhere = seen?.takeIf { it.garden == garden.id && it.place != garden.location }?.place
    fun choose(place: Place) {
        // Without a town the garden has nothing to go back to.
        if (garden.location == null) save {
            ui.app.gardens.move(place.location)
            found = null
            name = ""
        } else {
            if (place.isAt(garden.location)) ui.app.weather.back() else ui.app.weather.lookAt(garden.id, place.location)
            onClose()
        }
    }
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
                if (garden.location != null) "Wybierz miejscowość, by sprawdzić pogodę oraz godziny wschodów i zachodów." else "Wybierz miejscowość ogrodu albo większą w pobliżu.",
                color = Muted,
            )
            if (elsewhere != null) Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, GreenSoft) {
                Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Oglądasz teraz: ${elsewhere.place}")
                    Button(
                        {
                            // The town the garden is leaving stays at hand.
                            val left = garden.location?.let { Place(it.place, latitude = it.latitude, longitude = it.longitude, timeZone = it.timeZone) }
                            save {
                                ui.app.gardens.move(elsewhere)
                                ui.app.weather.back()
                                if (left != null && favourites.none { it.isAt(left.location) }) star(left)
                            }
                        },
                        enabled = !ui.busy,
                    ) { Text("Ustaw na stałe dla ogrodu") }
                }
            }
            val others = favourites.filter { garden.location == null || !it.isAt(garden.location) }
            if (garden.location != null || others.isNotEmpty()) Column {
                Text("Ulubione", style = MaterialTheme.typography.titleMedium)
                garden.location?.let { own ->
                    PlaceRow(own.place, "miejscowość ogrodu", { ui.app.weather.back(); onClose() }) { Icon(Icons.Rounded.Star, "Zawsze w ulubionych", Modifier.padding(12.dp), tint = Gold) }
                }
                for (place in others) PlaceRow(place, true, { choose(place) }) { star(place) }
            }
            OutlinedTextField(
                name, { name = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Nazwa miejscowości") }, singleLine = true,
                trailingIcon = { TextButton({ search() }, enabled = !ui.busy) { Text("Szukaj") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            found?.let { places ->
                if (places.isEmpty()) Text("Nie ma takiej miejscowości. Sprawdź pisownię albo wpisz większą w pobliżu.", color = Muted)
                Column {
                    for (place in places) {
                        // One saved before may have been written down differently since.
                        val saved = favourites.firstOrNull { it.isAt(place.location) }
                        val own = garden.location != null && place.isAt(garden.location)
                        PlaceRow(place, if (own) null else saved != null, { choose(place) }) { star(saved ?: place) }
                    }
                }
                Text("Źródło: Open-Meteo, GeoNames", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Phases(if (elsewhere == null) garden else garden.copy(location = elsewhere), day, today)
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

/** Told on a day of a phase the garden rests on. */
@Composable
fun RestDay(garden: Garden) = Text(
    garden.moonAdvice.restDay, Modifier.fillMaxWidth().background(RestColor, RoundedCornerShape(8.dp)).padding(12.dp, 8.dp),
    color = OnRestColor, fontWeight = FontWeight.SemiBold,
)

/** The moon on `day`, whether the garden rests then, and its next main phases, always here; the pin also puts them with the days. */
@Composable
private fun Phases(garden: Garden, day: LocalDate, today: LocalDate) = Column {
    val session = LocalUi.current.app.session
    val pinned by session.phases.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Fazy Księżyca", style = MaterialTheme.typography.titleMedium)
            Text(if (pinned) "Przypięte do widoku dnia i kalendarza" else "Widoczne tylko tutaj", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        IconToggleButton(pinned, { session.pinPhases(it) }) {
            Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, "Pokazuj fazy w widoku dnia i w kalendarzu", tint = if (pinned) Green else Muted)
        }
    }
    val sky = rememberSky(garden, day)
    val now = sky.phase
    if (sky.rest) RestDay(garden)
    val next = remember(day, garden.location) { phasesFrom(day, garden) }
    for ((date, phase) in listOfNotNull((day to now).takeIf { now.icon == null }) + next) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.spacedBy(12.dp)) {
        Text("${phase.icon ?: "🌙"} ${phase.name}", Modifier.weight(1f))
        Text(listOfNotNull(date.short(today), phase.time).joinToString(), color = Muted)
    }
}

/** `starred` is null for the garden's town, always among favourites. */
@Composable
private fun PlaceRow(place: Place, starred: Boolean?, onClick: () -> Unit, onStar: () -> Unit) =
    PlaceRow(place.name, listOfNotNull(place.region, place.country).joinToString(), onClick) {
        if (starred == null) Icon(Icons.Rounded.Star, "Zawsze w ulubionych", Modifier.padding(12.dp), tint = Gold) else IconButton(onStar) {
            if (starred) Icon(Icons.Rounded.Star, "Usuń z ulubionych: ${place.name}", tint = Gold) else Icon(Icons.Rounded.StarBorder, "Dodaj do ulubionych: ${place.name}", tint = Muted)
        }
    }

@Composable
private fun PlaceRow(name: String, about: String, onClick: () -> Unit, star: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(enabled = !LocalUi.current.busy, role = Role.Button, onClick = onClick).padding(4.dp, 8.dp)) {
        Text(name)
        if (about.isNotEmpty()) Text(about, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
    star()
}
