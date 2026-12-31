package com.mwalczak.garden.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
import com.mwalczak.garden.data.withYear
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.max
import kotlinx.coroutines.CancellationException

/** The title of a screen opened over others, with what can be done there. A long title takes more lines, as nothing of it may be lost. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().background(Paper).windowInsetsPadding(TopAppBarDefaults.windowInsets).heightIn(min = 64.dp).padding(start = 4.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz") }
    ScreenTitle(title, Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 8.dp))
    actions()
}

/** The title of a tab, with its main action beside. */
@Composable
fun TabTitle(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) = Row(modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
    ScreenTitle(title, Modifier.weight(1f))
    actions()
}

@Composable
private fun ScreenTitle(title: String, modifier: Modifier) = BoxWithConstraints(modifier) {
    // Smaller letters rather than a word broken in the middle or a third line.
    val type = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val style = remember(title, constraints.maxWidth, type) {
        listOf(type.headlineSmall, type.titleLarge, type.titleMedium).let { all -> all.firstOrNull { measurer.measure(title, it, constraints = Constraints(maxWidth = constraints.maxWidth)).lineCount <= 2 } ?: all.last() }
    }
    Text(title, Modifier.semantics { heading() }, style = fitting(wordsOf(title), constraints.maxWidth, style))
}

/** What stays in one line however narrow the screen is. */
private fun wordsOf(text: String) = tied(text).split(' ')

/** A less important action. Its text is as dark as that of others; Material's grey looks switched off. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = Green), border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.OutlinedButton(onClick, modifier, enabled, shape, colors, border = border, contentPadding = contentPadding, content = content)

/** Room in buttons that stand side by side, so that their words fit also on a narrow phone. */
val IN_ROW = PaddingValues(10.dp, 8.dp)

/** Buttons of one width: side by side when the words of each fit in one line, else one under another. Together they are as wide as there is room. */
@Composable
fun EqualButtons(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { buttons, room ->
    val gap = BESIDE.roundToPx()
    val each = if (buttons.isEmpty()) 0 else (room.maxWidth - gap * (buttons.size - 1)) / buttons.size
    val beside = buttons.all { it.maxIntrinsicWidth(Constraints.Infinity) <= each }
    val placed = buttons.map { it.measure(Constraints.fixedWidth(if (beside) each else room.maxWidth)) }
    // The place to touch a button is higher than the button, so there is more between them.
    val under = NEAR.roundToPx()
    layout(room.maxWidth, if (beside) placed.maxOfOrNull { it.height } ?: 0 else placed.sumOf { it.height } + under * max(0, placed.size - 1)) {
        var y = 0
        placed.forEachIndexed { at, button ->
            button.placeRelative(if (beside) at * (each + gap) else 0, y)
            if (!beside) y += button.height + under
        }
    }
}

/** A choice; the chosen one has an outline too, so that it isn't told by its colour alone. */
@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null) =
    androidx.compose.material3.FilterChip(
        selected, onClick, label, modifier, enabled, leadingIcon, trailingIcon,
        border = FilterChipDefaults.filterChipBorder(enabled, selected, selectedBorderColor = Green, selectedBorderWidth = 1.5.dp),
    )

/** The main action of a list, beside its title; only a screen reader hears what it adds, as the title says it to the rest. */
@Composable
fun AddAction(what: String, modifier: Modifier = Modifier, label: String = "Dodaj", onClick: () -> Unit) = Button(onClick, modifier.semantics { contentDescription = what }, contentPadding = TIGHT) {
    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
    Text(label, Modifier.padding(start = 4.dp).clearAndSetSemantics {})
}

/** The same in a `PageBar`, where it ends with the content below. */
@Composable
fun BarAction(what: String, onClick: () -> Unit) = AddAction(what, Modifier.padding(end = 12.dp), onClick = onClick)

/** What stands at the bottom of a screen, over what scrolls. */
@Composable
fun BottomPanel(content: @Composable () -> Unit) = Surface(color = Card) {
    Column {
        Separator()
        content()
    }
}

