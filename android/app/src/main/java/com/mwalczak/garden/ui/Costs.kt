package com.mwalczak.garden.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.DocumentKind
import com.mwalczak.garden.data.Expense
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.Purchase
import com.mwalczak.garden.data.PurchaseCategory
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.categoryIn
import com.mwalczak.garden.data.costs
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.equipmentLike
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.id
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.months
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.sum
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.undatedPrices
import java.time.LocalDate
import java.time.YearMonth

/** What was spent on the garden in a month and in its year, and on what: small purchases, tools and paid work together. */
@Composable
fun CostsScreen(snapshot: Snapshot, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var shownMonth by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var wholeYear by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    val month = YearMonth.parse(shownMonth)
    val all = remember(snapshot) { snapshot.costs() }
    val months = remember(all, today) { all.months(today) }
    val undated = remember(snapshot) { snapshot.undatedPrices() }
    val listed = all.filter { if (wholeYear) it.day.year == month.year else YearMonth.from(it.day) == month }
    fun go(by: Long) { shownMonth = month.plusMonths(by).toString() }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("Koszty ogrodu", ui.nav::back) {
                InfoButton("Liczą się tu drobne zakupy, ceny kupionego sprzętu, wpisy z jego historii i prace z kosztem. Każdy wydatek liczy się raz, także gdy jest zapisany w dwóch miejscach albo ma paragon.")
                BarAction("Dodaj zakup") { ui.form = HealthForm.OfPurchase() }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("month") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ go(-1) }, enabled = month > months.last()) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni miesiąc") }
                    Text(month.title(), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    IconButton({ go(1) }, enabled = month < months.first()) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny miesiąc") }
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = BESIDE).selectableGroup(), Arrangement.spacedBy(BESIDE)) {
                    Total(monthName(month.monthValue).replaceFirstChar { it.titlecase(POLISH) }, all.sum(month), !wholeYear) { wholeYear = false }
                    Total("Cały rok ${month.year}", all.sum(month.year), wholeYear) { wholeYear = true }
                }
            }
            if (listed.isEmpty()) item("nothing") {
                EmptyList(if (all.isEmpty()) "Zapisz zakup, np. worek ziemi. Wystarczą nazwa i kwota. Ceny sprzętu i koszty prac pojawią się tu same." else if (wholeYear) "W tym roku nie zapisano wydatków." else "W tym miesiącu nie zapisano wydatków.")
            }
            items(listed) { CostRow(snapshot, it) { task -> editing = TaskEdit(task, null) } }
            if (undated.isNotEmpty()) item("undated") {
                Section("Bez daty zakupu", info = "Ten sprzęt ma cenę, ale nie wiadomo, kiedy go kupiono, więc nie liczy się w żadnym miesiącu. Datę dopiszesz na karcie sprzętu.")
                for (one in undated) Line(one.category.icon, one.name, emptyList(), Modifier.clickable { ui.nav.open(Screen.EquipmentCard(one.id)) }, { Text(money(one.price!!)) })
            }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** A sum that also chooses what is listed below. */
