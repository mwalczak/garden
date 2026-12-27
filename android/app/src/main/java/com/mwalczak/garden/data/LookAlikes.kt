package com.mwalczak.garden.data

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What a picture looks like: the average colour of each of its parts. They hardly change when the picture is scaled down
 * and compressed again, as the server does, while another shot of the same plant usually differs more.
 */
class Look private constructor(private val colours: ByteArray, private val ratio: Float) {
    infix fun like(other: Look): Boolean {
        if (abs(ratio - other.ratio) >= 0.03f) return false
        var difference = 0
        for (i in colours.indices) difference += abs((colours[i].toInt() and 255) - (other.colours[i].toInt() and 255))
        return difference < 4 * colours.size
    }

    fun write(to: DataOutputStream) {
        to.writeFloat(ratio)
        to.write(colours)
    }

    companion object {
        private const val SIDE = 16

        fun read(from: DataInputStream): Look {
            val ratio = from.readFloat()
            return Look(ByteArray(SIDE * SIDE * 3).also(from::readFully), ratio)
        }

        fun of(source: ImageDecoder.Source): Look {
            val small = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / 320))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
            return of(small).also { small.recycle() }
        }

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
            return Look(ByteArray(sums.size) { (sums[it] / max(1, counts[it / 3])).roundToInt().toByte() }, width.toFloat() / height)
        }
    }
}

/** Finds photos of the garden that look like a new one, whatever their names and dates. What they look like is kept in a file, as each has to be loaded for it. */
class LookAlikes(
    private val file: File,
    /** The garden's photos, also those not sent yet. */
    private val photos: () -> List<ShownPhoto>,
    private val pictureOf: suspend (ShownPhoto) -> Bitmap?,
) {
    private val looks = ConcurrentHashMap<String, Look>()
    private val preparing = Mutex()
    private var read = false

    /** Gets to know the photos not seen yet. False: some could not be loaded, so duplicates may go unnoticed. */
    suspend fun prepare(): Boolean = withContext(Dispatchers.IO) {
        preparing.withLock {
            if (!read) remembered()
            read = true
            var all = true
            for (some in photos().filterNot { looks.containsKey(it.photo.id) }.chunked(6)) {
                val found = coroutineScope {
                    some.map { shown ->
                        async { runCatching { pictureOf(shown)?.let(Look::of) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { shown.photo.id to it } }
                    }.awaitAll()
                }
                looks += found.filterNotNull()
                remember(found.filterNotNull())
                if (null in found) all = false
                // Without a connection the others would only be waited for.
                if (found.all { it == null }) break
            }
            all
        }
    }

    private fun remembered() = runCatching {
        DataInputStream(file.inputStream().buffered()).use {
            try {
                while (true) looks[it.readUTF()] = Look.read(it)
            } catch (_: EOFException) {
            }
        }
    }.onFailure { file.delete() }

    private fun remember(new: List<Pair<String, Look>>) = runCatching {
        DataOutputStream(FileOutputStream(file, true).buffered()).use { for ((id, look) in new) { it.writeUTF(id); look.write(it) } }
    }

    /** One of the same day first. */
    fun inGarden(look: Look, day: LocalDate?): ShownPhoto? =
        photos().filter { looks[it.photo.id]?.like(look) == true }.let { found -> found.firstOrNull { it.photo.takenOn == day } ?: found.firstOrNull() }

    /** Those of the pictures that are in the garden already, or else look like an earlier one of them. */
    suspend fun copies(pictures: List<Draft>): List<Triple<Draft, ShownPhoto?, Draft?>> = withContext(Dispatchers.IO) {
        val seen = ArrayList<Pair<Draft, Look>>()
        pictures.mapNotNull { draft ->
            val look = runCatching { Look.of(ImageDecoder.createSource(draft.file)) }.getOrNull() ?: return@mapNotNull null
            val same = inGarden(look, draft.takenOn)
            val twin = seen.firstOrNull { it.second like look }?.first
            seen += draft to look
            if (same == null && twin == null) null else Triple(draft, same, twin.takeIf { same == null })
        }
    }
}
