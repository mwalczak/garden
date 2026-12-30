package com.mwalczak.garden.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A picture species can have in place of their emoji, by its `key`. `hash` changes with the picture; `own`: only of this garden. */
@Serializable
data class Icon(val key: String, val name: String, val kind: PlantKind = PlantKind.Structure, val keywords: List<String> = emptyList(), val hash: String, val own: Boolean = false)

/** All icons a garden can use. `version` changes with any of them; it is empty until they were loaded. */
@Serializable
data class IconCatalogue(val version: String = "", val icons: List<Icon> = emptyList()) {
    @kotlinx.serialization.Transient
    val byKey: Map<String, Icon> = icons.associateBy { it.key }

    /** Those that a name seems to tell of, best first; among equals those of the same kind. */
    fun suggested(name: String, kind: PlantKind): List<Icon> {
        val words = wordsOf(name)
        if (words.isEmpty()) return emptyList()
        fun fit(other: String): Int {
            val others = wordsOf(other)
            return when {
                others.isEmpty() -> 0
                others == words -> 100
                words.containsAll(others) -> 50 + others.size
                // "Róża" and "Róże", "Pomidor" and "Pomidory".
                others.any { a -> words.any { b -> a.commonPrefixWith(b).length >= maxOf(3, minOf(a.length, b.length) - 1) } } -> 10
                else -> 0
            }
        }
        return icons.map { icon -> icon to maxOf(fit(icon.name), icon.keywords.maxOfOrNull(::fit) ?: 0) }.filter { it.second > 0 }
            .sortedByDescending { (icon, fit) -> fit * 2 + if (icon.kind == kind) 1 else 0 }.take(4).map { it.first }
    }

    private fun wordsOf(text: String) = plain(text).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 2 }
}

/**
 * A picture that goes in texts as one letter that no font has, so that it is wherever an emoji can be; the app's own `Text`
 * draws it. `emoji` stands for it where only text can be, e.g. for screen readers.
 */
class PictureLetter internal constructor(val letter: String, private val file: File, val emoji: String) {
    /** Null when it is no longer on the phone. */
    val picture: Bitmap? by lazy { read(file) }

    companion object {
        /** The first of the two planes left for private use. */
        private const val FIRST = 0xF0000
        private val known = ConcurrentHashMap<Pair<String, String>, PictureLetter>()
        private val byCode = ConcurrentHashMap<Int, PictureLetter>()

        internal fun of(file: File, emoji: String): PictureLetter = known.getOrPut(file.path to emoji) {
            synchronized(this) {
                val code = FIRST + byCode.size
                PictureLetter(String(Character.toChars(code)), file, emoji).also { byCode[code] = it }
            }
        }

        internal fun read(file: File): Bitmap? = runCatching { file.readBytes() }.getOrNull()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.apply { setHasMipMap(true) }

        private fun mayBeIn(text: String) = text.any { it in '\uDB80'..'\uDBBF' }

        fun of(text: String): PictureLetter? = if (mayBeIn(text)) byCode[text.codePointAt(0)] else null

        /** Where they are in a text; most have none. */
        fun allIn(text: String): List<Pair<Int, PictureLetter>> =
            if (!mayBeIn(text)) emptyList() else text.indices.mapNotNull { i -> if (text[i].isHighSurrogate()) byCode[text.codePointAt(i)]?.let { i to it } else null }

        /** A text with emoji in place of pictures. */
        fun spoken(text: String): String = allIn(text).fold(text) { all, (_, one) -> all.replace(one.letter, one.emoji) }
    }
}

/** Species with an icon that is on the phone have it in place of their emoji. */
fun Snapshot.withIcons(store: IconStore, onPhone: Map<String, String>): Snapshot {
    if (icons.icons.isEmpty() || onPhone.isEmpty()) return this
    val species = garden.species.map { store.shown(this, it) }
    return if (species == garden.species) this else copy(garden = garden.copy(species = species))
}

/** Pictures of icons, kept on the phone so that they are there also without a connection. A new one takes the place of the old one only once it is here. */
class IconStore(private val dir: File, private val api: Api) {
    /** Which picture (its hash) of an icon is on the phone. */
    private val _onPhone = MutableStateFlow(dir.list().orEmpty().mapNotNull(::parse).toMap())
    val onPhone: StateFlow<Map<String, String>> = _onPhone
    private val one = Mutex()

    private fun parse(name: String): Pair<String, String>? = name.removeSuffix(".png").takeIf { it != name }?.let { it.substringBeforeLast('_') to it.substringAfterLast('_') }

    private fun file(id: String, hash: String) = File(dir, "${id}_$hash.png")

    /** Shared icons are kept once for all gardens. */
    private fun id(garden: String, icon: Icon) = "${if (icon.own) garden else SHARED}_${icon.key}"

