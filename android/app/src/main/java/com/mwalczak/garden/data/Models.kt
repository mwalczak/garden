package com.mwalczak.garden.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** The API's format, also used for files on the phone. */
@OptIn(ExperimentalSerializationApi::class)
val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    namingStrategy = JsonNamingStrategy.SnakeCase
}

/** The day, on this phone's clock, of a moment such as "2026-12-26T10:00:00.123Z". */
object MomentAsDay : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("MomentAsDay", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toString())
    override fun deserialize(decoder: Decoder): LocalDate = Instant.parse(decoder.decodeString()).atZone(ZoneId.systemDefault()).toLocalDate()
}

object DayAsText : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("Day", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}
typealias Day = @Serializable(DayAsText::class) LocalDate

@Serializable
enum class Zone(val label: String, val color: Long) {
    @SerialName("grass") Grass("Trawnik", 0xFFA9C97A),
    @SerialName("flowerbed") Flowerbed("Rabata", 0xFFA9805F),
    @SerialName("foil") Foil("Folia", 0xFF5D605C),
    @SerialName("greenhouse") Greenhouse("Szklarnia", 0xFFA8D3E2),
    @SerialName("gravel") Gravel("Żwir", 0xFFCBC7BC),
    @SerialName("path") Path("Ścieżka", 0xFFD3B795),
    @SerialName("patio") Patio("Taras", 0xFFE4D8C6),
    @SerialName("water") Water("Woda", 0xFF69B3D6),
    @SerialName("shed") Shed("Szopa", 0xFF7B8B93),
    @SerialName("house") House("Dom", 0xFFB98270),
    @SerialName("stairs") Stairs("Schody", 0xFFDEDBD3),
    @SerialName("street") Street("Ulica", 0xFF97A0A5),
    @SerialName("neighbor") Neighbor("Sąsiad", 0xFFECCF9C),
    @SerialName("disabled") Disabled("Wyłączone", 0xFFEAE7DF),
}

@Serializable
enum class PlantKind(val label: String, val color: Long) {
    @SerialName("flower") Flower("Kwiat", 0xFFD4568A),
    @SerialName("tree") Tree("Drzewo", 0xFF2F7D43),
    @SerialName("shrub") Shrub("Krzew", 0xFF6D9A2F),
    @SerialName("vegetable") Vegetable("Warzywo", 0xFFE07B28),
    @SerialName("fruit") Fruit("Owoc", 0xFFB8394A),
    @SerialName("herb") Herb("Zioło", 0xFF7A5BB0),
    @SerialName("grass") Grass("Trawa", 0xFFB59A2C),
    @SerialName("fungus") Fungus("Grzyby", 0xFFA0522D),
    @SerialName("structure") Structure("Obiekt", 0xFF6F6A60),
}

@Serializable
enum class TaskKind(val label: String, val icon: String) {
    @SerialName("watering") Watering("Podlewanie", "💧"),
    @SerialName("fertilizing") Fertilizing("Nawożenie", "🧪"),
    @SerialName("pruning") Pruning("Przycinanie", "✂️"),
    @SerialName("weeding") Weeding("Pielenie", "🌿"),
    @SerialName("spraying") Spraying("Oprysk", "🧴"),
    @SerialName("sowing") Sowing("Siew", "🌰"),
    @SerialName("planting") Planting("Sadzenie", "🌱"),
    @SerialName("harvesting") Harvesting("Zbiór", "🧺"),
    @SerialName("protecting") Protecting("Osłona na zimę", "❄️"),
    @SerialName("other") Other("Inne", "🔧"),
}

@Serializable
data class User(val id: String, val email: String, val name: String? = null)

@Serializable
data class GardenSummary(
    val id: String,
    val name: String,
    val role: String,
    val ownerName: String? = null,
    val areas: Int = 0,
    val plants: Int = 0,
)

@Serializable
data class Cell(val row: Int, val col: Int, val zone: Zone)

/** A rectangle of ground, in metres. */
@Serializable
data class Area(val id: String, val name: String, val width: Int, val height: Int, val zones: List<Cell> = emptyList())

