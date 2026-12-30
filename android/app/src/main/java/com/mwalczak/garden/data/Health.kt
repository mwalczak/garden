package com.mwalczak.garden.data

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Pests and diseases of plants, and what was done about them.

@Serializable
enum class ProblemKind(val label: String, val icon: String) {
    @SerialName("pest") Pest("Szkodnik", "🐛"),
    @SerialName("disease") Disease("Choroba", "🍂"),
    @SerialName("other") Other("Inny problem", "❔"),
}

@Serializable
enum class Diagnosis(val label: String) {
    @SerialName("undetermined") Undetermined("Nieustalone"),
    @SerialName("suspected") Suspected("Podejrzenie"),
    @SerialName("confirmed") Confirmed("Potwierdzone"),
}

@Serializable
enum class Severity(val label: String) {
    @SerialName("mild") Mild("Słabe"),
    @SerialName("moderate") Moderate("Średnie"),
    @SerialName("severe") Severe("Silne"),
}

/** The last two are for a preventive check, the others for one of an occurrence. */
@Serializable
enum class CheckResult(val label: String, val id: String, val preventive: Boolean = false) {
    @SerialName("improved") Improved("Poprawa", "improved"),
    @SerialName("unchanged") Unchanged("Bez zmian", "unchanged"),
    @SerialName("worse") Worse("Pogorszenie", "worse"),
    @SerialName("resolved") Resolved("Problem ustąpił", "resolved"),
    @SerialName("no_symptoms") NoSymptoms("Bez objawów", "no_symptoms", true),
    @SerialName("symptoms") Symptoms("Są objawy", "symptoms", true),
}

/** How a problem stands now; the user says so, or the result of the last check does. */
@Serializable
enum class OccurrenceStatus(val label: String) {
    @SerialName("active") Active("Aktywny"),
    @SerialName("watched") Watched("Obserwacja"),
    @SerialName("resolved") Resolved("Rozwiązany"),
}

@Serializable
enum class TreatmentEffect(val label: String, val id: String) {
    @SerialName("helped") Helped("Pomogło", "helped"),
    @SerialName("partly") Partly("Pomogło częściowo", "partly"),
    @SerialName("no_effect") NoEffect("Bez efektu", "no_effect"),
}

/** `label` names one product, `many` those of the category. */
@Serializable
enum class ProductCategory(val label: String, val many: String, val icon: String) {
    @SerialName("fertilizer") Fertilizer("Nawóz", "Nawozy", "🧪"),
    @SerialName("protection") Protection("Środek ochrony roślin", "Środki ochrony roślin", "🧴"),
    @SerialName("other") Other("Inny", "Pozostałe", "📦"),
}

/** So many days before its expiry a product is pointed out. */
const val EXPIRES_SOON = 30L

/** Something for plants that the user has, or had: bought, or made at home by a recipe. */
@Serializable
data class Product(
    val id: String,
    val name: String,
    val activeSubstance: String? = null,
    val purpose: String? = null,
    /** How much is left, in `unit`. */
    val amount: Double? = null,
    val unit: String? = null,
    val expiresOn: Day? = null,
    val usedUpOn: Day? = null,
    val notes: String? = null,
    val category: ProductCategory = ProductCategory.Protection,
    val openedOn: Day? = null,
    /** Made by the user: it has a recipe, kept also when there is none of it left. */
    val homemade: Boolean = false,
    val ingredients: String? = null,
    val recipe: String? = null,
    val preparationTime: String? = null,
    /** When it was made, the latest last. */
    val batches: List<Batch> = emptyList(),
) {
    @Serializable
    data class Batch(val id: String, val madeOn: Day, val amount: Double? = null, val unit: String? = null, val notes: String? = null)

    /** What it is searched by. */
    val words get() = listOfNotNull(name, category.label, activeSubstance, purpose, ingredients, recipe, notes).joinToString(" ")

    fun expired(today: LocalDate) = expiresOn != null && expiresOn < today
    fun available(today: LocalDate) = usedUpOn == null && !expired(today)

    /** Still there, but good for no longer than a month. */
    fun expiresSoon(today: LocalDate) = usedUpOn == null && expiresOn != null && expiresOn in today..today.plusDays(EXPIRES_SOON)
}

/** A pest or a disease in the garden's own list. */
@Serializable
data class Problem(val id: String, val name: String, val kind: ProblemKind = ProblemKind.Other, val notes: String? = null)

/** Something really done about an occurrence, or a product used without any: on a plant, a species, a section or the whole garden. */
@Serializable
data class Treatment(
    val id: String,
    val occurrenceId: String? = null,
    val doneOn: Day,
    val method: String? = null,
    val productId: String? = null,
    val dose: String? = null,
    val notes: String? = null,
    val effect: TreatmentEffect? = null,
    /** These three are only without an occurrence. */
    val speciesId: String = "",
    val plantId: String? = null,
    val sectionId: String? = null,
)

