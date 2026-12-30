package com.mwalczak.garden

import com.mwalczak.garden.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Seeds, harvests, purchases and the time beds are taken. */
class KeepingTest {
    private fun day(text: String) = LocalDate.parse(text)
    private val today = day("2026-07-10")
    private val empty = SAMPLE.copy(tasks = emptyList(), equipment = emptyList(), beds = emptyList(), events = emptyList())

    @Test
    fun `a tool with a price counts once, also with a receipt and written down as a purchase`() {
        val rake = Equipment("q", "Grabki", boughtOn = day("2026-07-02"), price = 40.0)
        val soil = Purchase("a", "Ziemia", day("2026-07-05"), 25.5, PurchaseCategory.Soil)
        val garden = empty.copy(equipment = listOf(rake), purchases = listOf(soil))
        fun Snapshot.sums() = costs().let { it.sum(YearMonth.of(2026, 7)) to it.sum(2026) }
        assertEquals(65.5 to 65.5, garden.sums())
        val receipt = rake.copy(documents = listOf(Equipment.Document("d", DocumentKind.Receipt, "Paragon", false)))
        assertEquals(65.5 to 65.5, garden.copy(equipment = listOf(receipt)).sums())
        val same = Purchase("b", "Grabki", day("2026-07-02"), 42.0, PurchaseCategory.Tools, equipmentId = "q")
        assertEquals(67.5 to 67.5, garden.copy(purchases = listOf(soil, same)).sums())
        // Something else for the same tool.
        assertEquals(107.5 to 107.5, garden.copy(purchases = listOf(soil, same.copy(spentOn = day("2026-07-03")))).sums())
        // Corrected, and in another month.
        val before = Purchase("c", "Nasiona", day("2026-03-01"), 10.0)
        assertEquals(60.0 to 70.0, garden.copy(purchases = listOf(soil.copy(amount = 20.0), before)).sums())
        assertEquals(listOf(YearMonth.of(2026, 7), YearMonth.of(2026, 3)), garden.copy(purchases = listOf(soil, before)).costs().months(today))
        assertEquals(35.5, garden.copy(purchases = listOf(soil, before), equipment = emptyList()).summaryOf(2026).spent!!, 0.001)
        assertEquals(listOf("q"), garden.copy(equipment = listOf(rake.copy(boughtOn = null))).undatedPrices().map { it.id })
    }

    @Test
    fun `the category of a purchase follows from its name`() {
        assertEquals(
            listOf(PurchaseCategory.Soil, PurchaseCategory.Plants, PurchaseCategory.Protection, PurchaseCategory.Tools, PurchaseCategory.Service, PurchaseCategory.Other),
            listOf("Ziemia do pomidorów", "nasiona sałaty", "Nawóz do róż", "Sekator", "Ostrzenie noża", "Kawa").map(::categoryIn),
        )
    }

    @Test
    fun `seeds are found by species and variety`() {
        val garden = empty.copy(seeds = listOf(SeedPacket("1", "tomato-s", "Malinowy Ożarowski"), SeedPacket("2", "tomato-s", "Koralik", SeedStock.UsedUp), SeedPacket("3", "lavender-s", own = true, expiresOn = day("2026-08-01"))))
        assertEquals(listOf("3", "1", "2"), garden.seedsLike("", null, false).map { it.id })
        assertEquals(listOf("1"), garden.seedsLike("ozarowski pomidor", null, false).map { it.id })
        assertEquals(listOf("2"), garden.seedsLike("", SeedStock.UsedUp, false).map { it.id })
        assertEquals(listOf("3"), garden.seedsLike("", null, true).map { it.id })
        assertTrue(garden.seeds[2].expires(today) && !garden.seeds[2].expired(today) && garden.seeds[2].expired(day("2026-08-02")))
        assertFalse(garden.seeds[2].copy(stock = SeedStock.UsedUp).expired(day("2026-08-02")))
    }

    @Test
    fun `harvests of a variety stand together, however it is written`() {
        fun harvest(id: String, on: String, variety: String?, taste: Int? = null, plant: String? = null) = Harvest(id, "tomato-s", plant, variety, harvestedOn = day(on), taste = taste)
        val all = listOf(harvest("1", "2025-08-01", "Koralik", 3, "tomato"), harvest("2", "2026-07-01", "koralik", 5), harvest("3", "2026-06-20", null))
        assertEquals(listOf(listOf("2", "1"), listOf("3")), all.byVariety().map { group -> group.harvests.map { it.id } })
        assertEquals(4.0, all.byVariety()[0].taste!!, 0.001)
        assertNull(all.byVariety()[1].taste)
        val garden = empty.copy(harvests = all, garden = empty.garden.copy(plants = empty.garden.plants.map { if (it.id == "tomato") it.copy(variety = "Koralik") else it }))
        assertEquals(listOf("2", "1"), garden.harvestsOf(Subject("tomato-s", "tomato")).map { it.id })
        assertEquals(listOf("2", "3", "1"), garden.harvestsOf(Subject("tomato-s")).map { it.id })
        garden.harvestOf(Subject("tomato-s", "tomato"), today).let { assertEquals(listOf("Koralik", garden.garden.sectionOf(garden.plants["tomato"])?.id, today), listOf(it.variety, it.sectionId, it.harvestedOn)) }
        assertEquals("Koralik", garden.harvestOf(Subject("tomato-s"), today).variety)
        assertEquals("smak 5/5 · plon obfity · posadzić znowu: tak · 1,5 kg · 12 szt.", harvest("", "2026-07-01", null, 5).copy(cropSize = CropSize.Abundant, growAgain = GrowAgain.Yes, weightKg = 1.5, pieces = 12).said())
        // They are in the calendar and the journal too.
        assertEquals(listOf("2"), garden.past(day("2026-07-01"), day("2026-07-01")).filterIsInstance<Entry.Picked>().map { it.harvest.id })
    }

