package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.photoCount
import java.time.LocalDate

/** A new photo that repeats one of the garden, or else one picked together with it. The pictures are what Coil can load. */
class Copy(val key: String, val picture: Any, val takenOn: LocalDate?, val same: ShownPhoto?, val twin: Any?)

/** "Dodano: 3 zdjęcia, pominięto: 1 zdjęcie." */
fun addedAndSkipped(added: Int, skipped: Int) =
    if (added == 0) "Nie dodano zdjęć, pominięto: ${photoCount(skipped)}." else "Dodano: ${photoCount(added)}" + if (skipped > 0) ", pominięto: ${photoCount(skipped)}." else "."

/** Takes a photo out of those being added. The phone and the garden keep theirs. */
@Composable
fun BoxScope.RemoveButton(onClick: () -> Unit) = IconButton(onClick, Modifier.align(Alignment.TopEnd).size(40.dp)) {
    Icon(Icons.Rounded.Close, "Usuń z wyboru", Modifier.background(Ink.copy(alpha = 0.55f), CircleShape).padding(4.dp), tint = Color.White)
}

/** Asks about each photo that is there already, next to the one it repeats. They are left out unless the user says otherwise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopiesSheet(
    snapshot: Snapshot,
    copies: List<Copy>,
    /** Keys of those to be added all the same. */
    added: Set<String>,
    /** How many photos will be saved, with those that repeat nothing. */
    saved: Int,
    onClose: () -> Unit,
    onAdd: (Copy, Boolean) -> Unit,
    onDate: (Copy, LocalDate) -> Unit,
    /** `Boolean`: all copies are to be left out, whatever was chosen. */
    onDone: (Boolean) -> Unit,
) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
    Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding(), Arrangement.spacedBy(8.dp)) {
        Text("Powtórzenia: ${photoCount(copies.size)}", style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(copies, { it.key }) { copy ->
                val add = copy.key in added
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Labelled("Nowe") { AsyncImage(copy.picture, "Nowe zdjęcie", it, contentScale = ContentScale.Crop) }
                        if (copy.same != null) {
                            val photo = copy.same.photo
                            val species = snapshot.species[photo.speciesId]?.let { " · ${it.emoji} ${it.name}" }.orEmpty()
                            Labelled("W galerii, ${photo.takenOn.full()}$species") { PhotoImage(copy.same, it, description = "Zdjęcie, które już jest w galerii") }
                        } else Labelled("W tym wyborze") { AsyncImage(copy.twin, "Takie samo zdjęcie w tym wyborze", it, contentScale = ContentScale.Crop) }
                    }
                    Text(
                        if (copy.same != null) "To zdjęcie jest już w galerii. Czy na pewno chcesz je dodać ponownie?"
                        else "To zdjęcie powtarza się w tym wyborze. Zapisze się jedna kopia, chyba że wybierzesz inaczej.",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        FilterChip(!add, { onAdd(copy, false) }, { Text("Pomiń") })
                        FilterChip(add, { onAdd(copy, true) }, { Text("Dodaj mimo to") })
                        if (add && copy.takenOn == null) DayButton(null, "Podaj datę", pastOnly = true) { if (it != null) onDate(copy, it) }
                    }
                }
            }
        }
        val undated = copies.any { it.key in added && it.takenOn == null }
        Button({ onDone(false) }, Modifier.fillMaxWidth(), enabled = !undated) {
            Text(if (undated) "Najpierw podaj brakujące daty" else if (saved > 0) "Zapisz: ${photoCount(saved)}" else "Nie dodawaj")
        }
        OutlinedButton({ onDone(true) }, Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Text("Pomiń wszystkie duplikaty") }
    }
}

@Composable
private fun RowScope.Labelled(label: String, picture: @Composable (Modifier) -> Unit) = Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
    picture(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
    Text(label, color = Muted, style = MaterialTheme.typography.bodySmall)
}
