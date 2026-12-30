package com.mwalczak.garden.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mwalczak.garden.GardenApp
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** A photo on the phone that the server doesn't have yet. */
@Serializable
data class PendingPhoto(
    val id: String,
    val gardenId: String,
    val speciesId: String,
    val plantId: String?,
    val takenOn: Day,
    val notes: String?,
    /** Why the server refused it; it isn't sent again until the user says so. */
    val problem: String? = null,
    val occurrenceId: String? = null,
    val checkId: String? = null,
    val productId: String? = null,
    val taskId: String? = null,
    val eventId: String? = null,
    /** The event, when it was made with this photo or others: the server may not have it yet. */
    val event: GardenEvent? = null,
    val sectionId: String? = null,
    val equipmentId: String? = null,
    val seedId: String? = null,
    val expenseId: String? = null,
    val harvestId: String? = null,
) {
    fun asPhoto() = Photo(id, speciesId, plantId, takenOn, notes, occurrenceId = occurrenceId, checkId = checkId, productId = productId, taskId = taskId, eventId = eventId, sectionId = sectionId, equipmentId = equipmentId, seedId = seedId, expenseId = expenseId, harvestId = harvestId)
}

/**
 * Photos waiting to be sent. Each is a file in the app's storage from the moment it is saved, so none is lost when there
 * is no signal or the app is closed.
 */
class Uploads(
    private val dir: File,
    private val send: suspend (PendingPhoto, File) -> Photo,
    private val onSent: suspend (PendingPhoto, Photo) -> Unit,
    /** What the photo is of still waits to be sent itself. */
    private val held: (PendingPhoto) -> Boolean = { false },
) {
    private val _pending = MutableStateFlow(load())
    val pending: StateFlow<List<PendingPhoto>> = _pending
    private val sending = Mutex()

    fun file(id: String) = File(dir, "$id.jpg")
    private fun record(id: String) = File(dir, "$id.json")

    private fun load(): List<PendingPhoto> {
        dir.mkdirs()
        return dir.listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { runCatching { json.decodeFromString<PendingPhoto>(it.readText()) }.getOrNull() }
            .filter { file(it.id).exists() }
            .sortedBy { it.takenOn }
    }

    /** Takes over the picture's file. A photo for an event that is waiting too brings it along, as it may be sent first. */
    fun add(taken: PendingPhoto, picture: File) {
        val photo = if (taken.eventId == null || taken.event != null) taken else {
            taken.copy(event = _pending.value.firstNotNullOfOrNull { p -> p.event?.takeIf { it.id == taken.eventId } })
        }
        if (!picture.renameTo(file(photo.id))) {
            picture.copyTo(file(photo.id), overwrite = true)
            picture.delete()
        }
        store(photo)
        _pending.update { it + photo }
    }

    private fun store(photo: PendingPhoto) = record(photo.id).writeText(json.encodeToString(PendingPhoto.serializer(), photo))

    fun discard(id: String) {
        record(id).delete()
        file(id).delete()
        _pending.update { list -> list.filter { it.id != id } }
    }

    fun discardAll() = _pending.value.forEach { discard(it.id) }

    private fun replace(photo: PendingPhoto) {
        store(photo)
        _pending.update { list -> list.map { if (it.id == photo.id) photo else it } }
    }

    fun retry(id: String) {
        _pending.value.firstOrNull { it.id == id }?.let { replace(it.copy(problem = null)) }
    }

    /** Sends what is waiting. False: something is left because of the connection, so try later. */
    suspend fun sendAll(): Boolean = sending.withLock {
        while (true) {
            val photo = _pending.value.firstOrNull { it.problem == null && !held(it) } ?: return true
            try {
                val sent = send(photo, file(photo.id))
                onSent(photo, sent)
                discard(photo.id)
            } catch (_: IOException) {
                return false
            } catch (e: ApiException) {
                when {
                    // Signed out: it waits for the next sign-in.
                    e.status == 401 -> return true
                    e.status == 429 || e.status >= 500 -> return false
                    // The section was deleted in the meantime; the photo still shows the garden.
                    e.status == 404 && photo.sectionId != null && "section" in e.detail -> replace(photo.copy(sectionId = null))
                    // The work was deleted in the meantime; the photo still shows the plant or the garden.
                    e.status == 404 && photo.taskId != null && "task" in e.detail -> replace(photo.copy(taskId = null))
                    // So was the harvest.
                    e.status == 404 && photo.harvestId != null && "harvest" in e.detail -> replace(photo.copy(harvestId = null))
                    // The plant was deleted in the meantime; a new event is then about its species.
                    e.status == 404 && photo.event?.plantId != null && "plant" in e.detail ->
                        replace(photo.copy(plantId = null, event = photo.event.copy(plantId = null)))
                    // So was the event.
                    e.status == 404 && photo.eventId != null && "event" in e.detail -> replace(photo.copy(eventId = null, event = null))
                    // What was recorded about the plant was deleted in the meantime; the photo still shows the plant.
                    e.status == 404 && (photo.checkId ?: photo.occurrenceId) != null -> replace(photo.copy(checkId = null, occurrenceId = null))
                    // The plant was taken off the plan in the meantime; the photo still shows its species.
                    e.status == 404 && photo.plantId != null -> replace(photo.copy(plantId = null))
                    else -> replace(photo.copy(problem = e.message ?: "Serwer odrzucił zdjęcie."))
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        true
    }
}

/** Sends the photos and other changes once there is a connection, also when the app is closed. */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if ((applicationContext as GardenApp).sync()) Result.success() else Result.retry()

    companion object {
        fun schedule(context: Context) {
            val work = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("photos", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
