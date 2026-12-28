package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.monthName
import java.time.YearMonth

/** So many are shown until the rest is opened. */
private const val SHOWN = 2

/** Hints for a month of every year, ticked off each year anew. Without any, there is nothing. */
@Composable
fun MonthWorks(snapshot: Snapshot, month: YearMonth, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val saved = snapshot.worksOf(month.monthValue)
    val works = saved.works
    val done = saved.done.filter { it.year == month.year }.map { it.work }.toSet()
    var open by remember(month) { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    if (works.isNotEmpty()) {
        Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val count = works.count { it in done }
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text("Prace bez ustalonego dnia", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$count/${works.size}", Modifier.semantics { contentDescription = "zrobione $count z ${works.size}" },
                        color = Muted, softWrap = false, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Zmień prace na ten miesiąc", Modifier.size(20.dp), tint = Muted) }
            }
            for (work in if (open) works else works.take(SHOWN)) {
                val ticked = work in done
                Row(
                    Modifier.fillMaxWidth().toggleable(ticked, enabled = !ui.busy, role = Role.Checkbox) { ui.act { ui.app.gardens.tickWork(month, work, it) } }
                        .heightIn(min = 48.dp).padding(vertical = 4.dp),
                    Arrangement.spacedBy(BESIDE), Alignment.CenterVertically,
                ) {
                    Icon(if (ticked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(24.dp), tint = Green)
                    Text(
                        work, color = if (ticked) Muted else Color.Unspecified, textDecoration = if (ticked) TextDecoration.LineThrough else null,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (works.size > SHOWN) {
                TextButton({ open = !open }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text(if (open) "Mniej" else "Więcej (${works.size - SHOWN})") }
            }
        }
    }
    if (editing) MonthWorksSheet(works, month.monthValue) { editing = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthWorksSheet(works: List<String>, month: Int, onClose: () -> Unit) {
    val ui = LocalUi.current
    // The month and its works stay as they were when the sheet opened.
    val number = remember { month }
    var text by remember { mutableStateOf(works.joinToString("\n")) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saving = Saving(true, problem = problem) {
        problem = null
        ui.act(onClose, { problem = it }) { ui.app.gardens.setMonth(number, text.lines().filter { it.isNotBlank() }) }
    }
    EditSheet("Prace na ${monthName(number)}", text, onClose, saving, MONTH_WORKS) {
        MonthWorksField(text) { text = it }
    }
}

const val MONTH_WORKS = "Wskazówki na ten miesiąc w każdym roku. Nie mają dnia i nigdy nie są zaległe, a co roku odhaczasz je od nowa."

@Composable
fun MonthWorksField(text: String, onChange: (String) -> Unit) = TextField(
    text, onChange, "Każda praca w osobnym wierszu", 10_000, "Np. Usuń z drzew zaschnięte owoce (mumie)", lines = 4,
)
