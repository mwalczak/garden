package com.mwalczak.garden.data

import android.content.ContentUris
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A photo on the phone that may be added to the garden. */
data class Candidate(
    val uri: Uri,
    /** Null when the file doesn't say. */
    val takenOn: LocalDate?,
    val look: Look?,
    val chosen: Boolean = true,
    /** A photo of the garden that looks the same. */
    val same: ShownPhoto? = null,
    /** One picked earlier that looks the same. */
    val twin: Uri? = null,
    val failed: Boolean = false,
) {
    val duplicate get() = same != null || twin != null
}

data class ImportState(
    val gardenId: String,
    val photos: List<Candidate> = emptyList(),
    /** How many files are still to be read. */
    val reading: Int = 0,
    val unreadable: Int = 0,
    /** Photos of the garden could not be loaded, so duplicates may go unnoticed. */
    val unchecked: Boolean = false,
    /** How many of how many are saved, while they are being saved. */
    val saving: Pair<Int, Int>? = null,
    /** So far, in all groups. */
    val added: Int = 0,
    val skipped: Int = 0,
)

/** An album of the phone's gallery. */
data class Album(val name: String, val photos: List<Uri>)

/**
 * Many photos of the phone on their way to the garden: read, looked through, and saved. It lives as long as the app, so
 * leaving the screen does not stop the saving.
 */
class PhotoImport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val alike: LookAlikes,
    private val save: (PendingPhoto, File) -> Unit,
    private val send: () -> Unit,
) {
    private val _state = MutableStateFlow<ImportState?>(null)
    val state: StateFlow<ImportState?> = _state
    private var reading: Job? = null

    fun add(gardenId: String, picked: List<Uri>) {
        val before = _state.value?.takeIf { it.gardenId == gardenId } ?: ImportState(gardenId)
        val new = picked.distinct() - before.photos.mapTo(HashSet()) { it.uri }
        _state.value = before.copy(reading = before.reading + new.size)
        val earlier = reading
        reading = scope.launch(Dispatchers.IO) {
            earlier?.join()
            if (!alike.prepare()) _state.update { it?.copy(unchecked = true) }
            for (uri in new) {
                val read = runCatching { read(uri) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { compared(it) }
                _state.update { s ->
                    if (s == null) return@update null
                    val twin = s.photos.twinOf(read?.look)
                    s.copy(
                        photos = if (read == null) s.photos else s.photos + read.copy(twin = twin, chosen = read.chosen && twin == null),
                        reading = s.reading - 1, unreadable = s.unreadable + if (read == null) 1 else 0,
                    )
                }
            }
        }
    }

    /** The first of those that look the same. */
    private fun List<Candidate>.twinOf(look: Look?) = firstOrNull { it.look != null && look != null && it.look like look }?.uri

    private fun read(uri: Uri): Candidate {
        val day = context.contentResolver.openInputStream(uri)?.use(Pictures::dayTaken)
        return Candidate(uri, day, Look.of(ImageDecoder.createSource(context.contentResolver, uri)))
    }

    /** One that is in the garden already is not chosen. */
    private fun compared(photo: Candidate): Candidate {
        val same = photo.look?.let { alike.inGarden(it, photo.takenOn) }
        return photo.copy(same = same, chosen = photo.chosen && same == null)
    }

    /** Forgets a photo that is not to be added; the file stays on the phone. A repeated one takes the place of the one it repeats. */
    fun remove(uri: Uri) = _state.update { s ->
        val left = s?.photos.orEmpty().filter { it.uri != uri }
        s?.copy(photos = left.mapIndexed { i, photo ->
            if (photo.twin != uri) return@mapIndexed photo
            val twin = left.take(i).twinOf(photo.look)
            photo.copy(twin = twin, chosen = photo.chosen || twin == null && photo.same == null)
        })
    }

    private fun change(uris: Set<Uri>, update: (Candidate) -> Candidate) =
        _state.update { s -> s?.copy(photos = s.photos.map { if (it.uri in uris) update(it) else it }) }

    fun choose(uris: Set<Uri>, chosen: Boolean) = change(uris) { it.copy(chosen = chosen) }

    /** Dates photos whose files don't say when they were taken, or say it wrong. */
    fun date(uris: Set<Uri>, day: LocalDate) = change(uris) { it.copy(takenOn = day) }

    /** Leaves out duplicates that weren't chosen; those looked through are gone from the list. */
    fun skipDuplicates() = _state.update { s ->
        val (skipped, left) = s?.photos.orEmpty().partition { it.duplicate && !it.chosen }
        s?.copy(photos = left, skipped = s.skipped + skipped.size)
    }

    /** Saves the chosen photos that have a date, with the `event` when it is new; those left can be saved as something else. */
    fun saveChosen(subject: Subject, taskId: String?, eventId: String? = null, event: GardenEvent? = null, sectionId: String? = null) {
        val start = _state.value ?: return
        val photos = start.photos.filter { it.chosen && it.takenOn != null }
        if (photos.isEmpty() || start.saving != null) return
        _state.update { it?.copy(saving = 0 to photos.size) }
        scope.launch(Dispatchers.IO) {
            for ((i, photo) in photos.withIndex()) {
                val saved = runCatching {
                    val draft = Pictures.draft(context, photo.uri, photo.takenOn)
                    save(PendingPhoto(draft.id, start.gardenId, subject.speciesId, subject.plantId, photo.takenOn!!, null, taskId = taskId, eventId = eventId, event = event, sectionId = sectionId), draft.file)
                }.isSuccess
                _state.update { s ->
                    s?.copy(
                        photos = if (saved) s.photos.filter { it.uri != photo.uri } else s.photos.map { if (it.uri == photo.uri) it.copy(failed = true, chosen = false) else it },
                        saving = i + 1 to photos.size, added = s.added + if (saved) 1 else 0,
                    )
                }
                if (i % 20 == 0) send()
            }
            _state.update { s -> s?.copy(saving = null) }
            send()
        }
    }

    fun clear() {
        reading?.cancel()
        reading = null
        _state.value = null
    }

    /** Puts photos on the screen without reading any file, for tests. */
    internal fun show(state: ImportState) {
        _state.value = state
    }

    /** The phone's albums, the one with the newest photo first. */
    suspend fun albums(): List<Album> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<Long, Pair<String, ArrayList<Uri>>>()
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Images.ImageColumns._ID, MediaStore.Images.ImageColumns.BUCKET_ID, MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
        context.contentResolver.query(images, columns, null, null, "${MediaStore.Images.ImageColumns.DATE_ADDED} DESC")?.use { row ->
            while (row.moveToNext()) {
                found.getOrPut(row.getLong(1)) { (row.getString(2) ?: "Pamięć telefonu") to ArrayList() }.second += ContentUris.withAppendedId(images, row.getLong(0))
            }
        }
        found.values.map { (name, photos) -> Album(name, photos) }
    }
}