    /** What stands for an icon in texts, or null while it isn't on the phone. */
    fun letter(garden: String, icon: Icon, emoji: String): PictureLetter? = id(garden, icon).let { id -> _onPhone.value[id]?.let { PictureLetter.of(file(id, it), emoji) } }

    /** A species as it is shown: with its icon, if it has one. */
    fun shown(snapshot: Snapshot, species: Species): Species {
        val icon = snapshot.icons.byKey[species.iconKey] ?: return species
        return letter(snapshot.garden.id, icon, PictureLetter.spoken(species.emoji))?.let { species.copy(emoji = it.letter) } ?: species
    }

    /** Downloads the pictures that aren't here yet. What fails stays as it was, until the next time. */
    suspend fun fetch(garden: String, catalogue: IconCatalogue) = one.withLock {
        if (catalogue.version.isEmpty()) return@withLock
        withContext(Dispatchers.IO) {
            val few = Semaphore(4)
            coroutineScope {
                catalogue.icons.filter { SAFE.matches(it.key) && SAFE.matches(it.hash) && _onPhone.value[id(garden, it)] != it.hash }.map { icon ->
                    async {
                        few.withPermit {
                            val new = File(dir.apply { mkdirs() }, "${id(garden, icon)}.new")
                            runCatching { api.downloadIcon(garden, icon.key, new); put(garden, icon, new) }.onFailure { new.delete(); if (it is CancellationException) throw it }
                        }
                    }
                }.awaitAll()
            }
            // Of icons that are no more.
            val left = catalogue.icons.mapTo(HashSet()) { id(garden, it) }
            for ((id, hash) in _onPhone.value) if (id !in left && (id.startsWith("${garden}_") || id.startsWith("${SHARED}_"))) {
                _onPhone.update { it - id }
                file(id, hash).delete()
            }
        }
    }

    private fun put(garden: String, icon: Icon, new: File) {
        check(PictureLetter.read(new) != null) { "To nie jest obraz." }
        val id = id(garden, icon)
        val old = _onPhone.value[id]
        check(new.renameTo(file(id, icon.hash)))
        _onPhone.update { it + (id to icon.hash) }
        if (old != null && old != icon.hash) file(id, old).delete()
    }

    /** Keeps the picture of an icon just added. */
    suspend fun keep(garden: String, icon: Icon, picture: ByteArray) = withContext(Dispatchers.IO) {
        if (SAFE.matches(icon.key) && SAFE.matches(icon.hash)) runCatching { put(garden, icon, File(dir.apply { mkdirs() }, "added.new").apply { writeBytes(picture) }) }
        Unit
    }

    suspend fun forgetAll() = one.withLock {
        withContext(Dispatchers.IO) { dir.listFiles().orEmpty().forEach { it.delete() } }
        _onPhone.value = emptyMap()
    }

    private companion object {
        const val SHARED = "all"
        /** Names from the server become names of files. */
        val SAFE = Regex("[A-Za-z0-9.-]{1,120}")
    }
}

/** A file chosen on the phone to become an icon: the text of an SVG, or a PNG. */
class IconFile(val name: String?, val svg: String?, val png: ByteArray?) {
    fun fields() = if (svg != null) arrayOf<Pair<String, Any?>>("svg" to svg) else arrayOf("png" to Base64.encodeToString(png, Base64.NO_WRAP))

    companion object {
        private const val LIMIT = 1024 * 1024
        private const val SVG_LIMIT = 256 * 1024
        private val SIDES = 24..2048

        suspend fun read(context: Context, uri: Uri): IconFile = withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri).use { input ->
                checkNotNull(input) { "Nie udało się odczytać tego pliku." }
                val buffer = java.io.ByteArrayOutputStream()
                val part = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(part)
                    if (read < 0) break
                    buffer.write(part, 0, read)
                    check(buffer.size() <= LIMIT) { "Ten plik jest za duży. Ikona może mieć najwyżej 1 MB." }
                }
                buffer.toByteArray()
            }
            of(nameOf(context, uri), bytes)
        }

        fun of(name: String?, bytes: ByteArray): IconFile {
            if (bytes.size > 8 && bytes[0] == 0x89.toByte() && String(bytes, 1, 3, Charsets.ISO_8859_1) == "PNG") {
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
                check(size.outWidth in SIDES && size.outHeight in SIDES) { "Obraz PNG powinien mieć od 24 do 2048 pikseli szerokości i wysokości." }
                return IconFile(name, null, bytes)
            }
            val text = bytes.decodeToString()
            check("<svg" in text) { "To nie jest plik SVG ani PNG." }
            check(bytes.size <= SVG_LIMIT) { "Ten plik jest za duży. SVG może mieć najwyżej 256 kB." }
            return IconFile(name, text, null)
        }

        /** Without its extension. */
        private fun nameOf(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.substringBeforeLast('.')?.replace(Regex("[_-]+"), " ")?.trim()?.take(100)?.ifEmpty { null }?.replaceFirstChar(Char::uppercase)
    }
}
