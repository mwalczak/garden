package com.mwalczak.garden.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.since

/** How one plant grew since it was planted, never others of its species. Two of its photos can be compared. */
@Composable
fun GrowthScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, id: String) {
    val ui = LocalUi.current
    val plant = snapshot.plants[id]
    LaunchedEffect(plant == null) { if (plant == null) ui.nav.leave() }
    val species = snapshot.species[plant?.speciesId] ?: return
    if (plant == null) return
    val subject = Subject(species.id, id)
    // From the oldest.
    val photos = remember(allPhotos, plant) { allPhotos.of(subject, null).filter { plant.plantedOn == null || it.photo.takenOn >= plant.plantedOn } }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val two = photos.map { it.photo.id }.filter { it in chosen }
    val comparing = photos.size > 1
    Scaffold(
        containerColor = Paper,
        topBar = { PageBar("Historia wzrostu", ui.nav::back) },
        bottomBar = {
            if (comparing) BottomPanel {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp), Arrangement.spacedBy(6.dp)) {
                    Text(if (two.size < 2) "Wybierz dwa zdjęcia do porównania. Wybrane: ${two.size}" else "Wybrane: 2", color = Muted)
                    Button({ ui.nav.open(Screen.Compare(subject, chosen = two)) }, Modifier.fillMaxWidth(), enabled = two.size == 2) {
                        Icon(Icons.Rounded.Compare, null, Modifier.size(20.dp))
                        Text("Porównaj", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
    ) { inside ->
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("plant", { GridItemSpan(maxLineSpan) }) {
                Column {
                    WithCorrection(species.takeIf { !plant.toIdentify }) { Text(snapshot.nameOf(subject).orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge) }
                    Text(listOfNotNull(species.since(plant.plantedOn), photoCount(photos.size)).joinToString(" · "), color = Muted)
                }
            }
            items(photos, { it.photo.id }) { shown ->
                val photo = shown.photo.id
                val on = comparing && photo in chosen
                Column {
                    // A third one takes the place of the one chosen last.
                    val choose = { chosen = if (on) chosen - photo else chosen.filter { it in two }.take(1) + photo }
                    val frame = if (on) Modifier.border(3.dp, Green, MaterialTheme.shapes.small) else Modifier
                    Thumb(shown, Modifier.fillMaxWidth().aspectRatio(3 / 4f).then(frame).then(if (comparing) Modifier.semantics { selected = on } else Modifier), onClick = choose.takeIf { comparing })
                    Text(shown.photo.takenOn.short(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
                    snapshot.ageOf(shown)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}