@Composable
private fun RowScope.Total(label: String, amount: Double, chosen: Boolean, onClick: () -> Unit) = Surface(
    Modifier.weight(1f).fillMaxHeight().selectable(chosen, role = Role.RadioButton, onClick = onClick), MaterialTheme.shapes.large, if (chosen) GreenSoft else Card,
    border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) Green else MaterialTheme.colorScheme.outline),
) {
    Column(Modifier.padding(12.dp)) {
        Text(label, color = if (chosen) Ink else Muted, style = MaterialTheme.typography.bodyMedium)
        Text(money(amount), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun CostRow(snapshot: Snapshot, one: Expense, onWork: (Task) -> Unit) {
    val ui = LocalUi.current
    val paid = @Composable { Text(money(one.amount ?: 0.0), style = MaterialTheme.typography.titleMedium) }
    val day = one.day.dayAndMonth()
    when (one) {
        is Expense.Small -> {
            val it = one.purchase
            Line(
                it.category.icon, it.name,
                listOf("$day · ${it.category.label}", listOfNotNull(one.equipment?.name, it.speciesId?.let { id -> snapshot.nameOf(Subject(id, it.plantId)) }).joinToString(" · "), it.notes, "Z paragonem".takeIf { _ -> it.photos.isNotEmpty() }),
                Modifier.clickable { ui.form = HealthForm.OfPurchase(it) }, paid,
            )
        }
        is Expense.Bought -> Line(
            one.equipment.category.icon, one.title,
            listOf("$day · Karta sprzętu", "Z paragonem".takeIf { one.equipment.documents.any { it.kind == DocumentKind.Receipt || it.kind == DocumentKind.Invoice } }),
            Modifier.clickable { ui.nav.open(Screen.EquipmentCard(one.equipment.id)) }, paid,
        )
        is Expense.Written -> Line(one.entry.kind.icon, one.title, listOf("$day · ${one.entry.kind.label}"), Modifier.clickable { ui.form = HealthForm.OfEntry(one.equipment, one.entry) }, paid)
        is Expense.Work -> Line(one.task.icon, one.title, listOf("$day · Praca"), Modifier.clickable { onWork(one.task) }, paid)
    }
}

/** A small purchase: its name and amount are enough. */
@Composable
fun PurchaseSheet(snapshot: Snapshot, old: Purchase?) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var amount by remember { mutableStateOf(old?.amount?.plain().orEmpty()) }
    var day by remember { mutableStateOf(old?.spentOn ?: LocalDate.now()) }
    /** Until one is chosen, it follows the name. */
    var chosen by remember { mutableStateOf(old?.category) }
    val category = chosen ?: categoryIn(name)
    var subject by remember { mutableStateOf(Subject(old?.speciesId.orEmpty(), old?.plantId)) }
    var tool by remember { mutableStateOf(old?.equipmentId) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    var choosing by remember { mutableStateOf(false) }
    val linked = snapshot.equipment.firstOrNull { it.id == tool }
    FormSheet(
        if (old == null) "Nowy zakup" else "Zmień zakup", name.isNotBlank() && amountOf(amount) != null,
        {
            val about = if (subject.plantId != null) arrayOf("plant_id" to subject.plantId) else arrayOf("species_id" to subject.speciesId.ifEmpty { null })
            val id = ui.app.gardens.saveRecord(
                "expenses", old?.id,
                body("name" to name.trim(), "amount" to amountOf(amount), "spent_on" to day, "category" to category.id(), "equipment_id" to tool, "notes" to text(notes), *about),
            )
            Next(Subject(""), About(expenseId = id)) { ui.say("Zakup zapisany.") }
        },
        listOf(name, amount, day, chosen, subject, tool, notes),
        photo = if (old?.photos.isNullOrEmpty()) "Zapisz i dodaj zdjęcie paragonu" else "Zapisz i dodaj kolejne zdjęcie",
        deletion = old?.let { Deletion("Usuń zakup", "Usunąć zakup?", if (it.photos.isEmpty()) "Tego nie da się cofnąć." else "Razem ze zdjęciem paragonu. Tego nie da się cofnąć.", "expenses", it.id) },
    ) {
        TextField(name, { name = it }, "Co kupiono", 200, "np. ziemia do pomidorów", needed = "Podaj nazwę.")
        MoneyField(amount, "Kwota (zł)") { amount = it }
        Lacking(amount.isBlank(), "Podaj kwotę.")
        DayField("Data zakupu", day, pastOnly = true) { day = it }
        Chips("Kategoria", PurchaseCategory.entries.map { it to "${it.icon} ${it.label}" }, category) { if (it != null) chosen = it }
        if (old != null) PhotoStrip(allPhotos(snapshot), Subject(""), About(expenseId = old.id))
        Details("Więcej szczegółów", listOf(snapshot.nameOf(subject), linked?.name, notes.lineSequence().first())) {
            SubjectField(snapshot, "Dla której rośliny", subject) { choosing = true }
            if (snapshot.equipment.isNotEmpty()) Labelled("Sprzęt") {
                Pick("Bez sprzętu", "Bez sprzętu", snapshot.equipmentLike("", null, null).map { it.id to it.title }, tool) { tool = it }
            }
            val bought = linked?.boughtOn
            val price = linked?.price
            if (bought != null && price != null && category == PurchaseCategory.Tools) Text(
                if (bought == day) "Cena z karty sprzętu (${money(price)}) i ten zakup policzą się raz, z kwotą wpisaną tutaj."
                else "Zakup tego sprzętu jest już policzony z jego karty: ${bought.short()}, ${money(price)}. Ten doliczy się osobno.",
                color = Muted, style = MaterialTheme.typography.bodyMedium,
            )
            TextField(notes, { notes = it }, "Notatka", 4000, "np. sklep, ile worków")
        }
    }
    if (choosing) SubjectPicker(snapshot, "Dla której rośliny?", { choosing = false }, none = true, anyOne = true) { subject = it; choosing = false }
}