    @Test
    fun `names of earlier seasons are offered, the missing ones first`() {
        fun sign(name: String, on: String, notes: String? = null) = GardenEvent("$name $on", name, day(on), notes, firstSign = true)
        val events = listOf(sign("Pierwszy trzmiel", "2025-03-20", "na krokusach"), sign("Pierwszy krokus", "2025-03-02"), sign("Pierwszy krokus", "2026-03-01"), sign("Pierwszy śnieg", "2022-11-20"))
        assertEquals(listOf("Pierwszy trzmiel", "Pierwszy śnieg", "Pierwszy krokus"), namesFor(events, 2026))
        assertEquals("na krokusach", signBefore(events, "pierwszy trzmiel", 2026)?.notes)
        assertEquals(day("2025-03-02"), signBefore(events, "Pierwszy krokus", 2026)?.day)
        assertNull(signBefore(events, "Pierwszy krokus", 2025))
    }

    @Test
    fun `tomatoes after lettuce fit in the free time`() {
        fun crop(id: String, species: String, from: String?, to: String?, year: Int = 2026) = Crop(id, "b", species, year, grownFrom = from?.let(::day), grownTo = to?.let(::day))
        val lettuce = crop("1", "lavender-s", "2026-04-01", "2026-06-20")
        val bed = Bed("b", "front", "Skrzynia", crops = listOf(lettuce))
        val year = Days(day("2026-01-01"), day("2026-12-31"))
        assertEquals(listOf(Days(day("2026-01-01"), day("2026-03-31")), Days(day("2026-06-21"), day("2026-12-31"))), bed.free(year))
        val early = crop("2", "tomato-s", "2026-06-10", "2026-09-30")
        assertEquals(listOf("1" to Days(day("2026-06-10"), day("2026-06-20"))), bed.overlaps(early).map { it.other.id to it.days })
        assertEquals(11, bed.overlaps(early).single().days.count)
        val moved = early.movedTo(day("2026-06-21"))
        assertEquals(day("2026-10-11"), moved.grownTo)
        assertTrue(bed.overlaps(moved).isEmpty())
        // On purpose, whichever of the two says so.
        assertTrue(bed.overlaps(early.copy(companion = true)).isEmpty())
        assertTrue(bed.copy(crops = listOf(lettuce.copy(companion = true))).overlaps(early).isEmpty())
        // Without the last day it stays to the end of its season; without any day it can't be placed.
        assertEquals(listOf(Days(day("2026-01-01"), day("2026-03-31"))), bed.copy(crops = listOf(lettuce.copy(grownTo = null))).free(year))
        val undated = crop("3", "tomato-s", null, null)
        assertNull(undated.taken)
        assertEquals(listOf("3"), bed.copy(crops = listOf(lettuce, undated)).undated(2026).map { it.id })
        assertEquals(listOf(Days(day("2026-06-21"), day("2026-06-30"))), bed.free(Days(day("2026-06-01"), day("2026-06-30"))))
    }

    @Test
    fun `a crop is planned until it is sown, and ends on its last day`() {
        fun crop(from: String?, to: String?, year: Int = 2026) = Crop("c", "b", "tomato-s", year, grownFrom = from?.let(::day), grownTo = to?.let(::day), taskIds = listOf("s"))
        val sowing = Task("s", TaskKind.Sowing, dueOn = day("2026-07-01"))
        fun Snapshot.states() = listOf(crop("2026-07-01", "2026-09-01"), crop("2026-08-01", null), crop("2026-04-01", "2026-07-09"), crop("2026-04-01", "2026-07-10"), crop(null, null), crop(null, null, 2025)).map { stateOf(it, today) }
        assertEquals(listOf(CropState.Growing, CropState.Planned, CropState.Finished, CropState.Growing, CropState.Growing, CropState.Finished), empty.states())
        assertEquals(CropState.Planned, empty.copy(tasks = listOf(sowing)).states()[0])
        assertEquals(CropState.Growing, empty.copy(tasks = listOf(sowing.copy(doneOn = day("2026-07-03")))).states()[0])
    }
}
