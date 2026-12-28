package com.mwalczak.garden.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.count

/** One thing a list is filtered by, and how to take it back. */
class Criterion(val label: String, val drop: () -> Unit)

/** How many things a list shows, e.g. "3 pozycje". */
fun positions(n: Int): String = count(n, "pozycja", "pozycje", "pozycji")

/**
 * Above every list that can be searched: the words looked for, the button of the panel with how much is chosen in it, how much was
 * found, and what the list is filtered by. `onClear` gets whether the words go too.
 */
@Composable
fun FilterBar(
    search: String, onSearch: (String) -> Unit, criteria: List<Criterion>, onClear: (words: Boolean) -> Unit, found: Int, modifier: Modifier = Modifier,
    hint: String = "Szukaj", title: String = "Filtry", said: (Int) -> String = ::positions, /** Also by something that is chosen beside. */ narrowed: Boolean = false, /** Beside how much was found. */ tools: @Composable () -> Unit = {}, /** What the panel offers. */ panel: @Composable ColumnScope.() -> Unit,
) = Column(modifier) {
    var open by remember { mutableStateOf(false) }
    val active = criteria.size
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchField(search, onSearch, Modifier.weight(1f), hint)
        OutlinedButton(
            { open = true }, Modifier.says(if (active > 0) "Filtry, aktywne: $active" else "Filtry"), contentPadding = TIGHT,
            colors = if (active > 0) ButtonDefaults.outlinedButtonColors(containerColor = GreenSoft) else ButtonDefaults.outlinedButtonColors(),
        ) { Text(if (active > 0) "Filtry ($active)" else "Filtry") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Found(found, said, filtered = active > 0 || narrowed || search.isNotBlank(), Modifier.weight(1f))
        tools()
    }
    if (active > 0) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for (one in criteria) InputChip(true, one.drop, { Text(one.label) }, trailingIcon = { Icon(Icons.Rounded.Close, "Usuń filtr: ${one.label}", Modifier.size(18.dp)) })
        TextButton({ onClear(true) }) { Text("Wyczyść wszystkie") }
    }
    if (open) FilterPanel(title, found, active > 0, { onClear(false) }, { open = false }, panel)
}

@Composable
fun Found(n: Int, said: (Int) -> String, filtered: Boolean, modifier: Modifier = Modifier) =
    Text(if (filtered) "Wyniki: ${said(n)}" else "Wszystkie: ${said(n)}", modifier.padding(top = 6.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)

/** Each choice works at once, so the button tells how much is left. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterPanel(title: String, found: Int, active: Boolean, onClear: () -> Unit, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                Button(onClose) { Text("Pokaż wyniki ($found)") }
                TextButton(onClear, enabled = active) { Text("Wyczyść") }
            }
        }
    }

/** A list with something in it, of which nothing fits. */
@Composable
fun NothingFits(onClear: () -> Unit, text: String = "Nic nie pasuje do wyszukiwania i filtrów.") = Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
    Text(text, color = Muted)
    OutlinedButton(onClear) { Text("Wyczyść filtry") }
}

/** Chooses a section by its number, name and colour, the same everywhere; nothing in a garden without sections. */
@Composable
fun SectionPick(snapshot: Snapshot, chosen: String?, others: List<Pair<String, String>> = emptyList(), label: String = "Dowolna strefa", onPick: (String?) -> Unit) {
    val sections = snapshot.garden.sections
    if (sections.isNotEmpty()) Pick(label, "Dowolna strefa", sections.map { it.id to it.title } + others, chosen, { id -> sections.firstOrNull { it.id == id }?.let { SectionDot(it) } }, onPick)
}

fun Snapshot.section(id: String?): GardenSection? = garden.sections.firstOrNull { it.id == id }

val TIGHT = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/** A short label said in full. */
fun Modifier.says(whole: String) = semantics { contentDescription = whole }
