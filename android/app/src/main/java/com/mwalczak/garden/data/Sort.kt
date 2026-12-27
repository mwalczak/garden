package com.mwalczak.garden.data

import java.time.LocalDate

/**
 * What the app calls something of the garden's list. Not all of it grows from a seedling: there are also mushrooms, and things such
 * as a tap or a robot mower, which are marks on the plan with everything else a plant has.
 */
enum class Sort(
    val label: String, /** Whom, e.g. to delete. */ val whom: String, val them: String, val single: String,
    val where: String, val whereInSections: String, val isThere: String, val isHere: String, val putHere: String, val came: String,
    private val back: String, private val gone: String,
) {
    Plant("Roślina", "roślinę", "ją", "pojedyncza roślina", "Gdzie rośnie", "W których strefach rośnie?", "Rośnie tam?", "Rośnie tutaj", "Posadź tutaj", "Posadzono", "wróciła", "Roślina jest w koszu."),
    Fungus("Grzyb", "grzyb", "go", "pojedynczy grzyb", "Gdzie rośnie", "W których strefach rośnie?", "Rośnie tam?", "Rośnie tutaj", "Rośnie tutaj", "Od tego dnia w ogrodzie", "wrócił", "Grzyb jest w koszu."),
    Thing("Obiekt", "obiekt", "go", "pojedynczy obiekt", "Gdzie się znajduje", "W których strefach się znajduje?", "Jest tam?", "Jest tutaj", "Postaw tutaj", "Od tego dnia w ogrodzie", "wrócił", "Obiekt jest w koszu.");

    val plant get() = this == Plant
    val backOnPlan get() = "$label $back na plan."
    val inTrash get() = gone

    /** Since when it is there; what isn't known is only said of plants. */
    fun since(day: LocalDate?): String? = when {
        plant -> day?.let { "Posadzone ${it.full()}" } ?: "Data posadzenia nieznana"
        else -> day?.let { "W ogrodzie od ${it.full()}" }
    }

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