@Serializable
data class Species(
    val id: String,
    val name: String,
    val emoji: String,
    val kind: PlantKind,
    val notes: String? = null,
    /** The icon it has in place of the emoji, whatever it is called itself; see `withIcons`. */
    val iconKey: String? = null,
    /** Since when it is in the archive; null for one in use. */
    @Serializable(MomentAsDay::class) val archivedAt: LocalDate? = null,
    /** The sections it was put in, besides those its plants stand in. */
    val sectionIds: List<String> = emptyList(),
    /** How many plants of it grow in a section, where the user said so. Those on the plan are marks, of which one may stand for many. */
    val plantCounts: List<PlantCount> = emptyList(),
) {
    fun plantsIn(section: GardenSection): Int? = plantCounts.firstOrNull { it.sectionId == section.id }?.count
}

@Serializable
data class PlantCount(val sectionId: String, val count: Int)

/** A circle of diameter `spread` centred at (`x`, `y`), in metres from the area's top left corner. */
@Serializable
data class Plant(
    val id: String,
    val areaId: String,
    val speciesId: String,
    val x: Double,
    val y: Double,
    val spread: Double,
    val plantedOn: Day? = null,
    val notes: String? = null,
    /** Since when it is in the archive; null for one on the plan. */
    @Serializable(MomentAsDay::class) val archivedAt: LocalDate? = null,
    /** Nobody has recognised it yet: its species is a guess, or `UNKNOWN_SPECIES`. */
    val toIdentify: Boolean = false,
    /** What it is called until then; kept afterwards. */
    val temporaryName: String? = null,
    /** Given when it is first marked to be identified; it never changes, and no other plant of the garden gets it. */
    val identifyNumber: Int? = null,
    /** That of this plant alone, e.g. "Szampion". */
    val variety: String? = null,
    /** How many plants the mark stands for; null when nobody said. It has nothing to do with the number given for a section. */
    val plantCount: Int? = null,
)

/** The species the API gives plants that nobody has recognised. */
const val UNKNOWN_SPECIES = "Nieznana roślina"

/** The moon's main phases; each begins a gardening quarter. */
@Serializable
enum class MoonPhase(val label: String, val icon: String) {
    @SerialName("new_moon") NewMoon("Nów", "🌑"),
    @SerialName("first_quarter") FirstQuarter("Pierwsza kwadra", "🌓"),
    @SerialName("full_moon") FullMoon("Pełnia", "🌕"),
    @SerialName("last_quarter") LastQuarter("Ostatnia kwadra", "🌗"),
}

/** What tradition advises in the quarters of the moon, from the new moon on, and on the days of rest. */
@Serializable
data class MoonAdvice(val quarters: List<Quarter> = emptyList(), val restDay: String = "Dzień odpoczynku") {
    @Serializable
    data class Quarter(val icon: String, val name: String, val period: String, val advice: String)
}

/** What the server advises for planning crops, and words for tastes. */
@Serializable
data class GrowingHints(val stages: Stages = Stages(), val tastes: List<Tastes> = emptyList()) {
    @Serializable
    data class Stages(val before: String = "", val main: String = "", val after: String = "")

    /** For species whose names begin with one of `names`, or of one of the `kinds`; for all without both. */
    @Serializable
    data class Tastes(val names: List<String> = emptyList(), val kinds: List<PlantKind> = emptyList(), val words: List<String> = emptyList())

    fun of(stage: Stage) = when (stage) { Stage.Before -> stages.before; Stage.Main -> stages.main; Stage.After -> stages.after }.ifEmpty { null }

    /** The first that fit. */
    fun tastesOf(species: Species?): List<String> = tastes.firstOrNull { one ->
        one.names.isEmpty() && one.kinds.isEmpty() || species != null && (species.kind in one.kinds || one.names.any { plain(species.name).startsWith(plain(it)) })
    }?.words.orEmpty()
}

/** Where the garden is, for sunrise and the like. */
@Serializable
data class Location(val place: String, val latitude: Double, val longitude: Double, val timeZone: String)

