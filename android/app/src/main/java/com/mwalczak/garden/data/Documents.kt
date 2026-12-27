package com.mwalczak.garden.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A file chosen on the phone to be kept with a tool. `name`: what it was called there. */
class PickedDocument(val file: File, val pdf: Boolean, val name: String? = null)

/** Papers of the equipment on their way from the phone to the server, and those opened from there. */
object Documents {
    private const val LIMIT = 25 * 1024 * 1024L

    /** Other apps can be given these files to show; see `file_paths.xml`. */
    private fun opened(context: Context) = File(context.cacheDir, "documents").apply { mkdirs() }

    fun fileOf(context: Context, document: Equipment.Document) = File(opened(context), document.id + if (document.pdf) ".pdf" else ".jpg")

    /** A PDF as it is, or a picture scaled down like a photo. */
    suspend fun read(context: Context, uri: Uri): PickedDocument = withContext(Dispatchers.IO) {
        val copy = Pictures.newFile(context)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                checkNotNull(input) { "Nie udało się odczytać tego pliku." }
                copy.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        size += read
                        check(size <= LIMIT) { "Ten plik jest za duży. Może mieć najwyżej 25 MB." }
                        output.write(buffer, 0, read)
                    }
                }
            }
            val pdf = copy.inputStream().use { input -> ByteArray(5).let { input.read(it) == 5 && it.decodeToString() == "%PDF-" } }
            if (pdf) return@withContext PickedDocument(copy, true, nameOf(context, uri))
            val picture = try {
                Pictures.draft(context, Uri.fromFile(copy))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error("To nie jest PDF ani zdjęcie.")
            }
            copy.delete()
            PickedDocument(picture.file, false)
        } catch (e: Exception) {
            copy.delete()
            throw e
        }
    }

    /** Without its extension. */
    private fun nameOf(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.')?.trim()?.take(200)?.ifEmpty { null }

    /** They are fetched again when needed. */
    fun forget(context: Context) {
        opened(context).listFiles().orEmpty().forEach { it.delete() }
    }
}
