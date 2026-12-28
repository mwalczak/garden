package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.MonthDay
import kotlinx.serialization.Serializable

/** What the calendar reminds of on a day of every year, such as the "ice saints" of May. It is never something to do. */
@Serializable
data class YearlyDate(val id: String, val month: Int, val day: Int, val name: String, val icon: String, val notes: String? = null) {
    val date: MonthDay get() = MonthDay.of(month, day)
    /** Something to celebrate rather than a hint for the season, which has its own picture and says more. */
    val anniversary get() = icon == CALENDAR || notes.isNullOrBlank()
    val sign get() = Sign(icon, name, notes.orEmpty(), anniversary)
}

/** The picture a new date begins with. */
const val CALENDAR = "📅"

/** Those that fall on a day. 29 February comes on the 28th in years without it. */
fun List<YearlyDate>.on(day: LocalDate) = filter { it.date.atYear(day.year) == day }

private val iceSaints = Regex("^zimn[iy] ogrodni[a-z]+ *[–—:-] *", RegexOption.IGNORE_CASE)

/**
 * Whether it is a day such as "Zimni ogrodnicy – Pankracy" or "Zimna Zośka", written down as something to do, though the calendar
 * has it anyway. Anything the user made more of, or worded in their own way, is their own work.
 */
private fun Task.isReminderOf(date: YearlyDate): Boolean {
    if (kind != TaskKind.Protecting || doneOn != null || repeatDays != null || speciesId != null || plantId != null || areaId != null) return false
    if (occurrenceId != null || problemId != null || equipmentId != null || cost != null) return false
    val heading = notes.orEmpty().substringBefore('.').trim()
    val name = heading.replace(iceSaints, "")
    return name.equals(date.name.trim(), ignoreCase = true) && (name != heading || name.startsWith("zimn", ignoreCase = true))
}

/** Without work that repeats what the calendar reminds of. Nothing is deleted: its advice goes to the description of the day. */
fun Snapshot.withoutReminders(): Snapshot {
    val pictured = photos.mapNotNullTo(HashSet()) { it.taskId }
    val (repeated, own) = tasks.partition { task -> task.id !in pictured && task.kind == TaskKind.Protecting && garden.yearlyDates.on(task.dueOn).any(task::isReminderOf) }
    return if (repeated.isEmpty()) this else copy(tasks = own, reminders = repeated)
}

/** What a day of every year is, with the advice for this one. */
fun Snapshot.about(date: YearlyDate, day: LocalDate): String =
    (listOfNotNull(date.notes) + reminders.filter { it.dueOn == day && it.isReminderOf(date) }.mapNotNull { it.notes?.substringAfter('.', "")?.trim()?.ifEmpty { null } }).joinToString("\n\n")
