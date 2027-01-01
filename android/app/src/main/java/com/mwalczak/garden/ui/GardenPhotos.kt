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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.Lacking
import com.mwalczak.garden.data.MONTHS
import com.mwalczak.garden.data.MarkKind
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.NO_PLANT
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.byName
import com.mwalczak.garden.data.isFavourite
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.lacking
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.partsOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.seasonsOf
import com.mwalczak.garden.data.stillThere
import com.mwalczak.garden.data.title
import java.time.YearMonth
import kotlinx.coroutines.launch

/** The photos of one section, opened from elsewhere. */
@Composable
fun GardenPhotosScreen(snapshot: Snapshot, all: List<ShownPhoto>, section: String) = Gallery(snapshot, all, PhotoFilter(section = section), Modifier, tab = false)

/** All photos of the garden, to choose those that show a tool. They stay as they are. */
@Composable
fun PhotosOfEquipmentScreen(snapshot: Snapshot, all: List<ShownPhoto>, equipmentId: String) {
    val one = snapshot.equipment.firstOrNull { it.id == equipmentId }
    val ui = LocalUi.current
    LaunchedEffect(one == null) { if (one == null) ui.nav.leave() }
    if (one != null) Gallery(snapshot, all, PhotoFilter(), Modifier, tab = false, of = one)
}

/** All photos of the garden. */
@Composable
fun GalleryTab(snapshot: Snapshot, all: List<ShownPhoto>, modifier: Modifier) = Gallery(snapshot, all, PhotoFilter(), modifier, tab = true)

val PhotoFilterSaver = Saver<PhotoFilter, String>(
    save = { json.encodeToString(PhotoFilter.serializer(), it) }, restore = { json.decodeFromString(PhotoFilter.serializer(), it) },
)

