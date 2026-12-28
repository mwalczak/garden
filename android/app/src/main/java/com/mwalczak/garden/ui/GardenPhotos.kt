package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Lacking
import com.mwalczak.garden.data.MONTHS
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.NO_PLANT
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.byName
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.lacking
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.partsOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.stillThere
import com.mwalczak.garden.data.title
import java.time.YearMonth
import kotlinx.coroutines.launch

/** The photos of one section, opened from elsewhere. */
@Composable
fun GardenPhotosScreen(snapshot: Snapshot, all: List<ShownPhoto>, section: String) = Gallery(snapshot, all, PhotoFilter(section = section), Modifier) { PageBar("Zdjęcia ogrodu", LocalUi.current.nav::back) }

/** All photos of the garden. */
@Composable
fun GalleryTab(snapshot: Snapshot, all: List<ShownPhoto>, modifier: Modifier) = Gallery(snapshot, all, PhotoFilter(), modifier) {}

val PhotoFilterSaver = Saver<PhotoFilter, String>(
    save = { json.encodeToString(PhotoFilter.serializer(), it) }, restore = { json.decodeFromString(PhotoFilter.serializer(), it) },
)

/** Photos by year and month, the newest first, with filters that work together. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Gallery(snapshot: Snapshot, all: List<ShownPhoto>, first: PhotoFilter, modifier: Modifier, topBar: @Composable () -> Unit) {
    val ui = LocalUi.current
    var wanted by rememberSaveable(stateSaver = PhotoFilterSaver) { mutableStateOf(first) }
    /** Photos chosen to be compared, or to be put in a section when `marking`; null when a photo just opens. */
    var chosen by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var marking by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(chosen != null) { chosen = null }
    val filter = remember(snapshot, wanted) { snapshot.stillThere(wanted) }
    val listed = remember(snapshot, all, filter) { snapshot.photosOf(all, filter) }
    fun show(new: PhotoFilter) {
        wanted = new
        // Only what is seen is put in a section.
        if (marking) chosen = chosen?.let { emptyList() }
    }
    val years = remember(listed) {
        listed.asReversed().groupBy { it.photo.takenOn.year }.mapValues { (_, photos) -> photos.groupBy { YearMonth.from(it.photo.takenOn) } }
    }
    /** Months of which only the name is shown, as "2026-05". */
    var folded by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    fun fold(months: Collection<YearMonth>, on: Boolean) {
        val names = months.map { "$it" }
        folded = if (on) (folded + names).distinct() else folded - names.toSet()
    }
    var columns by remember { mutableIntStateOf(ui.app.session.columns) }
    fun resize(by: Int) {
        columns = (columns + by).coerceIn(COLUMNS)
        ui.app.session.columns = columns
    }
    val state = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var jumping by remember { mutableStateOf(false) }
    /** Where in the grid each month begins; first come the buttons and the filters. */
    val starts = remember(years, folded) {
        var at = 1
        buildList {
            for (months in years.values) {
                at++
                for ((month, photos) in months) {
                    add(month to at)
                    at += 1 + if ("$month" in folded) 0 else photos.size
                }
            }
        }
    }
    if (jumping) MonthSheet(years.mapValues { (_, months) -> months.mapValues { it.value.size } }, { jumping = false }) { month ->
        jumping = false
        fold(listOf(month), false)
        starts.firstOrNull { it.first == month }?.let { (_, at) -> scope.launch { state.scrollToItem(at) } }
    }
    Scaffold(
        modifier,
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = topBar,
        bottomBar = {
            val picked = chosen
            if (picked != null && marking) Surface(color = Card, shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                    // Those still waiting on the phone can be changed once they are sent.
                    val sent = listed.filter { it.pending == null }.map { it.photo.id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (picked.isEmpty()) "Wybierz zdjęcia" else "Wybrane: ${picked.size}", Modifier.weight(1f))
                        TextButton({ chosen = if (picked.size == sent.size) emptyList() else sent }) { Text(if (picked.size == sent.size) "Odznacz wszystkie" else "Zaznacz wszystkie") }
                    }
                    SectionField(snapshot, target) { target = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.act({ chosen = null; ui.say("Przypisano: ${photoCount(picked.size)}.") }) { ui.app.gardens.putPhotosInSection(picked.toSet(), target) } }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Przypisz") }
                        TextButton({ chosen = null }) { Text("Anuluj") }
                    }
                }
            } else if (picked != null) {
                Surface(color = Card, shadowElevation = 8.dp) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Text("Wybrane: ${picked.size} z 2", Modifier.weight(1f))
                        TextButton({ chosen = null }) { Text("Anuluj") }
                        Button({ ui.nav.open(Screen.Compare(Subject(""), chosen = picked)) }, enabled = picked.size == 2) { Text("Porównaj") }
                    }
                }
            }
        },
    ) { inside ->
        Box(Modifier.padding(inside)) {
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.pinched(::resize), state, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item("actions", { GridItemSpan(maxLineSpan) }) {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.nav.open(Screen.Import(null)) }, Modifier.says("Importuj zdjęcia z telefonu"), contentPadding = TIGHT) { Text("Importuj") }
                        if (all.size > 1 && chosen == null) {
                            OutlinedButton({ marking = false; chosen = emptyList() }, Modifier.says("Porównaj dwa zdjęcia"), contentPadding = TIGHT) { Text("Porównaj") }
                        }
                        if (listed.isNotEmpty() && chosen == null && snapshot.garden.sections.isNotEmpty()) {
                            OutlinedButton(
                                { marking = true; target = snapshot.garden.sections.first().id; chosen = emptyList() }, Modifier.says("Przypisz zdjęcia do strefy"), contentPadding = TIGHT,
                            ) { Text("Do strefy") }
                        }
                        val waiting = remember(snapshot, all) { all.count { it.pending == null && it.photo.lacking(snapshot.garden.sections.isNotEmpty()).let { l -> l != null && l != Lacking.General } } }
                        if (waiting > 0 && chosen == null) OutlinedButton({ ui.nav.open(Screen.Sorting) }, contentPadding = TIGHT) { Text("Do uporządkowania ($waiting)") }
                    }
                    val criteria = snapshot.partsOf(filter.copy(search = "")).map { Criterion(it.label) { show(it.without.copy(search = filter.search)) } }
                    FilterBar(
                        filter.search, { show(filter.copy(search = it)) }, criteria, { words -> show(PhotoFilter(search = if (words) "" else filter.search)) }, listed.size,
                        title = "Filtry zdjęć", said = ::photoCount,
                        tools = {
                            if (starts.size > 1) IconButton({ jumping = true }) { Icon(Icons.Rounded.CalendarMonth, "Przejdź do miesiąca", tint = Green) }
                            if (listed.isNotEmpty()) {
                                IconButton({ resize(1) }, enabled = columns < COLUMNS.last) { Icon(Icons.Rounded.ZoomOut, "Mniejsze miniatury") }
                                IconButton({ resize(-1) }, enabled = columns > COLUMNS.first) { Icon(Icons.Rounded.ZoomIn, "Większe miniatury") }
                            }
                        },
                    ) { PhotoFilters(snapshot, all, filter, ::show) }
                }
            }
            if (years.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) {
                if (filter.any) NothingFits({ show(PhotoFilter()) }, "Żadne zdjęcie nie pasuje do tych filtrów.") else EmptyList("Nie ma tu jeszcze zdjęć.")
            }
            for ((year, months) in years) {
                item("$year", { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = if (year == years.keys.first()) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$year · ${photoCount(months.values.sumOf { it.size })}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        val all = months.keys.all { "$it" in folded }
                        if (months.size > 1) TextButton({ fold(months.keys, !all) }, Modifier.says(if (all) "Rozwiń miesiące roku $year" else "Zwiń miesiące roku $year")) { Text(if (all) "Rozwiń" else "Zwiń") }
                    }
                }
                for ((month, photos) in months) {
                    val closed = "$month" in folded
                    item("$month", { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                month.title().substringBefore(' '),
                                Modifier.clickable(onClickLabel = "Pokaż w kalendarzu") { ui.nav.open(Screen.Month(month.atDay(1))) }.padding(top = 4.dp, bottom = 4.dp, end = 16.dp),
                                color = Muted, textDecoration = TextDecoration.Underline,
                            )
                            Text("${month.atDay(1).season.label} · ${photos.size}", Modifier.weight(1f).padding(top = 4.dp, bottom = 4.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
                            IconButton({ fold(listOf(month), !closed) }) {
                                Icon(if (closed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, "${if (closed) "Rozwiń" else "Zwiń"}: ${month.title()}", tint = Muted)
                            }
                        }
                    }
                    if (!closed) items(photos, { it.photo.id }) { shown ->
                        Column {
                            val id = shown.photo.id
                            val picked = chosen
                            val on = picked != null && id in picked
                            Box {
                                Thumb(shown, Modifier.fillMaxWidth().aspectRatio(1f).then(if (on) Modifier.border(4.dp, Clay, MaterialTheme.shapes.small).semantics { selected = true } else Modifier)) {
                                // A third one takes the place of the one chosen last.
                                when {
                                    picked == null -> ui.nav.open(Screen.Viewer(Subject(""), id, filter = filter))
                                    on -> chosen = picked - id
                                    !marking -> chosen = picked.take(1) + id
                                    shown.pending != null -> ui.say("To zdjęcie czeka jeszcze na wysłanie.")
                                    else -> chosen = picked + id
                                }
                                }
                                // On the smallest ones it would leave nothing to see, or to touch.
                                if (picked == null && shown.pending == null && columns <= NAMED) StarButton(
                                    snapshot, Marked(MarkKind.Photo, id), Modifier.align(Alignment.BottomEnd).size(40.dp), Modifier.background(Ink.copy(alpha = 0.55f), CircleShape).padding(4.dp), off = Color.White,
                                )
                            }
                            if (columns <= NAMED) Text(snapshot.species[shown.photo.speciesId]?.let { "${it.emoji} ${it.name}" } ?: "Ogród", color = Muted, maxLines = shortText, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
            Timeline(state, starts, Modifier.align(Alignment.TopEnd)) { jumping = true }
        }
    }
}

/** How many photos can be side by side, and up to how many have room for a name. */
private val COLUMNS = 2..6
private const val NAMED = 4

/** What to filter by, with only what the photos have. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoFilters(snapshot: Snapshot, all: List<ShownPhoto>, filter: PhotoFilter, onFilter: (PhotoFilter) -> Unit) {
    val photos = remember(snapshot, all) { snapshot.photosOf(all, PhotoFilter()) }
    val days = remember(photos) { photos.map { it.photo.takenOn } }
    Chips("Pora roku", Season.entries.map { it to it.label }, filter.season, clearable = true) { onFilter(filter.copy(season = it)) }
    // Within the season, if one is chosen.
    val months = days.filter { filter.season == null || it.season == filter.season }.map { it.monthValue }.distinct().sorted()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick("Dowolny miesiąc", "Dowolny miesiąc", months.map { it to MONTHS[it - 1] }, filter.month) { onFilter(filter.copy(month = it)) }
        Pick("Dowolny rok", "Dowolny rok", days.map { it.year }.distinct().sortedDescending().map { it to "$it" }, filter.year) { onFilter(filter.copy(year = it)) }
        SectionPick(snapshot, filter.section, listOf(NO_SECTION to "Bez strefy")) { onFilter(filter.copy(section = it)) }
        PlantPick(snapshot, "Zdjęcia której rośliny?", filter.species, photos.groupingBy { it.photo.speciesId }.eachCount(), photos.size, ::photoCount) { onFilter(filter.copy(species = it)) }
    }
    MarkFilters(snapshot, filter.favourite, { onFilter(filter.copy(favourite = it)) }, filter.tags) { onFilter(filter.copy(tags = it)) }
    FilterChip(filter.unmarked, { onFilter(if (filter.unmarked) filter.copy(section = null, species = null) else filter.copy(section = NO_SECTION, species = NO_PLANT)) }, { Text("Bez oznaczeń (bez strefy i rośliny)") })
}

/** Chooses one of the plants that have something, with how much; those of no plant are counted under "". */
@Composable
fun PlantPick(snapshot: Snapshot, title: String, chosen: String?, counts: Map<String, Int>, total: Int, said: (Int) -> String, onPick: (String?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    FilterChip(
        chosen != null, { choosing = true },
        { Text(if (chosen == NO_PLANT) "Bez rośliny" else snapshot.species[chosen]?.let { "${it.emoji} ${it.name}" } ?: "Dowolna roślina", maxLines = shortText, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) },
    )
    if (choosing) PlantFilterSheet(snapshot, title, counts, total, said, { choosing = false }) { choosing = false; onPick(it) }
}

/** Chooses a plant that has something, or no plant. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlantFilterSheet(
    snapshot: Snapshot, title: String, counts: Map<String, Int>, total: Int, said: (Int) -> String, onClose: () -> Unit, onPick: (String?) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val species = remember(snapshot, counts, search) { snapshot.species.values.filter { it.id in counts && matches(it.name, search) }.sortedWith(byName) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            SearchField(search, { search = it })
            LazyColumn(Modifier.weight(1f).imePadding()) {
                if (search.isBlank()) item {
                    PlantChoice("Dowolna roślina", said(total)) { onPick(null) }
                    if ("" in counts) PlantChoice("Bez rośliny", said(counts.getValue(""))) { onPick(NO_PLANT) }
                }
                items(species, { it.id }) { PlantChoice("${it.emoji} ${it.name}", said(counts.getValue(it.id))) { onPick(it.id) } }
            }
        }
    }
}

@Composable
private fun PlantChoice(name: String, found: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(name)
    Text(found, color = Muted, style = MaterialTheme.typography.bodyMedium)
}
