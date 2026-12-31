package com.mwalczak.garden.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement

/** The API refused something. `message` is for the user, `detail` is what the server said. */
class ApiException(val status: Int, message: String, val detail: String = "") : Exception(message)

/** There is no answer from the API. */
class OfflineException : IOException("Brak połączenia z serwerem. Spróbuj ponownie za chwilę.")

/** A JSON body; a pair with `null` clears the field. */
fun body(vararg fields: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((name, value) in fields) {
        put(
            name,
            when (value) {
                null -> JsonNull
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is JsonElement -> value
                is List<*> -> kotlinx.serialization.json.JsonArray(value.map { it as? JsonElement ?: JsonPrimitive(it.toString()) })
                else -> JsonPrimitive(value.toString())
            },
        )
    }
}

/** Calls of the garden's API; described in full at `<API>/docs`. */
class Api(private val url: String, private val http: OkHttpClient, private val session: Session) {
    @Serializable
    private data class Config(val googleClientId: String? = null)

    @Serializable
    private data class Token(val token: String)

    @Serializable
    private data class SignedIn(val session: Token, val user: User)

    @Serializable
    private data class Created(val id: String)

    @Serializable
    private data class Refusal(val message: String = "")

    suspend fun googleClientId(): String? = get<Config>("/v1/auth/config").googleClientId

    suspend fun signIn(idToken: String) {
        val answer = send<SignedIn>("POST", "/v1/auth/google", body("id_token" to idToken))
        session.start(answer.session.token, answer.user)
    }

    suspend fun signOut() {
        runCatching { send<Unit>("POST", "/v1/auth/sign-out") }
        session.end()
    }

    suspend fun gardens(): List<GardenSummary> = get("/v1/gardens")

    suspend fun createGarden(name: String, area: String, width: Int, height: Int): Garden = send(
        "POST", "/v1/gardens",
        body("name" to name, "areas" to listOf(body("name" to area, "width" to width, "height" to height))),
    )

    suspend fun updateGarden(id: String, change: JsonObject): Unit = send("PATCH", "/v1/gardens/$id", change)

    /** Towns and villages whose name starts with `name`. */
    suspend fun places(name: String): List<Place> =
        get("$url/v1/places".toHttpUrl().newBuilder().addQueryParameter("q", name).build().run { "$encodedPath?$encodedQuery" })

    suspend fun snapshot(garden: String): Snapshot =
        Snapshot(
            get("/v1/gardens/$garden"), get("/v1/gardens/$garden/tasks"), get("/v1/gardens/$garden/photos?all=true"), get("/v1/gardens/$garden/health"),
            get("/v1/gardens/$garden/sightings"), get("/v1/gardens/$garden/months"), get("/v1/gardens/$garden/events"),
            get("/v1/gardens/$garden/season-notes"), get("/v1/gardens/$garden/beds"), get("/v1/gardens/$garden/shopping-items"),
            get("/v1/gardens/$garden/equipment"), get("/v1/gardens/$garden/utilities"), get("/v1/gardens/$garden/favourites"), get("/v1/gardens/$garden/tags"),
            get("/v1/gardens/$garden/icons"), get("/v1/gardens/$garden/seeds"), get("/v1/gardens/$garden/harvests"), get("/v1/gardens/$garden/expenses"),
        )

    suspend fun putFavourite(garden: String, of: Marked, on: Boolean): Unit =
        send("PUT", "/v1/gardens/$garden/favourites", JsonObject((json.encodeToJsonElement(of) as JsonObject) + body("favourite" to on)))

    /** Sets all tags of something by name; new names make new tags. Gives back all tags of the garden. */
    suspend fun putTags(garden: String, of: Marked, names: List<String>): List<Tag> =
        send("PUT", "/v1/gardens/$garden/tagged", JsonObject((json.encodeToJsonElement(of) as JsonObject) + ("tags" to json.encodeToJsonElement(names))))

    suspend fun renameTag(garden: String, id: String, name: String): Unit = send("PATCH", "/v1/gardens/$garden/tags/$id", body("name" to name))

