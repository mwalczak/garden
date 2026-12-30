package com.mwalczak.garden.data

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class PurchaseCategory(val label: String, val icon: String) {
    @SerialName("plants_and_seeds") Plants("Rośliny i nasiona", "🌱"),
    @SerialName("soil") Soil("Ziemia i podłoża", "🪴"),
    @SerialName("protection") Protection("Nawozy i ochrona", "🧴"),
    @SerialName("tools") Tools("Sprzęt i akcesoria", "🧰"),
    @SerialName("service") Service("Usługi i serwis", "🔧"),
    @SerialName("other") Other("Inne", "💰"),
}

/** Something small bought for the garden, such as soil. */
@Serializable
data class Purchase(
    val id: String,
    val name: String,
    val spentOn: Day,
    val amount: Double,
    val category: PurchaseCategory = PurchaseCategory.Other,
    val speciesId: String? = null,
    val plantId: String? = null,
    val equipmentId: String? = null,
    val notes: String? = null,
    /** Of the receipt. */
    val photos: List<Photo> = emptyList(),
) {
    /** It is the buying of this tool, whose price then doesn't count again. */
    fun isOf(one: Equipment) = category == PurchaseCategory.Tools && equipmentId == one.id && spentOn == one.boughtOn
}

private val CATEGORY_WORDS = listOf(
    PurchaseCategory.Service to listOf("serwis", "napraw", "ostrzen", "usług", "transport"),
    PurchaseCategory.Protection to listOf("nawóz", "nawoz", "oprysk", "środek", "preparat", "biohumus"),
    PurchaseCategory.Soil to listOf("ziemi", "podłoż", "torf", "kora", "kory", "kompost", "piasek", "żwir", "keramzyt", "perlit"),
    PurchaseCategory.Plants to listOf("nasion", "sadzonk", "rozsad", "cebul", "roślin", "krzew", "drzew", "bylin"),
    PurchaseCategory.Tools to listOf("sekator", "grabi", "łopat", "szpadel", "motyk", "konew", "wąż", "rękawic", "donic", "taczk", "agrowłóknin", "sznurek"),
)

/** The likely category of something with this name, e.g. soil for "Ziemia do pomidorów". */
fun categoryIn(name: String): PurchaseCategory = name.lowercase(POLISH).let { text -> CATEGORY_WORDS.firstOrNull { (_, words) -> words.any { it in text } }?.first ?: PurchaseCategory.Other }

/** What was spent in the garden, the latest first, each thing once. Work and tools without a price are left out. */
fun Snapshot.costs(): List<Expense> = allExpenses().filter { it.amount != null }.sortedByDescending { it.day }

fun List<Expense>.sum(year: Int) = filter { it.day.year == year }.sumOf { it.amount ?: 0.0 }
fun List<Expense>.sum(month: YearMonth) = filter { YearMonth.from(it.day) == month }.sumOf { it.amount ?: 0.0 }

/** Months with costs, the latest first, with the current one always there. */
fun List<Expense>.months(today: LocalDate): List<YearMonth> = (map { YearMonth.from(it.day) } + YearMonth.from(today)).distinct().sortedDescending()

/** Tools with a price but no day of buying: they can't be put in any month. */
fun Snapshot.undatedPrices(): List<Equipment> = equipment.filter { it.price != null && it.boughtOn == null && purchases.none { p -> p.equipmentId == it.id && p.category == PurchaseCategory.Tools } }
