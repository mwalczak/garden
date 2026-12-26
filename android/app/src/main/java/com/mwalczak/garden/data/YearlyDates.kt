package com.mwalczak.garden.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.MonthDay

/** What the calendar reminds of on a day of every year, such as the "ice saints" of May. It is never something to do. */
@Serializable
data class YearlyDate(val id: String, val month: Int, val day: Int, val name: String, val icon: String, val notes: String? = null) {
    val date: MonthDay get() = MonthDay.of(month, day)
    val sign get() = Sign(icon, name, notes.orEmpty())
}

/** Those that fall on a day. 29 February comes on the 28th in years without it. */
fun List<YearlyDate>.on(day: LocalDate) = filter { it.date.atYear(day.year) == day }
