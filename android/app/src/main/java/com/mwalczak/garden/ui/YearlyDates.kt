package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.dayAndMonth
import java.time.LocalDate
import java.time.MonthDay

/** One not in the calendar yet: without an id. */
fun newYearlyDate(day: LocalDate) = YearlyDate("", day.monthValue, day.dayOfMonth, "", "📅")

/** Adds what the calendar reminds of every year, or changes or deletes one that is there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearlyDateSheet(first: YearlyDate, onClose: () -> Unit) {
    val ui = LocalUi.current
    val stored = first.id.isNotEmpty()
    var date by remember { mutableStateOf(first.date) }
    var icon by remember { mutableStateOf(first.icon) }
    var name by remember { mutableStateOf(first.name) }
    var notes by remember { mutableStateOf(first.notes.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // In a leap year, so that 29 February has its name.
    val shown = date.atYear(2024).dayAndMonth()
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp)) {
            Text(if (stored) "Coroczna data" else "Nowa coroczna data", style = MaterialTheme.typography.titleLarge)
            Text("Kalendarz przypomni o niej co roku. To nie jest praca, więc nigdy nie będzie zaległa.", color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(icon, { icon = it.take(16) }, Modifier.width(84.dp), label = { Text("Ikona") }, singleLine = true)
                OutlinedTextField(
                    name, { name = it.take(200) }, Modifier.weight(1f), label = { Text("Nazwa") }, placeholder = { Text("Np. Pankracy") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            ChoiceField("Co roku", shown, Icons.Rounded.Event) { picking = true }
            OutlinedTextField(
                notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button(
                    {
                        problem = null
                        val saved = YearlyDate(first.id, date.monthValue, date.dayOfMonth, name.trim(), icon.trim(), notes.trim().ifEmpty { null })
                        ui.act(onClose, { problem = it }) { ui.app.gardens.saveYearlyDate(saved) }
                    },
                    enabled = !ui.busy && name.isNotBlank() && icon.isNotBlank(),
                ) { Text("Zapisz") }
                if (stored) TextButton({ deleting = true }, enabled = !ui.busy) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (picking) DayPicker(date.atYear(LocalDate.now().year), false, false, { picking = false }) {
        picking = false
        if (it != null) date = MonthDay.from(it)
    }
    if (deleting) Confirm("Usunąć tę datę?", "Zniknie z kalendarza we wszystkich latach.", "Usuń", { deleting = false }) {
        ui.act(onClose, { problem = it }) { ui.app.gardens.deleteYearlyDate(first.id) }
    }
}
