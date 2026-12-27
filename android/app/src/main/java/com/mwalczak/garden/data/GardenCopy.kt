package com.mwalczak.garden.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A garden's data for its owner to keep: text files, and where to get the pictures from. */
@Serializable
data class Export(val files: List<TextFile>, val pictures: List<Picture> = emptyList()) {
    @Serializable
    data class TextFile(val name: String, val content: String)

    /** `path` is on the API. */
    @Serializable
    data class Picture(val name: String, val path: String)
}

/** A copy being made, or how that ended. */
data class Copying(
    val garden: String,
    /** The file on the phone that the user chose for it. */
    val into: Uri,
    val withPhotos: Boolean,
    /** Pictures fetched, of `all`; that is null until it is known how many there are. */
    val done: Int = 0,
    val all: Int? = null,
    val running: Boolean = true,
    /** Why it stopped. What was fetched is kept for the next try. */
    val problem: String? = null,
    /** Pictures deleted from the garden in the meantime. */
    val gone: Int = 0,
) {
    val ready get() = !running && problem == null
}

/** Makes a copy of a garden in one ZIP file on the phone, also while another screen is open. */
class GardenCopy(private val context: Context, private val scope: CoroutineScope, private val api: Api) {
    private val _state = MutableStateFlow<Copying?>(null)
    val state: StateFlow<Copying?> = _state
    private var job: Job? = null

    /** Pictures wait here for the whole copy to be put together. */
    private val dir = File(context.cacheDir, "copy")

    fun start(garden: String, into: Uri, withPhotos: Boolean) {
        val before = job
        before?.cancel()
        _state.value = Copying(garden, into, withPhotos)
        job = scope.launch(Dispatchers.IO) {
            before?.join()
            dir.deleteRecursively()
            run()
        }
    }

    /** Goes on from where it stopped. */
    fun retry() {
        val stopped = _state.value?.takeIf { it.problem != null } ?: return
        _state.value = stopped.copy(running = true, problem = null, gone = 0)
        job = scope.launch(Dispatchers.IO) { run() }
    }

    /** Leaves no half of a copy behind. */
    fun stop() {
        val last = _state.value
        val before = job
        before?.cancel()
        _state.value = null
        scope.launch(Dispatchers.IO) {
            before?.join()
            // Another one could have been started since.
            if (_state.value == null) dir.deleteRecursively()
            if (last != null && !last.ready) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, last.into)
                } catch (_: Exception) {
                    // It stays then, unfinished, for the user to delete.
                }
            }
        }
    }

    private suspend fun run() {
        val asked = _state.value ?: return
        try {
            // Asked for anew on each try, so that the tables are of today.
            val export = api.export(asked.garden, asked.withPhotos)
            dir.mkdirs()
            change { it.copy(all = export.pictures.size, done = 0) }
            val files = export.pictures.mapNotNull { picture ->
                val file = File(dir, picture.name.replace('/', '_'))
                val here = file.exists() || try {
                    api.download(picture.path, file)
                    true
                } catch (e: ApiException) {
                    if (e.status != 404) throw e
                    false
                }
                change { if (here) it.copy(done = it.done + 1) else it.copy(done = it.done + 1, gone = it.gone + 1) }
                if (here) picture.name to file else null
            }
            pack(export.files, files, asked.into)
            dir.deleteRecursively()
            change { it.copy(running = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            change { it.copy(running = false, problem = e.message ?: "Nie udało się zapisać pliku na telefonie.") }
        }
    }

    private suspend fun pack(texts: List<Export.TextFile>, pictures: List<Pair<String, File>>, into: Uri) = withContext(Dispatchers.IO) {
        val output = checkNotNull(context.contentResolver.openOutputStream(into, "wt")) { "Nie udało się zapisać pliku na telefonie." }
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            for (text in texts) {
                zip.putNextEntry(ZipEntry(text.name))
                zip.write(text.content.toByteArray())
                zip.closeEntry()
            }
            // Pictures wouldn't get any smaller.
            zip.setLevel(Deflater.NO_COMPRESSION)
            for ((name, file) in pictures) {
                ensureActive()
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private suspend fun change(update: (Copying) -> Copying) {
        // One that was stopped has nothing more to say.
        kotlin.coroutines.coroutineContext.ensureActive()
        _state.update { it?.let(update) }
    }
}
