package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.short
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = shortText, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz") } },
    actions = actions,
    colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
)

/** A photo from the server, or from the phone while it waits to be sent. */
@Composable
fun PhotoImage(
    shown: ShownPhoto,
    modifier: Modifier = Modifier,
    small: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop,
    description: String? = "Zdjęcie: ${shown.photo.takenOn.full()}",
) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val garden = ui.app.gardens.state.value.id.orEmpty()
    val request = remember(shown, small, garden) {
        val builder = ImageRequest.Builder(context)
        if (shown.pending != null) {
            builder.data(ui.app.uploads.file(shown.photo.id))
        } else {
            builder.data(ui.app.api.photoUrl(garden, shown.photo.id, small))
            // The thumbnail, usually loaded already, until the full picture comes.
            if (!small) builder.placeholderMemoryCacheKey(MemoryCache.Key(ui.app.api.photoUrl(garden, shown.photo.id, true)))
        }
        builder.build()
    }
    AsyncImage(request, description, modifier, contentScale = contentScale)
}

/** A thumbnail that opens something; marks photos not sent yet. */
@Composable
fun Thumb(shown: ShownPhoto, modifier: Modifier = Modifier, small: Boolean = true, onClick: (() -> Unit)? = null) {
    Box(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        PhotoImage(shown, Modifier.fillMaxSize(), small)
        if (shown.pending != null) {
            Icon(
                Icons.Rounded.CloudUpload, if (shown.pending.problem == null) "Czeka na wysłanie" else "Nie wysłano",
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                    .background(if (shown.pending.problem == null) Ink.copy(alpha = 0.7f) else Clay, CircleShape).padding(4.dp),
                tint = Color.White,
            )
        }
    }
}

/** A species' latest photo, or its emoji. */
@Composable
fun SpeciesMark(species: Species?, photo: ShownPhoto?, size: Dp, modifier: Modifier = Modifier) {
    if (photo != null) {
        Thumb(photo, modifier.size(size))
    } else {
        val color = Color(species?.kind?.color ?: 0xFF6F6A60)
        Box(
            modifier.size(size).background(Card, CircleShape).border(1.5.dp, color, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(species?.emoji ?: "🌱", fontSize = (size.value * 0.45f).sp) }
    }
}

/** Views of one screen, side by side. Labels that need two lines make all of them as tall. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSwitch(labels: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) = SingleChoiceSegmentedButtonRow(modifier.height(IntrinsicSize.Min)) {
    for ((i, label) in labels.withIndex()) SegmentedButton(
        i == chosen, { onChoose(i) }, SegmentedButtonDefaults.itemShape(i, labels.size), Modifier.fillMaxHeight(),
        colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {}, contentPadding = PaddingValues(if (labels.size > 2) 4.dp else 6.dp, 4.dp),
    ) { Text(label, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun Section(text: String, modifier: Modifier = Modifier, /** How it works, for those who ask. */ info: String? = null, action: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    // The button is never squeezed: a long title goes to the next line.
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    if (info != null) InfoButton(info)
    action()
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) = Column(
    modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
) {
    Text(text, color = Muted, textAlign = TextAlign.Center)
    action()
}

@Composable
fun Loading(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, cancel: String = "Anuluj", onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton({ onDismiss(); onConfirm() }) { Text(action, color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton(onDismiss) { Text(cancel) } },
)

/** A field of a form that opens something to choose from. */
@Composable
fun ChoiceField(label: String, value: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 52.dp).clip(FIELD).border(1.dp, MaterialTheme.colorScheme.outline, FIELD)
        .clickable(role = Role.Button, onClick = onClick).padding(16.dp, 6.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label, color = Muted, style = MaterialTheme.typography.bodySmall)
        Text(value, maxLines = shortText, overflow = TextOverflow.Ellipsis)
    }
    Icon(icon, null, tint = Muted)
}

private val FIELD = RoundedCornerShape(4.dp)

@Composable
fun DayField(label: String, day: LocalDate?, modifier: Modifier = Modifier, pastOnly: Boolean = false, onPick: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    ChoiceField(label, day?.short() ?: "Podaj datę", Icons.Rounded.Event, modifier) { picking = true }
    if (picking) DayPicker(day, false, pastOnly, { picking = false }) { picking = false; if (it != null) onPick(it) }
}

/** A button with a day that opens a calendar. */
@Composable
fun DayButton(
    day: LocalDate?,
    empty: String,
    modifier: Modifier = Modifier,
    clearable: Boolean = false,
    pastOnly: Boolean = false,
    onPick: (LocalDate?) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    OutlinedButton({ picking = true }, modifier, shape = RoundedCornerShape(12.dp)) {
        Icon(Icons.Rounded.Event, null, Modifier.size(18.dp))
        Text(day?.short() ?: empty, Modifier.padding(start = 8.dp))
    }
    if (picking) DayPicker(day, clearable, pastOnly, { picking = false }) { picking = false; onPick(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPicker(day: LocalDate?, clearable: Boolean, pastOnly: Boolean, onDismiss: () -> Unit, onPick: (LocalDate?) -> Unit) {
    fun utc(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val today = LocalDate.now()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = utc(day ?: today),
        yearRange = 1990..today.year + 10,
        selectableDates = if (!pastOnly) DatePickerDefaults.AllDates else object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= utc(today)
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button({ onPick(state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }) }) { Text("Ustaw") }
        },
        dismissButton = {
            if (clearable && day != null) TextButton({ onPick(null) }) { Text("Usuń datę") }
            TextButton(onDismiss) { Text("Anuluj") }
        },
    ) { DatePicker(state) }
}

/** An answer with the question it is for; without either it is still on its way. */
data class Asked<K, V>(val question: K? = null, val answer: V? = null, val problem: String? = null)

/** Asks each time the question changes. */
@Composable
fun <K, V> ask(question: K, answer: suspend () -> V): Asked<K, V> {
    val asked by produceState(Asked<K, V>(), question) {
        value = try {
            Asked(question, answer())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Asked(question, problem = e.message ?: "Coś poszło nie tak. Spróbuj ponownie.")
        }
    }
    return if (asked.question == question) asked else Asked()
}
