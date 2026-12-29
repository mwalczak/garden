package com.mwalczak.garden.data

/** What happens in the sky on a day, such as an eclipse, as it was written down. `short`: what it is in one or two words. `hours`: e.g. "początek 22:12, maksimum 00:12". */
data class SkyEvent(val icon: String, val name: String, val short: String, val place: String?, val hours: String?, val notes: String?)

/** Such an event itself, "Częściowe zaćmienie Słońca w Rybniku", but not what is to be done before or during it. */
private val named = Regex(
    """^([^\p{L}\d]*)((?:(?:\p{L}+(?:we|te|ne|nie|na|ka)|deszcz|rój|noc|maksimum)\s+)*(zaćmienie(?:\s+(?:księżyca|słońca))?|równonoc|przesilenie|meteor(?:y|ów)|perseid(?:y|ów)|geminid(?:y|ów)|leonid(?:y|ów)|kwadrantyd(?:y|ów)|superksiężyc|superpełnia|koniunkcja|zorza\s+polarna)(?!\p{L}).*)$""",
    RegexOption.IGNORE_CASE,
)
private val where = Regex("""\s+(?:w|we|nad)\s+(\p{Lu}.*)$""")
private val hour = Regex("""(początek|maksimum|koniec)[^,;:\n]*?(?<!\d)(\d{1,2}:\d{2})""", RegexOption.IGNORE_CASE)

/** `town`: where the garden is, as its name is more readable than its form after "w". */
fun skyEvent(name: String, notes: String?, town: String? = null): SkyEvent? {
    val (icon, whole, what) = named.find(name.trim())?.destructured ?: return null
    val place = where.find(whole)
    val sun = what.contains("słońca", ignoreCase = true)
    return SkyEvent(
        icon.trim().ifEmpty { if (sun) "☀️" else if ("zaćmienie" in what.lowercase(POLISH) || "super" in what.lowercase(POLISH)) "🌕" else "✨" },
        whole.removeSuffix(place?.value.orEmpty()).replaceFirstChar { it.uppercase(POLISH) }, what.lowercase(POLISH).replace("księżyca", "Księżyca").replace("słońca", "Słońca").replaceFirstChar { it.uppercase(POLISH) },
        place?.let { if (town != null && it.groupValues[1].startsWith(town, ignoreCase = true)) town else it.value.trim() },
        notes?.let { text -> hour.findAll(text).map { "${it.groupValues[1].lowercase(POLISH)} ${it.groupValues[2]}" }.distinct().joinToString(", ").ifEmpty { null } }, notes,
    )
}

fun Snapshot.skyEvent(event: GardenEvent): SkyEvent? = skyEvent(event.name, event.notes, garden.location?.place)

/** A task that says what will be in the sky; there is nothing to do. */
fun Snapshot.skyEvent(task: Task): SkyEvent? {
    if (task.kind != TaskKind.Other || task.repeatDays != null || task.speciesId != null || task.plantId != null || task.areaId != null || task.sectionId != null) return null
    if (task.occurrenceId != null || task.problemId != null || task.equipmentId != null || task.productId != null || task.cost != null) return null
    val (name, notes) = task.heading()
    return skyEvent(name, notes, garden.location?.place)
}

/** With what was written down as work, though it only happens in the sky, apart from work. */
fun Snapshot.withoutSky(): Snapshot {
    val (above, own) = tasks.partition { skyEvent(it) != null }
    return if (above.isEmpty()) this else copy(tasks = own, sky = above)
}

/** Whether it is about the sky, also when it was written down as an event. */
fun Snapshot.isSky(entry: Entry) = entry is Entry.Sky || entry is Entry.Occasion && skyEvent(entry.event) != null

/** Also those that are no work; see `withoutSky`. */
val Snapshot.allTasks get() = if (sky.isEmpty()) tasks else tasks + sky
