package com.mwalczak.garden.data

import kotlinx.serialization.Serializable

/** What the plan looked like on a day. */
@Serializable
data class PlanVersion(
    val id: String,
    val savedOn: Day,
    val name: String? = null,
    /** Saved by itself, as the last state in a month. */
    val automatic: Boolean = false,
    val plants: Int = 0,
) {
    val title get() = listOfNotNull(savedOn.short(), name).joinToString(" · ")
}

@Serializable
data class PlanContent(
    val areas: List<Area> = emptyList(), val sections: List<GardenSection> = emptyList(),
    val plants: List<Plant> = emptyList(), val species: List<Species> = emptyList(),
)

@Serializable
data class SavedPlan(val plan: PlanContent)

fun Garden.plan() = PlanContent(areas, sections, plants, species)

/** What differs between two plans of one area. Plants are the same when they have the same id, wherever they stand. */
data class PlanChanges(
    val added: List<Plant>, val removed: List<Plant>, /** As they are later, in another place or of another size. */ val moved: List<Plant>,
    /** As they are later, recognised or changed to another species. */ val renamed: List<Plant>, val sections: List<String>,
) {
    val changed: Set<String> get() = (added + removed + moved + renamed).mapTo(HashSet()) { it.id }
    val none get() = changed.isEmpty() && sections.isEmpty()
}

fun planChanges(before: PlanContent, after: PlanContent, areaId: String): PlanChanges {
    val old = before.plants.filter { it.areaId == areaId }.associateBy { it.id }
    val new = after.plants.filter { it.areaId == areaId }.associateBy { it.id }
    val both = new.values.mapNotNull { plant -> old[plant.id]?.let { it to plant } }
    val oldSections = before.sections.filter { it.cellsOn(areaId).isNotEmpty() }.associateBy { it.id }
    val newSections = after.sections.filter { it.cellsOn(areaId).isNotEmpty() }.associateBy { it.id }
    val sections = (oldSections.keys + newSections.keys).mapNotNull { id ->
        val was = oldSections[id]
        val now = newSections[id]
        when {
            was == null -> "nowa ${now!!.title}"
            now == null -> "nie ma już ${was.title}"
            was.cellsOn(areaId).toSet() != now.cellsOn(areaId).toSet() -> "inny kształt: ${now.title}"
            was.title != now.title -> "${was.title} to teraz ${now.title}"
            else -> null
        }
    }
    return PlanChanges(
        added = new.values.filter { it.id !in old }, removed = old.values.filter { it.id !in new },
        moved = both.filter { (was, now) -> was.x != now.x || was.y != now.y || was.spread != now.spread }.map { it.second },
        renamed = both.filter { (was, now) -> was.speciesId != now.speciesId }.map { it.second },
        sections = sections,
    )
}

/** Plants by name, e.g. "🪻 Lawenda × 2, 🍎 Jabłoń". */
fun PlanContent.names(plants: List<Plant>): String {
    val names = species.associateBy { it.id }
    return plants.groupingBy { it.speciesId }.eachCount().mapNotNull { (id, count) -> names[id]?.let { it to count } }.sortedWith { a, b -> byName.compare(a.first, b.first) }
        .joinToString { (species, count) -> "${species.emoji} ${species.name}" + if (count > 1) " × $count" else "" }
}

/** What to compare the plan with at first: the last version of the latest year before this one, or else the oldest. Versions come the latest first. */
fun List<PlanVersion>.toCompareWith(year: Int): PlanVersion? = firstOrNull { it.savedOn.year < year } ?: lastOrNull()
