package com.mwalczak.garden.data

import java.time.LocalDate

/**
 * What the app calls something of the garden's list. Not all of it grows from a seedling: there are also mushrooms, and things such
 * as a tap or a robot mower, which are marks on the plan with everything else a plant has.
 */
enum class Sort(
    val label: String, /** Whom, e.g. to delete. */ val whom: String, val them: String, val single: String,
    val where: String, val whereInSections: String, val isThere: String, val isHere: String, val putHere: String,
    private val back: String, private val gone: String,
) {
    Plant("Roślina", "roślinę", "ją", "pojedyncza roślina", "Gdzie rośnie", "W których strefach rośnie?", "Rośnie tam?", "Rośnie tutaj", "Posadź tutaj", "wróciła", "Roślina jest w koszu."),
    Fungus("Grzyb", "grzyb", "go", "pojedynczy grzyb", "Gdzie rośnie", "W których strefach rośnie?", "Rośnie tam?", "Rośnie tutaj", "Rośnie tutaj", "wrócił", "Grzyb jest w koszu."),
    Thing("Obiekt", "obiekt", "go", "pojedynczy obiekt", "Gdzie się znajduje", "W których strefach się znajduje?", "Jest tam?", "Jest tutaj", "Postaw tutaj", "wrócił", "Obiekt jest w koszu.");

    val plant get() = this == Plant
    val backOnPlan get() = "$label $back na plan."
    val inTrash get() = gone

    /** How many, e.g. "5 roślin" or "5 sztuk". */
    fun count(n: Int) = if (plant) plantCount(n) else count(n, "sztuka", "sztuki", "sztuk")
    val ofMany get() = if (plant) "roślin" else "sztuk"
}

val PlantKind.sort
    get() = when (this) {
        PlantKind.Structure -> Sort.Thing
        PlantKind.Fungus -> Sort.Fungus
        else -> Sort.Plant
    }

val Species.sort get() = kind.sort

private val APPEARED = listOf("kran" to "Zamontowano", "zbiornik" to "Zamontowano", "kompost" to "Założono", "robot" to "Zainstalowano")

/** What happened on the day written for a mark of it, e.g. "Posadzono" or, of a compost bin, "Założono". Things are told apart by their names. */
val Species.came
    get() = when (sort) {
        Sort.Plant -> "Posadzono"
        Sort.Fungus -> "Zaobserwowano"
        Sort.Thing -> name.lowercase(POLISH).split(' ', '-', '/').firstNotNullOfOrNull { word -> APPEARED.firstOrNull { word.startsWith(it.first) }?.second } ?: "Dodano"
    }

/** E.g. "Posadzono 12 paź"; null when the day isn't known. */
fun Species.since(day: LocalDate?, today: LocalDate = LocalDate.now()): String? = day?.let { "$came ${it.short(today)}" }
