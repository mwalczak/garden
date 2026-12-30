package com.mwalczak.garden.data

import java.time.LocalDate

/** Something money was spent on; `amount` is null when nobody wrote it down. */
sealed interface Expense {
    val day: LocalDate
    val amount: Double?
    val title: String

    data class Bought(val equipment: Equipment, override val day: LocalDate) : Expense {
        override val amount get() = equipment.price
        override val title get() = "Zakup: ${equipment.name}"
    }
    /** In the history of a tool. */
    data class Written(val equipment: Equipment, val entry: Equipment.Entry) : Expense {
        override val day get() = entry.doneOn
        override val amount get() = entry.cost
        override val title get() = "${equipment.name}: ${entry.description}"
    }
    /** Written down by itself. For the buying of a tool, `equipment` is that tool. */
    data class Small(val purchase: Purchase, val equipment: Equipment?) : Expense {
        override val day get() = purchase.spentOn
        override val amount get() = purchase.amount
        override val title get() = purchase.name
    }
    data class Work(val task: Task, val equipment: Equipment?) : Expense {
        override val day get() = task.doneOn!!
        override val amount get() = task.cost
        override val title get() = listOfNotNull(equipment?.name, task.heading().first).joinToString(": ")
    }
}

/** A month's work ticked off in a year. */
data class MonthDone(val month: Int, val work: String)

/**
 * What was done in a garden in a year, each thing once: work written down also as a treatment or a planting of the same day is only
 * there. Null means that nothing of the kind was ever written down until the end of that year, which isn't the same as none.
 */
data class YearSummary(
    val year: Int,
    /** The latest first, as all of these. */
    val works: List<Task>?,
    val monthWorks: List<MonthDone>,
    val treatments: List<Entry.Event>?,
    val plantings: List<Entry.Planting>?,
    /** How many plants the new marks stand for, as far as the user said; null when for none. */
    val plants: Int?,
    /** The number of plants is given for all of them. */
    val allCounted: Boolean,
    /** Marks of plants whose day of planting isn't known. They may be of any year. */
    val undated: Int,
    val expenses: List<Expense>?,
) {
    val workCount: Int? get() = if (works == null && monthWorks.isEmpty()) null else works.orEmpty().size + monthWorks.size
    val marks: Int? get() = plantings?.sumOf { it.plants.size }
    val unpriced get() = expenses.orEmpty().count { it.amount == null }

    /** Null also when things were bought, but of none is it known for how much. */
    val spent: Double? get() = expenses?.let { all -> if (all.isEmpty()) 0.0 else all.mapNotNull { it.amount }.takeIf { it.isNotEmpty() }?.sum() }
}

/** The years there is something about, the latest first, up to this one. */
fun Snapshot.yearsWritten(today: LocalDate = LocalDate.now()): List<Int> {
    val first = listOfNotNull(
        tasks.mapNotNull { it.doneOn?.year }.minOrNull(), treatments().minOfOrNull { it.day.year }, plantings().minOfOrNull { it.day.year },
        allExpenses().minOfOrNull { it.day.year }, months.flatMap { it.entries }.flatMap { it.done }.minOrNull(),
    ).minOrNull() ?: today.year
    return (today.year downTo minOf(first, today.year)).toList()
}

fun Snapshot.summaryOf(year: Int): YearSummary {
    val treatments = treatments()
    val plantings = plantings()
    val expenses = allExpenses()
    val treated = treatments.groupBy { it.day }
    val planted = plantings.groupBy { it.day }
    fun elsewhere(task: Task): Boolean {
        val about = subject(task) ?: return false
        return when (task.kind) {
            TaskKind.Spraying, TaskKind.Fertilizing -> treated[task.doneOn].orEmpty().any {
                it.subject.speciesId == about.speciesId && (it.subject.plantId == null || about.plantId == null || it.subject.plantId == about.plantId)
            }
            TaskKind.Planting -> planted[task.doneOn].orEmpty().any { new -> new.species.id == about.speciesId && (about.plantId == null || new.plants.any { it.id == about.plantId }) }
            else -> false
        }
    }
    val done = tasks.filter { it.doneOn != null }
    /** Of the year, or null when there is nothing in it or before. */
    fun <T> List<T>.inYear(day: (T) -> LocalDate) = if (none { day(it).year <= year }) null else filter { day(it).year == year }.sortedByDescending(day)
    val new = plantings.inYear { it.day }
    val counts = new.orEmpty().groupBy { it.species }.map { (species, all) -> countOf(species, all.flatMap { it.plants }) }
    return YearSummary(
        year, done.inYear { it.doneOn!! }?.filterNot(::elsewhere),
        months.flatMap { month -> month.entries.filter { year in it.done }.map { MonthDone(month.month, it.work) } }.sortedByDescending { it.month },
        treatments.inYear { it.day }, new, counts.filterNotNull().takeIf { it.isNotEmpty() }?.sum(), counts.none { it == null },
        plants.values.count { it.plantedOn == null && species[it.speciesId]?.sort != Sort.Thing }, expenses.inYear { it.day },
    )
}

private fun Snapshot.treatments() = past(LocalDate.MIN, LocalDate.MAX).filterIsInstance<Entry.Event>().filter { it.icon == TREATMENT_ICON }

/** Of what grows, not of things. */
private fun Snapshot.plantings() = past(LocalDate.MIN, LocalDate.MAX).filterIsInstance<Entry.Planting>().filter { it.species.sort != Sort.Thing }

/** Those said to grow in sections where all marks of the species are new; null when that isn't known of all of them. */
private fun Snapshot.countOf(species: Species, new: List<Plant>): Int? {
    val ids = new.mapTo(HashSet()) { it.id }
    val sections = new.map { garden.sectionOf(it) ?: return null }.distinct()
    return sections.sumOf { section ->
        if (garden.plants.any { it.speciesId == species.id && it.id !in ids && garden.sectionOf(it) == section }) return null
        species.plantsIn(section) ?: return null
    }
}

/** A cost of a tool written down both in its history and as work of the same day counts once; so does its buying, written down also as a purchase. */
fun Snapshot.allExpenses(): List<Expense> {
    val written = equipment.flatMap { one -> one.entries.filter { it.kind != EntryKind.Use || it.cost != null }.map { Expense.Written(one, it) } }
    val known = written.filter { it.amount != null }.mapTo(HashSet<Triple<String?, LocalDate?, Double?>>()) { Triple(it.equipment.id, it.day, it.amount) }
    val works = tasks.filter { it.doneOn != null && it.cost != null && Triple(it.equipmentId, it.doneOn, it.cost) !in known }.map { Expense.Work(it, equipmentOf(it)) }
    val bought: List<Expense> = equipment.mapNotNull { one -> one.boughtOn?.takeIf { purchases.none { it.isOf(one) } }?.let { Expense.Bought(one, it) } }
    return bought + purchases.map { purchase -> Expense.Small(purchase, equipment.firstOrNull { it.id == purchase.equipmentId }) } + written + works
}
