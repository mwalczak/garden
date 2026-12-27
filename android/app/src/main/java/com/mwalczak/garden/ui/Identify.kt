package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.UNKNOWN_SPECIES
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.sectionOf
import com.mwalczak.garden.data.toIdentify

/** Plants nobody has recognised yet, each with its place and latest photo. */
@Composable
fun ToIdentifyScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    val plants = remember(snapshot) { snapshot.toIdentify }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Do identyfikacji", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Rośliny, których jeszcze nie rozpoznano. Kiedy już wiesz, co to jest, otwórz roślinę i dotknij „Rozpoznaj”.", color = Muted)
                    Button(ui.nav::addUnknown, enabled = snapshot.garden.areas.isNotEmpty()) { Text("Dodaj nieznaną roślinę") }
                }
            }
            if (plants.isEmpty()) item { Empty("Nic nie czeka na rozpoznanie.") }
            items(plants, { it.id }) { plant ->
                val subject = Subject(plant.speciesId, plant.id)
                val taken = remember(photos, plant) { photos.filter { it.photo.isOf(subject) } }
                Row(
                    Modifier.fillMaxWidth().clickable { ui.nav.open(Screen.Page(subject)) }.padding(vertical = 6.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    SpeciesMark(snapshot.species[plant.speciesId], taken.lastOrNull(), 76.dp)
                    Column(Modifier.weight(1f)) {
                        Text(snapshot.labelOf(plant), style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(snapshot.garden.sectionOf(plant)?.title, snapshot.placeOf(plant)).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
                        val latest = taken.lastOrNull()?.let { "${photoCount(taken.size)}, ostatnie ${it.photo.takenOn.full()}" } ?: "Bez zdjęć"
                        Text(latest, color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/** On the page of a plant that waits: says so, and gives it a species once somebody knows it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToIdentify(snapshot: Snapshot, plant: Plant) {
    val ui = LocalUi.current
    val guess = snapshot.species[plant.speciesId]?.takeIf { it.name != UNKNOWN_SPECIES }
    var choosing by remember { mutableStateOf(false) }
    fun recognise(species: Species) = ui.act({
        ui.nav.replace(Screen.Page(Subject(species.id, plant.id)))
        ui.say("Rozpoznano: ${species.emoji} ${species.name}.")
    }) { ui.app.gardens.recognise(plant.id, species.id) }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
            Text("❓ Do identyfikacji", fontWeight = FontWeight.Bold)
            if (guess != null) Text("Może to ${guess.emoji} ${guess.name}?")
            Text("Po rozpoznaniu zmieni się tylko ten egzemplarz. Zostanie na swoim miejscu, ze zdjęciami i historią.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ choosing = true }, enabled = !ui.busy) { Text("Rozpoznaj") }
                if (guess != null) OutlinedButton({ recognise(guess) }, enabled = !ui.busy) { Text("Tak, to ${guess.name}") }
            }
        }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }, "Co to za roślina?", "Odmianę, której nie ma na liście, dodaj jako nową roślinę, np. „Róża Chopin”.") { choosing = false; recognise(it) }
}

/** The temporary name of a plant nobody has recognised. It can be left out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemporaryNameSheet(name: String, save: String, onClose: () -> Unit, onSave: (String?) -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(name) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text("Roślina do identyfikacji", style = MaterialTheme.typography.titleLarge)
            TextField(text, { text = it }, "Nazwa tymczasowa (opcjonalnie)", 100, "np. Różowe przy płocie")
            Button({ onSave(text.trim().ifEmpty { null }) }, enabled = !ui.busy) { Text(save) }
        }
    }
}
