package com.mwalczak.garden.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * What a picture looks like: the average colour of each of its parts. They hardly change when the picture is scaled down
 * and compressed again, as the server does, while another shot of the same plant usually differs more.
 */
class Look(private val colours: FloatArray, private val ratio: Float) {
    infix fun like(other: Look): Boolean =
        abs(ratio - other.ratio) < 0.03f && colours.indices.sumOf { abs(colours[it] - other.colours[it]).toDouble() } / colours.size < 4

    companion object {
        private const val SIDE = 16

        fun of(bitmap: Bitmap): Look {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return of(pixels, bitmap.width, bitmap.height)
        }

        fun of(pixels: IntArray, width: Int, height: Int): Look {
            val sums = FloatArray(SIDE * SIDE * 3)
            val counts = IntArray(SIDE * SIDE)
            for (y in 0 until height) for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val part = y * SIDE / height * SIDE + x * SIDE / width
                for (colour in 0..2) sums[part * 3 + colour] += (pixel shr 8 * colour and 255).toFloat()
                counts[part]++
            }
            return Look(FloatArray(sums.size) { sums[it] / max(1, counts[it / 3]) }, width.toFloat() / height)
        }
    }
}

/** A photo on the phone that may be added to the garden. */
data class Candidate(
    val uri: Uri,
    /** Null when the file doesn't say. */
    val takenOn: LocalDate?,
    val look: Look?,
    val chosen: Boolean = true,
    /** A photo of the garden from the same day that looks the same. */
    val same: ShownPhoto? = null,
    /** Looks the same as one picked earlier. */
    val repeated: Boolean = false,
    val failed: Boolean = false,
) {
    val duplicate get() = same != null || repeated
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
    /** The garden's photos, also those not sent yet. */
    private val inGarden: () -> List<ShownPhoto>,
    private val pictureOf: suspend (ShownPhoto) -> Bitmap?,
    private val save: (PendingPhoto, File) -> Unit,
    private val send: () -> Unit,
) {
    private val _state = MutableStateFlow<ImportState?>(null)
    val state: StateFlow<ImportState?> = _state
    private var reading: Job? = null
    private val looks = ConcurrentHashMap<String, Look>()

    fun add(gardenId: String, picked: List<Uri>) {
        val before = _state.value?.takeIf { it.gardenId == gardenId } ?: ImportState(gardenId)
        val new = picked.distinct() - before.photos.mapTo(HashSet()) { it.uri }
        _state.value = before.copy(reading = before.reading + new.size)
        val earlier = reading
        reading = scope.launch(Dispatchers.IO) {
            earlier?.join()
            for (uri in new) {
                val read = runCatching { read(uri) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { compared(it) }
                _state.update { s ->
                    if (s == null) return@update null
                    val repeated = read?.look != null && s.photos.any { it.look != null && it.look like read.look }
                    s.copy(
                        photos = if (read == null) s.photos else s.photos + read.copy(repeated = repeated, chosen = read.chosen && !repeated),
                        reading = s.reading - 1, unreadable = s.unreadable + if (read == null) 1 else 0,
                    )
                }
            }
        }
    }

    private fun read(uri: Uri): Candidate {
        val day = context.contentResolver.openInputStream(uri)?.use(Pictures::dayTaken)
        val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / 320))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        return Candidate(uri, day, Look.of(small)).also { small.recycle() }
    }

    /** Looks for the same picture among the garden's photos of that day. One that is there already is not chosen. */
    private suspend fun compared(photo: Candidate): Candidate {
        if (photo.look == null || photo.takenOn == null) return photo.copy(same = null)
        val same = inGarden().filter { it.photo.takenOn == photo.takenOn }.firstOrNull { shown ->
            if (!looks.containsKey(shown.photo.id)) {
                val picture = runCatching { pictureOf(shown) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                if (picture == null) _state.update { it?.copy(unchecked = true) } else looks[shown.photo.id] = Look.of(picture)
            }
            looks[shown.photo.id]?.like(photo.look) == true
        }
        return photo.copy(same = same, chosen = photo.chosen && same == null)
    }

    private fun change(uris: Set<Uri>, update: (Candidate) -> Candidate) =
        _state.update { s -> s?.copy(photos = s.photos.map { if (it.uri in uris) update(it) else it }) }

    fun choose(uris: Set<Uri>, chosen: Boolean) = change(uris) { it.copy(chosen = chosen) }

    /** Dates photos whose files don't say when they were taken, or say it wrong. */
    fun date(uris: Set<Uri>, day: LocalDate) {
        change(uris) { it.copy(takenOn = day, same = null) }
        scope.launch(Dispatchers.IO) {
            for (photo in _state.value?.photos.orEmpty().filter { it.uri in uris }) {
                val found = compared(photo)
                if (found.same != null) change(setOf(photo.uri)) { if (it.takenOn == day) it.copy(same = found.same, chosen = false) else it }
            }
        }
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
                        saving = i + 1 to photos.size,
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
        looks.clear()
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