    suspend fun deleteTag(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/tags/$id")

    /** Changes water and power on the plan, all together or not at all, and gives back all of it. */
    suspend fun saveUtilities(garden: String, changes: UtilityChanges): Utilities =
        send("PATCH", "/v1/gardens/$garden/utilities", json.encodeToJsonElement(changes) as JsonObject)

    /** Adds a record of plant health: `list` is `products`, `product-batches`, `problems`, `occurrences`, `treatments` or `checks`; or of the equipment: `equipment`, `equipment-entries`; or `seeds`, `harvests`, `expenses`. Gives its id. */
    suspend fun createRecord(garden: String, list: String, record: JsonObject): String =
        send<Created>("POST", "/v1/gardens/$garden/$list", record).id

    suspend fun updateRecord(garden: String, list: String, id: String, change: JsonObject): Unit =
        send("PATCH", "/v1/gardens/$garden/$list/$id", change)

    suspend fun deleteRecord(garden: String, list: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/$list/$id")

    /** Puts something new on the shopping list, or with `id` changes what is there. */
    suspend fun saveShoppingItem(garden: String, id: String?, fields: JsonObject): ShoppingItem =
        if (id == null) send("POST", "/v1/gardens/$garden/shopping-items", fields) else send("PATCH", "/v1/gardens/$garden/shopping-items/$id", fields)

    /** A paper of a tool: a PDF or a picture. */
    suspend fun addDocument(garden: String, equipment: String, kind: DocumentKind, name: String, picked: PickedDocument) {
        val file = picked.file.asRequestBody((if (picked.pdf) "application/pdf" else "image/jpeg").toMediaType())
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("equipment_id", equipment).addFormDataPart("kind", kind.id()).addFormDataPart("name", name)
            .addFormDataPart("file", if (picked.pdf) "document.pdf" else "document.jpg", file)
        request("POST", "/v1/gardens/$garden/equipment-documents", form.build())
    }

    suspend fun readDocument(garden: String, id: String, into: File) = download("/v1/gardens/$garden/equipment-documents/$id/file", into)

    /** Everything about a garden, for its owner. */
    suspend fun export(garden: String, photos: Boolean): Export = get("/v1/gardens/$garden/export?photos=$photos")

    suspend fun download(path: String, into: File) = call("GET", path, null) { body ->
        // Whole or not at all.
        val part = File(into.path + ".part")
        part.outputStream().use { body.byteStream().copyTo(it) }
        check(part.renameTo(into)) { "Nie udało się zapisać pliku na telefonie." }
    }

    suspend fun acceptForecast(garden: String, forecast: Forecast, day: LocalDate): Unit =
        send("POST", "/v1/gardens/$garden/forecasts/accept", body(*forecast.key(), "check_on" to day))

    suspend fun rejectForecast(garden: String, forecast: Forecast): Unit =
        send("POST", "/v1/gardens/$garden/forecasts/reject", body(*forecast.key()))

    private fun Forecast.key() = arrayOf("plant_id" to plantId, "problem_id" to problemId, "season" to season)

    suspend fun createSpecies(garden: String, name: String, emoji: String, kind: PlantKind, icon: String? = null): Species =
        send("POST", "/v1/gardens/$garden/species", body("name" to name, "emoji" to emoji, "kind" to kind.name.lowercase(), *listOfNotNull(icon?.let { "icon_key" to it }).toTypedArray()))

    /** How a file looks as an icon: a PNG. */
    suspend fun previewIcon(garden: String, file: IconFile): ByteArray =
        call("POST", "/v1/gardens/$garden/icons/preview", body(*file.fields()).toString().toRequestBody("application/json".toMediaType())) { it.bytes() }

    /** Adds an icon, or gives back the one that already has the same picture. */
    suspend fun createIcon(garden: String, name: String, kind: PlantKind, file: IconFile): Icon =
        send("POST", "/v1/gardens/$garden/icons", body("name" to name, "kind" to kind.name.lowercase(), *file.fields()))

    suspend fun downloadIcon(garden: String, key: String, into: File) = download("/v1/gardens/$garden/icons/$key/image", into)

    suspend fun createPlant(garden: String, fields: JsonObject): Plant = send("POST", "/v1/gardens/$garden/plants", fields)

    suspend fun trash(garden: String): List<TrashItem> = get("/v1/gardens/$garden/trash")

    suspend fun restore(garden: String, id: String): Unit = send("POST", "/v1/gardens/$garden/trash/$id/restore")

    suspend fun deleteFromTrash(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/trash/$id")

    suspend fun emptyTrash(garden: String): Unit = send("DELETE", "/v1/gardens/$garden/trash")

    /** The latest first. */
    suspend fun planVersions(garden: String): List<PlanVersion> = get("/v1/gardens/$garden/plan-versions")

    suspend fun planVersion(garden: String, id: String): PlanContent = get<SavedPlan>("/v1/gardens/$garden/plan-versions/$id").plan

    suspend fun savePlan(garden: String, name: String?): PlanVersion = send("POST", "/v1/gardens/$garden/plan-versions", body("name" to name))

    suspend fun deletePlanVersion(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/plan-versions/$id")

    suspend fun updatePlant(garden: String, id: String, change: JsonObject): Plant =
        send("PATCH", "/v1/gardens/$garden/plants/$id", change)

    /** Saves where these plants stand: all of them, or none. */
    suspend fun movePlants(garden: String, plants: List<Plant>): Unit =
        send("POST", "/v1/gardens/$garden/plants/batch", body("update" to plants.map { body("id" to it.id, "x" to it.x, "y" to it.y) }))

    /** Puts plants in the archive, or back on the plan. */
    suspend fun archivePlants(garden: String, ids: List<String>, archived: Boolean) {
        for (some in ids.chunked(1000)) {
            send<Unit>("POST", "/v1/gardens/$garden/plants/batch", body("update" to some.map { body("id" to it, "archived" to archived) }))
        }
    }

    suspend fun updateSpecies(garden: String, id: String, name: String, emoji: String, kind: PlantKind, icon: String?): Species =
        send("PATCH", "/v1/gardens/$garden/species/$id", body("name" to name, "emoji" to emoji, "kind" to kind.name.lowercase(), "icon_key" to icon))

    suspend fun archiveSpecies(garden: String, id: String, archived: Boolean): Unit =
        send("PATCH", "/v1/gardens/$garden/species/$id", body("archived" to archived))

    /** `sections`: the whole new list. */
    suspend fun putSpeciesInSections(garden: String, id: String, sections: List<String>): Species =
        send("PATCH", "/v1/gardens/$garden/species/$id", body("section_ids" to json.encodeToJsonElement(sections)))

    /** `count`: null when it isn't known. */
    suspend fun setPlantCount(garden: String, id: String, section: String, count: Int?): Species =
        send("PATCH", "/v1/gardens/$garden/species/$id", body("plant_counts" to listOf(body("section_id" to section, "count" to count))))

    suspend fun deleteSpecies(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/species/$id")

    suspend fun deletePlant(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/plants/$id")

    suspend fun tasks(garden: String): List<Task> = get("/v1/gardens/$garden/tasks")

    suspend fun createTask(garden: String, task: JsonObject): Task = send("POST", "/v1/gardens/$garden/tasks", task)

    suspend fun updateTask(garden: String, id: String, change: JsonObject): Task =
        send("PATCH", "/v1/gardens/$garden/tasks/$id", change)

    suspend fun deleteTask(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/tasks/$id")

    private fun works(garden: String, month: YearMonth) = "/v1/gardens/$garden/months/${month.monthValue}/works"

    suspend fun addMonthWork(garden: String, month: YearMonth, work: String, yearly: Boolean): MonthWorks =
        send("POST", works(garden, month), body("work" to work, "year" to month.year, "yearly" to yearly))

    suspend fun updateMonthWork(garden: String, month: YearMonth, id: String, work: String, yearly: Boolean): MonthWorks =
        send("PATCH", "${works(garden, month)}/$id", body("work" to work, "yearly" to yearly))

    suspend fun deleteMonthWork(garden: String, month: YearMonth, id: String, years: DeletedYears): MonthWorks =
        send("DELETE", "${works(garden, month)}/$id?years=${years.name.lowercase()}&year=${month.year}")

    suspend fun tickWork(garden: String, month: YearMonth, id: String?, work: String, done: Boolean): MonthWorks =
        send("PUT", "/v1/gardens/$garden/months/${month.monthValue}/done", body("year" to month.year, "id" to id, "work" to work, "done" to done))

    @Serializable
    data class Completed(val task: Task, val next: Task? = null)

    suspend fun weather(garden: String, from: LocalDate, to: LocalDate): WeatherHistory = get("/v1/gardens/$garden/weather?from=$from&to=$to")

    /** Of any town, not only the garden's. */
    suspend fun weather(place: Location, from: LocalDate, to: LocalDate): WeatherHistory = get(place.query("/v1/places/weather", "from" to "$from", "to" to "$to"))

    suspend fun weatherForecast(place: Location): WeatherToCome = get(place.query("/v1/places/weather/forecast"))

    private fun Location.query(path: String, vararg more: Pair<String, String>): String {
        val all = listOf("latitude" to "$latitude", "longitude" to "$longitude", "time_zone" to timeZone, *more)
        return all.fold("$url$path".toHttpUrl().newBuilder()) { to, (name, value) -> to.addQueryParameter(name, value) }.build().run { "$encodedPath?$encodedQuery" }
    }

    suspend fun weatherForecast(garden: String): WeatherToCome = get("/v1/gardens/$garden/weather/forecast")

    suspend fun weatherYears(garden: String, from: LocalDate, to: LocalDate, years: Int): WeatherYears =
        get("/v1/gardens/$garden/weather/years?from=$from&to=$to&years=$years")

    /** Sending the same event again gives back the one already there, thanks to its `id`. */
    suspend fun createEvent(garden: String, event: GardenEvent): GardenEvent = send(
        "POST", "/v1/gardens/$garden/events",
        body("id" to event.id, "name" to event.name, "day" to event.day, "notes" to event.notes, "species_id" to event.speciesId, "plant_id" to event.plantId, "first_sign" to event.firstSign),
    )

    suspend fun updateEvent(garden: String, id: String, change: JsonObject): GardenEvent = send("PATCH", "/v1/gardens/$garden/events/$id", change)

    suspend fun deleteEvent(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/events/$id")

    /** Adds one without an id, or changes the one with its id. */
    suspend fun saveYearlyDate(garden: String, date: YearlyDate): YearlyDate {
        val fields = body("month" to date.month, "day" to date.day, "name" to date.name, "icon" to date.icon, "notes" to date.notes)
        val path = "/v1/gardens/$garden/yearly-dates"
        return if (date.id.isEmpty()) send("POST", path, fields) else send("PATCH", "$path/${date.id}", fields)
    }

    suspend fun deleteYearlyDate(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/yearly-dates/$id")

    /** Sending the same note again gives back the one already there, thanks to its `id`. */
    suspend fun createNote(garden: String, note: SeasonNote): SeasonNote = send(
        "POST", "/v1/gardens/$garden/season-notes",
        body("id" to note.id, "year" to note.year, "text" to note.text, "species_id" to note.speciesId, "plant_id" to note.plantId, "event_id" to note.eventId, "pinned" to note.pinned),
    )

    suspend fun updateNote(garden: String, id: String, change: JsonObject): SeasonNote = send("PATCH", "/v1/gardens/$garden/season-notes/$id", change)

    suspend fun deleteNote(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/season-notes/$id")

    /** Sending the same bed or crop again gives back the one already there, thanks to its `id`. */
    suspend fun createBed(garden: String, bed: Bed): Bed =
        send("POST", "/v1/gardens/$garden/beds", body("id" to bed.id, "area_id" to bed.areaId, "name" to bed.name, "place" to bed.place?.let { json.encodeToJsonElement(it) }))

    suspend fun updateBed(garden: String, bed: Bed): Bed =
        send("PATCH", "/v1/gardens/$garden/beds/${bed.id}", body("area_id" to bed.areaId, "name" to bed.name, "place" to bed.place?.let { json.encodeToJsonElement(it) }))

    suspend fun deleteBed(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/beds/$id")

    private fun fields(crop: Crop) = arrayOf(
        "species_id" to crop.speciesId, "year" to crop.year, "stage" to crop.stage.id, "grown_from" to crop.grownFrom, "grown_to" to crop.grownTo, "notes" to crop.notes, "companion" to crop.companion,
        "task_ids" to json.encodeToJsonElement(crop.taskIds), "event_ids" to json.encodeToJsonElement(crop.eventIds),
    )

    suspend fun createCrop(garden: String, crop: Crop): Crop = send("POST", "/v1/gardens/$garden/beds/${crop.bedId}/crops", body("id" to crop.id, *fields(crop)))

    suspend fun updateCrop(garden: String, crop: Crop): Crop = send("PATCH", "/v1/gardens/$garden/crops/${crop.id}", body(*fields(crop)))

    suspend fun deleteCrop(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/crops/$id")

    suspend fun completeTask(garden: String, id: String, day: LocalDate): Completed =
        send("POST", "/v1/gardens/$garden/tasks/$id/complete", body("done_on" to day))

    suspend fun reopenTask(garden: String, id: String): Task = send("POST", "/v1/gardens/$garden/tasks/$id/reopen")

    /** Sending the same photo again gives back the one already there, thanks to its `id`. A new event goes first. */
    suspend fun createPhoto(photo: PendingPhoto, file: File): Photo {
        photo.event?.let { createEvent(photo.gardenId, it) }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("id", photo.id)
            .addFormDataPart("taken_on", photo.takenOn.toString())
        when {
            // The server knows the plant from these.
            photo.checkId != null -> form.addFormDataPart("check_id", photo.checkId)
            photo.occurrenceId != null -> form.addFormDataPart("occurrence_id", photo.occurrenceId)
            photo.productId != null -> form.addFormDataPart("product_id", photo.productId)
            photo.equipmentId != null -> form.addFormDataPart("equipment_id", photo.equipmentId)
            photo.seedId != null -> form.addFormDataPart("seed_id", photo.seedId)
            photo.expenseId != null -> form.addFormDataPart("expense_id", photo.expenseId)
            else -> {
                photo.plantId?.let { form.addFormDataPart("plant_id", it) }
                if (photo.speciesId.isNotEmpty()) form.addFormDataPart("species_id", photo.speciesId)
            }
        }
        photo.taskId?.let { form.addFormDataPart("task_id", it) }
        photo.eventId?.let { form.addFormDataPart("event_id", it) }
        photo.harvestId?.let { form.addFormDataPart("harvest_id", it) }
        photo.sectionId?.let { form.addFormDataPart("section_id", it) }
        photo.notes?.let { form.addFormDataPart("notes", it) }
        form.addPhoto(file)
        return decode(request("POST", "/v1/gardens/${photo.gardenId}/photos", form.build()))
    }

    suspend fun updatePhoto(garden: String, id: String, change: JsonObject): Photo =
        send("PATCH", "/v1/gardens/$garden/photos/$id", change)

    /** Puts photos in a section, or in the whole garden (null). */
    suspend fun putPhotosInSection(garden: String, ids: List<String>, section: String?) {
        for (some in ids.chunked(1000)) {
            send<Unit>("POST", "/v1/gardens/$garden/photos/batch", body("update" to some.map { body("id" to it, "section_id" to section) }))
        }
    }

    /** Many changes of photos at once: all of them, or none. */
    suspend fun changePhotos(garden: String, changes: List<JsonObject>) {
        for (some in changes.chunked(1000)) send<Unit>("POST", "/v1/gardens/$garden/photos/batch", body("update" to some))
    }

    /** Sending the same section again gives back the one already there, thanks to its `id`. */
    suspend fun createSection(garden: String, section: GardenSection): GardenSection =
        send("POST", "/v1/gardens/$garden/sections", body("id" to section.id, "number" to section.number, "name" to section.name))

    suspend fun updateSection(garden: String, section: GardenSection): GardenSection =
        send("PATCH", "/v1/gardens/$garden/sections/${section.id}", body("number" to section.number, "name" to section.name))

    suspend fun deleteSection(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/sections/$id")

    /** Puts square metres of an area in a section, or takes them out of any (null). */
    suspend fun markSection(garden: String, area: String, section: String?, cells: Collection<CellPosition>): Unit =
        send("PUT", "/v1/gardens/$garden/areas/$area/sections", body("section_id" to section, "cells" to json.encodeToJsonElement(cells.toList())))

    suspend fun deletePhoto(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/photos/$id")

    suspend fun createSighting(garden: String, name: String?, seen: When, photo: File?): Sighting {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
        name?.let { form.addFormDataPart("name", it) }
        seen.days()?.let { (from, to) -> form.addFormDataPart("seen_from", "$from").addFormDataPart("seen_to", "$to") }
        if (seen.kind == When.Kind.Seasons) form.addFormDataPart("seasons", seen.seasons.joinToString(",") { it.name.lowercase() })
        photo?.let { form.addPhoto(it) }
        return decode(request("POST", "/v1/gardens/$garden/sightings", form.build()))
    }

    suspend fun updateSighting(garden: String, id: String, change: JsonObject): Sighting =
        send("PATCH", "/v1/gardens/$garden/sightings/$id", change)

    suspend fun setSightingPhoto(garden: String, id: String, photo: File): Sighting =
        decode(request("PUT", "/v1/gardens/$garden/sightings/$id/photo", MultipartBody.Builder().setType(MultipartBody.FORM).addPhoto(photo).build()))

    suspend fun deleteSightingPhoto(garden: String, id: String): Sighting = send("DELETE", "/v1/gardens/$garden/sightings/$id/photo")

    suspend fun deleteSighting(garden: String, id: String): Unit = send("DELETE", "/v1/gardens/$garden/sightings/$id")

    private fun MultipartBody.Builder.addPhoto(file: File) = addFormDataPart("file", "photo.jpg", file.asRequestBody("image/jpeg".toMediaType()))

    fun photoUrl(garden: String, id: String, small: Boolean): String =
        "$url/v1/gardens/$garden/photos/$id/image?size=${if (small) "small" else "full"}"

    private suspend inline fun <reified T> get(path: String): T = decode(request("GET", path, null))

    private suspend inline fun <reified T> send(method: String, path: String, body: JsonObject? = null): T {
        val content = (body?.toString() ?: "").toRequestBody(if (body == null) null else "application/json".toMediaType())
        return decode(request(method, path, content))
    }

    private inline fun <reified T> decode(text: String): T =
        if (T::class == Unit::class) Unit as T else json.decodeFromString(text)

    private suspend fun request(method: String, path: String, body: RequestBody?): String = call(method, path, body) { it.string() }

    private suspend fun <T> call(method: String, path: String, body: RequestBody?, read: (ResponseBody) -> T): T = withContext(Dispatchers.IO) {
        val token = session.token
        val request = Request.Builder().url("$url$path").method(method, body)
        if (token != null) request.header("Authorization", "Bearer $token")
        val (status, text) = try {
            http.newCall(request.build()).execute().use {
                if (it.isSuccessful) return@withContext read(it.body)
                it.code to it.body.string()
            }
        } catch (_: IOException) {
            throw OfflineException()
        }
        val detail = runCatching { json.decodeFromString<Refusal>(text).message }.getOrDefault("")
        if (status == 401 && token != null) {
            session.expired(token)
            throw ApiException(401, "Sesja wygasła. Zaloguj się ponownie.")
        }
        throw ApiException(status, messageFor(status, detail), detail)
    }

    private fun messageFor(status: Int, detail: String) = when (status) {
        400 -> "Nieprawidłowe dane: $detail"
        403 -> "Tylko właściciel ogrodu może to zrobić."
        404 -> "Tego już nie ma. Odśwież ogród."
        409 -> CONFLICTS.firstOrNull { it.first in detail }?.second ?: "Nie można tego teraz zrobić. Odśwież ogród."
        503 -> "To chwilowo nie działa. Spróbuj ponownie za chwilę."
        413 -> "Ten plik jest za duży."
        429 -> "Za dużo zapytań naraz. Odczekaj chwilę."
        else -> "Coś poszło nie tak po stronie serwera. Spróbuj ponownie."
    }

    /** Whether a request goes to this API: only those get the session token. */
    fun owns(host: String): Boolean = host == url.toHttpUrl().host

    private companion object {
        val CONFLICTS = listOf(
            "already exists" to "To już jest na liście.",
            "history of crops" to "Ta roślina jest w historii upraw, więc nie można jej usunąć.",
            "plants of this species" to "Ta roślina jest na planie lub w archiwum, więc nie można jej usunąć.",
            "seeds of this species" to "Ta roślina jest w banku nasion, więc nie można jej usunąć.",
            "species has harvests" to "Ta roślina ma zapisane zbiory, więc nie można jej usunąć.",
            "photos of this species" to "Ta roślina ma zdjęcia, więc nie można jej usunąć.",
            "history of pests" to "Ta roślina ma historię szkodników lub chorób, więc nie można jej usunąć.",
            "archive the plants" to "Ktoś posadził tę roślinę w międzyczasie. Spróbuj ponownie.",
            "used in a treatment" to "Ten środek jest w historii zabiegów. Zamiast usuwać, oznacz go jako zużyty.",
            "in the history of a plant" to "Ten problem jest w historii roślin, więc nie można go usunąć z listy.",
            "already done" to "Ta praca jest już oznaczona jako zrobiona.",
            "another Google account" to "Ten adres e-mail należy już do innego konta Google.",
            "the area the plant stood on" to "Części ogrodu, na której stała ta roślina, już nie ma, więc nie można jej przywrócić.",
            "in the photo was deleted" to "Tego, co jest na zdjęciu, już nie ma, więc nie można go przywrócić.",
            "another tag has this name" to "Taki tag już jest.",
            "at most" to "Osiągnięto limit. Usuń coś, żeby dodać następne.",
        )
    }
}
