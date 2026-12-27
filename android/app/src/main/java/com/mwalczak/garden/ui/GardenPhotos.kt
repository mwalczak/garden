package com.mwalczak.garden.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.MONTHS
import com.mwalczak.garden.data.NO_PLANT
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.byName
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.partsOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.stillThere
import com.mwalczak.garden.data.title
import java.time.YearMonth

/** The photos of one section, opened from elsewhere. */
@Composable
fun GardenPhotosScreen(snapshot: Snapshot, all: List<ShownPhoto>, section: String) = Gallery(snapshot, all, PhotoFilter(section = section), Modifier) { PageBar("Zdjęcia ogrodu", LocalUi.current.nav::back) }

/** All photos of the garden. */
@Composable
fun GalleryTab(snapshot: Snapshot, all: List<ShownPhoto>, modifier: Modifier) = Gallery(snapshot, all, PhotoFilter(), modifier) {}

private val PhotoFilterSaver = Saver<PhotoFilter, String>(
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
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.padding(inside), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item("actions", { GridItemSpan(maxLineSpan) }) {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.nav.open(Screen.Import(null)) }) { Text("Importuj zdjęcia z telefonu") }
                        if (all.size > 1 && chosen == null) OutlinedButton({ marking = false; chosen = emptyList() }) { Text("Porównaj dwa zdjęcia") }
                        if (listed.isNotEmpty() && chosen == null && snapshot.garden.sections.isNotEmpty()) {
                            OutlinedButton({ marking = true; target = snapshot.garden.sections.first().id; chosen = emptyList() }) { Text("Przypisz do strefy") }
                        }
                    }
                    SearchField(filter.search, { show(filter.copy(search = it)) }, Modifier.padding(top = 4.dp), "Szukaj po nazwie i opisie")
                    Filters(snapshot, all, filter, ::show)
                    val parts = snapshot.partsOf(filter)
                    Text(if (parts.isEmpty()) "Wszystkie: ${photoCount(listed.size)}" else "Wyniki: ${photoCount(listed.size)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
                    if (parts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (part in parts) InputChip(true, { show(part.without) }, { Text(part.label) }, trailingIcon = { Icon(Icons.Rounded.Close, "Usuń filtr: ${part.label}", Modifier.size(18.dp)) })
                        TextButton({ show(PhotoFilter()) }) { Text("Wyczyść wszystkie") }
                    }
                }
            }
            if (years.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) {
                if (filter.any) Empty("Żadne zdjęcie nie pasuje do tych filtrów.") { Button({ show(PhotoFilter()) }) { Text("Wyczyść filtry") } } else Empty("Nie ma tu jeszcze zdjęć.")
            }
            for ((year, months) in years) {
                item("$year", { GridItemSpan(maxLineSpan) }) { Section("$year · ${photoCount(months.values.sumOf { it.size })}") }
                for ((month, photos) in months) {
                    item("$month", { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                month.title().substringBefore(' '),
                                Modifier.clickable(onClickLabel = "Pokaż w kalendarzu") { ui.nav.open(Screen.Month(month.atDay(1))) }.padding(top = 10.dp, bottom = 6.dp, end = 16.dp),
                                color = Muted, textDecoration = TextDecoration.Underline,
                            )
                            Text(month.atDay(1).season.label, Modifier.padding(top = 10.dp, bottom = 6.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    items(photos, { it.photo.id }) { shown ->
                        Column {
                            val id = shown.photo.id
                            val picked = chosen
                            val on = picked != null && id in picked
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
                            Text(snapshot.species[shown.photo.speciesId]?.name ?: "Ogród", color = Muted, maxLines = shortText, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** What to filter by. Each opens a list of only what the photos have. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(snapshot: Snapshot, all: List<ShownPhoto>, filter: PhotoFilter, onFilter: (PhotoFilter) -> Unit) {
    val photos = remember(snapshot, all) { snapshot.photosOf(all, PhotoFilter()) }
    var choosing by remember { mutableStateOf(false) }
    // All of them in sight, in as many lines as it takes.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("Pora roku", filter.season != null) { close ->
            for (season in Season.entries) DropdownMenuItem({ Text(season.label) }, { close(); onFilter(filter.copy(season = season)) })
        }
        Choice("Miesiąc", filter.month != null) { close ->
            // Within the season, if one is chosen.
            val months = photos.map { it.photo.takenOn }.filter { filter.season == null || it.season == filter.season }.map { it.monthValue }.distinct().sorted()
            if (months.isEmpty()) DropdownMenuItem({ Text("Nie ma zdjęć z tej pory roku") }, { close() }, enabled = false)
            for (month in months) DropdownMenuItem({ Text(MONTHS[month - 1]) }, { close(); onFilter(filter.copy(month = month)) })
        }
        Choice("Rok", filter.year != null) { close ->
            for (year in photos.map { it.photo.takenOn.year }.distinct().sortedDescending()) DropdownMenuItem({ Text("$year") }, { close(); onFilter(filter.copy(year = year)) })
        }
        if (snapshot.garden.sections.isNotEmpty()) Choice("Strefa", filter.section != null) { close ->
            for (one in snapshot.garden.sections) DropdownMenuItem({ Text(one.title) }, { close(); onFilter(filter.copy(section = one.id)) }, leadingIcon = { SectionDot(one) })
            DropdownMenuItem({ Text("Bez strefy") }, { close(); onFilter(filter.copy(section = NO_SECTION)) })
        }
        FilterChip(filter.species != null, { choosing = true }, { Text("Roślina") }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) })
        FilterChip(filter.unmarked, { onFilter(if (filter.unmarked) filter.copy(section = null, species = null) else filter.copy(section = NO_SECTION, species = NO_PLANT)) }, { Text("Bez oznaczeń") })
    }
    if (choosing) PlantFilterSheet(snapshot, photos, { choosing = false }) { choosing = false; onFilter(filter.copy(species = it)) }
}

@Composable
private fun Choice(label: String, on: Boolean, items: @Composable (close: () -> Unit) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    FilterChip(on, { open = true }, { Text(label) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) })
    DropdownMenu(open, { open = false }, containerColor = Card) { items { open = false } }
}

/** Chooses a plant that has photos, or those of no plant. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlantFilterSheet(snapshot: Snapshot, photos: List<ShownPhoto>, onClose: () -> Unit, onPick: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    val counts = remember(photos) { photos.groupingBy { it.photo.speciesId }.eachCount() }
    val species = remember(snapshot, counts, search) { snapshot.species.values.filter { it.id in counts && matches(it.name, search) }.sortedWith(byName) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Zdjęcia której rośliny?", style = MaterialTheme.typography.titleLarge)
            SearchField(search, { search = it })
            LazyColumn(Modifier.weight(1f).imePadding()) {
                if (search.isBlank()) item { PlantChoice("Bez rośliny", counts[""] ?: 0) { onPick(NO_PLANT) } }
                items(species, { it.id }) { PlantChoice("${it.emoji} ${it.name}", counts[it.id] ?: 0) { onPick(it.id) } }
            }
        }
    }
}

@Composable
private fun PlantChoice(name: String, photos: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(name)
    Text(photoCount(photos), color = Muted, style = MaterialTheme.typography.bodyMedium)
}
