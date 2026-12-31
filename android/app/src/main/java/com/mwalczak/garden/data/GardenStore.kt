package com.mwalczak.garden.data

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

data class GardenState(
    val id: String? = null,
    val snapshot: Snapshot? = null,
    val loading: Boolean = false,
    /** Why the last loading failed; what is shown may be out of date. */
    val problem: String? = null,
    /** When it was last loaded from the server, in milliseconds since 1970. */
    val at: Long? = null,
)

/**
 * The garden on screen. Changes go to the server first and show once it accepted them. Without a connection, new records and work
 * done wait among `changes`, which are shown together with the garden; everything else needs a connection.
 */
class GardenStore(private val dir: File, private val api: Api, private val sendWaiting: () -> Unit = {}) {
    private val _state = MutableStateFlow(GardenState())
    val state: StateFlow<GardenState> = _state
    val changes = Changes(File(dir, "changes"), ::send) { sent -> change(sent.gardenId) { it?.with(sent) } }

    private fun file(id: String) = File(dir, "garden-$id.json")
    private fun moment(id: String) = File(dir, "garden-$id.at")

    /** Shows a garden, at first as it was last seen on this phone. */
    suspend fun open(id: String) {
        if (_state.value.id != id) {
            val (saved, at) = withContext(Dispatchers.IO) {
                runCatching { json.decodeFromString<Snapshot>(file(id).readText()) }.getOrNull() to runCatching { moment(id).readText().toLong() }.getOrNull()
            }
            _state.value = GardenState(id, saved, loading = true, at = at.takeIf { saved != null })
        }
        refresh()
    }

