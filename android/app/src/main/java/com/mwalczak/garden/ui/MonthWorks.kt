package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.monthName

/** Hints for a `month` (1 to 12) of every year, in two lines at most until opened. */
@Composable
fun MonthWorks(snapshot: Snapshot, month: Int, modifier: Modifier = Modifier) {
    val works = snapshot.worksOf(month)
    var open by remember(month) { mutableStateOf(false) }
    var long by remember(month, works) { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    if (works.isEmpty()) {
        TextButton({ editing = true }, modifier, contentPadding = PaddingValues(horizontal = 16.dp)) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text("Prace na ten miesiąc", Modifier.padding(start = 4.dp))
        }
    } else {
        Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(long || open) { open = !open }.padding(vertical = 4.dp)) {
                if (open) {
                    for (work in works) Text("· $work", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        works.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        onTextLayout = { if (it.hasVisualOverflow) long = true },
                    )
                }
                if (long || open) Text(if (open) "Mniej" else "Więcej", color = Green, style = MaterialTheme.typography.labelLarge)
            }
            IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Zmień prace na ten miesiąc", Modifier.size(20.dp), tint = Muted) }
        }
    }
    if (editing) MonthWorksSheet(works, month) { editing = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthWorksSheet(works: List<String>, month: Int, onClose: () -> Unit) {
    val ui = LocalUi.current
    // The month and its works stay as they were when the sheet opened.
    val number = remember { month }
    var text by remember { mutableStateOf(works.joinToString("\n")) }
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("Prace na ${monthName(number)}", style = MaterialTheme.typography.titleLarge)
            Text("Wskazówki na ten miesiąc w każdym roku. Nie mają dnia i nigdy nie są zaległe.", color = Muted)
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Każda praca w osobnym wierszu") },
                placeholder = { Text("Np. Usuń z drzew zaschnięte owoce (mumie)") }, minLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                {
                    problem = null
                    ui.act(onClose, { problem = it }) { ui.app.gardens.setMonth(number, text.lines().filter { it.isNotBlank() }) }
                },
                Modifier.padding(bottom = 16.dp), enabled = !ui.busy,
            ) { Text("Zapisz") }
        }
    }
}