/** A look at a plant. Without an occurrence, a preventive one for a problem of past seasons. */
@Serializable
data class PlantCheck(
    val id: String,
    val occurrenceId: String? = null,
    val speciesId: String? = null,
    val plantId: String? = null,
    val problemId: String? = null,
    val checkedOn: Day,
    val result: CheckResult,
    val severity: Severity? = null,
    val notes: String? = null,
)

/**
 * A problem seen on one plant, or in a whole section, without a species then. `plantId` is null once the plant is off the plan.
 * When the day it was noticed isn't known, `noticedYear` and `noticedMonth` say as much as is.
 */
@Serializable
data class Occurrence(
    val id: String,
    val speciesId: String = "",
    val plantId: String? = null,
    val problemId: String? = null,
    val diagnosis: Diagnosis,
    val noticedOn: Day? = null,
    val symptoms: String? = null,
    val severity: Severity? = null,
    val resolvedOn: Day? = null,
    val treatments: List<Treatment> = emptyList(),
    val checks: List<PlantCheck> = emptyList(),
    val sectionId: String? = null,
    val noticedYear: Int? = null,
    val noticedMonth: Int? = null,
    val status: OccurrenceStatus = OccurrenceStatus.Active,
) {
    val subject get() = Subject(speciesId, plantId)

    /** As much as is known, to sort by: "2026-05-10", "2026-05", "2026" or nothing. */
    val noticedOrder get() = noticedOn?.toString() ?: noticedYear?.let { y -> "$y" + noticedMonth?.let { "-%02d".format(it) }.orEmpty() }.orEmpty()

    /** E.g. "12 maja 2025", "maj 2025", "2025" or "data nieznana". */
    fun noticed(relative: Boolean = false): String = when {
        noticedOn != null -> if (relative) noticedOn.relative() else noticedOn.short()
        noticedYear != null -> listOfNotNull(noticedMonth?.let { MONTHS[it - 1] }, "$noticedYear").joinToString(" ")
        else -> "data nieznana"
    }
}

/** A proposal to look at a plant before a problem of past seasons is back. */
@Serializable
data class Forecast(
    val plantId: String,
    val problemId: String,
    val season: Int,
    val expectedOn: Day,
    val checkOn: Day,
    val basedOn: List<Past> = emptyList(),
) {
    @Serializable
    data class Past(val occurrenceId: String, val noticedOn: Day)
}

@Serializable
data class Health(
    val products: List<Product> = emptyList(),
    val problems: List<Problem> = emptyList(),
    val occurrences: List<Occurrence> = emptyList(),
    val preventiveChecks: List<PlantCheck> = emptyList(),
    /** Products used without any problem, such as a fertilizer. */
    val uses: List<Treatment> = emptyList(),
    val forecasts: List<Forecast> = emptyList(),
    /** Those of plants are also among the garden's photos; labels of products are only here. */
    val photos: List<Photo> = emptyList(),
) {
    fun problem(id: String?) = problems.firstOrNull { it.id == id }
    fun product(id: String?) = products.firstOrNull { it.id == id }
    fun occurrence(id: String?) = occurrences.firstOrNull { it.id == id }
    fun problemName(id: String?) = problem(id)?.name ?: UNKNOWN_PROBLEM
    fun problemIcon(id: String?) = (problem(id)?.kind ?: ProblemKind.Other).icon
    fun nameOf(treatment: Treatment) = product(treatment.productId)?.name ?: treatment.method.orEmpty()
    /** Each use of a product, the latest first, also against a problem. */
    fun usesOf(product: String): List<Treatment> = (occurrences.flatMap { it.treatments } + uses).filter { it.productId == product }.sortedByDescending { it.doneOn }
    /** A problem that is in the history can't be deleted. */
    fun inHistory(problem: String) = occurrences.any { it.problemId == problem } || preventiveChecks.any { it.problemId == problem }
}

const val UNKNOWN_PROBLEM = "Nieustalony problem"
const val CHECK_ICON = "🔎"
const val TREATMENT_ICON = "🧴"

/** A reminder to look at a plant, about an occurrence or a problem of past seasons. */
val Task.isCheck get() = occurrenceId != null || problemId != null
val Task.icon get() = if (isCheck) CHECK_ICON else kind.icon

fun Snapshot.problemOf(task: Task) = health.problemName(task.problemId ?: health.occurrence(task.occurrenceId)?.problemId)

