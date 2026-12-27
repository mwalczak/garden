package com.mwalczak.garden.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A picture taken or picked, before it is saved as a photo of a plant. `takenOn` is null when the file doesn't say. */
@Serializable
data class Draft(val id: String, val path: String, val takenOn: Day?, /** From the phone's gallery, so it may be in the garden already. */ val picked: Boolean = false) {
    val file get() = File(path)
}

object Pictures {
    /** As the server keeps them, so nothing larger is sent. */
    private const val SIDE = 1920

    private fun dir(context: Context) = File(context.cacheDir, "drafts").apply { mkdirs() }

    fun newFile(context: Context) = File(dir(context), "${UUID.randomUUID()}.camera.jpg")

    /** Reads a picture, whatever its format, and writes it upright, scaled down and without metadata. */
    suspend fun draft(context: Context, uri: Uri, takenOn: LocalDate? = null): Draft = withContext(Dispatchers.IO) {
        val day = takenOn ?: context.contentResolver.openInputStream(uri)?.use(::dayTaken)
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val scale = SIDE.toDouble() / max(info.size.width, info.size.height)
            if (scale < 1) {
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val id = UUID.randomUUID().toString()
        val file = File(dir(context), "$id.jpg")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        picture.recycle()
        Draft(id, file.path, day, picked = takenOn == null)
    }

    /** The day written by the camera. */
    fun dayTaken(input: java.io.InputStream): LocalDate? = runCatching {
        val exif = ExifInterface(input)
        listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_DATETIME)
            .firstNotNullOfOrNull { exifDay(exif.getAttribute(it)) }
    }.getOrNull()

    /** "2024:05:02 11:30:00" → 2024-05-02; clocks that were never set say 1970 or zeros. */
    fun exifDay(text: String?): LocalDate? = runCatching {
        val (year, month, day) = text!!.take(10).split(":", "-").map(String::toInt)
        LocalDate.of(year, month, day).takeIf { it.year >= 1990 && it <= LocalDate.now().plusDays(1) }
    }.getOrNull()

    /** Removes pictures that were never saved. */
    fun clearOld(context: Context) {
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir(context).listFiles().orEmpty().filter { it.lastModified() < dayAgo }.forEach { it.delete() }
    }
}
