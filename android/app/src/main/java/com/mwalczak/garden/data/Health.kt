package com.mwalczak.garden.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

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

/** A plant protection product the user has, or had. */
@Serializable
data class Product(
    val id: String,
    val name: String,
    val activeSubstance: String? = null,
    val purpose: String? = null,
    val amount: Double? = null,
    val unit: String? = null,
    val expiresOn: Day? = null,
    val usedUpOn: Day? = null,
    val notes: String? = null,
) {
    fun expired(today: LocalDate) = expiresOn != null && expiresOn < today
    fun available(today: LocalDate) = usedUpOn == null && !expired(today)
}

/** A pest or a disease in the garden's own list. */
@Serializable
data class Problem(val id: String, val name: String, val kind: ProblemKind = ProblemKind.Other, val notes: String? = null)

/** Something really done about an occurrence. */
@Serializable
data class Treatment(
    val id: String,
    val occurrenceId: String,
    val doneOn: Day,
    val method: String? = null,
    val productId: String? = null,
    val dose: String? = null,
    val notes: String? = null,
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

/** A problem seen on one plant. `plantId` is null once the plant is off the plan. */
@Serializable
data class Occurrence(
    val id: String,
    val speciesId: String,
    val plantId: String? = null,
    val problemId: String? = null,
    val diagnosis: Diagnosis,
    val noticedOn: Day,
    val symptoms: String? = null,
    val severity: Severity? = null,
    val resolvedOn: Day? = null,
    val treatments: List<Treatment> = emptyList(),
    val checks: List<PlantCheck> = emptyList(),
) {
    val subject get() = Subject(speciesId, plantId)

    /** Not said to be over, and not forgotten either: nobody looks at a problem "still there" for half a year. */
    fun lasts(today: LocalDate): Boolean {
        val last = listOfNotNull(noticedOn, treatments.lastOrNull()?.doneOn, checks.lastOrNull()?.checkedOn).max()
        return resolvedOn == null && last >= today.minusDays(180)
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
    fun uses(product: String) = occurrences.sumOf { o -> o.treatments.count { it.productId == product } }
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
data class About(val occurrenceId: String? = null, val checkId: String? = null, val productId: String? = null, val taskId: String? = null, val eventId: String? = null)

/** Tells a plant from others of its species by where it stands, in the same words as the web app. */
/** A plant, a species, or nothing for the garden in general. */
fun Snapshot.nameOf(subject: Subject): String? =
    if (subject.plantId != null) plantName(subject) else species[subject.speciesId]?.let { "${it.emoji} ${it.name}" }

fun Snapshot.plantName(subject: Subject): String {
    val species = species[subject.speciesId]
    val name = species?.let { "${it.emoji} ${it.name}" } ?: "Roślina"
    val plant = plants[subject.plantId] ?: return "$name, już nie na planie"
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
data class HistoryFilter(val subject: Subject? = null, val problemId: String? = null, val productId: String? = null, val year: Int? = null)

/** Something in the history of plants' health. */
sealed interface HealthRecord {
    val day: LocalDate

    data class Seen(val occurrence: Occurrence) : HealthRecord {
        override val day get() = occurrence.noticedOn
    }
    data class Prevention(val check: PlantCheck) : HealthRecord {
        override val day get() = check.checkedOn
    }
}

/** Occurrences, and preventive checks between them, newest first. */
fun Health.history(filter: HistoryFilter): List<HealthRecord> {
    fun fits(species: String?, plant: String?, problem: String?, day: LocalDate) =
        (filter.subject == null || if (filter.subject.plantId != null) plant == filter.subject.plantId else species == filter.subject.speciesId) &&
            (filter.problemId == null || problem == filter.problemId) && (filter.year == null || day.year == filter.year)
    val seen = occurrences.filter { o ->
        fits(o.speciesId, o.plantId, o.problemId, o.noticedOn) && (filter.productId == null || o.treatments.any { it.productId == filter.productId })
    }.map { HealthRecord.Seen(it) }
    val prevention = if (filter.productId != null) emptyList() else {
        preventiveChecks.filter { fits(it.speciesId, it.plantId, it.problemId, it.checkedOn) }.map { HealthRecord.Prevention(it) }
    }
    return (seen + prevention).sortedByDescending { it.day }
}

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
        else -> photo.productId == about.productId
    }
}

/** Photos of the garden from the oldest: all but labels of products, or only those that show no plant. */
fun List<ShownPhoto>.gardenPhotos(general: Boolean): List<ShownPhoto> = filter { (photo) -> photo.productId == null && (!general || photo.speciesId.isEmpty()) }

/** How much of a product there is, e.g. "0,5 l". */
fun Product.quantity(): String? =
    amount?.let { "${it.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')} ${unit.orEmpty()}".trim() }
