package com.mwalczak.garden.data

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/** Something done in the garden without a connection, that the server doesn't have yet. */
@Serializable
data class Change(
    /** Of the record made, or of the work done; it is the same each time this is sent, so nothing is saved twice. */
    val id: String,
    val gardenId: String,
    val kind: Kind,
    /** What the record is made of, as the API takes it. For work done: `done_on`; for a month's work: `year`, `month` and `work`. */
    val fields: JsonObject,
    /** In milliseconds since 1970. They are sent in this order. */
    val madeAt: Long,
    /** The work as it was when it was done here. */
    val task: Task? = null,
    /** Why the server didn't take it; it isn't sent again until the user says what to do. */
    val problem: String? = null,
    /** The work was done by someone else on this day, or on another phone. */
    val doneOn: Day? = null,
    /** The work was deleted. */
    val gone: Boolean = false,
) {
    /** `list` is where the API keeps such records. */
    enum class Kind(val list: String?) { Task("tasks"), Event("events"), Note("season-notes"), Occurrence("occurrences"), Harvest("harvests"), Done(null), MonthWork(null) }

    val key get() = "${kind.name}-$id"
    val new get() = kind.list != null

    operator fun get(field: String): String? = fields[field]?.jsonPrimitive?.contentOrNull

    /** It is about something in the garden that may have been deleted since, and makes sense without it. */
    val canBeFree get() = kind != Kind.Occurrence && kind != Kind.Harvest && new && ABOUT.any { this[it] != null }

    fun free() = copy(fields = JsonObject(fields - ABOUT), problem = null)

    companion object {
        private val ABOUT = setOf("plant_id", "species_id", "area_id", "event_id", "occurrence_id", "problem_id", "equipment_id")
    }
}

private inline fun <reified T> Change.record(species: String?): T =
    json.decodeFromJsonElement(JsonObject(fields.filterValues { it != JsonNull } + ("id" to JsonPrimitive(id)) + (if (species == null) emptyMap() else mapOf("species_id" to JsonPrimitive(species)))))

fun Change.asTask(): Task = record(null)

fun GardenEvent.fields() = body("name" to name, "day" to day, "notes" to notes, "species_id" to speciesId, "plant_id" to plantId, "first_sign" to firstSign)

/** When one of the fields, of which a record has at most one, is given, the others are emptied. */
fun JsonObject.only(vararg fields: String) = if (fields.none { it in this }) this else JsonObject(fields.associateWith { JsonNull } + this)

/** The garden as it will be once the server has the change. Doing it again changes nothing more. */
fun Snapshot.with(change: Change): Snapshot {
    if (change.gardenId != garden.id) return this
    // The server says of which species a plant is.
    val species = change["plant_id"]?.let { plants[it]?.speciesId }
    return when (change.kind) {
        Change.Kind.Task -> change.record<Task>(null).let { new -> copy(tasks = tasks.filter { it.id != new.id } + new) }
        Change.Kind.Event -> change.record<GardenEvent>(species).let { new -> copy(events = events.filter { it.id != new.id } + new) }
        Change.Kind.Note -> change.record<SeasonNote>(species).let { new -> copy(seasonNotes = seasonNotes.filter { it.id != new.id } + new) }
        Change.Kind.Occurrence -> change.record<Occurrence>(species).let { new -> copy(health = health.copy(occurrences = health.occurrences.filter { it.id != new.id } + new)) }
        Change.Kind.Harvest -> change.record<Harvest>(species).let { new -> copy(harvests = harvests.filter { it.id != new.id } + new) }
        Change.Kind.Done -> {
            val day = change["done_on"]?.let(LocalDate::parse)
            copy(tasks = tasks.map { if (it.id == change.id && it.doneOn == null) it.copy(doneOn = day) else it })
        }
        Change.Kind.MonthWork -> {
            val year = change["year"]!!.toInt()
            // Those kept by an older version of the app have only the text.
            fun isIt(work: MonthWork) = work.isFor(year) && (change["work_id"]?.let { it == work.id } ?: (change["work"] == work.work))
            copy(months = months.map { month -> if (month.month != change["month"]?.toInt()) month else month.copy(entries = month.entries.map { if (isIt(it) && year !in it.done) it.copy(done = it.done + year) else it }) })
        }
    }
}

