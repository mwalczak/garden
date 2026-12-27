package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.ShoppingItem
import com.mwalczak.garden.data.ShoppingKind
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.quantity
import com.mwalczak.garden.data.relative
import java.time.LocalDate

/** What to buy for the garden, and what was bought. */
@Composable
fun ShoppingScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val (toBuy, bought) = snapshot.shopping.partition { it.boughtOn == null }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Lista zakupów", ui.nav::back) },
        floatingActionButton = {
            ExtendedFloatingActionButton({ ui.shopping = ShoppingItem("", "", ShoppingKind.Plant) }, containerColor = Green, contentColor = Card) {
                Icon(Icons.Rounded.Add, null)
                Text("Dodaj", Modifier.padding(start = 8.dp))
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
            if (toBuy.isEmpty()) item("nothing") {
                Text(
                    if (bought.isEmpty()) "Dodaj rośliny, środki i akcesoria, które chcesz kupić do ogrodu." else "Wszystko kupione.",
                    Modifier.padding(vertical = 16.dp), color = Muted,
                )
            }
            for (kind in ShoppingKind.entries) {
                val some = toBuy.filter { it.kind == kind }
                if (some.isEmpty()) continue
                item(kind.name) { Section("${kind.icon} ${kind.many}") }
                items(some, { it.id }) { ShoppingRow(it, Modifier.animateItem()) }
            }
            if (bought.isNotEmpty()) {
                item("bought") { Section("Kupione") }
                items(bought.sortedByDescending { it.boughtOn }, { it.id }) { ShoppingRow(it, Modifier.animateItem()) }
            }
        }
    }
}

/** The box marks it bought or puts it back on the list, the rest opens it. */
@Composable
private fun ShoppingRow(item: ShoppingItem, modifier: Modifier) {
    val ui = LocalUi.current
    val bought = item.boughtOn != null
    Row(modifier.fillMaxWidth().clickable { ui.shopping = item }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            bought, { ui.act { ui.app.gardens.saveShoppingItem(item.id, body("bought_on" to if (it) LocalDate.now() else null)) } },
            Modifier.semantics { contentDescription = if (bought) "Przywróć na listę: ${item.name}" else "Kupione: ${item.name}" }, enabled = !ui.busy,
        )
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            val amount = quantity(item.amount, item.unit)
            Text(item.name, style = MaterialTheme.typography.titleMedium, color = if (bought) Muted else Ink, textDecoration = if (bought) TextDecoration.LineThrough else null)
            for (fact in listOfNotNull(listOfNotNull(amount, item.boughtOn?.let { "kupione ${it.relative()}" }).joinToString(" · ").ifEmpty { null }, item.notes)) {
                Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Something to buy; new without an id. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingSheet(item: ShoppingItem, onClose: () -> Unit) {
    val ui = LocalUi.current
    val new = item.id.isEmpty()
    var name by remember { mutableStateOf(item.name) }
    var kind by remember { mutableStateOf(item.kind) }
    var amount by remember { mutableStateOf(item.amount?.plain().orEmpty()) }
    var unit by remember { mutableStateOf(item.unit ?: "szt.") }
    var notes by remember { mutableStateOf(item.notes.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text(if (new) "Co kupić" else "Zmień pozycję", style = MaterialTheme.typography.titleLarge)
            Chips("Rodzaj", ShoppingKind.entries.map { it to "${it.icon} ${it.label}" }, kind) { if (it != null) kind = it }
            TextField(name, { name = it }, "Nazwa", 200)
            AmountFields(amount, { amount = it }, unit, { unit = it })
            TextField(notes, { notes = it }, "Uwagi", 4000, "np. odmiana, sklep, miejsce w ogrodzie", lines = 2)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button(
                    {
                        problem = null
                        val number = amountOf(amount)
                        ui.act(onClose, { problem = it }) {
                            ui.app.gardens.saveShoppingItem(
                                item.id.ifEmpty { null },
                                body("name" to name.trim(), "kind" to kind.name.lowercase(), "amount" to number, "unit" to text(unit).takeIf { number != null }, "notes" to text(notes)),
                            )
                        }
                    },
                    enabled = name.isNotBlank() && amountIsValid(amount) && !ui.busy,
                ) { Text("Zapisz") }
                if (!new) TextButton({ ui.act(onClose, { problem = it }) { ui.app.gardens.deleteShoppingItem(item.id) } }, enabled = !ui.busy) { Text("Usuń z listy", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
