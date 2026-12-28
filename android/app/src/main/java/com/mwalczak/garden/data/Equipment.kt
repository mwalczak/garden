package com.mwalczak.garden.data

import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class EquipmentCategory(val label: String, val icon: String) {
    @SerialName("hand_tool") HandTool("Narzędzia ręczne", "🔨"),
    @SerialName("machine") Machine("Maszyny", "🚜"),
    @SerialName("irrigation") Irrigation("Nawadnianie", "🚿"),
    @SerialName("battery") Battery("Akumulatory i ładowarki", "🔋"),
    @SerialName("accessory") Accessory("Akcesoria ogrodowe", "🧤"),
    @SerialName("other") Other("Inne", "🧰"),
}

@Serializable
enum class EquipmentStatus(val label: String) {
    @SerialName("working") Working("Sprawny"),
    @SerialName("to_repair") ToRepair("Do naprawy"),
    @SerialName("lent") Lent("Wypożyczony"),
    /** Not used any more, kept for its history. */
    @SerialName("retired") Retired("Wycofany"),
}

@Serializable
enum class EntryKind(val label: String, val icon: String) {
    @SerialName("use") Use("Użytkowanie", "▶️"),
    @SerialName("maintenance") Maintenance("Konserwacja", "🛢️"),
    @SerialName("repair") Repair("Naprawa", "🔧"),
}

@Serializable
enum class DocumentKind(val label: String) {
    @SerialName("receipt") Receipt("Paragon"),
    @SerialName("invoice") Invoice("Faktura"),
    @SerialName("manual") Manual("Instrukcja"),
    @SerialName("other") Other("Inny"),
}

/** What the API calls a choice. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
inline fun <reified T : Enum<T>> T.id(): String = kotlinx.serialization.serializer<T>().descriptor.getElementName(ordinal)

/** A tool or a machine. */
@Serializable
data class Equipment(
    val id: String,
    val name: String,
    val category: EquipmentCategory = EquipmentCategory.Other,
    val status: EquipmentStatus = EquipmentStatus.Working,
    val manufacturer: String? = null,
    val model: String? = null,
    val boughtOn: Day? = null,
    val price: Double? = null,
    /** The last day of the warranty. */
    val warrantyUntil: Day? = null,
    val keptIn: String? = null,
    val notes: String? = null,
    /** The latest first. Work done with it is in the tasks. */
    val entries: List<Entry> = emptyList(),
    val documents: List<Document> = emptyList(),
    val photos: List<Photo> = emptyList(),
    /** Photos of the garden that show it too; they stay in the gallery. */
    val galleryPhotoIds: List<String> = emptyList(),
) {
    /** Something written down in its history. */
    @Serializable
    data class Entry(val id: String, val kind: EntryKind, val doneOn: Day, val description: String, val cost: Double? = null)

    /** A receipt or another paper; without `pdf` it is a picture. */
    @Serializable
    data class Document(val id: String, val kind: DocumentKind, val name: String, val pdf: Boolean)

    val title get() = "${category.icon} $name"
    /** What it is searched by. */
    val words get() = listOfNotNull(name, manufacturer, model, keptIn, notes).joinToString(" ")
    val make get() = listOfNotNull(manufacturer, model).joinToString(" ").ifEmpty { null }

    /** The end of the warranty is near, so faults are to be reported. */
    fun warrantyEnds(today: LocalDate) = status != EquipmentStatus.Retired && warrantyUntil != null && warrantyUntil in today..today.plusDays(30)
}

/** Something in the history of a tool: written down there, or work done with it. */
sealed interface EquipmentRecord {
    val day: LocalDate
    val cost: Double?

    data class Written(val entry: Equipment.Entry) : EquipmentRecord {
        override val day get() = entry.doneOn
        override val cost get() = entry.cost
    }
    data class Work(val task: Task) : EquipmentRecord {
        override val day get() = task.doneOn!!
        override val cost get() = task.cost
    }
}

fun Snapshot.equipmentOf(task: Task): Equipment? = task.equipmentId?.let { id -> equipment.firstOrNull { it.id == id } }

/** Its own photos and those of the gallery that show it, the oldest first. */
fun List<ShownPhoto>.of(one: Equipment): List<ShownPhoto> = filter { it.photo.equipmentId == one.id || it.photo.id in one.galleryPhotoIds }

/** The latest first. */
fun Snapshot.historyOf(one: Equipment): List<EquipmentRecord> =
    (one.entries.map { EquipmentRecord.Written(it) } + tasks.filter { it.equipmentId == one.id && it.doneOn != null }.map { EquipmentRecord.Work(it) }).sortedByDescending { it.day }

/** Those that fit, in the order of their names; the retired ones last. */
fun Snapshot.equipmentLike(search: String, category: EquipmentCategory?, status: EquipmentStatus?): List<Equipment> = equipment.filter {
    (category == null || it.category == category) && (status == null || it.status == status) &&
        matches(it.words, search.trim())
}.sortedWith(compareBy<Equipment> { it.status == EquipmentStatus.Retired }.thenComparing({ it.name }, java.text.Collator.getInstance(POLISH)))

/** E.g. "1299,50 zł" or "40 zł". */
fun money(amount: Double): String =
    amount.toBigDecimal().setScale(2, RoundingMode.HALF_UP).toPlainString().removeSuffix(".00").replace('.', ',') + " zł"
