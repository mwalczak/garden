package com.mwalczak.garden.data

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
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
)

/** The garden on screen. Changes go to the server first and show once it accepted them. */
class GardenStore(private val dir: File, private val api: Api) {
    private val _state = MutableStateFlow(GardenState())
    val state: StateFlow<GardenState> = _state

    private fun file(id: String) = File(dir, "garden-$id.json")

    /** Shows a garden, at first as it was last seen on this phone. */
    suspend fun open(id: String) {
        if (_state.value.id != id) {
            val saved = withContext(Dispatchers.IO) {
                runCatching { json.decodeFromString<Snapshot>(file(id).readText()) }.getOrNull()
            }
            _state.value = GardenState(id, saved, loading = true)
        }
        refresh()
    }

    suspend fun refresh() {
        val id = _state.value.id ?: return
        _state.update { it.copy(loading = true) }
        try {
            val fresh = api.snapshot(id)
            change(id) { fresh }
            _state.update { if (it.id == id) it.copy(loading = false, problem = null) else it }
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

    private suspend fun change(id: String, update: (Snapshot?) -> Snapshot?) {
        _state.update { if (it.id == id) it.copy(snapshot = update(it.snapshot)) else it }
        val snapshot = _state.value.takeIf { it.id == id }?.snapshot ?: return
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
        val done = api.completeTask(gardenId(), task.id, day)
        edit { s -> s.copy(tasks = s.tasks.map { if (it.id == task.id) done.task else it } + listOfNotNull(done.next)) }
    }

    /** Takes back completing; the next task planned from it goes too. */
    suspend fun reopen(task: Task) {
        val id = gardenId()
        api.reopenTask(id, task.id)
        refresh()
    }

    suspend fun saveTask(id: String?, fields: JsonObject): Task {
        val garden = gardenId()
        val saved = if (id == null) api.createTask(garden, fields) else api.updateTask(garden, id, fields)
        edit { s -> s.copy(tasks = s.tasks.filter { it.id != saved.id } + saved) }
        return saved
    }

    suspend fun deleteTask(id: String) {
        api.deleteTask(gardenId(), id)
        edit { s -> s.copy(tasks = s.tasks.filter { it.id != id }, photos = s.photos.mapNotNull { if (it.taskId != id) it else it.copy(taskId = null).takeIf { p -> p.speciesId.isNotEmpty() } }) }
    }

    /** Saves an event, unless the server has it: a new one may still be waiting on the phone with its photos. */
    suspend fun createEvent(event: GardenEvent) {
        if (_state.value.snapshot?.events.orEmpty().any { it.id == event.id }) return
        val saved = api.createEvent(gardenId(), event)
        edit { s -> s.copy(events = s.events.filter { it.id != saved.id } + saved) }
    }

    suspend fun updateEvent(event: GardenEvent, fields: JsonObject) {
        createEvent(event)
        val saved = api.updateEvent(gardenId(), event.id, fields)
        edit { s -> s.copy(events = s.events.map { if (it.id == event.id) saved else it }) }
    }

    suspend fun deleteEvent(id: String) {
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

    /** Sowing or planting a crop on its first day; done, unless that is still to come. */
    suspend fun workOfCrop(bed: Bed, crop: Crop, kind: TaskKind): Task {
        val from = checkNotNull(crop.grownFrom)
        val fields = body("kind" to kind.name.lowercase(), "notes" to bed.name, "species_id" to crop.speciesId, "due_on" to from, "done_on" to from.takeIf { it <= LocalDate.now() })
        return saveTask(null, fields)
    }

    suspend fun saveNote(note: SeasonNote, new: Boolean) {
        val about = if (note.eventId != null) emptyArray() else arrayOf(if (note.plantId != null) "plant_id" to note.plantId else "species_id" to note.speciesId)
        val saved = if (new) api.createNote(gardenId(), note) else api.updateNote(gardenId(), note.id, body("year" to note.year, "text" to note.text, *about))
        edit { s -> s.copy(seasonNotes = s.seasonNotes.filter { it.id != saved.id } + saved) }
    }

    suspend fun deleteNote(id: String) {
        api.deleteNote(gardenId(), id)
        edit { s -> s.copy(seasonNotes = s.seasonNotes.filter { it.id != id }) }
    }

    suspend fun setMonth(month: Int, works: List<String>) = keep(api.setMonth(gardenId(), month, works))

    suspend fun tickWork(month: YearMonth, work: String, done: Boolean) = keep(api.tickWork(gardenId(), month, work, done))

    private suspend fun keep(saved: MonthWorks) = edit { s -> s.copy(months = s.months.filter { it.month != saved.month } + saved) }

    suspend fun createSpecies(name: String, emoji: String, kind: PlantKind): Species {
        // Its name is taken, though it isn't on the list.
        if (_state.value.snapshot?.garden?.species.orEmpty().any { it.archivedAt != null && it.name.equals(name, ignoreCase = true) }) {
            throw ApiException(409, "Ta roślina jest w archiwum. Przywróć ją na liście roślin, w zakładce „Archiwum roślin”.")
        }
        val species = api.createSpecies(gardenId(), name, emoji, kind)
        edit { s -> s.copy(garden = s.garden.copy(species = s.garden.species + species)) }
        return species
    }

    suspend fun createPlant(area: String, species: String, x: Double, y: Double, spread: Double, plantedOn: LocalDate?): Plant {
        val plant = api.createPlant(gardenId(), area, species, x, y, spread, plantedOn)
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants + plant)) }
        return plant
    }

