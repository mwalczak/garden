package com.mwalczak.garden

import com.mwalczak.garden.data.*
import com.mwalczak.garden.ui.said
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
    fun `harvests of a plant and of its variety`() {
        fun harvest(id: String, on: String, variety: String?, taste: Int? = null, plant: String? = null) = Harvest(id, "tomato-s", plant, variety, harvestedOn = day(on), taste = taste)
        val all = listOf(harvest("1", "2025-08-01", "Koralik", 3, "tomato"), harvest("2", "2026-07-01", "koralik", 5), harvest("3", "2026-06-20", null))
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
    fun `an album of harvests by season, taste and name`() {
        fun harvest(id: String, species: String, on: String, taste: Int?, again: GrowAgain? = null, variety: String? = null, last: String? = null) =
            Harvest(id, species, null, variety, harvestedOn = day(on), lastOn = last?.let(::day), taste = taste, growAgain = again)
        val garden = empty.copy(harvests = listOf(
            harvest("1", "tomato-s", "2026-07-12", 4, GrowAgain.Yes, "Malinowy", "2026-09-30"), harvest("2", "tomato-s", "2026-08-01", 5, GrowAgain.No), harvest("3", "apple-s", "2025-09-10", null, GrowAgain.Yes), harvest("4", "apple-s", "2026-09-10", 5, GrowAgain.Yes),
        ))
        fun ids(filter: HarvestFilter) = garden.album(filter).map { group -> group.harvests.map { it.id } }
        assertEquals(listOf(listOf("4", "3"), listOf("2", "1")), ids(HarvestFilter()))
        assertEquals(listOf(listOf("4"), listOf("2", "1")), ids(HarvestFilter(2026)))
        assertEquals(listOf(listOf("4", "1")), ids(HarvestFilter(2026, again = true, HarvestOrder.Taste)))
        assertEquals(listOf(listOf("4", "2", "1", "3")), ids(HarvestFilter(order = HarvestOrder.Taste)))
        assertEquals(listOf("Jabłoń", "Pomidor"), garden.album(HarvestFilter(order = HarvestOrder.Name)).map { garden.species[it.speciesId]!!.name })
        assertEquals(listOf(listOf("1")), ids(HarvestFilter(search = "malinowy")))
        assertEquals(4.5, garden.album(HarvestFilter(search = "pomidor")).single().taste!!, 0.001)
        // From the first tomato to the last one, both counted.
        garden.harvests[0].let { assertEquals("81 12 lipca – 30 września 2026", "${it.days.count} ${fullTime(it.days.from, it.days.to)}") }
        garden.harvests[1].copy(lastOn = day("2026-08-01")).let { assertEquals("1 1 sierpnia 2026", "${it.days.count} ${fullTime(it.days.from, it.days.to)}") }
        // The cover is first, and one that is gone changes nothing.
        val photos = listOf("a", "b", "c").map { ShownPhoto(Photo(it, "tomato-s", takenOn = today, harvestId = if (it == "a") "2" else "1")) }
        assertEquals(listOf("c", "b"), garden.harvests[0].copy(coverPhotoId = "c").photosIn(photos).map { it.photo.id })
        assertEquals(listOf("b", "c"), garden.harvests[0].copy(coverPhotoId = "a").photosIn(photos).map { it.photo.id })
    }

    @Test
    fun `words for tastes and hints come with the garden`() {
        val hints = GrowingHints(GrowingHints.Stages("rzodkiewka"), listOf(
            GrowingHints.Tastes(listOf("pomidor"), words = listOf("soczysty")), GrowingHints.Tastes(kinds = listOf(PlantKind.Herb), words = listOf("cytrusowy")), GrowingHints.Tastes(words = listOf("słodki")),
        ))
        assertEquals(listOf("soczysty"), hints.tastesOf(SAMPLE.species["tomato-s"]))
        assertEquals(listOf("słodki"), hints.tastesOf(SAMPLE.species["apple-s"]))
        assertEquals(listOf("rzodkiewka", null), listOf(hints.of(Stage.Before), hints.of(Stage.Main)))
        assertTrue(GrowingHints().tastesOf(null).isEmpty())
    }

    @Test
    fun `what was learnt about a plant is read in later seasons`() {
        val notes = listOf(SeasonNote("1", 2026, "Większe odstępy", "tomato-s"), SeasonNote("2", 2025, "Mniej wody", "tomato-s"), SeasonNote("3", 2024, "Osłona", "tomato-s", pinned = true), SeasonNote("4", 2026, "Przyciąć", "apple-s"))
        val garden = empty.copy(seasonNotes = notes)
        assertEquals(listOf("3", "1"), garden.learntAbout("tomato-s", 2027).map { it.id })
        assertEquals(listOf("3", "2"), garden.learntAbout("tomato-s", 2026).map { it.id })
        assertTrue(garden.learntAbout("lavender-s", 2027).isEmpty() && garden.learntAbout("", 2027).isEmpty())
    }

    @Test
    fun `a bed taken over the winter`() {
        val phacelia = Crop("1", "b", "lavender-s", 2026, Stage.After, day("2026-10-21"), day("2027-03-31"))
        val bed = Bed("b", "front", "Skrzynia", crops = listOf(phacelia))
        val last = day("2026-12-31")
        assertEquals(day("2027-03-31"), bed.takenUntil(last))
        val ahead = Days(last, day("2027-12-30"))
        assertEquals(listOf(Days(day("2027-04-01"), day("2027-12-30"))), bed.free(ahead))
        assertEquals("1 kwi 2027 – 30 gru 2027", bed.free(ahead).single().said(ahead))
        assertNull(bed.takenUntil(day("2027-04-01")))
        assertEquals(listOf(FreeTime(day("2027-04-01"), null)), bed.freeFrom(last))
        assertEquals(listOf(FreeTime(last, null)), Bed("b", "front", "Skrzynia").freeFrom(last))
        assertNull(bed.takenUntil(day("2026-10-01")))
        // The next crop begins before a week passes.
        val next = Crop("2", "b", "tomato-s", 2027, grownFrom = day("2027-04-04"), grownTo = day("2027-09-30"))
        assertEquals(day("2027-09-30"), bed.copy(crops = listOf(phacelia, next)).takenUntil(last))
        assertEquals(day("2027-03-31"), bed.copy(crops = listOf(phacelia, next.copy(grownFrom = day("2027-05-01")))).takenUntil(last))
        assertEquals("1 maj 2020", phacelia.copy(grownFrom = day("2020-05-01"), grownTo = day("2020-05-01")).days)
    }

    @Test
    fun `free time touched on the timeline`() {
        val bed = Bed("b", "front", "Skrzynia", crops = listOf(
            Crop("1", "b", "lavender-s", 2027, Stage.Before, day("2027-03-01"), day("2027-05-31")), Crop("2", "b", "tomato-s", 2027, Stage.After, day("2027-09-15"), day("2027-10-31")),
        ))
        val today = day("2026-12-31")
        val ahead = Days(today, day("2027-12-30"))
        assertEquals(listOf("Wolna do 28 lutego 2027", "Wolna od 1 czerwca do 14 września 2027", "Wolna od 1 listopada 2027"), bed.freeFrom(today).map { it.said(today) })
        assertEquals("Wolna, nic nie zaplanowano", Bed("b", "front", "Skrzynia").freeFrom(today).single().said(today))
        assertEquals("Wolna od 1 grudnia 2026 do 14 stycznia 2027", FreeTime(day("2026-12-01"), day("2027-01-14")).said(day("2026-11-01")))
        assertEquals(Days(day("2027-06-01"), day("2027-09-14")), bed.offeredAt(day("2027-06-09"), ahead, month = true))
        assertEquals(Days(day("2027-07-01"), day("2027-09-14")), bed.offeredAt(day("2027-07-30"), ahead, month = true))
        assertEquals(Days(day("2027-06-09"), day("2027-09-14")), bed.offeredAt(day("2027-06-09"), Days(day("2027-06-01"), day("2027-06-30")), month = false))
        assertEquals(Days(today, day("2027-02-28")), bed.offeredAt(today, ahead, month = true))
        assertEquals(Days(day("2027-11-01"), LocalDate.MAX), bed.offeredAt(day("2027-11-02"), ahead, month = true))
        assertNull(bed.offeredAt(day("2027-05-31"), ahead, month = true))
        assertEquals("1 mar 2027 – 31 maj 2027", bed.crops[0].fullDays)
        assertEquals(listOf("od 1 mar 2027", "do 31 maj 2027", "1 mar 2027", null), listOf(bed.crops[0].copy(grownTo = null), bed.crops[0].copy(grownFrom = null), bed.crops[0].copy(grownTo = day("2027-03-01")), bed.crops[0].copy(grownFrom = null, grownTo = null)).map { it.fullDays })
    }

    @Test
    fun `a bed named only with a picture gets a name and keeps it`() {
        val sun = Bed("b", "front", "☀️")
        assertEquals(listOf("☀️", "", "☀️ Miejsce bez nazwy"), listOf(sun.icon, sun.words, sun.title))
        assertEquals("☀️ Słoneczna", sun.named(" Słoneczna ").name)
        assertEquals("☀️ Słoneczna", sun.named("Słoneczna").title)
        assertEquals("☀️", sun.named(" ").name)
        assertEquals("🌙 Nocna", sun.named("🌙 Nocna").name)
        assertEquals(listOf(BED_ICON, "Skrzynia 1", "🪴 Skrzynia 1"), Bed("b", "front", "Skrzynia 1").let { listOf(it.icon, it.words, it.title) })
        assertEquals("Mała", Bed("b", "front", "Skrzynia 1").named("Mała").name)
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
