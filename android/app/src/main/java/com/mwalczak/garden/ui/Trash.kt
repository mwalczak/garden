package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.TrashItem
import com.mwalczak.garden.data.TrashKind
import com.mwalczak.garden.data.full

/** Deleted plants and photos, which can be brought back until their day comes. */
@Composable
fun TrashScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    var changes by remember { mutableIntStateOf(0) }
    val asked = ask(snapshot.garden.id to changes) { ui.app.api.trash(snapshot.garden.id) }
    /** Shown until the list is loaded anew. */
    var last by remember { mutableStateOf<List<TrashItem>?>(null) }
    if (asked.answer != null) last = asked.answer
    val items = last
    var emptying by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TrashItem?>(null) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("Kosz", ui.nav::back) {
                if (!items.isNullOrEmpty()) TextButton({ emptying = true }, enabled = !ui.busy) { Text("Opróżnij", color = MaterialTheme.colorScheme.error) }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(
                    "Usunięte rośliny i zdjęcia czekają tu 30 dni, a potem znikają na zawsze. Rośliny, których już nie masz, a chcesz je pamiętać, trzymaj w archiwum: tam zostają bez końca.",
                    color = Muted,
                )
            }
            when {
                items == null && asked.problem != null -> item { Text(asked.problem) }
                items == null -> item { Text("Wczytuję kosz…", color = Muted) }
                items.isEmpty() -> item { Empty("Kosz jest pusty.") }
            }
            items(items.orEmpty(), { it.id }) { item ->
                Deleted(item, { deleting = item }) {
                    val back = when {
                        item.kind == TrashKind.Photo -> "Zdjęcie wróciło."
                        item.archived -> "Roślina wróciła do archiwum."
                        else -> "Roślina wróciła na plan."
                    }
                    ui.act({ changes++; ui.say(back) }) { ui.app.gardens.restore(item.id) }
                }
            }
        }
    }
    if (emptying) Confirm("Opróżnić kosz?", "Wszystko, co w nim jest (${items?.size}), zniknie na zawsze. Tego nie da się cofnąć.", "Opróżnij", { emptying = false }) {
        ui.act({ changes++; ui.say("Kosz jest pusty.") }) { ui.app.api.emptyTrash(snapshot.garden.id) }
    }
    deleting?.let { item ->
        Confirm("Usunąć na zawsze?", "${item.title()}. Tego nie da się cofnąć.", "Usuń", { deleting = null }) {
            ui.act({ changes++ }) { ui.app.api.deleteFromTrash(snapshot.garden.id, item.id) }
        }
    }
}

private fun TrashItem.title() = if (kind == TrashKind.Photo) listOfNotNull("Zdjęcie z ${takenOn?.full()}", name).joinToString(", ") else name ?: "Roślina"

@Composable
private fun Deleted(item: TrashItem, onDelete: () -> Unit, onRestore: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    val ui = LocalUi.current
    if (item.kind == TrashKind.Photo && item.takenOn != null) Thumb(ShownPhoto(Photo(item.id, takenOn = item.takenOn)), Modifier.size(64.dp, 80.dp))
    else Text(item.emoji ?: "🌱", Modifier.size(64.dp).padding(top = 8.dp), fontSize = 34.sp)
    Column(Modifier.weight(1f)) {
        Text(item.title(), style = MaterialTheme.typography.titleMedium)
        val about = listOfNotNull(item.area, "z archiwum".takeIf { item.archived }, item.notes?.takeIf { it.isNotBlank() })
        if (about.isNotEmpty()) Text(about.joinToString(" · "), color = Muted, maxLines = 3, style = MaterialTheme.typography.bodyMedium)
        Text("Usunięto ${item.deletedAt.full()}. Zniknie na zawsze ${item.goneAt.full()}.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onRestore, enabled = !ui.busy) { Text("Przywróć") }
            TextButton(onDelete, enabled = !ui.busy) { Text("Usuń na zawsze", color = MaterialTheme.colorScheme.error) }
        }
    }
}
