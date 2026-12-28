package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.CALENDAR
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.dayAndMonth
import java.time.LocalDate
import java.time.MonthDay

/** One not in the calendar yet: without an id. */
fun newYearlyDate(day: LocalDate) = YearlyDate("", day.monthValue, day.dayOfMonth, "", CALENDAR)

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
    val saving = Saving(name.isNotBlank() && icon.isNotBlank(), problem = problem, deletion = if (stored) "Usuń" to { deleting = true } else null) {
        problem = null
        val saved = YearlyDate(first.id, date.monthValue, date.dayOfMonth, name.trim(), icon.trim(), notes.trim().ifEmpty { null })
        ui.act(onClose, { problem = it }) { ui.app.gardens.saveYearlyDate(saved) }
    }
    EditSheet(if (stored) "Coroczna data" else "Nowa coroczna data", listOf(date, icon, name, notes), onClose, saving) {
        Text("Kalendarz przypomni o niej co roku. To nie jest praca, więc nigdy nie będzie zaległa.", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(icon, { icon = it.take(16) }, Modifier.width(84.dp), label = { Text("Ikona") }, singleLine = true)
            TextField(name, { name = it }, "Nazwa", 200, "Np. Pankracy", modifier = Modifier.weight(1f), needed = "Podaj nazwę.")
        }
        Lacking(icon.isBlank(), "Podaj ikonę, np. 📅.")
        ChoiceField("Co roku", shown, Icons.Rounded.Event) { picking = true }
        OutlinedTextField(
            notes, { notes = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("Notatka (opcjonalnie)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
    if (picking) DayPicker(date.atYear(LocalDate.now().year), false, false, { picking = false }) {
        picking = false
        if (it != null) date = MonthDay.from(it)
    }
    if (deleting) Confirm("Usunąć tę datę?", "Zniknie z kalendarza we wszystkich latach.", "Usuń", { deleting = false }) {
        ui.act(onClose, { problem = it }) { ui.app.gardens.deleteYearlyDate(first.id) }
    }
}