/** Photos by year and month, the newest first, with filters that work together. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Gallery(snapshot: Snapshot, all: List<ShownPhoto>, first: PhotoFilter, modifier: Modifier, tab: Boolean, /** The tool photos are chosen for. */ of: Equipment? = null) {
    val ui = LocalUi.current
    var wanted by rememberSaveable(stateSaver = PhotoFilterSaver) { mutableStateOf(first) }
    /** Photos chosen to be compared, or to be put in a section when `marking`; null when a photo just opens. */
    var chosen by rememberSaveable { mutableStateOf<List<String>?>(if (of != null) emptyList() else null) }
    var marking by rememberSaveable { mutableStateOf(of != null) }
    /** Asks for the section the chosen photos are put in. */
    var placing by remember { mutableStateOf(false) }
    BackHandler(chosen != null && of == null) { chosen = null }
    val filter = remember(snapshot, wanted) { snapshot.stillThere(wanted) }
    val listed = remember(snapshot, all, filter) { snapshot.photosOf(all, filter) }
    fun show(new: PhotoFilter) {
        wanted = new
        // Only what is seen is put in a section.
        if (marking && of == null) chosen = chosen?.let { emptyList() }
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
    val waiting = remember(snapshot, all) { all.count { it.pending == null && it.photo.lacking(snapshot.garden.sections.isNotEmpty()).let { l -> l != null && l != Lacking.General } } }
    val actions = @Composable {
        if (chosen == null) {
            AddAction("Importuj zdjęcia z telefonu", label = "Importuj") { ui.nav.open(Screen.Import(null)) }
            var open by remember { mutableStateOf(false) }
            val marks = listed.isNotEmpty() && snapshot.garden.sections.isNotEmpty()
            if (all.size > 1 || marks || waiting > 0) Box {
                IconButton({ open = true }) {
                    BadgedBox({ if (waiting > 0) Badge(containerColor = Clay) }) { Icon(Icons.Rounded.MoreVert, if (waiting > 0) "Więcej działań, do uporządkowania: $waiting" else "Więcej działań") }
                }
                DropdownMenu(open, { open = false }, containerColor = Card) {
                    if (waiting > 0) DropdownMenuItem({ Text("Do uporządkowania ($waiting)") }, { open = false; ui.nav.open(Screen.Sorting) })
                    if (marks) DropdownMenuItem({ Text("Przypisz zdjęcia do strefy") }, { open = false; marking = true; chosen = emptyList() })
                    if (all.size > 1) DropdownMenuItem({ Text("Porównaj dwa zdjęcia") }, { open = false; marking = false; chosen = emptyList() })
                }
            }
        }
    }
    if (placing) PlaceSheet(snapshot, { placing = false }) { section ->
        placing = false
        val picked = chosen.orEmpty()
        val before = snapshot.photos.filter { it.id in picked }
        ui.act({ chosen = null; ui.undoable("Przypisano: ${photoCount(picked.size)}.") { ui.app.gardens.putPhotosBack(before) } }) { ui.app.gardens.putPhotosInSection(picked.toSet(), section) }
    }
    Scaffold(
        modifier,
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { if (!tab) PageBar(if (of != null) "Wybierz zdjęcia" else "Zdjęcia ogrodu", ui.nav::back) { actions() } },
        bottomBar = {
            val picked = chosen
            if (picked != null) BottomPanel {
                Column(Modifier.fillMaxWidth().then(if (tab) Modifier else Modifier.navigationBarsPadding()).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    // Those still waiting on the phone can be changed once they are sent.
                    val sent = listed.filter { it.pending == null }.map { it.photo.id }
                    FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(if (!marking) "Wybrane: ${picked.size} z 2" else if (picked.isEmpty()) if (of != null) "Na kartę: ${of.name}" else "Wybierz zdjęcia" else "Wybrane: ${picked.size}")
                        if (marking && of == null) TextButton({ chosen = if (picked.size == sent.size) emptyList() else sent }) { Text(if (picked.size == sent.size) "Odznacz wszystkie" else "Zaznacz wszystkie") }
                    }
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        TextButton({ if (of != null) ui.nav.back() else chosen = null }) { Text("Anuluj") }
                        if (of != null) Button({
                            ui.act({
                                ui.nav.back()
                                ui.undoable("Dodano na kartę: ${photoCount(picked.size)}.") { ui.app.gardens.showEquipmentIn(of.id, of.galleryPhotoIds) }
                            }) { ui.app.gardens.showEquipmentIn(of.id, of.galleryPhotoIds + picked) }
                        }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Dodaj na kartę") }
                        else if (marking) Button({ placing = true }, enabled = picked.isNotEmpty() && !ui.busy) { Text("Przypisz do strefy") }
                        else Button({ ui.nav.open(Screen.Compare(Subject(""), chosen = picked)) }, enabled = picked.size == 2) { Text("Porównaj") }
                    }
                }
            }
        },
    ) { inside ->
        Box(Modifier.padding(inside)) {
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.pinched(::resize), state, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalArrangement = Arrangement.spacedBy(BESIDE),
        ) {
            item("actions", { GridItemSpan(maxLineSpan) }) {
                Column {
                    if (tab) TabTitle("Galeria") { actions() }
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
                    val all = months.keys.all { "$it" in folded }
                    Row(Modifier.padding(top = if (year == years.keys.first()) 0.dp else 16.dp), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
                        Text("$year", style = MaterialTheme.typography.titleLarge)
                        Text(photoCount(months.values.sumOf { it.size }), Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodyMedium)
                        Fold(all, "miesiące roku $year") { fold(months.keys, !all) }
                    }
                }
                for ((month, photos) in months) {
                    val closed = "$month" in folded
                    item("$month", { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).clickable(onClickLabel = "Pokaż w kalendarzu") { ui.nav.open(Screen.Month(month.atDay(1))) }.heightIn(min = 48.dp),
                                Arrangement.spacedBy(BESIDE), Alignment.CenterVertically,
                            ) {
                                Text(month.title().substringBefore(' '), style = MaterialTheme.typography.titleMedium)
                                Text("${seasonsOf(photos.map { it.photo.takenOn })} · ${photos.size}", color = Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                            Fold(closed, month.title()) { fold(listOf(month), !closed) }
                        }
                    }
                    if (!closed) items(photos, { it.photo.id }) { shown ->
                        Column {
                            val id = shown.photo.id
                            val picked = chosen
                            val there = of != null && id in of.galleryPhotoIds
                            val on = there || picked != null && id in picked
                            Box {
                                Thumb(shown, Modifier.fillMaxWidth().aspectRatio(1f).then(if (picked == null) Modifier else Modifier.semantics { selected = on }.then(if (on) Modifier.border(3.dp, Green, MaterialTheme.shapes.small) else Modifier))) {
                                // A third one takes the place of the one chosen last.
                                when {
                                    picked == null -> ui.nav.open(Screen.Viewer(Subject(""), id, filter = filter))
                                    there -> ui.say("To zdjęcie jest już na karcie.")
                                    on -> chosen = picked - id
                                    !marking -> chosen = picked.take(1) + id
                                    shown.pending != null -> ui.say("To zdjęcie czeka jeszcze na wysłanie.")
                                    else -> chosen = picked + id
                                }
                                }
                                if (picked != null) Pickable(on, Modifier.align(Alignment.TopStart))
                                if (picked != null && snapshot.isFavourite(Marked(MarkKind.Photo, id))) Icon(
                                    Icons.Rounded.Star, "Ulubione", Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).background(Ink.copy(alpha = 0.55f), CircleShape).padding(3.dp), tint = Gold,
                                )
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

/** Shows or hides what belongs to a year or a month. */
@Composable
private fun Fold(closed: Boolean, what: String, onFold: () -> Unit) = IconButton(onFold) {
    Icon(if (closed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, "${if (closed) "Rozwiń" else "Zwiń"}: $what", tint = Muted)
}

/** Over a photo while some are being chosen: whether this one is. */
@Composable
fun Pickable(on: Boolean, modifier: Modifier = Modifier) = Box(
    modifier.padding(6.dp).size(24.dp).background(if (on) Green else Color.Black.copy(alpha = 0.35f), CircleShape).border(2.dp, Color.White, CircleShape), Alignment.Center,
) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = Color.White) }

/** The section photos are put in, or the whole garden. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceSheet(snapshot: Snapshot, onClose: () -> Unit, onPick: (String?) -> Unit) = Sheet("Do której strefy?", onClose, gap = 0.dp) {
    @Composable
    fun Place(name: String, id: String?, mark: @Composable () -> Unit) = Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(id) }.heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), Alignment.Center) { mark() }
        Text(name)
    }
    for (one in snapshot.garden.sections) Place(one.title, one.id) { SectionDot(one) }
    Separator()
    Place("$WHOLE_GARDEN, bez strefy", null) {}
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
    SeasonFilter(days, filter, onFilter)
    // Within the season, if one is chosen, and as they come in it.
    val months = days.filter { filter.season == null || it.season == filter.season }.map { it.monthValue }.distinct().sortedBy { (it + 12 - (filter.season?.first ?: 1)) % 12 }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick("Dowolny miesiąc", "Dowolny miesiąc", months.map { it to MONTHS[it - 1] }, filter.month) { onFilter(filter.copy(month = it)) }
        if (filter.season == null) Pick("Dowolny rok", "Dowolny rok", days.map { it.year }.distinct().sortedDescending().map { it to "$it" }, filter.year) { onFilter(filter.copy(year = it)) }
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
    Sheet(title, onClose, tall = true) {
        SearchField(search, { search = it })
        LazyColumn(Modifier.weight(1f).imePadding()) {
            if (search.isBlank()) item {
                PlantChoice("Dowolna roślina", said(total)) { onPick(null) }
                if ("" in counts) PlantChoice("Bez rośliny", said(counts.getValue(""))) { onPick(NO_PLANT) }
            }
            items(species, { it.id }) { PlantChoice("${it.emoji} ${it.name}", said(counts.getValue(it.id)), it) { onPick(it.id) } }
        }
    }
}

@Composable
private fun PlantChoice(name: String, found: String, species: Species? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, Modifier.weight(1f))
    Text(found, color = Muted, style = MaterialTheme.typography.bodyMedium)
    CorrectButton(species)
}