/** With what waits to be sent, but for what the user has to decide about work that isn't there any more. */
fun Snapshot.withAll(changes: List<Change>): Snapshot = changes.fold(this) { s, change -> runCatching { s.with(change) }.getOrDefault(s) }

/**
 * Changes made without a connection. Each is a file in the app's storage from the moment it is made, so none is lost when the
 * app is closed. Only new records and work done wait here: they can't overwrite what others have changed in the meantime.
 */
class Changes(private val dir: File, private val send: suspend (Change) -> Unit, private val onSent: suspend (Change) -> Unit) {
    private val _waiting = MutableStateFlow(load())
    val waiting: StateFlow<List<Change>> = _waiting
    /** What is being sent isn't changed or given up at the same time. */
    private val using = Mutex()

    private fun file(change: Change) = File(dir, "${change.key}.json")

    private fun load(): List<Change> {
        dir.mkdirs()
        return dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { runCatching { json.decodeFromString<Change>(it.readText()) }.getOrNull() }.sortedBy { it.madeAt }
    }

    private fun put(change: Change) {
        // Whole or not at all.
        val new = File(dir, "${change.key}.new")
        new.writeText(json.encodeToString(Change.serializer(), change))
        check(new.renameTo(file(change))) { "Nie udało się zapisać zmiany na telefonie." }
        _waiting.update { all -> if (all.any { it.key == change.key }) all.map { if (it.key == change.key) change else it } else (all + change).sortedBy { it.madeAt } }
    }

    private fun drop(change: Change) {
        file(change).delete()
        _waiting.update { all -> all.filter { it.key != change.key } }
    }

    fun find(kind: Change.Kind, id: String) = _waiting.value.firstOrNull { it.kind == kind && it.id == id }

    /** A record that the server doesn't have yet. */
    fun new(id: String) = _waiting.value.firstOrNull { it.id == id && it.new }

    suspend fun add(change: Change) = using.withLock { put(change) }

    /** Changes one that still waits; false when it doesn't any more. */
    suspend fun edit(key: String, update: (Change) -> Change?): Boolean = using.withLock {
        val old = _waiting.value.firstOrNull { it.key == key } ?: return false
        val new = update(old)
        if (new == null) drop(old) else {
            if (new.key != old.key) drop(old)
            put(new)
        }
        true
    }

    suspend fun discard(key: String) = edit(key) { null }

    suspend fun discardAll() = using.withLock { _waiting.value.forEach(::drop) }

    /** Sends what waits, in the order it was made. False: something is left because of the connection, so try later. */
    suspend fun sendAll(): Boolean {
        while (true) {
            using.withLock {
                val change = _waiting.value.firstOrNull { it.problem == null } ?: return true
                try {
                    send(change)
                    onSent(change)
                    drop(change)
                } catch (_: IOException) {
                    return false
                } catch (e: Conflict) {
                    put(change.copy(problem = e.message, doneOn = e.doneOn, gone = e.doneOn == null))
                } catch (e: ApiException) {
                    // Signed out: it waits for the next sign-in.
                    if (e.status == 401) return true
                    if (e.status == 429 || e.status >= 500) return false
                    put(change.copy(problem = e.message ?: "Serwer nie przyjął tej zmiany."))
                }
            }
        }
    }

    /** The work isn't as it was: done on `doneOn`, or deleted. */
    class Conflict(message: String, val doneOn: LocalDate?) : Exception(message)
}

fun monthWork(garden: String, month: YearMonth, work: MonthWork, at: Long) =
    Change("$month-${work.id}", garden, Change.Kind.MonthWork, body("year" to month.year, "month" to month.monthValue, "work" to work.work, "work_id" to work.id), at)
