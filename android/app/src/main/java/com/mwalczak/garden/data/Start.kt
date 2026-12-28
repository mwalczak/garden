package com.mwalczak.garden.data

import kotlinx.serialization.Serializable

/** What the first screen is made of. The date is always on top, and what must not be missed is shown wherever these are. */
@Serializable
enum class StartPart(val label: String, val about: String? = null) {
    Weather("Pogoda"),
    Sky("Słońce i Księżyc"),
    Today("Prace na dziś"),
    Problems("Aktywne problemy"),
    Soon("Najbliższe prace"),
    LastYear("Rok temu w ogrodzie", "Wpisy z tego samego dnia przed rokiem"),
    Photos("Ostatnie zdjęcia"),
    Week("Ten tydzień w poprzednich latach", "Prace, wpisy i zdjęcia z podobnej pory"),
}

/** The parts in the order they are shown, and those that aren't. */
@Serializable
data class StartLayout(val order: List<StartPart> = StartPart.entries, val hidden: Set<StartPart> = emptySet()) {
    /** Without repeats, and with parts that came with a later version of the app after the one they follow at first. */
    val whole: StartLayout get() = copy(order = StartPart.entries.fold(order.distinct()) { known, part ->
        if (part in known) known else known.toMutableList().apply { add(StartPart.entries.getOrNull(part.ordinal - 1)?.let { indexOf(it) + 1 } ?: 0, part) }
    })

    fun shows(part: StartPart) = part !in hidden

    fun show(part: StartPart, on: Boolean) = copy(hidden = if (on) hidden - part else hidden + part)

    /** One place up or down. */
    fun move(part: StartPart, by: Int): StartLayout {
        val to = order.indexOf(part) + by
        return if (to in order.indices) copy(order = (order - part).toMutableList().apply { add(to, part) }) else this
    }

    /** What is shown, with the parts that stand together when they are next to each other: the day's sky, and what is to do now. */
    val blocks: List<List<StartPart>> get() = order.filter(::shows).fold(emptyList()) { blocks, part ->
        val last = blocks.lastOrNull()
        if (last != null && TOGETHER.any { part in it && last.last() in it }) blocks.dropLast(1).plusElement(last + part) else blocks.plusElement(listOf(part))
    }
}

private val TOGETHER = listOf(setOf(StartPart.Weather, StartPart.Sky), setOf(StartPart.Today, StartPart.Problems))