    /** A plant nobody has recognised. Reloads, since its species may be new on the list. */
    suspend fun createUnknownPlant(area: String, name: String?, x: Double, y: Double, spread: Double): Plant {
        val plant = api.createUnknownPlant(gardenId(), area, name, x, y, spread)
        refresh()
        return plant
    }

    /** Only this plant gets the species. Reloads, since its photos and history follow it. */
    suspend fun recognise(id: String, species: String) {
        api.updatePlant(gardenId(), id, body("species_id" to species, "to_identify" to false))
        refresh()
    }

    /** Brings a plant or a photo back from the trash, with what was about it. */
    suspend fun restore(id: String) {
        api.restore(gardenId(), id)
        refresh()
    }

    suspend fun updatePlant(id: String, fields: JsonObject) {
        val plant = api.updatePlant(gardenId(), id, fields)
        fun List<Plant>.changed() = map { if (it.id == id) plant else it }
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants.changed(), archivedPlants = s.garden.archivedPlants.changed())) }
    }

    /** Puts plants in the archive, or back on the plan with their species. Reloads, since their open tasks go and come with them. */
    /** Saves where these plants stand now and how large they are. */
    suspend fun movePlants(moved: List<Plant>) {
        api.movePlants(gardenId(), moved)
        val new = moved.associateBy { it.id }
        edit { s -> s.copy(garden = s.garden.copy(plants = s.garden.plants.map { p -> new[p.id]?.let { p.copy(x = it.x, y = it.y, spread = it.spread) } ?: p })) }
    }

    suspend fun archivePlants(ids: List<String>, archived: Boolean) {
        api.archivePlants(gardenId(), ids, archived)
        refresh()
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
        val saved = if (id == null) api.createRecord(gardenId(), list, fields) else id.also { api.updateRecord(gardenId(), list, id, fields) }
        refresh()
        return saved
    }

    suspend fun deleteRecord(list: String, id: String) {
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

    suspend fun saveShoppingItem(id: String?, fields: JsonObject) {
        val saved = api.saveShoppingItem(gardenId(), id, fields)
        edit { s -> s.copy(shopping = if (id == null) s.shopping + saved else s.shopping.map { if (it.id == id) saved else it }) }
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
            s.copy(photos = s.photos.changed(), health = s.health.copy(photos = s.health.photos.changed()), equipment = s.equipment.map { it.copy(photos = it.photos.changed()) })
        }
    }

    suspend fun deletePhoto(id: String) {
        api.deletePhoto(gardenId(), id)
        edit { s ->
            fun List<Photo>.left() = filter { it.id != id }
            s.copy(photos = s.photos.left(), health = s.health.copy(photos = s.health.photos.left()), equipment = s.equipment.map { it.copy(photos = it.photos.left()) })
        }
    }

    /** A photo has arrived on the server, and before it the `event` it was sent with. */
    suspend fun photoSent(garden: String, photo: Photo, event: GardenEvent?) =
        change(garden) { s ->
            when {
                s == null -> null
                photo.productId != null -> s.copy(health = s.health.copy(photos = s.health.photos.filter { it.id != photo.id } + photo))
                photo.equipmentId != null -> s.copy(equipment = s.equipment.map { if (it.id == photo.equipmentId) it.copy(photos = it.photos.filter { p -> p.id != photo.id } + photo) else it })
                else -> s.copy(
                    photos = s.photos.filter { it.id != photo.id } + photo,
                    events = if (event == null || s.events.any { it.id == event.id }) s.events else s.events + event,
                )
            }
        }
}
