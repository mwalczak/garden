package com.mwalczak.garden.data

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How much of the seeds there is left. */
@Serializable
enum class SeedStock(val label: String) {
    @SerialName("full") Full("Pełne"),
    @SerialName("opened") Opened("Otwarte"),
    @SerialName("low") Low("Końcówka"),
    @SerialName("used_up") UsedUp("Zużyte"),
}

/** A packet of seeds the user has, or seeds picked in the garden. Nothing is planted by having them. */
@Serializable
data class SeedPacket(
    val id: String,
    val speciesId: String,
    val variety: String? = null,
    val stock: SeedStock = SeedStock.Full,
    /** From the user's own harvest. */
    val own: Boolean = false,
    /** The last day they are good to sow. */
    val expiresOn: Day? = null,
    val notes: String? = null,
    /** Of both sides of the packet. */
    val photos: List<Photo> = emptyList(),
) {
    fun expired(today: LocalDate) = stock != SeedStock.UsedUp && expiresOn != null && expiresOn < today

    /** Good for less than two months more. */
    fun expires(today: LocalDate) = stock != SeedStock.UsedUp && expiresOn != null && expiresOn in today..today.plusMonths(2)
}

/** E.g. "Pomidor, Malinowy Ożarowski", without the picture of the species. */
fun Snapshot.titleOf(seeds: SeedPacket): String = listOfNotNull(species[seeds.speciesId]?.name ?: "Roślina", seeds.variety).joinToString(", ")

/** Those that fit, in the order of their names; the used ones last. */
fun Snapshot.seedsLike(search: String, stock: SeedStock?, own: Boolean): List<SeedPacket> = seeds.filter {
    (stock == null || it.stock == stock) && (!own || it.own) && matches(titleOf(it) + " " + it.notes.orEmpty(), search.trim())
}.sortedWith(compareBy<SeedPacket> { it.stock == SeedStock.UsedUp }.thenComparing({ titleOf(it) }, java.text.Collator.getInstance(POLISH)).thenBy(nullsLast()) { it.expiresOn })