/** A town or village found by its name. */
@Serializable
data class Place(
    val name: String,
    val region: String? = null,
    val country: String? = null,
    val latitude: Double,
    val longitude: Double,
    val timeZone: String,
) {
    val location get() = Location(name, latitude, longitude, timeZone)

    /** Positions of gardens are rounded. */
    fun isAt(location: Location) = name == location.place && abs(latitude - location.latitude) < 0.02 && abs(longitude - location.longitude) < 0.02
}

@Serializable
data class Garden(
    val id: String,
    val name: String,
    val role: String,
    val areas: List<Area> = emptyList(),
    /** By number. */
    val sections: List<GardenSection> = emptyList(),
    /** Also those in the archive. */
    val species: List<Species> = emptyList(),
    /** Those on the plan. */
    val plants: List<Plant> = emptyList(),
    val archivedPlants: List<Plant> = emptyList(),
    val location: Location? = null,
    /** The phases on whose days the garden rests. */
    val restPhases: List<MoonPhase> = listOf(MoonPhase.NewMoon, MoonPhase.FullMoon),
    /** This and the rest is missing in what an older version of the app saved. */
    val moonAdvice: MoonAdvice = MoonAdvice(),
    val growingHints: GrowingHints = GrowingHints(),
    /** From January. */
    val yearlyDates: List<YearlyDate> = emptyList(),
    /** In how many years before a crop the same species in the bed is pointed out; 0 for never. */
    val cropRestYears: Int = 3,
)

@Serializable
data class Task(
    val id: String,
    val kind: TaskKind,
    val notes: String? = null,
    val areaId: String? = null,
    val speciesId: String? = null,
    val plantId: String? = null,
    val dueOn: Day,
    val doneOn: Day? = null,
    val repeatDays: Int? = null,
    /** Reminds to check how this occurrence of a pest or disease is going. */
    val occurrenceId: String? = null,
    /** Reminds to see whether this pest or disease of past seasons is back. */
    val problemId: String? = null,
    /** The tool it is done with, or the one to be serviced. */
    val equipmentId: String? = null,
    val cost: Double? = null,
    /** Work in a whole section. */
    val sectionId: String? = null,
    /** The product it needs. */
    val productId: String? = null,
)

@Serializable
data class Photo(
    val id: String,
    /** Empty for one of the garden in general, and for the label of a product or a tool. */
    val speciesId: String = "",
    val plantId: String? = null,
    val takenOn: Day,
    val notes: String? = null,
    val width: Int = 3,
    val height: Int = 4,
    val occurrenceId: String? = null,
    val checkId: String? = null,
    val productId: String? = null,
    val taskId: String? = null,
    val eventId: String? = null,
    /** Where in the garden it was taken; null for the whole garden. */
    val sectionId: String? = null,
    val equipmentId: String? = null,
    /** Of a packet of seeds, one of its sides. */
    val seedId: String? = null,
    /** Of a receipt. */
    val expenseId: String? = null,
    /** Of what was picked; it still shows the garden. */
    val harvestId: String? = null,
    /** Someone left it without a section or a plant on purpose. */
    val general: Boolean = false,
) {
    /** It shows a product's label, a tool, seeds or a receipt, and so not the garden. */
    val ofThing get() = productId != null || equipmentId != null || seedId != null || expenseId != null
}

/** Something to remember on a day, with photos: those with its `eventId`. It is never something to do. */
@Serializable
data class GardenEvent(
    val id: String,
    val name: String,
    val day: Day,
    val notes: String? = null,
    val speciesId: String? = null,
    val plantId: String? = null,
    /** The first of its kind in its season, compared with those of the same name in other years. */
    val firstSign: Boolean = false,
) {
    val icon get() = if (firstSign) SIGN_ICON else EVENT_ICON

    /** What it is about; without a species, the garden in general. */
    val subject get() = Subject(speciesId.orEmpty(), plantId)

    fun about(subject: Subject) = copy(speciesId = subject.speciesId.ifEmpty { null }, plantId = subject.plantId)
}