/** Between what a list is narrowed by and the list. */
@Composable
fun Separator(modifier: Modifier = Modifier) = HorizontalDivider(modifier, color = Line)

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

/** A species' latest photo, or its icon. */
@Composable
fun SpeciesMark(species: Species?, photo: ShownPhoto?, size: Dp, modifier: Modifier = Modifier) {
    if (photo != null) {
        Thumb(photo, modifier.size(size))
    } else {
        val color = Color(species?.kind?.color ?: 0xFF6F6A60)
        Box(
            modifier.size(size).background(Card, CircleShape).border(1.5.dp, color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val picture = species?.emoji?.let { pictureOf(it) }
            if (picture != null) Image(picture, null, Modifier.size(size * 0.64f)) else Text(species?.emoji ?: "🌱", fontSize = (size.value * 0.45f).sp)
        }
    }
}

/** Views of one screen, side by side. Labels that need two lines make all of them as tall; where even a word would be broken, they stand one after another. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewSwitch(labels: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) = BoxWithConstraints(modifier) {
    // A little smaller where they wouldn't fit side by side.
    val styles = listOf(MaterialTheme.typography.labelLarge, MaterialTheme.typography.labelMedium)
    val beside = if (labels.size > 2) 4.dp else 6.dp
    val measurer = rememberTextMeasurer()
    val room = constraints.maxWidth / labels.size - with(LocalDensity.current) { (beside * 2 + 4.dp).roundToPx() }
    val style = remember(labels, room, styles, measurer) { styles.firstOrNull { style -> labels.flatMap(::wordsOf).all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room } && labels.all { measurer.measure(it, style, constraints = Constraints(maxWidth = room.coerceAtLeast(0))).lineCount <= 2 } } }
    if (style != null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        for ((i, label) in labels.withIndex()) SegmentedButton(
            i == chosen, { onChoose(i) }, SegmentedButtonDefaults.itemShape(i, labels.size), Modifier.fillMaxHeight(),
            colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), border = SegmentedButtonDefaults.borderStroke(if (i == chosen) Green else MaterialTheme.colorScheme.outline, if (i == chosen) 2.dp else 1.dp), icon = {}, contentPadding = PaddingValues(beside, 4.dp),
        ) { Text(label, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = style) }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        for ((i, label) in labels.withIndex()) FilterChip(i == chosen, { onChoose(i) }, { Text(label) })
    }
}

/** The title of a section, under a line that parts it from the one before; the `first` one has nothing to be parted from. */
@Composable
fun Section(text: String, modifier: Modifier = Modifier, /** How it works, for those who ask. */ info: String? = null, first: Boolean = false, action: @Composable () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(top = if (first) 0.dp else APART / 2)) {
    if (!first) Separator()
    Row(Modifier.fillMaxWidth().padding(top = if (first) NEAR else APART / 2, bottom = NEAR), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
        // The button is never squeezed: a long title goes to the next line.
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (info != null) InfoButton(info)
        action()
    }
}

/** A part that opens when asked for; `about` tells what is inside while it is closed. What was typed in it stays when it closes. */
@Composable
fun Folding(title: String, about: String? = null, open: Boolean, onOpen: (Boolean) -> Unit, modifier: Modifier = Modifier, /** Parted from what is above. */ line: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    if (line) Separator(Modifier.padding(vertical = NEAR))
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = if (open) "Zwiń" else "Rozwiń", role = Role.Button) { onOpen(!open) }.heightIn(min = 48.dp).padding(vertical = 4.dp),
        Arrangement.spacedBy(BESIDE), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (about != null && !open) Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Muted)
    }
    if (open) content()
}

