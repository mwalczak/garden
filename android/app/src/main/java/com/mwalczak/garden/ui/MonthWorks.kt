package com.mwalczak.garden.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import com.mwalczak.garden.data.DeletedYears
import com.mwalczak.garden.data.MonthWork
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.name
import com.mwalczak.garden.data.title
import java.time.YearMonth

/** So many are shown until the rest is opened. */
private const val SHOWN = 2

/** Hints for a month, once or every year, ticked off each year anew, on one card that folds to its title. Without any, there is nothing. */
@Composable
fun MonthWorks(snapshot: Snapshot, month: YearMonth, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val works = snapshot.worksOf(month)
    var open by remember(month) { mutableStateOf(false) }
    var folded by remember { mutableStateOf(ui.app.session.worksFolded) }
    /** With the month it was opened in, as another one may be turned to meanwhile. */
    var editing by remember { mutableStateOf<Pair<YearMonth, MonthWork?>?>(null) }
    if (works.isNotEmpty()) Surface(modifier.fillMaxWidth().padding(16.dp, NEAR, 16.dp, BESIDE), MaterialTheme.shapes.medium, Card, border = BorderStroke(1.dp, Line)) {
        Column {
            Row(Modifier.fillMaxWidth().background(GreenSoft).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = works.count { month.year in it.done }
                Row(Modifier.weight(1f), Arrangement.spacedBy(BESIDE), Alignment.CenterVertically) {
                    Text("Prace na ${month.name()}", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$count/${works.size}", Modifier.semantics { contentDescription = "zrobione $count z ${works.size}" },
                        color = Muted, softWrap = false, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                IconButton({ editing = month to null }) { Icon(Icons.Rounded.Add, "Dodaj pracę na ten miesiąc", Modifier.size(24.dp), tint = Green) }
                IconButton({ folded = !folded; ui.app.session.worksFolded = folded }) {
                    Icon(if (folded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, if (folded) "Rozwiń prace miesiąca" else "Zwiń prace miesiąca", Modifier.size(24.dp), tint = Green)
                }
            }
            if (!folded) for (work in if (open) works else works.take(SHOWN)) {
                Separator()
                val ticked = month.year in work.done
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).toggleable(ticked, enabled = !ui.busy, role = Role.Checkbox) { ui.act { ui.app.gardens.tickWork(month, work, it) } }
                            .heightIn(min = 48.dp).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                        Arrangement.spacedBy(BESIDE), Alignment.CenterVertically,
                    ) {
                        Icon(if (ticked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(24.dp), tint = Green)
                        Text(
                            work.work, color = if (ticked) Muted else Color.Unspecified, textDecoration = if (ticked) TextDecoration.LineThrough else null,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    IconButton({ editing = month to work }) { Icon(Icons.Rounded.Edit, "Zmień: ${work.work}", Modifier.size(20.dp), tint = Muted) }
                }
            }
            if (!folded && works.size > SHOWN) {
                Separator()
                TextButton({ open = !open }, Modifier.fillMaxWidth(), shape = RectangleShape) { Text(if (open) "Mniej" else "Więcej (${works.size - SHOWN})") }
            }
        }
    }
    editing?.let { (of, work) -> MonthWorkSheet(work, of) { editing = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthWorkSheet(work: MonthWork?, month: YearMonth, onClose: () -> Unit) {
    val ui = LocalUi.current
    var text by remember { mutableStateOf(work?.work.orEmpty()) }
    var yearly by remember { mutableStateOf(work?.once == false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val saving = Saving(text.isNotBlank(), problem = problem, deletion = if (work != null) "Usuń" to { deleting = true } else null) {
        problem = null
        ui.act(onClose, { problem = it }) {
            if (work == null) ui.app.gardens.addMonthWork(month, text.trim(), yearly) else ui.app.gardens.updateMonthWork(month, work.id, text.trim(), yearly)
        }
    }
    EditSheet(if (work == null) "Praca na ${month.title().lowercase()}" else "Zmień pracę miesiąca", text to yearly, onClose, saving, MONTH_WORKS) {
        TextField(text, { text = it }, "Co jest do zrobienia", 200, "Np. Usuń z drzew zaschnięte owoce (mumie)", needed = "Napisz, co jest do zrobienia.")
        if (work == null || work.once) HowOften(month, yearly) { yearly = it }
        else Text("Co roku od ${work.fromYear}${work.untilYear?.let { " do $it" }.orEmpty()}. Zmiana treści obejmie wszystkie lata.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    if (!deleting || work == null) return
    fun delete(years: DeletedYears) = ui.act({ onClose(); ui.say("Usunięto.") }, { problem = it }) { ui.app.gardens.deleteMonthWork(month, work.id, years) }
    if (work.once) Confirm("Usunąć pracę?", "„${work.work}” zniknie z miesiąca: ${month.title().lowercase()}.", "Usuń", { deleting = false }) { delete(DeletedYears.All) }
    else WhichYears(month, { deleting = false }) { deleting = false; delete(it) }
}

/** Only this month, or this month of every year from now on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HowOften(month: YearMonth, yearly: Boolean, onChange: (Boolean) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
    FilterChip(!yearly, { onChange(false) }, { Text("Tylko ${month.title().lowercase()}") })
    FilterChip(yearly, { onChange(true) }, { Text("Co roku od ${month.year}") })
}

/** Which years a work that comes back is deleted from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhichYears(month: YearMonth, onClose: () -> Unit, onDelete: (DeletedYears) -> Unit) {
    var years by remember { mutableStateOf(DeletedYears.One) }
    val choices = listOf(
        Triple(DeletedYears.One, "Tylko ten wpis", "Zniknie z miesiąca: ${month.title().lowercase()}. Inne lata zostaną."),
        Triple(DeletedYears.Following, "Ten i kolejne", "Zniknie od ${month.year} roku. Wcześniejsze lata zostaną z historią wykonania."),
        Triple(DeletedYears.All, "Cała seria", "Zniknie ze wszystkich lat, razem z historią wykonania."),
    )
    Sheet("Co usunąć?", onClose) {
        for ((value, name, about) in choices) Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(years == value, role = Role.RadioButton) { years = value }.padding(vertical = BESIDE),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            RadioButton(years == value, null)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            Button({ onDelete(years) }, colors = ButtonDefaults.buttonColors(containerColor = Clay)) { Text("Usuń") }
            TextButton(onClose) { Text("Anuluj") }
        }
    }
}

const val MONTH_WORKS = "Wskazówka na cały miesiąc. Nie ma dnia i nigdy nie jest zaległa. Powtarzaną co roku odhaczasz w każdym roku od nowa."
