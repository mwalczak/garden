package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.MonthDay
import kotlinx.serialization.Serializable

/** What the calendar reminds of on a day of every year, such as the "ice saints" of May. It is never something to do. */
@Serializable
data class YearlyDate(val id: String, val month: Int, val day: Int, val name: String, val icon: String, val notes: String? = null) {
    val date: MonthDay get() = MonthDay.of(month, day)
    val sign get() = Sign(icon, name, notes.orEmpty())
}

/** Those that fall on a day. 29 February comes on the 28th in years without it. */
fun List<YearlyDate>.on(day: LocalDate) = filter { it.date.atYear(day.year) == day }

private val iceSaints = Regex("^zimn[iy] ogrodni[a-z]+ *[–—:-] *", RegexOption.IGNORE_CASE)

/** Whether it is a day such as "Zimni ogrodnicy – Pankracy", written down as something to do, though the calendar has it anyway. */
private fun Task.isReminderOf(date: YearlyDate): Boolean {
    if (kind != TaskKind.Protecting || doneOn != null || repeatDays != null || speciesId != null || plantId != null || areaId != null) return false
    return notes.orEmpty().substringBefore('.').trim().replace(iceSaints, "").equals(date.name.trim(), ignoreCase = true)
}

/** Without work that repeats what the calendar reminds of. Nothing is deleted: its advice goes to the description of the day. */
fun Snapshot.withoutReminders(): Snapshot {
    val (repeated, own) = tasks.partition { task -> task.kind == TaskKind.Protecting && garden.yearlyDates.on(task.dueOn).any(task::isReminderOf) }
    return if (repeated.isEmpty()) this else copy(tasks = own, reminders = repeated)
}

/** What a day of every year is, with the advice for this one. */
fun Snapshot.about(date: YearlyDate, day: LocalDate): String =
    (listOfNotNull(date.notes) + reminders.filter { it.dueOn == day && it.isReminderOf(date) }.mapNotNull { it.notes?.substringAfter('.', "")?.trim()?.ifEmpty { null } }).joinToString("\n\n")