/** What else a photo is of, besides a plant: at most one of these. */
@Serializable
data class About(val occurrenceId: String? = null, val checkId: String? = null, val productId: String? = null, val taskId: String? = null, val eventId: String? = null, val equipmentId: String? = null, val seedId: String? = null, val expenseId: String? = null, val harvestId: String? = null) {
    /** The photo shows nothing of the garden then. */
    val ofThing get() = productId != null || equipmentId != null || seedId != null || expenseId != null
}

/** Where a problem was: a plant, or a section. */
fun Snapshot.placeOf(o: Occurrence): String =
    if (o.speciesId.isNotEmpty()) plantName(o.subject) else garden.sections.firstOrNull { it.id == o.sectionId }?.title ?: "Usunięta strefa"

/** Where a product was used, also against a problem. */
fun Snapshot.placeOf(t: Treatment): String =
    health.occurrence(t.occurrenceId)?.let(::placeOf)
        ?: garden.sections.firstOrNull { it.id == t.sectionId }?.title ?: nameOf(Subject(t.speciesId, t.plantId)) ?: "Cały ogród"

/** A plant, a species, or nothing for the garden in general. */
fun Snapshot.nameOf(subject: Subject): String? =
    if (subject.plantId != null) plantName(subject) else species[subject.speciesId]?.let { "${it.emoji} ${it.name}" }

/** Tells a plant from others of its species by where it stands, in the same words as the web app. */
fun Snapshot.plantName(subject: Subject): String {
    val species = species[subject.speciesId]
    val plant = plants[subject.plantId] ?: return "${species?.let { "${it.emoji} ${it.name}" } ?: "Roślina"}, już nie na planie"
    val name = labelOf(plant)
    if (plant.toIdentify && plant.temporaryName != null && plant.archivedAt == null) return name
    val archived = plant.archivedAt != null
    val same = (if (archived) garden.archivedPlants else garden.plants).filter { it.speciesId == plant.speciesId }
    val place = area(plant.areaId)?.name.orEmpty()
    fun metres(n: Double) = "%.1f".format(POLISH, n).removeSuffix(",0")
    return when {
        same.size == 1 -> name
        same.count { it.areaId == plant.areaId } == 1 -> "$name, $place"
        else -> "$name, $place (${metres(plant.x)} m od lewej, ${metres(plant.y)} m od góry)"
    } + if (archived) ", w archiwum" else ""
}

@Serializable
data class HistoryFilter(
    val subject: Subject? = null, val problemId: String? = null, val productId: String? = null, val year: Int? = null,
    val sectionId: String? = null, val status: OccurrenceStatus? = null, /** Used by the list itself, as it needs the names. */ val search: String = "",
    /** Only where something was done. */ val treated: Boolean = false,
)

/** Something in the history of plants' health. */
sealed interface HealthRecord {
    /** The year, null when it isn't known. */
    val year: Int?
    /** The day, or as much of it as is known, to sort by. */
    val order: String
    val id: String

    data class Seen(val occurrence: Occurrence) : HealthRecord {
        override val year get() = occurrence.noticedOn?.year ?: occurrence.noticedYear
        override val order get() = occurrence.noticedOrder
        override val id get() = occurrence.id
    }
    data class Prevention(val check: PlantCheck) : HealthRecord {
        override val year get() = check.checkedOn.year
        override val order get() = "${check.checkedOn}"
        override val id get() = check.id
    }
    /** A product used without any problem. */
    data class Used(val treatment: Treatment) : HealthRecord {
        override val year get() = treatment.doneOn.year
        override val order get() = "${treatment.doneOn}"
        override val id get() = treatment.id
    }
}

/** Occurrences, and preventive checks and products used without a problem between them, newest first. */
fun Health.history(filter: HistoryFilter): List<HealthRecord> {
    fun fits(species: String?, plant: String?, section: String?, problem: String?, year: Int?) =
        (filter.subject == null || if (filter.subject.plantId != null) plant == filter.subject.plantId else species == filter.subject.speciesId) &&
            (filter.problemId == null || problem == filter.problemId) && (filter.year == null || year == filter.year) &&
            (filter.sectionId == null || section == filter.sectionId)
    val seen = occurrences.filter { o ->
        fits(o.speciesId, o.plantId, o.sectionId, o.problemId, o.noticedOn?.year ?: o.noticedYear) &&
            (filter.productId == null || o.treatments.any { it.productId == filter.productId }) && (filter.status == null || o.status == filter.status) && (!filter.treated || o.treatments.isNotEmpty())
    }.map { HealthRecord.Seen(it) }
    // Only problems have a status.
    val prevention = if (filter.productId != null || filter.status != null || filter.treated) emptyList() else {
        preventiveChecks.filter { fits(it.speciesId, it.plantId, null, it.problemId, it.checkedOn.year) }.map { HealthRecord.Prevention(it) }
    }
    val used = if (filter.status != null) emptyList() else uses.filter {
        fits(it.speciesId, it.plantId, it.sectionId, null, it.doneOn.year) && (filter.productId == null || it.productId == filter.productId)
    }.map { HealthRecord.Used(it) }
    return (seen + prevention + used).sortedByDescending { it.order }
}

