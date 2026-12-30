package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.Change
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.asTask
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.moment
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.subject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

private fun moment(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime().moment()

fun changeCount(n: Int) = count(n, "zmiana", "zmiany", "zmian")

/** That there is no connection, from when the garden on screen is, and what waits to be sent. */
@Composable
fun ConnectionNotice(loaded: Boolean) {
    val ui = LocalUi.current
    val state by ui.app.gardens.state.collectAsStateWithLifecycle()
    val photos by ui.app.uploads.pending.collectAsStateWithLifecycle()
    val changes by ui.app.gardens.changes.waiting.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val waiting = photos.size + changes.size
    val refused = photos.count { it.problem != null } + changes.count { it.problem != null }
    val texts = listOfNotNull(
        state.problem?.let { if (loaded) "Bez połączenia. Ogród ${state.at?.let { at -> "z ${moment(at)}" } ?: "z ostatniej wizyty"}." else it },
        when {
            refused > 0 -> "Czeka na Twoją decyzję: ${changeCount(refused)}."
            waiting > 0 -> "Do wysłania: ${changeCount(waiting)}." + if (state.problem == null) "" else " Wyślą się same, gdy będzie zasięg."
            else -> null
        },
    )
    if (texts.isNotEmpty()) Notice(texts.joinToString(" ")) {
        Column {
            if (waiting > 0 && loaded) TextButton({ ui.nav.open(Screen.Waiting) }) { Text("Pokaż") }
            if (state.problem != null) TextButton({ scope.launch { ui.app.gardens.refresh() } }, enabled = !state.loading) { Text("Odśwież") }
        }
    }
}

/** What was done without a connection and waits to be sent, and what the server didn't take, for the user to decide about. */
@Composable
fun WaitingScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val photos by ui.app.uploads.pending.collectAsStateWithLifecycle()
    val changes by ui.app.gardens.changes.waiting.collectAsStateWithLifecycle()
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Do wysłania", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (photos.isEmpty() && changes.isEmpty()) item { EmptyList("Wszystko jest już na serwerze.") } else item {
                Text("Te zmiany są zapisane w telefonie i zostaną po zamknięciu aplikacji. Wyślą się same, gdy będzie zasięg.", color = Muted)
                TextButton({ ui.app.sendWaiting() }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Wyślij teraz") }
            }
            // What needs the user is first.
            items(changes.sortedBy { it.problem == null }, { it.key }) { ChangeCard(snapshot, it) }
            items(photos.sortedBy { it.problem == null }, { it.id }) { PhotoCard(snapshot, it) }
        }
    }
}

private fun Snapshot.titleOf(change: Change): String = when (change.kind) {
    Change.Kind.Task -> change.asTask().let { listOfNotNull(if (it.doneOn != null) "Wykonana praca" else "Nowa praca", it.heading().first, subject(it)?.let(::nameOf)).joinToString(" · ") }
    Change.Kind.Done -> listOfNotNull("Wykonano", change.task?.heading()?.first, change.task?.let(::subject)?.let(::nameOf)).joinToString(" · ")
    Change.Kind.Event -> "Wydarzenie · ${change["name"]}"
    Change.Kind.Note -> "Wniosek · ${change["text"]}"
    Change.Kind.Occurrence -> listOfNotNull(
        "Szkodnik lub choroba", change["problem_id"]?.let(health::problemName), change["plant_id"]?.let { plants[it] }?.let { species[it.speciesId]?.name },
    ).joinToString(" · ")
    Change.Kind.Harvest -> listOfNotNull("Zbiór", (change["plant_id"]?.let { plants[it]?.speciesId } ?: change["species_id"])?.let { species[it]?.name }).joinToString(" · ")
    Change.Kind.MonthWork -> "Praca miesiąca · ${change["work"]}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Waiting(title: String, details: String, problem: String?, actions: @Composable () -> Unit) = Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, Card) {
    Column(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(details, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun ChangeCard(snapshot: Snapshot, change: Change) {
    val ui = LocalUi.current
    val changes = ui.app.gardens.changes
    var discarding by remember { mutableStateOf(false) }
    // One of another garden can be named only by what it says itself.
    val here = snapshot.garden.id == change.gardenId
    val day = change["done_on"]?.let(LocalDate::parse)
    fun again(update: (Change) -> Change) = ui.act(ui.app::sendWaiting) { changes.edit(change.key, update) }
    Waiting(
        (if (here) runCatching { snapshot.titleOf(change) }.getOrNull() else null) ?: "Zmiana w innym ogrodzie",
        listOfNotNull(day?.takeIf { change.kind == Change.Kind.Done }?.let { "wykonano ${it.short()}" }, "zapisano ${moment(change.madeAt)}").joinToString(" · "), change.problem,
    ) {
        when {
            change.doneOn != null -> {
                Button({ ui.act { ui.app.gardens.insist(change) } }, enabled = !ui.busy) { Text("Wpisz moją datę: ${day?.short()}") }
                OutlinedButton({ ui.act { changes.discard(change.key) } }, enabled = !ui.busy) { Text("Zostaw ${change.doneOn.short()}") }
            }
            change.gone -> {
                Button({ ui.act { ui.app.gardens.writeAnew(change) } }, enabled = !ui.busy) { Text("Zapisz jako nową wykonaną pracę") }
                OutlinedButton({ discarding = true }, enabled = !ui.busy) { Text("Odrzuć", color = MaterialTheme.colorScheme.error) }
            }
            else -> {
                if (change.problem != null) {
                    Button({ again { it.copy(problem = null) } }, enabled = !ui.busy) { Text("Spróbuj ponownie") }
                    if (change.canBeFree) OutlinedButton({ again { it.free() } }, enabled = !ui.busy) { Text("Zapisz bez powiązania") }
                }
                TextButton({ discarding = true }, enabled = !ui.busy, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (discarding) Confirm("Usunąć tę zmianę?", "Nie ma jej jeszcze na serwerze, więc tego nie da się cofnąć.", "Usuń", { discarding = false }) { ui.act { changes.discard(change.key) } }
}

@Composable
private fun PhotoCard(snapshot: Snapshot, photo: PendingPhoto) {
    val ui = LocalUi.current
    var discarding by remember { mutableStateOf(false) }
    val of = if (snapshot.garden.id == photo.gardenId) snapshot.species[photo.speciesId]?.name else "inny ogród"
    Waiting(listOfNotNull("Zdjęcie", of).joinToString(" · "), "z ${photo.takenOn.short()}", photo.problem) {
        if (photo.problem != null) Button({ ui.app.uploads.retry(photo.id); ui.app.sendWaiting() }) { Text("Spróbuj ponownie") }
        TextButton({ discarding = true }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
    }
    if (discarding) Confirm("Usunąć zdjęcie?", "Nie ma go jeszcze na serwerze, więc tego nie da się cofnąć.", "Usuń", { discarding = false }) { ui.app.uploads.discard(photo.id) }
}