/** A list on a card of its own that folds to its title. `what` is folded, for a screen reader; `done` of all, where they are counted; `add` with what it adds. */
@Composable
fun FoldingCard(
    title: String, colour: Color, what: String, folded: Boolean, onFold: (Boolean) -> Unit, modifier: Modifier = Modifier, done: Pair<Int, Int>? = null, add: Pair<String, () -> Unit>? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Surface(modifier.fillMaxWidth().padding(16.dp, NEAR, 16.dp, BESIDE), MaterialTheme.shapes.medium, Card, border = BorderStroke(1.dp, Line)) {
    Column {
        Row(Modifier.fillMaxWidth().background(colour).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(vertical = NEAR), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                if (done != null) Text(
                    "${done.first}/${done.second}", Modifier.semantics { contentDescription = "zrobione ${done.first} z ${done.second}" },
                    color = Muted, softWrap = false, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (add != null) IconButton(add.second) { Icon(Icons.Rounded.Add, add.first, Modifier.size(24.dp), tint = Green) }
            IconButton({ onFold(!folded) }) {
                Icon(if (folded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, if (folded) "Rozwiń $what" else "Zwiń $what", Modifier.size(24.dp), tint = Green)
            }
        }
        if (!folded) content()
    }
}

/** A part of a form that is filled in later or never; closed, it tells what is `known` already. */
@Composable
fun Details(title: String, known: List<String?>, /** Something in it has to be filled in, so it can't be closed. */ lacking: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Folding(title, known.filterNot { it.isNullOrBlank() }.joinToString(" · ").ifEmpty { null }, open || lacking, { open = it }) {
        Column(Modifier.padding(top = NEAR, bottom = BESIDE), Arrangement.spacedBy(12.dp), content = content)
    }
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

/** Asks before something. When something is `lost` by it, its button says so by its colour. */
@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, cancel: String = "Anuluj", lost: Boolean = true, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        Button({ onDismiss(); onConfirm() }, colors = if (lost) ButtonDefaults.buttonColors(containerColor = Clay) else ButtonDefaults.buttonColors()) { Text(action) }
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

private val FIELD = RoundedCornerShape(12.dp)

@Composable
fun DayField(label: String, day: LocalDate?, modifier: Modifier = Modifier, pastOnly: Boolean = false, onPick: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    ChoiceField(label, day?.short() ?: "Podaj datę", Icons.Rounded.Event, modifier) { picking = true }
    if (picking) DayPicker(day, false, pastOnly, { picking = false }) { picking = false; if (it != null) onPick(it) }
}

/** One that may stay `empty`. */
@Composable
fun ClearableDayField(label: String, day: LocalDate?, empty: String, modifier: Modifier = Modifier, pastOnly: Boolean = false, withYear: Boolean = false, onPick: (LocalDate?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    ChoiceField(label, day?.let { if (withYear) it.withYear() else it.short() } ?: empty, Icons.Rounded.Event, modifier) { picking = true }
    if (picking) DayPicker(day, true, pastOnly, { picking = false }) { picking = false; onPick(it) }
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
    OutlinedButton({ picking = true }, modifier) {
        Icon(Icons.Rounded.Event, null, Modifier.size(20.dp))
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
            // Material puts several buttons of one slot on one another. Without room for all, the date is removed in a row of its own.
            FlowRow(Modifier.fillMaxWidth().padding(start = BESIDE), Arrangement.SpaceBetween) {
                if (clearable && day != null) TextButton({ onPick(null) }) { Text("Usuń datę", color = MaterialTheme.colorScheme.error) }
                Row(Modifier.weight(1f), Arrangement.spacedBy(BESIDE, Alignment.End)) {
                    TextButton(onDismiss) { Text("Anuluj") }
                    Button({ onPick(state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }) }) { Text("Ustaw") }
                }
            }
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

/** What else can be done, behind three dots. The items get what closes it. */
@Composable
fun Menu(what: String = "Menu", items: @Composable (close: () -> Unit) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, what) }
    DropdownMenu(open, { open = false }, containerColor = Card) { items { open = false } }
}

/** A longer text opens where it is. */
@Composable
fun LongText(text: String, modifier: Modifier = Modifier, lines: Int = 4) = Column(modifier) {
    var whole by rememberSaveable(text) { mutableStateOf(false) }
    var long by remember(text) { mutableStateOf(false) }
    Text(text, maxLines = if (whole) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!whole) long = it.hasVisualOverflow })
    if (long || whole) TextButton({ whole = !whole }, contentPadding = PaddingValues(0.dp)) { Text(if (whole) "Zwiń" else "Czytaj więcej") }
}
