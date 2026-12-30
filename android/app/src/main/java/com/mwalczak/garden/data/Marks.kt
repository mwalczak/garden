package com.mwalczak.garden.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What can have a star or a tag. */
@Serializable
enum class MarkKind {
    @SerialName("species") Species,
    @SerialName("plant") Plant,
    @SerialName("photo") Photo,
    @SerialName("task") Task,
    @SerialName("event") Event,
    @SerialName("occurrence") Occurrence,
    @SerialName("treatment") Treatment,
    @SerialName("check") Check,
    @SerialName("sighting") Sighting,
}

/** Something of the garden: a record of this kind with this id. */
@Serializable
data class Marked(val kind: MarkKind, val id: String)

/** The garden's own word for some of its things; `on` may have also what is in the trash. */
@Serializable
data class Tag(val id: String, val name: String, val on: List<Marked> = emptyList())

fun Snapshot.isFavourite(of: Marked) = of in stars

fun Snapshot.tagsOf(of: Marked): List<Tag> = tagged[of].orEmpty()

/** Whether it has all of these tags. */
fun Snapshot.hasTags(wanted: List<String>, vararg of: Marked) = wanted.isEmpty() || of.flatMap { tagsOf(it) }.mapTo(HashSet()) { it.id }.containsAll(wanted)

/** What an entry of the calendar and the journal can be tagged as; plants are tagged themselves, not their planting. */
val Entry.marked: Marked?
    get() = when (this) {
        is Entry.Work -> Marked(MarkKind.Task, task.id)
        is Entry.Sky -> Marked(MarkKind.Task, task.id)
        is Entry.Occasion -> Marked(MarkKind.Event, event.id)
        is Entry.Event -> Marked(if (id == occurrenceId) MarkKind.Occurrence else if (icon == CHECK_ICON) MarkKind.Check else MarkKind.Treatment, id)
        is Entry.Repeat, is Entry.Warranty, is Entry.Planting, is Entry.Picked -> null
    }

/** What a tag is on and can be seen: plants, photos and entries of the journal. */
fun Snapshot.uses(tag: Tag): Triple<Int, Int, Int> {
    val known by lazy {
        val records = health.occurrences.flatMap { o -> listOf(o.id) + o.treatments.map { it.id } + o.checks.map { it.id } } + health.preventiveChecks.map { it.id } + health.uses.map { it.id }
        (allTasks.map { it.id } + events.map { it.id } + sightings.map { it.id } + records).toHashSet()
    }
    val shown = photos.mapTo(HashSet()) { it.id }
    return Triple(
        tag.on.count { it.kind == MarkKind.Species && it.id in species || it.kind == MarkKind.Plant && it.id in plants },
        tag.on.count { it.kind == MarkKind.Photo && it.id in shown },
        tag.on.count { it.kind !in setOf(MarkKind.Species, MarkKind.Plant, MarkKind.Photo) && it.id in known },
    )
}
