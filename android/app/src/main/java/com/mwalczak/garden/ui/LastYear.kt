package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.HARVEST
import com.mwalczak.garden.data.HARVEST_ICON
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.came
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.manyMarks
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.said
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.weekInEarlierYears
import com.mwalczak.garden.data.withYear
import com.mwalczak.garden.data.yearBefore
import com.mwalczak.garden.data.yearCount
import java.time.LocalDate

/** So many are shown until the rest is opened. */
private const val SHOWN = 3

/** What was done and happened on the same day a year before `day`; nothing when there was none. */
@Composable
fun LastYear(snapshot: Snapshot, day: LocalDate, modifier: Modifier = Modifier, onEdit: (Task) -> Unit) {
    val entries = remember(snapshot, day) { snapshot.yearBefore(day) }
    var all by remember(day) { mutableStateOf(false) }
    if (entries.isEmpty()) return
    val photos = allPhotos(snapshot)
    Column(modifier) {
        Section("Rok temu w ogrodzie")
        for (entry in if (all) entries else entries.take(SHOWN)) {
            val photo = remember(photos, entry) { photos.firstOrNull { it.photo.isOf(entry) } }
            PastRow(snapshot, entry, photo, entry.day.short(), onEdit)
        }
        if (!all && entries.size > SHOWN) TextButton({ all = true }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż więcej (${entries.size - SHOWN})") }
    }
}

/** The same week in earlier years, year by year; nothing when there was none. */
@Composable
fun EarlierWeeks(snapshot: Snapshot, day: LocalDate, withoutDay: Boolean, modifier: Modifier = Modifier, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    val photos = allPhotos(snapshot)
    val memories = remember(snapshot, photos, day, withoutDay) { snapshot.weekInEarlierYears(day, photos, withoutDay) }
    /** The years whose entries are all shown. */
    var opened by remember(day) { mutableStateOf(emptySet<Int>()) }
    if (memories.isEmpty()) return
    Column(modifier) {
        Section("Ten tydzień w poprzednich latach")
        for ((years, entries, loose) in memories) {
            Text(if (years == 1) "Rok temu" else "${yearCount(years)} temu", Modifier.padding(top = 8.dp), color = Muted, style = MaterialTheme.typography.titleSmall)
            for (entry in if (years in opened) entries else entries.take(SHOWN)) {
                val photo = remember(photos, entry) { photos.firstOrNull { it.photo.isOf(entry) } }
                PastRow(snapshot, entry, photo, entry.day.withYear(), onEdit)
            }
            if (years !in opened && entries.size > SHOWN) TextButton({ opened = opened + years }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż więcej (${entries.size - SHOWN})") }
            if (loose.isNotEmpty()) LazyRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(loose, { it.photo.id }) { shown ->
                    Column(Modifier.width(96.dp)) {
                        Thumb(shown, Modifier.size(96.dp, 122.dp)) { ui.nav.open(Screen.Viewer(Subject(""), shown.photo.id, only = loose.map { it.photo.id })) }
                        Text(shown.photo.takenOn.withYear(), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Something that was done or happened, with its `photo` if it has one; it opens where it was written down. */
@Composable
fun PastRow(snapshot: Snapshot, entry: Entry, photo: ShownPhoto? = null, date: String? = null, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    @Composable
    fun row(icon: String, title: String, details: String?, notes: String? = null, species: Species? = null, onClick: () -> Unit) = Fact(
        { if (photo != null) Thumb(photo, Modifier.size(44.dp)) else Text(icon, fontSize = 22.sp) },
        title, listOfNotNull(date, details).joinToString(" · "), Modifier, notes, end = { CorrectButton(species) }, onClick = onClick,
    )
    when (entry) {
        is Entry.Work -> entry.task.heading().let { (name, notes) -> row(entry.task.icon, name, snapshot.placeOf(entry.task), notes) { onEdit(entry.task) } }
        is Entry.Sky -> row(entry.event.icon, entry.event.name, listOfNotNull(entry.event.place, entry.event.hours).joinToString(" · ")) { onEdit(entry.task) }
        is Entry.Planting -> row(entry.species.emoji, "${entry.species.came}: ${entry.species.name}", manyMarks(entry.plants.size), species = entry.species) { ui.nav.open(entry.screen) }
        is Entry.Event -> row(entry.icon, "${entry.problem}: ${entry.what}", entry.place) { ui.nav.open(entry.screen) }
        is Entry.Picked -> row(HARVEST_ICON, "$HARVEST: ${entry.species.name}", listOfNotNull(entry.harvest.variety, entry.harvest.said().ifEmpty { null }).joinToString(" · "), entry.harvest.notes) { ui.form = HealthForm.OfHarvest(entry.harvest) }
        is Entry.Occasion -> row(entry.event.icon, entry.event.name, snapshot.nameOf(entry.event.subject), entry.event.notes) { ui.event = entry.event }
        is Entry.Repeat, is Entry.Warranty -> {}
    }
}
