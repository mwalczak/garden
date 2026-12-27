package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.sort
import com.mwalczak.garden.data.yearBefore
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
            PastRow(snapshot, entry, photo, entry.day.full(), onEdit)
        }
        if (!all && entries.size > SHOWN) TextButton({ all = true }, contentPadding = PaddingValues(0.dp)) { Text("Pokaż więcej (${entries.size - SHOWN})") }
    }
}

/** Something that was done or happened, with its `photo` if it has one; it opens where it was written down. */
@Composable
fun PastRow(snapshot: Snapshot, entry: Entry, photo: ShownPhoto? = null, date: String? = null, onEdit: (Task) -> Unit) {
    val ui = LocalUi.current
    @Composable
    fun row(icon: String, title: String, details: String?, notes: String? = null, onClick: () -> Unit) = Fact(
        { if (photo != null) Thumb(photo, Modifier.size(44.dp)) else Text(icon, fontSize = 22.sp) },
        title, listOfNotNull(date, details).joinToString(" · "), Modifier, notes, onClick = onClick,
    )
    when (entry) {
        is Entry.Work -> entry.task.heading().let { (name, notes) -> row(entry.task.icon, name, snapshot.placeOf(entry.task), notes) { onEdit(entry.task) } }
        is Entry.Planting -> row(entry.species.emoji, "${entry.species.sort.came}: ${entry.species.name}", markCount(entry.plants.size)) { ui.nav.open(entry.screen) }
        is Entry.Event -> row(entry.icon, "${entry.problem}: ${entry.what}", entry.place) { ui.nav.open(entry.screen) }
        is Entry.Occasion -> row(entry.event.icon, entry.event.name, snapshot.nameOf(entry.event.subject), entry.event.notes) { ui.event = entry.event }
        is Entry.Repeat, is Entry.Warranty -> {}
    }
}