/** What the records are searched by. */
fun Snapshot.words(record: HealthRecord): String = when (record) {
    is HealthRecord.Seen -> record.occurrence.let { o ->
        listOfNotNull(health.problemName(o.problemId), placeOf(o), o.symptoms) + o.treatments.flatMap { words(it) } + o.checks.mapNotNull { it.notes }
    }
    is HealthRecord.Prevention -> listOfNotNull(health.problemName(record.check.problemId), plantName(Subject(record.check.speciesId.orEmpty(), record.check.plantId)), record.check.notes)
    is HealthRecord.Used -> words(record.treatment) + placeOf(record.treatment)
}.joinToString(" ")

private fun Snapshot.words(treatment: Treatment) = listOfNotNull(health.products.firstOrNull { it.id == treatment.productId }?.name, treatment.method, treatment.notes)

/** How it went so far, e.g. "2 zabiegi, poprawa". */
fun Occurrence.summary(): String = listOfNotNull(
    if (treatments.isEmpty()) "bez zabiegów" else count(treatments.size, "zabieg", "zabiegi", "zabiegów"),
    checks.lastOrNull()?.result?.label?.lowercase(POLISH),
).joinToString()

sealed interface Step {
    val day: LocalDate

    data class Done(val treatment: Treatment) : Step {
        override val day get() = treatment.doneOn
    }
    data class Checked(val check: PlantCheck) : Step {
        override val day get() = check.checkedOn
    }
}

/** Treatments and checks in the order they were done. */
fun Occurrence.steps(): List<Step> = (treatments.map { Step.Done(it) } + checks.map { Step.Checked(it) }).sortedBy { it.day }

/** Photos that show how a plant grew; symptoms would break the series. */
val Photo.ofPlant get() = speciesId.isNotEmpty() && occurrenceId == null && checkId == null

/** The photos of a plant as it grew, or of something else; an occurrence has those of its checks too. */
fun List<ShownPhoto>.of(subject: Subject, about: About?): List<ShownPhoto> = filter { (photo) ->
    when {
        about == null -> photo.ofPlant && photo.isOf(subject)
        about.occurrenceId != null -> photo.occurrenceId == about.occurrenceId
        about.checkId != null -> photo.checkId == about.checkId
        about.taskId != null -> photo.taskId == about.taskId
        about.eventId != null -> photo.eventId == about.eventId
        about.equipmentId != null -> photo.equipmentId == about.equipmentId
        about.seedId != null -> photo.seedId == about.seedId
        about.expenseId != null -> photo.expenseId == about.expenseId
        about.harvestId != null -> photo.harvestId == about.harvestId
        else -> photo.productId == about.productId
    }
}

/** E.g. "0,5 l". */
fun quantity(amount: Double?, unit: String?): String? = amount?.let { "${it.plain()} ${unit.orEmpty()}".trim() }

/** How much of a product there is, e.g. "0,5 l". */
fun Product.quantity(): String? = quantity(amount, unit)

/** As the user writes it, e.g. "0,5". */
fun Double.plain(): String = toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')

/** The start of the notes of photos of a label tells its sides apart. */
const val LABEL_FRONT = "Przód etykiety"
const val LABEL_BACK = "Tył etykiety"

/** The photo that stands for a product on the list: the front of its label, or else its first one. */
fun List<ShownPhoto>.coverOf(product: Product): ShownPhoto? {
    val own = filter { it.photo.productId == product.id }
    return own.lastOrNull { it.photo.notes.orEmpty().startsWith(LABEL_FRONT) } ?: own.firstOrNull()
}

/** The last photo of a problem from before a treatment (or its day) and the last one after it, from before the next treatment if there is any. */
fun Occurrence.beforeAndAfter(treatment: Treatment, photos: List<ShownPhoto>): Pair<ShownPhoto, ShownPhoto>? {
    val before = photos.lastOrNull { it.photo.takenOn <= treatment.doneOn } ?: return null
    val later = photos.filter { it.photo.takenOn > treatment.doneOn }
    val next = treatments.map { it.doneOn }.filter { it > treatment.doneOn }.minOrNull()
    val after = later.lastOrNull { next == null || it.photo.takenOn <= next } ?: later.firstOrNull() ?: return null
    return before to after
}
