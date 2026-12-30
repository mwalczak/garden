package com.mwalczak.garden.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.Expense
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.YearSummary
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.markCount
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.monthName
import com.mwalczak.garden.data.plantCount

/** The results of a year, each opening what it is made of. */
enum class YearPart(val label: String) { Works("Wykonane prace"), Treatments("Zabiegi"), Plantings("Nowe nasadzenia"), Expenses("Wydatki") }

private const val NO_DATA = "brak danych"

/** `years`: the latest first. `open`: the result whose entries are shown. */
fun LazyListScope.yearSummary(
    snapshot: Snapshot, years: List<Int>, now: YearSummary, before: YearSummary, open: YearPart?, onYear: (Int) -> Unit, onOpen: (YearPart?) -> Unit, onEdit: (Task) -> Unit,
) {
    item("year") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onYear(now.year - 1) }, enabled = now.year > years.last()) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni rok") }
            Text("${now.year}", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            IconButton({ onYear(now.year + 1) }, enabled = now.year < years.first()) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny rok") }
        }
    }
    for (part in YearPart.entries) {
        item("part $part") { Result(part, now, before, open == part) { onOpen(if (open == part) null else part) } }
        if (open == part) entries(snapshot, now, part, onEdit)
    }
    item("explained") {
        Text(
            "Praca zapisana też jako zabieg albo sadzenie z tego samego dnia liczy się raz, tak samo koszt zapisany przy sprzęcie i w pracy. Wydatki to zakupy zapisane w „Kosztach ogrodu”, ceny sprzętu, serwis i prace z kosztem. „$NO_DATA” znaczy, że do końca tego roku nic takiego nie zapisano.",
            Modifier.padding(top = 12.dp), color = Muted, style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun YearSummary.value(part: YearPart): Double? = when (part) {
    YearPart.Works -> workCount?.toDouble()
    YearPart.Treatments -> treatments?.size?.toDouble()
    YearPart.Plantings -> marks?.toDouble()
    YearPart.Expenses -> spent
}

private fun YearSummary.said(part: YearPart): String = value(part).let { value ->
    when {
        value == null -> NO_DATA
        part == YearPart.Expenses -> money(value)
        part == YearPart.Plantings -> markCount(value.toInt())
        else -> "${value.toInt()}"
    }
}

/** What isn't in the number itself, or isn't known. */
private fun YearSummary.remarks(part: YearPart): List<String> = when (part) {
    YearPart.Works -> listOfNotNull("w tym prace miesiąca: ${monthWorks.size}".takeIf { monthWorks.isNotEmpty() })
    YearPart.Treatments -> emptyList()
    YearPart.Plantings -> listOfNotNull(
        plantings?.takeIf { it.isNotEmpty() }?.let { new ->
            val kinds = count(new.distinctBy { it.species.id }.size, "gatunek", "gatunki", "gatunków")
            listOfNotNull(kinds, plants?.let { (if (allCounted) "" else "co najmniej ") + plantCount(it) }).joinToString()
        },
        "bez daty posadzenia, z dowolnego roku: ${markCount(undated)}".takeIf { undated > 0 },
    )
    YearPart.Expenses -> listOfNotNull("bez zapisanej kwoty: $unpriced".takeIf { unpriced > 0 })
}

private fun compared(part: YearPart, now: YearSummary, before: YearSummary): String {
    val (new, old) = now.value(part) to before.value(part)
    val change = if (new == null || old == null) null else {
        val by = kotlin.math.abs(new - old)
        val much = if (part == YearPart.Expenses) money(by) else "${by.toInt()}"
        if (by < 0.005) "tyle samo" else if (new > old) "o $much więcej" else "o $much mniej"
    }
    return "${before.year}: ${before.said(part)}" + change?.let { ", teraz $it" }.orEmpty()
}

@Composable
private fun Result(part: YearPart, now: YearSummary, before: YearSummary, open: Boolean, onClick: () -> Unit) {
    val any = part.entriesOf(now) > 0
    Surface(Modifier.padding(vertical = 4.dp).fillMaxWidth(), MaterialTheme.shapes.large, Card) {
        Row(
            Modifier.then(if (any) Modifier.clickable(onClickLabel = if (open) "Zwiń" else "Pokaż wpisy", role = Role.Button, onClick = onClick) else Modifier).padding(16.dp, 12.dp).animateContentSize(),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(part.label, style = MaterialTheme.typography.bodyMedium)
                Text(now.said(part), style = MaterialTheme.typography.titleLarge, color = if (now.value(part) == null) Muted else Ink)
                for (remark in now.remarks(part)) Text(remark, color = Muted, style = MaterialTheme.typography.bodyMedium)
                Text(compared(part, now, before), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (any) Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Green)
        }
    }
}

private fun YearPart.entriesOf(year: YearSummary) = when (this) {
    YearPart.Works -> year.workCount ?: 0
    YearPart.Treatments -> year.treatments.orEmpty().size
    YearPart.Plantings -> year.plantings.orEmpty().size
    YearPart.Expenses -> year.expenses.orEmpty().size
}

private fun LazyListScope.entries(snapshot: Snapshot, year: YearSummary, part: YearPart, onEdit: (Task) -> Unit) {
    when (part) {
        YearPart.Works -> {
            items(year.works.orEmpty(), { "work ${it.id}" }) { PastRow(snapshot, Entry.Work(it.doneOn!!, it), date = it.doneOn.dayAndMonth(), onEdit = onEdit) }
            items(year.monthWorks, { "month ${it.month} ${it.work}" }) { Fact({ Text("🗓️", fontSize = 22.sp) }, it.work, "Prace miesiąca: ${monthName(it.month)}", Modifier) }
        }
        YearPart.Treatments -> items(year.treatments.orEmpty(), { "treatment ${it.id}" }) { PastRow(snapshot, it, date = it.day.dayAndMonth(), onEdit = onEdit) }
        YearPart.Plantings -> items(year.plantings.orEmpty(), { "planting ${it.day} ${it.species.id}" }) { PastRow(snapshot, it, date = it.day.dayAndMonth(), onEdit = onEdit) }
        YearPart.Expenses -> items(year.expenses.orEmpty()) { one ->
            val ui = LocalUi.current
            Fact({ Text("💰", fontSize = 22.sp) }, one.title, "${one.day.dayAndMonth()} · ${one.amount?.let(::money) ?: "bez zapisanej kwoty"}", Modifier) {
                when (one) {
                    is Expense.Bought -> ui.nav.open(Screen.EquipmentCard(one.equipment.id))
                    is Expense.Written -> ui.nav.open(Screen.EquipmentCard(one.equipment.id))
                    is Expense.Small -> ui.form = HealthForm.OfPurchase(one.purchase)
                    is Expense.Work -> onEdit(one.task)
                }
            }
        }
    }
}