    suspend fun refresh() {
        val id = _state.value.id ?: return
        _state.update { it.copy(loading = true) }
        try {
            val fresh = api.snapshot(id)
            // The user may have signed out or gone to another garden in the meantime.
            if (_state.value.id != id) return
            change(id) { fresh }
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) { runCatching { moment(id).writeText("$now") } }
            _state.update { if (it.id == id) it.copy(loading = false, problem = null, at = now) else it }
            sendWaiting()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.update { if (it.id == id) it.copy(loading = false, problem = e.message) else it }
        }
    }

    fun close() {
        _state.value = GardenState()
    }

    suspend fun forgetAll() {
        close()
        withContext(Dispatchers.IO) { dir.listFiles { f -> f.name.startsWith("garden-") }.orEmpty().forEach { it.delete() } }
    }

    /** What the phone knows of a garden, also of one that isn't on screen. */
    suspend fun known(id: String): Snapshot? = _state.value.takeIf { it.id == id }?.snapshot ?: withContext(Dispatchers.IO) { runCatching { json.decodeFromString<Snapshot>(file(id).readText()) }.getOrNull() }

    /** Gets a garden from the server when what is known of it is older than `age`, in milliseconds; what is known stays if that fails. */
    suspend fun freshen(id: String, age: Long) {
        if (_state.value.id == id) {
            if (System.currentTimeMillis() - (_state.value.at ?: 0) > age) refresh()
            return
        }
        val at = withContext(Dispatchers.IO) { runCatching { moment(id).readText().toLong() }.getOrNull() } ?: 0
        if (System.currentTimeMillis() - at <= age) return
        val fresh = api.snapshot(id)
        change(id) { fresh }
        withContext(Dispatchers.IO) { runCatching { moment(id).writeText("${System.currentTimeMillis()}") } }
    }

    private suspend fun change(id: String, update: (Snapshot?) -> Snapshot?) {
        _state.update { if (it.id == id) it.copy(snapshot = update(it.snapshot)) else it }
        // One that isn't on screen, e.g. when its work was done from a notification.
        val snapshot = if (_state.value.id == id) _state.value.snapshot ?: return else update(known(id)) ?: return
        withContext(Dispatchers.IO) {
            val new = File(dir, "garden-$id.json.new")
            runCatching {
                new.writeText(json.encodeToString(Snapshot.serializer(), snapshot))
                new.renameTo(file(id))
            }
        }
    }

    private suspend fun edit(update: (Snapshot) -> Snapshot) = change(gardenId()) { it?.let(update) }

    private fun gardenId() = checkNotNull(_state.value.id) { "Nie wybrano ogrodu." }

    /** Does something on the server, or keeps the change for later when there is no connection. */
    private suspend fun orLater(later: () -> Change, now: suspend () -> Unit) {
        try {
            now()
        } catch (e: OfflineException) {
            changes.add(later())
            _state.update { it.copy(problem = e.message) }
            // So that Android does it when there is a connection, also with the app closed.
            sendWaiting()
        }
    }

    private fun later(id: String, kind: Change.Kind, fields: JsonObject, task: Task? = null) = Change(id, gardenId(), kind, fields, System.currentTimeMillis(), task)

    /** Changes a record that waits to be sent; false when there is none, so that the server has to be asked. */
    private suspend fun editWaiting(id: String, fields: JsonObject): Boolean {
        val waiting = changes.new(id) ?: return false
        return changes.edit(waiting.key) { it.copy(fields = JsonObject(it.fields + fields), problem = null) }
    }

    private suspend fun dropWaiting(id: String): Boolean = changes.new(id)?.let { changes.discard(it.key) } ?: false

    private fun newId() = UUID.randomUUID().toString()

    private suspend fun send(change: Change) {
        val garden = change.gardenId
        when (change.kind) {
            Change.Kind.Done -> {
                val day = LocalDate.parse(change["done_on"])
                try {
                    api.completeTask(garden, change.id, day)
                } catch (e: ApiException) {
                    when (e.status) {
                        404 -> throw Changes.Conflict("Ta praca została w międzyczasie usunięta.", null)
                        409 -> {
                            // Done by someone else, or by this very change whose answer was lost.
                            val done = api.tasks(garden).firstOrNull { it.id == change.id }?.doneOn
                            if (done != day) throw if (done == null) e else Changes.Conflict("Ta praca ma już na serwerze inną datę wykonania: ${done.short()}.", done)
                        }
                        else -> throw e
                    }
                }
            }
            Change.Kind.MonthWork -> api.tickWork(garden, YearMonth.of(change["year"]!!.toInt(), change["month"]!!.toInt()), change["work_id"], change["work"]!!, true)
            else -> api.createRecord(garden, change.kind.list!!, JsonObject(change.fields + body("id" to change.id)))
        }
    }

    /** Work done on another day here than on the server: this day is the right one. */
    suspend fun insist(change: Change) {
        api.reopenTask(change.gardenId, change.id)
        // From here on it is as if nobody else had done it, also when the connection is lost.
        changes.edit(change.key) { it.copy(problem = null, doneOn = null) }
        sendWaiting()
    }

    /** Work that was deleted is written down anew, as done. */
    suspend fun writeAnew(change: Change) {
        val task = checkNotNull(change.task)
        val fields = body(
            "kind" to task.kind.name.lowercase(), "notes" to task.notes, "area_id" to task.areaId, "species_id" to task.speciesId.takeIf { task.plantId == null },
            "plant_id" to task.plantId, "due_on" to task.dueOn, "done_on" to change["done_on"],
        )
        changes.edit(change.key) { Change(newId(), it.gardenId, Change.Kind.Task, fields, it.madeAt) }
        sendWaiting()
    }

    /** Says where the garden is. */
    suspend fun move(location: Location) {
        api.updateGarden(gardenId(), body("location" to json.encodeToJsonElement(location)))
        edit { s -> s.copy(garden = s.garden.copy(location = location)) }
    }

    suspend fun restOn(phases: List<MoonPhase>) {
        api.updateGarden(gardenId(), body("rest_phases" to json.encodeToJsonElement(phases)))
        edit { s -> s.copy(garden = s.garden.copy(restPhases = phases)) }
    }

    /** Adds a date of every year, one without an id, or changes the one with its id. */
    suspend fun saveYearlyDate(date: YearlyDate) {
        val saved = api.saveYearlyDate(gardenId(), date)
        editYearlyDates { dates -> (dates.filter { it.id != saved.id } + saved).sortedBy { it.date } }
    }

    suspend fun deleteYearlyDate(id: String) {
        api.deleteYearlyDate(gardenId(), id)
        editYearlyDates { dates -> dates.filter { it.id != id } }
    }

    private suspend fun editYearlyDates(update: (List<YearlyDate>) -> List<YearlyDate>) =
        edit { s -> s.copy(garden = s.garden.copy(yearlyDates = update(s.garden.yearlyDates))) }

    suspend fun star(of: Marked, on: Boolean) {
        api.putFavourite(gardenId(), of, on)
        edit { s -> s.copy(favourites = s.favourites - of + listOf(of).filter { on }) }
    }

    suspend fun tag(of: Marked, names: List<String>) {
        val tags = api.putTags(gardenId(), of, names)
        edit { s -> s.copy(tags = tags) }
    }

    suspend fun renameTag(id: String, name: String) {
        api.renameTag(gardenId(), id, name)
        edit { s -> s.copy(tags = s.tags.map { if (it.id == id) it.copy(name = name) else it }.sortedWith { a, b -> collator.compare(a.name, b.name) }) }
    }

    suspend fun deleteTag(id: String) {
        api.deleteTag(gardenId(), id)
        edit { s -> s.copy(tags = s.tags.filter { it.id != id }) }
    }

    suspend fun complete(task: Task, day: LocalDate = LocalDate.now()) {
        if (editWaiting(task.id, body("done_on" to day))) return
        orLater({ later(task.id, Change.Kind.Done, body("done_on" to day), task) }) {
            val done = api.completeTask(gardenId(), task.id, day)
            edit { s -> s.copy(tasks = s.tasks.map { if (it.id == task.id) done.task else it } + listOfNotNull(done.next)) }
        }
    }

    /** The same from outside the app, where the garden may not be open. */
    suspend fun completeIn(garden: String, id: String, day: LocalDate = LocalDate.now()) {
        val task = known(garden)?.withAll(changes.waiting.value)?.tasks?.firstOrNull { it.id == id && it.doneOn == null } ?: return
        if (_state.value.id == garden) return complete(task, day)
        if (editWaiting(id, body("done_on" to day))) return
        changes.add(Change(id, garden, Change.Kind.Done, body("done_on" to day), System.currentTimeMillis(), task))
        sendWaiting()
    }

    /** Takes back completing; the next task planned from it goes too. */
    suspend fun reopen(task: Task) {
        val waiting = changes.find(Change.Kind.Done, task.id)
        if (waiting != null && changes.discard(waiting.key) || editWaiting(task.id, body("done_on" to null))) return
        val id = gardenId()
        api.reopenTask(id, task.id)
        refresh()
    }

    suspend fun saveTask(id: String?, fields: JsonObject): Task {
        if (id != null && editWaiting(id, fields)) return checkNotNull(changes.new(id)).asTask()
        val garden = gardenId()
        val new = later(newId(), Change.Kind.Task, fields)
        var saved = new.asTask()
        suspend fun save() {
            saved = if (id == null) api.createTask(garden, JsonObject(fields + body("id" to new.id))) else api.updateTask(garden, id, fields)
            edit { s -> s.copy(tasks = s.tasks.filter { it.id != saved.id } + saved) }
        }
        if (id == null) orLater({ new }) { save() } else save()
        return saved
    }

    suspend fun deleteTask(id: String) {
        if (dropWaiting(id)) return
        api.deleteTask(gardenId(), id)
        edit { s -> s.copy(tasks = s.tasks.filter { it.id != id }, photos = s.photos.mapNotNull { if (it.taskId != id) it else it.copy(taskId = null).takeIf { p -> p.speciesId.isNotEmpty() } }) }
    }

    /** Saves an event, unless it is known: a new one may still be waiting on the phone with its photos. `later`: also without a connection. */
    suspend fun createEvent(event: GardenEvent, later: Boolean = false) {
        if (_state.value.snapshot?.events.orEmpty().any { it.id == event.id } || changes.new(event.id) != null) return
        suspend fun save() {
            val saved = api.createEvent(gardenId(), event)
            edit { s -> s.copy(events = s.events.filter { it.id != saved.id } + saved) }
        }
        if (later) orLater({ later(event.id, Change.Kind.Event, event.fields()) }) { save() } else save()
    }

    suspend fun updateEvent(event: GardenEvent, fields: JsonObject) {
        if (editWaiting(event.id, fields.only("plant_id", "species_id"))) return
        createEvent(event)
        val saved = api.updateEvent(gardenId(), event.id, fields)
        edit { s -> s.copy(events = s.events.map { if (it.id == event.id) saved else it }) }
    }

    suspend fun deleteEvent(id: String) {
        if (dropWaiting(id)) return
        api.deleteEvent(gardenId(), id)
        edit { s -> s.copy(events = s.events.filter { it.id != id }, photos = s.photos.map { if (it.eventId == id) it.copy(eventId = null) else it }, seasonNotes = s.seasonNotes.map { if (it.eventId == id) it.copy(eventId = null) else it }) }
    }

    private suspend fun editSections(update: (List<GardenSection>) -> List<GardenSection>) =
        edit { s -> s.copy(garden = s.garden.copy(sections = update(s.garden.sections))) }

    suspend fun saveSection(section: GardenSection, new: Boolean) {
        val saved = if (new) api.createSection(gardenId(), section) else api.updateSection(gardenId(), section)
        editSections { all -> (all.filter { it.id != saved.id } + saved).sortedBy { it.number } }
    }

    /** What covers its square metres, its plants and photos stay. */
    suspend fun deleteSection(id: String) {
        api.deleteSection(gardenId(), id)
        editSections { all -> all.filter { it.id != id } }
        edit { s ->
            s.copy(
                garden = s.garden.copy(species = s.garden.species.map { it.copy(sectionIds = it.sectionIds - id, plantCounts = it.plantCounts.filter { c -> c.sectionId != id }) }),
                photos = s.photos.map { if (it.sectionId == id) it.copy(sectionId = null) else it },
                tasks = s.tasks.map { if (it.sectionId == id) it.copy(sectionId = null) else it },
            )
        }
    }

    /** Says in which sections a species grows, without places on the plan. */
    suspend fun putSpeciesInSections(id: String, sections: List<String>) {
        show(api.putSpeciesInSections(gardenId(), id, sections))
    }

    /** Says how many plants of a species grow in a section, which puts it there; null for not known. */
    suspend fun setPlantCount(id: String, section: String, count: Int?) {
        show(api.setPlantCount(gardenId(), id, section, count))
    }

    private suspend fun show(saved: Species) =
        edit { s -> s.copy(garden = s.garden.copy(species = s.garden.species.map { if (it.id == saved.id) saved else it })) }

    /** Makes these all the square metres of a section on each of the areas; other sections lose them. */
    suspend fun markSection(id: String, cells: Map<String, Set<CellPosition>>) {
        for ((area, now) in cells) {
            val before = _state.value.snapshot?.garden?.sections?.firstOrNull { it.id == id }?.cellsOn(area).orEmpty().toSet()
            if ((now - before).isNotEmpty()) api.markSection(gardenId(), area, id, now - before)
            if ((before - now).isNotEmpty()) api.markSection(gardenId(), area, null, before - now)
            editSections { it.marked(id, area, now) }
        }
    }

    suspend fun putPhotosInSection(ids: Set<String>, section: String?) {
        api.putPhotosInSection(gardenId(), ids.toList(), section)
        edit { s -> s.copy(photos = s.photos.map { if (it.id in ids) it.copy(sectionId = section) else it }) }
    }

    /** Gives photos what they lacked, all at once; what they have already stays. */
    suspend fun sortPhotos(sorted: List<Sorted>) {
        api.changePhotos(gardenId(), sorted.map { it.fields() })
        val by = sorted.associateBy { it.id }
        edit { s ->
            fun List<Photo>.changed() = map { by[it.id]?.on(it) ?: it }
            s.copy(photos = s.photos.changed(), health = s.health.copy(photos = s.health.photos.changed()))
        }
    }

    /** Gives photos back the section, the plant and the mark they had. */
    suspend fun putPhotosBack(before: List<Photo>) {
        api.changePhotos(
            gardenId(),
            before.map {
                val shown = if (it.plantId != null) "plant_id" to it.plantId else "species_id" to it.speciesId.ifEmpty { null }
                body("id" to it.id, "section_id" to it.sectionId, shown, "general" to it.general)
            },
        )
        val by = before.associateBy { it.id }
        edit { s ->
            fun List<Photo>.back() = map { now -> by[now.id]?.let { now.copy(sectionId = it.sectionId, speciesId = it.speciesId, plantId = it.plantId, general = it.general) } ?: now }
            s.copy(photos = s.photos.back(), health = s.health.copy(photos = s.health.photos.back()))
        }
    }

    suspend fun saveBed(bed: Bed, new: Boolean) {
        val saved = if (new) api.createBed(gardenId(), bed) else api.updateBed(gardenId(), bed)
        edit { s -> s.copy(beds = (s.beds.filter { it.id != saved.id } + saved).sortedBy { it.name.lowercase(POLISH) }) }
    }

    suspend fun saveUtilities(changes: UtilityChanges) {
        val saved = api.saveUtilities(gardenId(), changes)
        edit { it.copy(utilities = saved) }
    }

    suspend fun deleteBed(id: String) {
        api.deleteBed(gardenId(), id)
        edit { s -> s.copy(beds = s.beds.filter { it.id != id }) }
    }

    private suspend fun editCrops(bed: String, update: (List<Crop>) -> List<Crop>) =
        edit { s -> s.copy(beds = s.beds.map { if (it.id == bed) it.copy(crops = update(it.crops)) else it }) }

    /** Adds a crop, or changes the one with its id. */
    suspend fun saveCrop(crop: Crop) {
        val snapshot = _state.value.snapshot
        val new = snapshot?.beds.orEmpty().none { bed -> bed.crops.any { it.id == crop.id } }
        // What was deleted from the calendar can't be linked.
        val linked = crop.copy(
            taskIds = crop.taskIds.filter { id -> snapshot?.tasks.orEmpty().any { it.id == id } },
            eventIds = crop.eventIds.filter { id -> snapshot?.events.orEmpty().any { it.id == id } },
        )
        val saved = if (new) api.createCrop(gardenId(), linked) else api.updateCrop(gardenId(), linked)
        editCrops(saved.bedId) { crops ->
            (crops.filter { it.id != saved.id } + saved).sortedWith(compareByDescending<Crop> { it.year }.thenBy { it.stage }.thenBy(nullsLast()) { it.grownFrom })
        }
    }

    suspend fun deleteCrop(crop: Crop) {
        api.deleteCrop(gardenId(), crop.id)
        editCrops(crop.bedId) { crops -> crops.filter { it.id != crop.id } }
    }

    /** Sowing or planting a crop on its first day; done, unless that is still to come. The same work written down before isn't added again. */
    suspend fun workOfCrop(bed: Bed, crop: Crop, kind: TaskKind): Task {
        val from = checkNotNull(crop.grownFrom)
        val there = _state.value.snapshot?.tasks?.firstOrNull { it.kind == kind && it.speciesId == crop.speciesId && it.notes == bed.name && (it.doneOn == from || it.doneOn == null && it.dueOn == from) }
        if (there != null) return there
        val fields = body("kind" to kind.name.lowercase(), "notes" to bed.name, "species_id" to crop.speciesId, "due_on" to from, "done_on" to from.takeIf { it <= LocalDate.now() })
        return saveTask(null, fields)
    }

    suspend fun saveNote(note: SeasonNote, new: Boolean) {
        val about = if (note.eventId != null) emptyArray() else arrayOf(if (note.plantId != null) "plant_id" to note.plantId else "species_id" to note.speciesId)
        val fields = body("year" to note.year, "text" to note.text, "pinned" to note.pinned, *about)
        if (editWaiting(note.id, fields.only("plant_id", "species_id"))) return
        suspend fun save() {
            val saved = if (new) api.createNote(gardenId(), note) else api.updateNote(gardenId(), note.id, fields)
            edit { s -> s.copy(seasonNotes = s.seasonNotes.filter { it.id != saved.id } + saved) }
        }
        if (new) orLater({ later(note.id, Change.Kind.Note, JsonObject(fields + body("event_id" to note.eventId))) }) { save() } else save()
    }

    suspend fun deleteNote(id: String) {
        if (dropWaiting(id)) return
        api.deleteNote(gardenId(), id)
        edit { s -> s.copy(seasonNotes = s.seasonNotes.filter { it.id != id }) }
    }

    /** Adds a harvest, or changes the one with its id. Of the photos of the gallery, just those with ids in `photos` then show it; null leaves them. */
    suspend fun saveHarvest(harvest: Harvest, photos: Set<String>? = null) {
        if (editWaiting(harvest.id, harvest.fields().only("plant_id", "species_id"))) return
        val new = _state.value.snapshot?.harvests.orEmpty().none { it.id == harvest.id }
        suspend fun save() {
            if (new) api.createRecord(gardenId(), "harvests", JsonObject(harvest.fields() + body("id" to harvest.id)))
            else api.updateRecord(gardenId(), "harvests", harvest.id, harvest.fields())
            edit { s -> s.copy(harvests = s.harvests.filter { it.id != harvest.id } + harvest) }
            if (photos == null) return
            val now = _state.value.snapshot?.photos.orEmpty().filter { it.harvestId == harvest.id }.mapTo(HashSet()) { it.id }
            for (id in photos - now) updatePhoto(id, body("harvest_id" to harvest.id))
            for (id in now - photos) updatePhoto(id, body("harvest_id" to null))
        }
        // Linking a photo needs the server anyway, so nothing half done is left to wait.
        if (new && photos.isNullOrEmpty()) orLater({ later(harvest.id, Change.Kind.Harvest, harvest.fields()) }) { save() } else save()
    }

    /** Its photos stay in the gallery. */
    suspend fun deleteHarvest(id: String) {
        if (dropWaiting(id)) return
        api.deleteRecord(gardenId(), "harvests", id)
        edit { s -> s.copy(harvests = s.harvests.filter { it.id != id }, photos = s.photos.map { if (it.harvestId == id) it.copy(harvestId = null) else it }) }
    }

    /** Only for this month, or `yearly` from it on. */
    suspend fun addMonthWork(month: YearMonth, work: String, yearly: Boolean) = keep(api.addMonthWork(gardenId(), month, work, yearly))

    suspend fun updateMonthWork(month: YearMonth, id: String, work: String, yearly: Boolean) = keep(api.updateMonthWork(gardenId(), month, id, work, yearly))

    suspend fun deleteMonthWork(month: YearMonth, id: String, years: DeletedYears) = keep(api.deleteMonthWork(gardenId(), month, id, years))

    suspend fun tickWork(month: YearMonth, work: MonthWork, done: Boolean) {
        val change = monthWork(gardenId(), month, work, System.currentTimeMillis())
        if (!done && changes.find(change.kind, change.id) != null && changes.discard(change.key)) return
        if (done) orLater({ change }) { keep(api.tickWork(gardenId(), month, work.id, work.work, true)) } else keep(api.tickWork(gardenId(), month, work.id, work.work, false))
    }

    private suspend fun keep(saved: MonthWorks) = edit { s -> s.copy(months = s.months.filter { it.month != saved.month } + saved) }

    suspend fun createSpecies(name: String, emoji: String, kind: PlantKind, icon: String? = null): Species {
        // Its name is taken, though it isn't on the list.
        if (_state.value.snapshot?.garden?.species.orEmpty().any { it.archivedAt != null && it.name.equals(name, ignoreCase = true) }) {
            throw ApiException(409, "Ta roślina jest w archiwum. Przywróć ją na liście roślin, w zakładce „Archiwum roślin”.")
        }
        val species = api.createSpecies(gardenId(), name, emoji, kind, icon)
        edit { s -> s.copy(garden = s.garden.copy(species = s.garden.species + species)) }
        return species
    }

    suspend fun createPlant(area: String, species: String, x: Double, y: Double, spread: Double, plantedOn: LocalDate?, count: Int? = null): Plant =
        add(body("area_id" to area, "species_id" to species, "x" to x, "y" to y, "spread" to spread, "planted_on" to plantedOn, "plant_count" to count))

    /** Another plant like this one in another place, without what is written about the first one. */
    suspend fun copyPlant(of: Plant, area: String, x: Double, y: Double, spread: Double, variety: String?, plantedOn: LocalDate?, count: Int?): Plant = add(
        body(
            "area_id" to area, "species_id" to of.speciesId, "x" to x, "y" to y, "spread" to spread, "variety" to variety, "planted_on" to plantedOn, "plant_count" to count,
            "to_identify" to of.toIdentify, "temporary_name" to of.temporaryName.takeIf { of.toIdentify },
        ),
    )

    private suspend fun add(fields: JsonObject): Plant {
        val plant = api.createPlant(gardenId(), fields)
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants + plant)) }
        return plant
    }

    /** A plant nobody has recognised. Reloads, since its species may be new on the list. */
    suspend fun createUnknownPlant(area: String, name: String?, x: Double, y: Double, spread: Double, count: Int? = null): Plant {
        val plant = api.createPlant(gardenId(), body("area_id" to area, "x" to x, "y" to y, "spread" to spread, "to_identify" to true, "temporary_name" to name, "plant_count" to count))
        refresh()
        return plant
    }

    /** Only this plant gets the species. Reloads, since its photos and history follow it. */
    suspend fun recognise(id: String, species: String, variety: String?) {
        api.updatePlant(gardenId(), id, body("species_id" to species, "to_identify" to false, "variety" to variety))
        refresh()
    }

    /** The plant waits to be identified again, as it did `before`; `added` is the species that was put on the list for it. */
    suspend fun unrecognise(before: Plant, added: String?) {
        api.updatePlant(gardenId(), before.id, body("species_id" to before.speciesId, "to_identify" to true, "variety" to before.variety))
        // Someone may have used it already.
        if (added != null) runCatching { api.deleteSpecies(gardenId(), added) }
        refresh()
    }

    /** Brings a plant or a photo back from the trash, with what was about it. */
    suspend fun restore(id: String) {
        api.restore(gardenId(), id)
        refresh()
    }

    /** Of another species, its photos and history go with it, so everything is loaded again. */
    suspend fun updatePlant(id: String, fields: JsonObject) {
        val plant = api.updatePlant(gardenId(), id, fields)
        if ("species_id" in fields) return refresh()
        fun List<Plant>.changed() = map { if (it.id == id) plant else it }
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants.changed(), archivedPlants = s.garden.archivedPlants.changed())) }
    }

    /** Saves where these plants stand now. */
    suspend fun movePlants(moved: List<Plant>) {
        api.movePlants(gardenId(), moved)
        val new = moved.associateBy { it.id }
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants.map { p -> new[p.id]?.let { p.copy(x = it.x, y = it.y) } ?: p })) }
    }

    /** Puts plants in the archive, or back on the plan with their species. Reloads, since their open tasks go and come with them. */
    suspend fun archivePlants(ids: List<String>, archived: Boolean) {
        api.archivePlants(gardenId(), ids, archived)
        refresh()
    }

    suspend fun updateSpecies(id: String, name: String, emoji: String, kind: PlantKind, icon: String?) {
        val saved = api.updateSpecies(gardenId(), id, name, emoji, kind, icon)
        edit { s -> s.copy(garden = s.garden.copy(species = s.garden.species.map { if (it.id == id) saved else it })) }
    }

    suspend fun addIcon(name: String, kind: PlantKind, file: IconFile): Icon {
        val icon = api.createIcon(gardenId(), name, kind, file)
        edit { s -> s.copy(icons = s.icons.copy(icons = (s.icons.icons.filter { it.key != icon.key } + icon).sortedWith { a, b -> collator.compare(a.name, b.name) })) }
        return icon
    }

    /** Puts a species in the archive with the plants it has on the plan, or brings back the species alone. */
    suspend fun archiveSpecies(id: String, archived: Boolean) {
        val garden = gardenId()
        if (archived) api.archivePlants(garden, _state.value.snapshot?.garden?.plants.orEmpty().filter { it.speciesId == id }.map { it.id }, true)
        api.archiveSpecies(garden, id, archived)
        refresh()
    }

    suspend fun deleteSpecies(id: String) {
        api.deleteSpecies(gardenId(), id)
        refresh()
    }

    suspend fun deletePlant(id: String) {
        api.deletePlant(gardenId(), id)
        edit { s ->
            s.copy(
                garden = s.garden.copy(plants = s.garden.plants.filter { it.id != id }, archivedPlants = s.garden.archivedPlants.filter { it.id != id }),
                photos = s.photos.map { if (it.plantId == id) it.copy(plantId = null) else it },
                tasks = s.tasks.map { if (it.plantId == id) it.copy(plantId = null) else it },
            )
        }
        refresh()
    }

    /** Adds or changes a record of plant health; the lists are named as in the API. Gives its id. Reloads, since it may change more. */
    suspend fun saveRecord(list: String, id: String?, fields: JsonObject): String {
        if (id != null && editWaiting(id, fields.only("plant_id", "section_id"))) return id
        if (id == null && list == Change.Kind.Occurrence.list) {
            val new = later(newId(), Change.Kind.Occurrence, fields)
            var made = new.id
            orLater({ new }) {
                made = api.createRecord(gardenId(), list, JsonObject(fields + body("id" to new.id)))
                refresh()
            }
            return made
        }
        val saved = if (id == null) api.createRecord(gardenId(), list, fields) else id.also { api.updateRecord(gardenId(), list, id, fields) }
        refresh()
        return saved
    }

    suspend fun deleteRecord(list: String, id: String) {
        if (dropWaiting(id)) return
        api.deleteRecord(gardenId(), list, id)
        refresh()
    }

    suspend fun addDocument(equipment: String, kind: DocumentKind, name: String, picked: PickedDocument) {
        api.addDocument(gardenId(), equipment, kind, name, picked)
        picked.file.delete()
        refresh()
    }

    /** The file of a document, fetched unless it was opened lately. */
    suspend fun documentFile(context: Context, document: Equipment.Document): File =
        Documents.fileOf(context, document).also { if (!it.exists()) api.readDocument(gardenId(), document.id, it) }

    suspend fun saveShoppingItem(id: String?, fields: JsonObject): ShoppingItem {
        val saved = api.saveShoppingItem(gardenId(), id, fields)
        edit { s -> s.copy(shopping = if (id == null) s.shopping + saved else s.shopping.map { if (it.id == id) saved else it }) }
        return saved
    }

    /** Makes these the photos of the gallery that show a tool too; nothing changes in the photos. */
    suspend fun showEquipmentIn(id: String, photos: List<String>) {
        api.updateRecord(gardenId(), "equipment", id, body("gallery_photo_ids" to photos))
        edit { s -> s.copy(equipment = s.equipment.map { if (it.id == id) it.copy(galleryPhotoIds = photos) else it }) }
    }

    /** Puts a deleted item on the list again, at its end. */
    suspend fun returnShoppingItem(item: ShoppingItem) {
        val back = saveShoppingItem(null, body("name" to item.name, "kind" to item.kind.name.lowercase(), "amount" to item.amount, "unit" to item.unit, "notes" to item.notes))
        if (item.boughtOn != null) saveShoppingItem(back.id, body("bought_on" to item.boughtOn))
    }

    suspend fun deleteShoppingItem(id: String) {
        api.deleteRecord(gardenId(), "shopping-items", id)
        edit { s -> s.copy(shopping = s.shopping.filter { it.id != id }) }
    }

    /** Adds an animal seen in the garden. */
    suspend fun addSighting(name: String?, seen: When, photo: File?) {
        api.createSighting(gardenId(), name, seen, photo)
        refresh()
    }

    /** `seen` is null when it did not change; `photo` takes the place of the one it had. */
    suspend fun updateSighting(id: String, name: String?, seen: When?, photo: File?, withoutPhoto: Boolean) {
        val garden = gardenId()
        val days = seen?.days()
        val seasons = seen?.seasons?.takeIf { seen.kind == When.Kind.Seasons }.orEmpty()
        val period = if (seen == null) emptyArray() else arrayOf("seen_from" to days?.first, "seen_to" to days?.second, "seasons" to json.encodeToJsonElement(seasons))
        // In this order there is always a name or a photo.
        if (photo != null) api.setSightingPhoto(garden, id, photo)
        api.updateSighting(garden, id, body("name" to name, *period))
        if (withoutPhoto && photo == null) api.deleteSightingPhoto(garden, id)
        refresh()
    }

    suspend fun deleteSighting(id: String) {
        api.deleteSighting(gardenId(), id)
        refresh()
    }

    suspend fun acceptForecast(forecast: Forecast, day: LocalDate) {
        api.acceptForecast(gardenId(), forecast, day)
        refresh()
    }

    suspend fun rejectForecast(forecast: Forecast) {
        api.rejectForecast(gardenId(), forecast)
        refresh()
    }

    suspend fun updatePhoto(id: String, fields: JsonObject) {
        val photo = api.updatePhoto(gardenId(), id, fields)
        edit { s ->
            fun List<Photo>.changed() = map { if (it.id == id) photo else it }
            s.copy(
                photos = s.photos.changed(), health = s.health.copy(photos = s.health.photos.changed()), equipment = s.equipment.map { it.copy(photos = it.photos.changed()) },
                seeds = s.seeds.map { it.copy(photos = it.photos.changed()) }, purchases = s.purchases.map { it.copy(photos = it.photos.changed()) },
            )
        }
    }

    suspend fun deletePhoto(id: String) {
        api.deletePhoto(gardenId(), id)
        edit { s ->
            fun List<Photo>.left() = filter { it.id != id }
            s.copy(
                photos = s.photos.left(), health = s.health.copy(photos = s.health.photos.left()), equipment = s.equipment.map { it.copy(photos = it.photos.left()) },
                seeds = s.seeds.map { it.copy(photos = it.photos.left()) }, purchases = s.purchases.map { it.copy(photos = it.photos.left()) },
            )
        }
    }

    /** A photo has arrived on the server, and before it the `event` it was sent with. */
    suspend fun photoSent(garden: String, photo: Photo, event: GardenEvent?) =
        change(garden) { s ->
            fun List<Photo>.added() = filter { it.id != photo.id } + photo
            when {
                s == null -> null
                photo.productId != null -> s.copy(health = s.health.copy(photos = s.health.photos.added()))
                photo.equipmentId != null -> s.copy(equipment = s.equipment.map { if (it.id == photo.equipmentId) it.copy(photos = it.photos.added()) else it })
                photo.seedId != null -> s.copy(seeds = s.seeds.map { if (it.id == photo.seedId) it.copy(photos = it.photos.added()) else it })
                photo.expenseId != null -> s.copy(purchases = s.purchases.map { if (it.id == photo.expenseId) it.copy(photos = it.photos.added()) else it })
                else -> s.copy(
                    photos = s.photos.added(),
                    events = if (event == null || s.events.any { it.id == event.id }) s.events else s.events + event,
                )
            }
        }
}