/** Short hints on what to do in a month (1 to 12). They have no day, so they are never overdue. */
@Serializable
data class MonthWorks(val month: Int, val entries: List<MonthWork> = emptyList())

/** For the years from the first to the last one, but for those skipped; without the last one it comes back every year. It is ticked off in each anew. */
@Serializable
data class MonthWork(val id: String, val work: String, val fromYear: Int, val untilYear: Int? = null, val skipped: List<Int> = emptyList(), val done: List<Int> = emptyList()) {
    /** Only of one year. */
    val once get() = untilYear == fromYear
    fun isFor(year: Int) = year >= fromYear && year <= (untilYear ?: year) && year !in skipped
}

/** Which years to delete a month's work from. */
enum class DeletedYears { One, Following, All }

@Serializable
enum class ShoppingKind(val label: String, val many: String, val icon: String) {
    @SerialName("plant") Plant("Roślina", "Rośliny", "🌱"),
    @SerialName("product") Product("Środek", "Środki", "🧴"),
    @SerialName("accessory") Accessory("Akcesorium", "Akcesoria", "🧰"),
}

/** Something to buy for the garden, or bought already. */
@Serializable
data class ShoppingItem(
    val id: String,
    val name: String,
    val kind: ShoppingKind,
    val amount: Double? = null,
    val unit: String? = null,
    val notes: String? = null,
    /** Null while it is still to buy. */
    val boughtOn: Day? = null,
)

/** Everything about a garden the app shows; kept on the phone, so it can be read without a signal. */
@Serializable
data class Snapshot(
    val garden: Garden,
    val tasks: List<Task>,
    val photos: List<Photo>,
    /** Missing in what an older version of the app saved. */
    val health: Health = Health(),
    val sightings: List<Sighting> = emptyList(),
    val months: List<MonthWorks> = emptyList(),
    val events: List<GardenEvent> = emptyList(),
    val seasonNotes: List<SeasonNote> = emptyList(),
    val beds: List<Bed> = emptyList(),
    val shopping: List<ShoppingItem> = emptyList(),
    val equipment: List<Equipment> = emptyList(),
    val utilities: Utilities = Utilities(),
    /** Of the user, not of the garden. */
    val favourites: List<Marked> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val icons: IconCatalogue = IconCatalogue(),
    val seeds: List<SeedPacket> = emptyList(),
    val harvests: List<Harvest> = emptyList(),
    val purchases: List<Purchase> = emptyList(),
    /** Work that only says what the calendar reminds of by itself; see `withoutReminders`. */
    @kotlinx.serialization.Transient
    val reminders: List<Task> = emptyList(),
    /** Tasks that say what happens in the sky, such as an eclipse; see `withoutSky`. */
    @kotlinx.serialization.Transient
    val sky: List<Task> = emptyList(),
) {
    @kotlinx.serialization.Transient
    val stars: Set<Marked> = favourites.toHashSet()

    @kotlinx.serialization.Transient
    val tagged: Map<Marked, List<Tag>> = tags.flatMap { tag -> tag.on.map { it to tag } }.groupBy({ it.first }, { it.second })

    @kotlinx.serialization.Transient
    val species: Map<String, Species> = garden.species.associateBy { it.id }

    /** On the plan and in the archive. */
    @kotlinx.serialization.Transient
    val plants: Map<String, Plant> = (garden.plants + garden.archivedPlants).associateBy { it.id }

    fun worksOf(month: YearMonth): List<MonthWork> = months.firstOrNull { it.month == month.monthValue }?.entries.orEmpty().filter { it.isFor(month.year) }

    /** Also with the new events of photos that are still waiting on the phone. */
    fun with(pending: List<PendingPhoto>): Snapshot {
        val known = events.mapTo(HashSet()) { it.id }
        val new = pending.filter { it.gardenId == garden.id }.mapNotNull { it.event }.filter { known.add(it.id) }
        return if (new.isEmpty()) this else copy(events = events + new)
    }

    fun area(id: String?): Area? = garden.areas.firstOrNull { it.id == id }
}
