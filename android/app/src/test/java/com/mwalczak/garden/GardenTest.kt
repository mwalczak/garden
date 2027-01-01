package com.mwalczak.garden

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.Area
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Cell
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.CheckResult
import com.mwalczak.garden.data.Coming
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.Diagnosis
import com.mwalczak.garden.data.Entry
import com.mwalczak.garden.data.EntryKind
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentCategory
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.Health
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.Index
import com.mwalczak.garden.data.LinePoint
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.Look
import com.mwalczak.garden.data.Module
import com.mwalczak.garden.data.NO_PLANT
import com.mwalczak.garden.data.NO_SECTION
import com.mwalczak.garden.data.Occurrence
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.PlanVersion
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantCheck
import com.mwalczak.garden.data.PlantCount
import com.mwalczak.garden.data.PlantFilter
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.Share
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.StartLayout
import com.mwalczak.garden.data.StartPart
import com.mwalczak.garden.data.Strip
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.Treatment
import com.mwalczak.garden.data.Utilities
import com.mwalczak.garden.data.UtilityChanges
import com.mwalczak.garden.data.UtilityKind
import com.mwalczak.garden.data.UtilityPoint
import com.mwalczak.garden.data.WaterCircuit
import com.mwalczak.garden.data.WaterLine
import com.mwalczak.garden.data.WaterLineKind
import com.mwalczak.garden.data.WaterableGround
import com.mwalczak.garden.data.WateredPlace
import com.mwalczak.garden.data.Watering
import com.mwalczak.garden.data.When
import com.mwalczak.garden.data.Zone
import com.mwalczak.garden.data.ageAt
import com.mwalczak.garden.data.agenda
import com.mwalczak.garden.data.archiveRows
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.beforeAndAfter
import com.mwalczak.garden.data.border
import com.mwalczak.garden.data.brief
import com.mwalczak.garden.data.byYear
import com.mwalczak.garden.data.came
import com.mwalczak.garden.data.caption
import com.mwalczak.garden.data.compared
import com.mwalczak.garden.data.concerns
import com.mwalczak.garden.data.daysWithPhotos
import com.mwalczak.garden.data.entries
import com.mwalczak.garden.data.equipmentLike
import com.mwalczak.garden.data.firstSigns
import com.mwalczak.garden.data.fits
import com.mwalczak.garden.data.grid
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.historyOf
import com.mwalczak.garden.data.id
import com.mwalczak.garden.data.inSection
import com.mwalczak.garden.data.isCheck
import com.mwalczak.garden.data.isOf
import com.mwalczak.garden.data.isSky
import com.mwalczak.garden.data.journal
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.kindIn
import com.mwalczak.garden.data.labelOf
import com.mwalczak.garden.data.labels
import com.mwalczak.garden.data.marked
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.moment
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.names
import com.mwalczak.garden.data.nextToIdentify
import com.mwalczak.garden.data.numbered
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.open
import com.mwalczak.garden.data.partsOf
import com.mwalczak.garden.data.periodName
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.photosOf
import com.mwalczak.garden.data.picturesOf
import com.mwalczak.garden.data.pieces
import com.mwalczak.garden.data.placeAround
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.placesOf
import com.mwalczak.garden.data.plan
import com.mwalczak.garden.data.planChanges
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.plantsText
import com.mwalczak.garden.data.plantsWithoutCrop
import com.mwalczak.garden.data.problemOf
import com.mwalczak.garden.data.quantity
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.repeated
import com.mwalczak.garden.data.sameName
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.seasonNames
import com.mwalczak.garden.data.seasonYear
import com.mwalczak.garden.data.seasonsOf
import com.mwalczak.garden.data.sectionsFromPhotos
import com.mwalczak.garden.data.sectionsOf
import com.mwalczak.garden.data.shiftBetween
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.since
import com.mwalczak.garden.data.skyEvent
import com.mwalczak.garden.data.snap
import com.mwalczak.garden.data.speciesIn
import com.mwalczak.garden.data.speciesRows
import com.mwalczak.garden.data.spots
import com.mwalczak.garden.data.stillThere
import com.mwalczak.garden.data.strips
import com.mwalczak.garden.data.suggestedSection
import com.mwalczak.garden.data.summary
import com.mwalczak.garden.data.summaryOf
import com.mwalczak.garden.data.thisTimeInEarlierYears
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.toCompareWith
import com.mwalczak.garden.data.toIdentify
import com.mwalczak.garden.data.together
import com.mwalczak.garden.data.utilitiesNow
import com.mwalczak.garden.data.wateredMetres
import com.mwalczak.garden.data.weekInEarlierYears
import com.mwalczak.garden.data.withoutPlace
import com.mwalczak.garden.data.withoutSky
import com.mwalczak.garden.data.workOn
import com.mwalczak.garden.data.yearBefore
import com.mwalczak.garden.data.yearsAgo
import com.mwalczak.garden.data.yearsWritten
import com.mwalczak.garden.ui.PlanCamera
import com.mwalczak.garden.ui.key
import com.mwalczak.garden.ui.plantAt
import com.mwalczak.garden.ui.tied
import com.mwalczak.garden.update.Release
import com.mwalczak.garden.update.Releases
import com.mwalczak.garden.update.UpdateState
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GardenTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun photo(id: String, taken: String, plant: String? = "p1") = Photo(id, "s1", plant, day(taken))
    private fun shown(vararg days: String) = days.map { ShownPhoto(photo(it, it)) }

    @Test
    fun `photos by year, newest first`() {
        val years = byYear(shown("2023-05-01", "2025-05-01", "2025-08-01"))
        assertEquals(listOf(2025, 2023), years.map { it.first })
        assertEquals(listOf("2025-08-01", "2025-05-01"), years[0].second.map { it.photo.id })
    }

    @Test
    fun `this time in earlier years, also around New Year`() {
        val photos = shown("2023-06-08", "2024-05-01", "2024-06-15", "2025-06-10")
        assertEquals(listOf("2024-06-15", "2023-06-08"), thisTimeInEarlierYears(photos, day("2025-06-12")).map { it.photo.id })
        assertEquals(listOf("2023-12-28"), thisTimeInEarlierYears(shown("2023-12-28"), day("2025-01-03")).map { it.photo.id })
        assertEquals("rok temu", yearsAgo(day("2023-12-28"), day("2025-01-03")))
        assertEquals("5 lat temu", yearsAgo(day("2020-06-10"), day("2025-06-12")))
    }

    @Test
    fun `age of a plant in Polish`() {
        val planted = day("2023-04-10")
        assertNull(ageAt(null, planted))
        assertNull(ageAt(planted, day("2023-04-09")))
        assertEquals("w dniu posadzenia", ageAt(planted, planted))
        assertEquals("5 dni po posadzeniu", ageAt(planted, day("2023-04-15")))
        assertEquals("3 miesiące po posadzeniu", ageAt(planted, day("2023-07-20")))
        assertEquals("2 lata i 1 miesiąc po posadzeniu", ageAt(planted, day("2025-05-20")))
        assertEquals("12 zdjęć", photoCount(12))
        assertEquals("22 zdjęcia", photoCount(22))
    }

    @Test
    fun `day from the camera`() {
        assertEquals(day("2021-05-02"), Pictures.exifDay("2021:05:02 11:30:00"))
        assertNull(Pictures.exifDay("0000:00:00 00:00:00"))
        assertNull(Pictures.exifDay("1970:01:01 00:00:00"))
        assertNull(Pictures.exifDay(null))
    }

    @Test
    fun `agenda keeps the work done today in its place`() {
        fun task(due: String, done: String? = null) = Task(due, TaskKind.Watering, dueOn = day(due), doneOn = done?.let(::day))
        val plan = agenda(listOf(task("2025-07-01"), task("2025-05-01"), task("2025-06-12"), task("2025-06-20"), task("2025-06-11", "2025-06-11"), task("2025-06-10", "2025-06-12"), task("2025-06-13", "2025-06-12"), task("2025-07-02", "2025-06-12")), day("2025-06-12"))
        assertEquals(listOf("2025-05-01", "2025-06-10", "2025-06-12", "2025-06-13", "2025-06-20", "2025-07-01", "2025-07-02"), (plan.overdue + plan.today + plan.soon + plan.later).map { it.id })
        assertEquals(2, plan.soon.size)
        assertTrue(Task("t", TaskKind.Pruning, speciesId = "s1", dueOn = day("2025-07-01")).concerns(Subject("s1", "p1")))
        assertFalse(Task("t", TaskKind.Pruning, plantId = "p2", dueOn = day("2025-07-01")).concerns(Subject("s1", "p1")))
    }

    @Test
    fun `calendar of done, planned, repeated and planted`() {
        val may = YearMonth.of(2027, 5).grid()
        assertEquals(listOf(day("2027-04-26"), day("2027-06-06")), listOf(may.first(), may.last()))
        assertEquals(42, may.size)
        assertEquals(28, YearMonth.of(2027, 2).grid().size)
        assertEquals("Maj 2027", YearMonth.of(2027, 5).title())

        val garden = SAMPLE.garden.copy(plants = listOf("a", "b").map { Plant(it, "front", "lavender-s", 1.0, 1.0, 1.0, day("2027-05-04")) })
        val snapshot = Snapshot(
            garden,
            listOf(
                Task("late", TaskKind.Watering, dueOn = day("2027-04-29"), repeatDays = 3),
                Task("done", TaskKind.Pruning, dueOn = day("2027-05-05"), doneOn = day("2027-05-06")),
                Task("once", TaskKind.Weeding, dueOn = day("2027-05-05")),
            ),
            emptyList(),
        )
        val entries = snapshot.entries(day("2027-05-01"), day("2027-05-12"), today = day("2027-05-04"))
        // On each day the work comes first, and what is done stays on its day. The repeat on 2 May is left out: that day has passed.
        assertEquals(
            listOf("4 planted 2", "5 done", "5 once", "5 repeat late", "8 repeat late", "11 repeat late"),
            entries.map {
                "${it.day.dayOfMonth} " + when (it) {
                    is Entry.Work -> it.task.id
                    is Entry.Repeat -> "repeat ${it.task.id}"
                    is Entry.Warranty -> "warranty ${it.equipment.id}"
                    is Entry.Planting -> "planted ${it.plants.size}"
                    is Entry.Event -> it.what
                    is Entry.Sky, is Entry.Picked -> error("none here")
                    is Entry.Occasion -> it.event.name
                }
            },
        )
    }

    @Test
    fun `a year ago`() {
        val occurrence = Occurrence(
            "o", "lavender-s", "a", null, Diagnosis.Suspected, day("2027-05-04"),
            checks = listOf(PlantCheck("c", "o", checkedOn = day("2027-05-06"), result = CheckResult.Improved)),
        )
        val snapshot = Snapshot(
            SAMPLE.garden.copy(plants = listOf(Plant("a", "front", "lavender-s", 1.0, 1.0, 1.0, day("2027-05-04")))),
            listOf(
                Task("then", TaskKind.Pruning, dueOn = day("2027-04-01"), doneOn = day("2027-05-04")),
                Task("other", TaskKind.Pruning, dueOn = day("2027-05-04"), doneOn = day("2027-05-05")),
                Task("open", TaskKind.Watering, dueOn = day("2027-05-04"), repeatDays = 1),
            ),
            emptyList(), Health(occurrences = listOf(occurrence)),
        )
        val then = snapshot.yearBefore(day("2028-05-04"))
        assertEquals(listOf("then", "o", "lavender-s"), then.map {
            when (it) {
                is Entry.Work -> it.task.id
                is Entry.Event -> it.id
                is Entry.Planting -> it.species.id
                is Entry.Repeat -> "repeat"
                is Entry.Warranty -> "warranty ${it.equipment.id}"
                is Entry.Sky, is Entry.Picked -> error("none here")
                is Entry.Occasion -> it.event.id
            }
        })
        assertTrue(snapshot.yearBefore(day("2029-05-04")).isEmpty())
        val (work, event, planting) = then
        assertTrue(Photo("p", takenOn = day("2027-05-09"), taskId = "then").isOf(work))
        val symptoms = Photo("p", "lavender-s", "a", day("2027-05-04"), occurrenceId = "o")
        assertTrue(symptoms.isOf(event))
        assertFalse(symptoms.isOf(planting))
        assertFalse(symptoms.copy(takenOn = day("2027-05-06")).isOf(event))
        assertTrue(symptoms.copy(occurrenceId = null).isOf(planting))
    }

    @Test
    fun `the same week in earlier years`() {
        val snapshot = Snapshot(
            // The sample's own plants have days counted from today, which may be of this week.
            SAMPLE.garden.copy(plants = listOf(Plant("a", "front", "lavender-s", 1.0, 1.0, 1.0, day("2025-01-01"))), archivedPlants = emptyList()),
            listOf(
                Task("exact", TaskKind.Pruning, dueOn = day("2026-01-02"), doneOn = day("2026-01-02")),
                Task("near", TaskKind.Pruning, dueOn = day("2025-12-01"), doneOn = day("2025-12-30")),
                Task("far", TaskKind.Pruning, dueOn = day("2026-01-02"), doneOn = day("2026-01-06")),
                Task("open", TaskKind.Pruning, dueOn = day("2026-01-02")),
                Task("now", TaskKind.Pruning, dueOn = day("2027-01-01"), doneOn = day("2027-01-01")),
            ),
            emptyList(), events = listOf(GardenEvent("snow", "Śnieg", day("2024-01-05"))),
        )
        val photos = listOf(
            Photo("of work", takenOn = day("2026-01-02"), taskId = "exact"), Photo("loose", "lavender-s", takenOn = day("2026-01-02")), Photo("of planting", "lavender-s", "a", day("2025-01-01")),
            Photo("old", takenOn = day("2019-12-31")), Photo("label", takenOn = day("2026-01-02"), productId = "soap"), Photo("new", takenOn = day("2027-01-01")), Photo("late", takenOn = day("2026-01-06")),
        ).map { ShownPhoto(it) }
        fun told(withoutDay: Boolean) = snapshot.weekInEarlierYears(day("2027-01-02"), photos, withoutDay).map { m ->
            Triple(m.years, m.entries.map { if (it is Entry.Work) it.task.id else it.day.toString() }, m.photos.map { it.photo.id })
        }
        val rest = listOf(Triple(2, listOf("2025-01-01"), emptyList<String>()), Triple(3, listOf("2024-01-05"), emptyList()), Triple(7, emptyList(), listOf("old")))
        // What a year ago has already said isn't repeated, but for loose photos, which it doesn't have.
        assertEquals(listOf(Triple(1, listOf("near"), listOf("loose"))) + rest, told(true))
        assertEquals(listOf(Triple(1, listOf("exact", "near"), listOf("loose"))) + rest, told(false))
        assertTrue(Snapshot(SAMPLE.garden.copy(plants = emptyList(), archivedPlants = emptyList()), emptyList(), emptyList()).weekInEarlierYears(day("2027-01-02"), emptyList(), false).isEmpty())
    }

    @Test
    fun `parts of the first screen`() {
        fun blocks(layout: StartLayout) = layout.blocks.map { block -> block.map { it.name } }
        val usual = StartLayout()
        assertEquals(listOf(listOf("Weather", "Sky"), listOf("Today", "Problems"), listOf("Soon"), listOf("LastYear"), listOf("Photos"), listOf("Week")), blocks(usual))
        assertEquals(usual, usual.move(StartPart.Weather, -1).move(StartPart.Week, 1))
        val mine = usual.show(StartPart.Soon, false).move(StartPart.Problems, -1).move(StartPart.Problems, -1)
        assertEquals(listOf(listOf("Weather"), listOf("Problems"), listOf("Sky"), listOf("Today"), listOf("LastYear"), listOf("Photos"), listOf("Week")), blocks(mine))
        // One kept before a part was added.
        assertEquals(StartPart.entries.toList(), StartLayout(StartPart.entries - StartPart.Photos - StartPart.Weather).whole.order)
    }

    @Test
    fun `events and days with photos`() {
        val snow = GardenEvent("snow", "Pierwszy śnieg", day("2027-01-10"))
        val snapshot = Snapshot(SAMPLE.garden, listOf(Task("t", TaskKind.Pruning, dueOn = day("2027-01-12"), doneOn = day("2027-01-20"))), emptyList(), events = listOf(snow))
        assertEquals(listOf(Entry.Occasion(snow)), snapshot.yearBefore(day("2028-01-10")))
        val photos = listOf(
            Photo("of event", takenOn = day("2027-01-11"), eventId = "snow"),
            Photo("of work", takenOn = day("2027-01-20"), taskId = "t"),
            Photo("loose", "lavender-s", takenOn = day("2027-01-11")),
            Photo("label", takenOn = day("2027-01-15"), productId = "soap"),
        ).map { ShownPhoto(it) }
        fun on(date: String) = snapshot.picturesOf(day(date), photos).map { it.photo.id }
        // Those of an event are shown with it on its day.
        assertEquals(emptyList<String>(), on("2027-01-10"))
        assertEquals(listOf("of event", "loose"), on("2027-01-11"))
        assertEquals(listOf("of work"), on("2027-01-12"))
        assertEquals(emptyList<String>(), on("2027-01-15"))
        assertEquals(listOf(10, 11, 12, 20), snapshot.daysWithPhotos(photos).map { it.dayOfMonth }.sorted())
        assertEquals(listOf("Ogród", "Przycinanie", "Lawenda"), photos.take(3).map { snapshot.caption(it.photo) })
        // A new event shows before it is sent, once.
        val waiting = listOf("a", "b").map { PendingPhoto(it, "g1", "", null, day("2027-02-01"), null, eventId = "e", event = GardenEvent("e", "Kulig", day("2027-02-01"))) }
        assertEquals(listOf("snow", "e"), snapshot.with(waiting).events.map { it.id })
    }

    @Test
    fun `notes name other work`() {
        fun task(notes: String?, kind: TaskKind = TaskKind.Other) = Task("t", kind, notes, dueOn = day("2027-05-05"))
        assertEquals("Kwadra liścia" to "Od nowiu (15.01). Np. sałata.", task("Kwadra liścia – od nowiu (15.01). Np. sałata.").heading())
        assertEquals("Zimna Zośka" to "Sprawdź prognozę.", task("Zimna Zośka. Sprawdź prognozę.").heading())
        assertEquals("Naprawić płot" to null, task("Naprawić płot.").heading())
        assertEquals("Płot" to "Od ulicy", task("Płot\nod ulicy").heading())
        assertEquals("Inne" to null, task(null).heading())
        assertEquals("Siew" to "Pomidory – w domu", task("Pomidory – w domu", TaskKind.Sowing).heading())
        fun brief(task: Task) = SAMPLE.brief(Entry.Work(task.dueOn, task))
        assertEquals("🌰 Pomidory", brief(task("Pomidory – w domu", TaskKind.Sowing)))
        assertEquals("Zimna Zośka", brief(task("Zimna Zośka. Sprawdź prognozę.")))
        assertEquals("💧 Pomidor", brief(SAMPLE.tasks[0]))
        assertEquals("🌿 Przed domem", brief(SAMPLE.tasks[2]))
    }

    @Test
    fun `pests, treatments and checks in the calendar`() {
        val today = LocalDate.now()
        val events = SAMPLE.entries(today.minusDays(13), today, today).filterIsInstance<Entry.Event>()
        assertEquals(listOf("🐛 zauważono", "🧴 zabieg, Szare mydło", "🔎 kontrola, poprawa", "🧴 użyto"), events.map { "${it.icon} ${it.what}" })
        // What happened is never something to do, so it can't be late.
        assertFalse(events.any { it.open })
        val reminder = SAMPLE.tasks.first { it.isCheck }
        assertEquals("🔎 Pomidor", SAMPLE.brief(Entry.Work(reminder.dueOn, reminder)))
        assertEquals("Mszyce", SAMPLE.problemOf(reminder))
    }

    @Test
    fun `history of plants' health`() {
        val today = LocalDate.now()
        val health = SAMPLE.health
        fun ids(filter: HistoryFilter) = health.history(filter).map { it.id }
        assertEquals(listOf("u1", "o2", "c2", "o1", "o3"), ids(HistoryFilter()))
        assertEquals(listOf("c2", "o1"), ids(HistoryFilter(Subject("apple-s", "apple"))))
        assertEquals(listOf("o2"), ids(HistoryFilter(productId = "soap")))
        assertEquals(listOf("c2", "o1", "o3"), ids(HistoryFilter(problemId = "scab")))
        assertEquals(listOf("u1", "o3"), ids(HistoryFilter(sectionId = "z1")))
        assertEquals(listOf("o3"), ids(HistoryFilter(status = OccurrenceStatus.Watched)))
        assertEquals(listOf("u1"), ids(HistoryFilter(productId = "nettle")))
        val lasting = health.occurrence("o2")!!
        assertEquals("1 zabieg, poprawa", lasting.summary())
        assertEquals(listOf(true, false, false, true), health.products.map { it.available(today) })
        assertEquals(listOf(false, false, false, true), health.products.map { it.expiresSoon(today) })
        assertEquals("0,5 l", health.products[0].quantity())
    }

    @Test
    fun `a problem of a section, noticed nobody knows on what day`() {
        val o = SAMPLE.health.occurrence("o3")!!
        assertEquals("maj 2023", o.noticed())
        assertEquals("2023", o.copy(noticedMonth = null).noticed())
        assertEquals("data nieznana", o.copy(noticedMonth = null, noticedYear = null).noticed())
        assertEquals("1. Warzywnik", SAMPLE.placeOf(o))
        assertEquals("1. Warzywnik", SAMPLE.placeOf(SAMPLE.health.uses.single()))
        assertEquals("🍅 Pomidor", SAMPLE.placeOf(SAMPLE.health.occurrence("o2")!!.treatments.single()))
        // It has no day, so the calendar doesn't make one up.
        assertTrue(SAMPLE.entries(LocalDate.of(2023, 1, 1), LocalDate.of(2023, 12, 31), LocalDate.now()).none { it is Entry.Event && it.occurrenceId == "o3" })
    }

    @Test
    fun `the journal joins what was written down elsewhere`() {
        val today = LocalDate.now()
        val photos = shownPhotos(SAMPLE, emptyList())
        val days = SAMPLE.journal(photos)
        assertEquals(days.map { it.day }.sortedDescending(), days.map { it.day })
        assertTrue(days.none { it.day > today })
        // Work counts on the day it was done, not when it was due.
        assertEquals(listOf("t4"), days.first { it.day == today.minusDays(39) }.entries.map { it.key })
        assertEquals(listOf("w1"), days.first { it.day == today.minusDays(39) }.photos.map { it.photo.id })
        assertEquals(1, days.sumOf { it.sightings.size })
        val vegetables = SAMPLE.journal(photos, PhotoFilter(section = "z1")).flatMap { it.entries }
        assertTrue(vegetables.any { it is Entry.Event && it.productId == "nettle" } && vegetables.any { it is Entry.Event && it.occurrenceId == "o2" })
        assertTrue(vegetables.none { it is Entry.Event && it.occurrenceId == "o1" })
        assertEquals(listOf("f6"), SAMPLE.journal(photos, PhotoFilter(section = "z2")).flatMap { it.photos }.map { it.photo.id })
    }

    @Test
    fun `the journal by season, year, plant and words`() {
        val photos = shownPhotos(SAMPLE, emptyList())
        val all = SAMPLE.journal(photos)
        for (season in Season.entries) {
            val every = SAMPLE.journal(photos, PhotoFilter(season = season))
            assertEquals(all.filter { it.day.season == season }, every)
            // With a season, the year is that of its beginning.
            val years = every.map { it.day.seasonYear }.distinct()
            for (year in years) assertEquals(every.filter { it.day.seasonYear == year }, SAMPLE.journal(photos, PhotoFilter(season = season, year = year)))
        }
        val apple = SAMPLE.journal(photos, PhotoFilter(species = "apple-s"))
        assertTrue(apple.flatMap { it.photos }.all { it.photo.speciesId == "apple-s" } && apple.all { it.sightings.isEmpty() })
        assertTrue(apple.flatMap { it.entries }.any { it.key == "t4" } && apple.flatMap { it.entries }.none { it.key == "y3" })
        assertEquals(apple.size, SAMPLE.speciesIn(all, photos)["apple-s"])
        // Without Polish letters too.
        assertEquals(listOf("y1"), SAMPLE.journal(photos, PhotoFilter(search = "agrowloknina")).flatMap { it.entries }.map { it.key })
        assertTrue(SAMPLE.journal(photos, PhotoFilter(search = "szron")).flatMap { it.photos }.any { it.photo.id == "e1" })
    }

    @Test
    fun `plants by kind and section`() {
        fun shown(filter: PlantFilter) = SAMPLE.garden.species.filter { SAMPLE.fits(it, filter) }.map { it.name }
        assertTrue(shown(PlantFilter()).size == SAMPLE.garden.species.size)
        assertTrue(shown(PlantFilter(kind = PlantKind.Tree)).let { "Jabłoń" in it && "Pomidor" !in it })
        assertTrue(shown(PlantFilter(section = "z2")).let { "Lawenda" in it && "Jabłoń" !in it })
        assertTrue(sameName(" grzyb", "Grzyb") && !sameName("Grzyb", "Grzyby"))
    }

    @Test
    fun `photos before and after a treatment`() {
        val o = SAMPLE.health.occurrence("o2")!!
        val photos = shownPhotos(SAMPLE, emptyList()).of(o.subject, About(occurrenceId = "o2"))
        val treatment = o.treatments.single()
        assertEquals(listOf("h1", "h2"), o.beforeAndAfter(treatment, photos)!!.toList().map { it.photo.id })
        assertNull(o.beforeAndAfter(treatment.copy(doneOn = LocalDate.now()), photos))
    }

    @Test
    fun `photos of symptoms stay apart from those of growth`() {
        val photos = shownPhotos(SAMPLE, listOf(PendingPhoto("l", "g1", "", null, LocalDate.now(), null, productId = "soap")))
        val tomato = Subject("tomato-s", "tomato")
        assertEquals(emptyList<String>(), photos.of(tomato, null).map { it.photo.id })
        assertEquals(listOf("h1", "h2"), photos.of(tomato, About(occurrenceId = "o2")).map { it.photo.id })
        assertEquals(listOf("l"), photos.of(Subject(""), About(productId = "soap")).map { it.photo.id })
    }

    @Test
    fun `plants of a species are told apart by place`() {
        assertEquals("🍎 Jabłoń", SAMPLE.plantName(Subject("apple-s", "apple")))
        assertEquals("🪻 Lawenda, Przed domem (2,5 m od lewej, 10,5 m od góry)", SAMPLE.plantName(Subject("lavender-s", "l1")))
        assertEquals("🍎 Jabłoń, już nie na planie", SAMPLE.plantName(Subject("apple-s")))
    }

    @Test
    fun `a garden saved by an older version opens`() {
        val old = json.encodeToString(Snapshot.serializer(), SAMPLE.copy(health = Health())).replace(Regex(""","health":\{.*\}$"""), "}")
        assertFalse("health" in old)
        assertEquals(Health(), json.decodeFromString(Snapshot.serializer(), old).health)
    }

    @Test
    fun `waiting photos show once`() {
        val pending = listOf("a", "b").map { PendingPhoto(it, SAMPLE.garden.id, "s1", null, day("2025-01-01"), null) }
        val sent = SAMPLE.copy(photos = listOf(photo("a", "2025-01-01")), equipment = emptyList())
        assertEquals(listOf(false, true), shownPhotos(sent, pending).map { it.pending != null })
    }

    @Test
    fun `search and opening a plant`() {
        assertTrue(matches("Żółta róża", "roza zol"))
        assertFalse(matches("Róża", "tulipan"))
        val photos = SAMPLE.photos.map { ShownPhoto(it) }
        val rows = speciesRows(SAMPLE, photos, null, "").associateBy { it.species.name }
        // The only plant opens itself; several open their species; none is fine.
        assertEquals("apple", rows.getValue("Jabłoń").subject.plantId)
        assertNull(rows.getValue("Lawenda").subject.plantId)
        assertNull(rows.getValue("Bazylia").subject.plantId)
    }

    @Test
    fun `an archived plant keeps the work done while it grew`() {
        val saved = """{"id":"p","area_id":"front","species_id":"apple-s","x":1,"y":1,"spread":1,"planted_on":"2024-04-01","archived_at":"2026-05-10T12:30:00.123456Z"}"""
        val plant = json.decodeFromString<Plant>(saved)
        assertEquals(day("2026-05-10"), plant.archivedAt)
        fun work(id: String, done: String?, about: String? = null) = Task(id, TaskKind.Pruning, speciesId = "apple-s".takeIf { about == null }, plantId = about, dueOn = day("2026-05-01"), doneOn = done?.let(::day))
        val garden = SAMPLE.copy(
            garden = SAMPLE.garden.copy(archivedPlants = listOf(plant)),
            tasks = listOf(work("before", "2024-03-01"), work("shared", "2025-03-01"), work("own", "2026-05-11", "p"), work("after", "2026-06-01"), work("open", null)),
        )
        assertEquals(listOf("shared", "own"), garden.workOn(Subject("apple-s", "p")).map { it.id })
        assertEquals("🍎 Jabłoń, w archiwum", garden.plantName(Subject("apple-s", "p")))
        assertEquals(listOf("Róża"), archiveRows(SAMPLE, emptyList(), "roz").map { it.species.name })
        assertFalse(speciesRows(SAMPLE, emptyList(), null, "").any { it.species.name == "Róża" })
    }

    @Test
    fun `the same picture in another size`() {
        // Hills of light that depend on the seed; `noise` stands for what compression changes.
        fun picture(width: Int, height: Int, seed: Int, noise: Int = 0) = Look.of(
            IntArray(width * height) { i ->
                val (x, y) = (i % width) / width.toDouble() to (i / width) / height.toDouble()
                val light = 128 + 60 * kotlin.math.sin(x * (7 + seed) + seed) + 50 * kotlin.math.cos(y * (5 + 2 * seed) + x * 4)
                val grey = (light + (i * 31 % 7 - 3) * noise).toInt().coerceIn(0, 255)
                grey shl 16 or (grey shl 8) or grey
            },
            width, height,
        )
        val original = picture(320, 240, 1)
        assertTrue(original like picture(256, 192, 1, noise = 2))
        assertFalse(original like picture(320, 240, 2))
        // A part cut out of it has another shape.
        assertFalse(original like picture(240, 240, 1))
    }

    @Test
    fun `a wide area is turned and back`() {
        val view = PlanView(Area("a", "Przód", 35, 20), turned = true)
        assertEquals(20 to 35, view.width to view.height)
        assertEquals(20.0 to 0.0, view.toDrawing(0.0, 0.0))
        val (x, y) = view.toDrawing(3.0, 7.5)
        assertEquals(3.0 to 7.5, view.toArea(x, y))
        assertEquals(3.0 to 7.5, view.copy(turned = false).toArea(3.0, 7.5))
    }

    @Test
    fun `ground, places and fingers`() {
        val cells = listOf(Cell(0, 2, Zone.Grass), Cell(0, 1, Zone.Grass), Cell(0, 3, Zone.Water), Cell(1, 1, Zone.Grass))
        assertEquals(listOf(Strip(0, 1, 2, Zone.Grass), Strip(0, 3, 1, Zone.Water), Strip(1, 1, 1, Zone.Grass)), strips(cells))
        val area = Area("a", "Przód", 10, 5)
        assertEquals(1.0 to 4.0, snap(0.1, 4.9, 2.0, area))
        assertEquals(3.25 to 2.5, snap(3.3, 2.45, 0.5, area))
        // Larger than the area: in its middle rather than an error.
        assertEquals(5.0 to 2.5, snap(9.0, 1.0, 30.0, area))
        val plants = listOf(Plant("tree", "a", "s", 2.0, 2.0, 4.0), Plant("herb", "a", "s", 2.5, 2.0, 0.5))
        // The nearest one, however large it grows.
        assertEquals("herb", plantAt(plants, 2.6, 2.0, 0.5)?.id)
        assertEquals("tree", plantAt(plants, 1.6, 2.0, 0.5)?.id)
        assertNull(plantAt(plants, 1.0, 2.0, 0.5))
    }

    @Test
    fun `updates come from releases with our apk`() {
        val asset = """{"name":"garden.apk","browser_download_url":"https://x/garden.apk","size":9}"""
        assertEquals(Release(7, "https://x/garden.apk", 9), Releases.parse("""{"tag_name":"build-7","assets":[$asset]}"""))
        assertNull(Releases.parse("""{"tag_name":"v7","assets":[$asset]}"""))
        assertNull(Releases.parse("""{"tag_name":"build-7","assets":[]}"""))
        assertNull(Releases.parse("""{"message":"Not Found"}"""))
        assertFalse(UpdateState(currentBuild = 0, latestBuild = 9).available)
        assertTrue(UpdateState(currentBuild = 1, latestBuild = 9).available)
        assertTrue(UpdateState(currentBuild = 5, latestBuild = 9).available)
        assertFalse(UpdateState(currentBuild = 9, latestBuild = 9).available)
    }

    @Test
    fun `when an animal was seen`() {
        fun name(from: String, to: String) = periodName(LocalDate.parse(from), LocalDate.parse(to), day("2026-12-27"))
        assertEquals("5 wrz", name("2026-09-05", "2026-09-05"))
        assertEquals("5 wrz 2025", name("2025-09-05", "2025-09-05"))
        assertEquals("lato 2026", name("2026-06-01", "2026-08-31"))
        assertEquals("zima 2026/2027", name("2026-12-01", "2027-02-28"))
        assertEquals("kwiecień–maj 2026", name("2026-04-01", "2026-05-31"))
        assertEquals("lipiec 2026", name("2026-07-01", "2026-07-31"))
        assertEquals("listopad 2026 – styczeń 2027", name("2026-11-01", "2027-01-31"))
        assertEquals("rok 2026", name("2026-01-01", "2026-12-31"))
        assertEquals("3 cze – 10 lip", name("2026-06-03", "2026-07-10"))
        assertEquals("nie wiadomo kiedy", periodName(null, null))
        for ((from, to) in listOf("2026-09-05" to "2026-09-05", "2026-06-01" to "2026-08-31", "2027-12-01" to "2028-02-29")) {
            val days = LocalDate.parse(from) to LocalDate.parse(to)
            assertEquals(days, When.of(days.first, days.second).days())
        }
        assertNull(When.of(null, null).days())
        // A period saved before can be kept, but not chosen anew.
        val summer = When.of(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31))
        assertEquals("lato 2026", summer.choices.single { it.first == summer.kind }.second)
        assertEquals(listOf("Dzień", "Pory roku", "Nie pamiętam"), When.of(null, null).choices.map { it.second })
        val year = When.of(null, null).toggleYear()
        assertEquals("cały rok", seasonNames(year.seasons))
        assertEquals("wiosna, lato, jesień", seasonNames(year.toggle(Season.Winter).seasons))
        assertEquals(year, year.toggle(Season.Winter).toggle(Season.Winter))
    }

    @Test
    fun `first signs of the same name are compared between years`() {
        fun event(name: String, on: String, marked: Boolean = true) = GardenEvent("$name $on", name, day(on), firstSign = marked)
        val found = firstSigns(
            listOf(
                event("Pierwszy przymrozek", "2026-10-09"), event("Pierwszy krokus", "2024-03-02"), event("pierwszy krokus ", "2026-02-24"),
                event("Pierwszy krokus", "2026-03-05"), event("Pierwszy krokus", "2025-03-04", marked = false),
            ),
        )
        assertEquals(listOf("pierwszy krokus ", "Pierwszy przymrozek"), found.map { it.name })
        assertEquals(listOf("2026-02-24" to -6, "2024-03-02" to null), found[0].years.map { "${it.event.day}" to it.shift })
        // The shorter way round the New Year.
        assertEquals(3, shiftBetween(day("2024-12-30"), day("2026-01-02")))
        assertEquals("6 dni wcześniej niż w 2024", compared(-6, 2024))
    }

    @Test
    fun `crops of a bed`() {
        fun crop(id: String, species: String, year: Int, from: String? = null, to: String? = null) = Crop(id, "b", species, year, grownFrom = from?.let(::day), grownTo = to?.let(::day))
        val bed = Bed("b", "front", "Skrzynia", Bed.Place(1.0, 1.0, 1.2, 0.8), listOf(crop("1", "tomato", 2026), crop("2", "tomato", 2025), crop("3", "pea", 2025), crop("4", "tomato", 2022)))
        assertEquals(listOf(2026, 2025), bed.repeated(crop("", "tomato", 2027), 3))
        assertEquals(listOf(2026, 2025, 2022), bed.repeated(crop("", "tomato", 2027), 5))
        assertEquals(emptyList<Int>(), bed.repeated(crop("", "tomato", 2027), 0))
        assertEquals(listOf(2025), bed.repeated(bed.crops[0], 3))
        assertEquals("10 mar – ${day("2026-07-01").short()}", crop("", "", 2026, "2026-03-10", "2026-07-01").days)
        assertEquals(listOf(true, true, false), listOf(crop("", "", 2027), crop("", "", 2026, "2026-07-01"), crop("", "", 2026)).map { it.isPlanned(day("2026-06-01")) })

        val area = Area("front", "Przód", 5, 4)
        assertEquals(Bed.Place(1.4, 1.0, 1.2, 2.0), placeAround(2.0, 2.0, 1.2, 2.0, area))
        assertEquals(Bed.Place(3.8, 0.0, 1.2, 4.0), placeAround(5.0, 0.0, 1.2, 9.0, area))
    }

    @Test
    fun `plants standing in a bed can be added to its history`() {
        fun plant(id: String, species: String, x: Double, on: String) = Plant(id, "front", species, x, 1.5, 0.5, day(on))
        val bed = Bed("b", "front", "Skrzynia", Bed.Place(1.0, 1.0, 1.2, 0.8), listOf(Crop("1", "b", "tomato", 2026)))
        val garden = SAMPLE.garden.copy(plants = listOf(plant("p", "basil", 1.5, "2026-05-10"), plant("q", "basil", 2.0, "2026-05-10"), plant("r", "basil", 3.0, "2026-05-10"), plant("s", "tomato", 1.2, "2026-05-01")), archivedPlants = emptyList())
        val (crop, count) = SAMPLE.copy(garden = garden).plantsWithoutCrop(bed).single()
        assertEquals(listOf("basil", 2026, day("2026-05-10"), 2), listOf(crop.speciesId, crop.year, crop.grownFrom, count))
    }

    @Test
    fun `square metres of the sections`() {
        fun cells(vararg at: Pair<Int, Int>) = at.map { (row, col) -> CellPosition(row, col) }
        val sections = listOf(
            GardenSection("a", 1, "Warzywnik", listOf(GardenSection.Place("front", cells(0 to 0, 0 to 1, 1 to 1)))),
            GardenSection("b", 2, null, listOf(GardenSection.Place("front", cells(3 to 3)))),
        )
        assertEquals(listOf("1. Warzywnik", "Strefa 2"), sections.map { it.title })
        assertEquals(listOf("a", "a", null, "b", null), listOf(sections.at("front", 0.5, 0.5), sections.at("front", 1.9, 1.9), sections.at("front", 0.5, 1.5), sections.at("front", 3.0, 3.0), sections.at("back", 0.5, 0.5)).map { it?.id })
        // One of the first goes to the second; what the second no longer has is in none.
        val moved = sections.marked("b", "front", cells(0 to 1, 3 to 4).toSet())
        assertEquals(listOf(cells(0 to 0, 1 to 1), cells(0 to 1, 3 to 4)), moved.map { it.cellsOn("front") })
        assertEquals(emptyList<GardenSection.Place>(), moved.marked("b", "front", emptySet())[1].places)
        assertEquals(listOf("front", "back"), sections.marked("a", "back", cells(0 to 0).toSet())[0].places.map { it.areaId })
        assertEquals(6, border(cells(0 to 0, 0 to 1)).size)
        assertEquals(listOf(3, 1, 1), pieces(cells(0 to 0, 3 to 3, 1 to 1, 0 to 1, 4 to 4)).map { it.size })

        // Two of a species in different sections, and one in none.
        val plants = listOf("in-a" to 0.5, "in-b" to 3.5, "out" to 8.0).map { (id, at) -> Plant(id, "front", "lavender-s", at, at, 1.0) }
        val snapshot = Snapshot(SAMPLE.garden.copy(plants = plants, sections = sections), emptyList(), emptyList())
        fun suggested(section: String?, before: String?, now: String?) = snapshot.suggestedSection(section, Subject("lavender-s", before), Subject("lavender-s", now))
        assertEquals("a", suggested(null, null, "in-a"))
        assertEquals("b", suggested("a", "in-a", "in-b"))
        assertNull(suggested("a", "in-a", null))
        assertNull(suggested("a", "in-a", "out"))
        assertEquals("b", suggested("b", "in-a", null))

        val shown = listOf("a", "b", null).mapIndexed { i, section -> ShownPhoto(Photo("$i", takenOn = day("2026-05-01"), sectionId = section), null) }
        assertEquals(listOf(3, 1, 1), listOf(null, "a", NO_SECTION).map { shown.inSection(it).size })
    }

    @Test
    fun `a species grows where its plants stand and where it was put`() {
        val (vegetables, second) = SAMPLE.garden.sections
        fun names(garden: Garden, species: String) = garden.sectionsOf(garden.species.first { it.id == species }).map { it.id }
        assertEquals(listOf("z2"), names(SAMPLE.garden, "lavender-s"))
        val garden = SAMPLE.garden.copy(species = SAMPLE.garden.species.map { if (it.id == "lavender-s" || it.id == "basil-s") it.copy(sectionIds = listOf("z2", "z1")) else it })
        assertEquals(listOf("z1", "z2"), names(garden, "lavender-s"))
        // Lavender stands in the second one.
        assertEquals(listOf(listOf("lavender-s", "basil-s"), listOf("basil-s")), listOf(vegetables, second).map { s -> garden.withoutPlace(s).map { it.id } })
        val photos = listOf("z1", "z2", null).mapIndexed { i, section -> ShownPhoto(Photo("$i", "lavender-s", takenOn = day("2026-05-01"), sectionId = section), null) }
        assertEquals(listOf("z1"), SAMPLE.garden.sectionsFromPhotos(SAMPLE.garden.species[1], photos).map { it.id })
        // On the list of what grows there, and opened as a species, which is where its sections are.
        val row = speciesRows(SAMPLE.copy(garden = garden), emptyList(), "back", "").first { it.species.id == "basil-s" }
        assertTrue(row.grows)
        assertNull(row.subject.plantId)
    }

    @Test
    fun `dates are short, with the year only when it isn't this one`() {
        val today = day("2026-12-27")
        assertEquals("12 paź", day("2026-10-12").short(today))
        assertEquals("12 paź 2025", day("2025-10-12").short(today))
        assertEquals("12 paź 2025", day("2025-10-12").relative(today))
        assertEquals("1 sty 2027", day("2027-01-01").short(today))
    }

    @Test
    fun `what happened to a mark on its day depends on what it is`() {
        fun came(name: String, kind: PlantKind = PlantKind.Structure) = Species("s", name, "", kind).came
        assertEquals("Posadzono", came("Kompostownica", PlantKind.Tree))
        assertEquals("Zaobserwowano", came("Smardz", PlantKind.Fungus))
        assertEquals(listOf("Zamontowano", "Zamontowano", "Założono", "Zainstalowano", "Dodano", "Dodano"), listOf("Kran z wodą", "Duży zbiornik", "Kompostownik", "Robot koszący", "Ekran", "Ławka").map { came(it) })
        val bin = Species("s", "Kompostownik", "", PlantKind.Structure)
        assertEquals("Założono 12 paź 2025", bin.since(day("2025-10-12"), day("2026-12-27")))
        assertNull(bin.since(null))
    }

    @Test
    fun `how many plants there are is only what the user said`() {
        val lavender = SAMPLE.garden.species.first { it.id == "lavender-s" }
        fun text(garden: Garden, vararg counts: Pair<String, Int>) =
            garden.plantsText(lavender.copy(sectionIds = counts.map { it.first }, plantCounts = counts.map { PlantCount(it.first, it.second) }))
        assertNull(text(SAMPLE.garden))
        // One of the marks is outside sections.
        assertEquals("co najmniej 50 roślin", text(SAMPLE.garden, "z2" to 50))
        val inside = SAMPLE.garden.copy(plants = SAMPLE.garden.plants.filter { it.id != "l3" })
        assertEquals(listOf("50 roślin", "52 rośliny", "co najmniej 2 rośliny"), listOf(text(inside, "z2" to 50), text(inside, "z2" to 50, "z1" to 2), text(inside, "z1" to 2)))
    }

    @Test
    fun `seasons of the calendar, with a winter over two years`() {
        // Every day belongs to one season, also in a leap year, and the days of each follow one another.
        for (year in 2023..2028) for (season in Season.entries) {
            val (first, last) = season.days(year)
            val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
            assertTrue(days.all { it.season == season && it.seasonYear == year })
            assertTrue(first.minusDays(1).season != season && last.plusDays(1).season != season)
        }
        assertEquals(Season.Winter to 2027, day("2028-02-29").let { it.season to it.seasonYear })
        assertEquals(listOf("wiosna · 21.03–21.06", "lato · 22.06–22.09", "jesień · 23.09–21.12", "zima · 22.12–20.03"), Season.entries.map { it.dated(null) })
        assertEquals("Zima 2026/2027 · 22.12.2026–20.03.2027", Season.Winter.dated(2026))
        assertEquals("jesień, zima", seasonsOf(listOf(day("2026-12-30"), day("2026-12-05"))))
        // The same days in the gallery and in the journal, of photos and of work.
        val days = listOf("2025-12-22", "2026-12-21", "2026-12-22", "2027-01-01", "2027-03-20", "2027-03-21").map(::day)
        val photos = days.map { ShownPhoto(Photo("$it", "", takenOn = it)) }
        val garden = SAMPLE.copy(tasks = days.map { SAMPLE.tasks.first().copy(id = "w$it", dueOn = it, doneOn = it) })
        fun both(filter: PhotoFilter): List<LocalDate> {
            val shown = garden.photosOf(photos, filter).map { it.photo.takenOn }
            val journal = garden.journal(photos, filter, day("2027-04-01"))
            assertEquals(shown, journal.filter { it.photos.isNotEmpty() }.map { it.day }.sorted())
            assertEquals(shown, journal.filter { one -> one.entries.any { it is Entry.Work } }.map { it.day }.sorted())
            return shown
        }
        assertEquals(days.subList(2, 5), both(PhotoFilter(season = Season.Winter, year = 2026)))
        assertEquals(listOf(days[0]) + days.subList(2, 5), both(PhotoFilter(season = Season.Winter)))
        assertEquals(listOf(days[1]), both(PhotoFilter(season = Season.Autumn)))
        assertEquals(listOf(days[5]), both(PhotoFilter(season = Season.Spring, year = 2027)))
        assertEquals(days.subList(3, 6), both(PhotoFilter(year = 2027)))
    }

    @Test
    fun `filters of photos work together`() {
        val photos = listOf(
            Photo("a", "lavender-s", takenOn = day("2026-05-01"), notes = "Przycięta", sectionId = "z2"),
            Photo("b", "lavender-s", takenOn = day("2025-05-20")),
            Photo("c", "", takenOn = day("2025-06-01"), sectionId = "z1"),
            Photo("d", "", takenOn = day("2024-06-01"), notes = "Śnieg"),
            Photo("e", "", takenOn = day("2024-06-01"), productId = "p1"),
        ).map { ShownPhoto(it) }
        fun ids(filter: PhotoFilter) = SAMPLE.photosOf(photos, filter).joinToString("") { it.photo.id }
        assertEquals("abcd", ids(PhotoFilter()))
        assertEquals(listOf("ab", "b", "cd"), listOf(PhotoFilter(month = 5), PhotoFilter(month = 5, year = 2025), PhotoFilter(month = 6)).map(::ids))
        assertEquals(listOf("bd", "cd", "d", "b"), listOf(PhotoFilter(section = NO_SECTION), PhotoFilter(species = NO_PLANT), PhotoFilter(section = NO_SECTION, species = NO_PLANT), PhotoFilter(section = NO_SECTION, species = "lavender-s")).map(::ids))
        // A season of every year, of one, and narrowed to a month.
        assertEquals(listOf("abcd", "bc", "", "ab", "cd"), listOf(PhotoFilter(season = Season.Spring), PhotoFilter(season = Season.Spring, year = 2025), PhotoFilter(season = Season.Summer), PhotoFilter(season = Season.Spring, month = 5), PhotoFilter(season = Season.Spring, month = 6)).map(::ids))
        assertEquals("zzwwwllljjjz", (1..12).joinToString("") { LocalDate.of(2026, it, 28).season.label.take(1) })
        // A name, a note without its accents, and a section.
        assertEquals(listOf("ab", "a", "d", "c", ""), listOf("lawenda", "przycieta law", "snieg", "warzywnik", "róża").map { ids(PhotoFilter(search = it)) })
        val filter = PhotoFilter("x", 2025, Season.Summer, 6, NO_SECTION, NO_PLANT)
        assertEquals(listOf("„x”", "Lato 2025 · 22.06.2025–22.09.2025", "czerwiec", "Bez oznaczeń"), SAMPLE.partsOf(filter).map { it.label })
        assertEquals(PhotoFilter("x", 2025, Season.Summer, 6), SAMPLE.partsOf(filter).last().without)
        assertEquals(PhotoFilter(section = "z1"), SAMPLE.stillThere(PhotoFilter(section = "z1", species = "gone")))
    }

    @Test
    fun `what differs between two plans`() {
        val now = SAMPLE.garden.plan()
        assertTrue(planChanges(now, now, "front").none)
        val plants = now.plants.filter { it.id != "l3" }.map { if (it.id == "apple") it.copy(x = 7.0) else if (it.id == "l1") it.copy(speciesId = "rose-s") else it }
        val before = now.copy(sections = now.sections.drop(1), plants = plants + Plant("old", "front", "tomato-s", 1.0, 1.0, 1.0))
        val changes = planChanges(before, now, "front")
        assertEquals(listOf(listOf("l3"), listOf("old"), listOf("apple"), listOf("l1")), listOf(changes.added, changes.removed, changes.moved, changes.renamed).map { all -> all.map { it.id } })
        assertEquals("nowa ${now.sections[0].title}", changes.sections.first())
        assertTrue(planChanges(before, now, "back").changed.isEmpty())
        assertEquals("🍎 Jabłoń, 🪻 Lawenda × 3", now.names(now.plants.filter { it.areaId == "front" }))
    }

    @Test
    fun `the plan is compared with the last version of an earlier year`() {
        val versions = listOf("2027-03-01", "2026-12-20", "2026-05-01", "2025-06-01").map { PlanVersion(it, LocalDate.parse(it)) }
        assertEquals("2026-12-20", versions.toCompareWith(2027)?.id)
        assertEquals("2027-03-01", versions.take(1).toCompareWith(2027)?.id)
        assertNull(emptyList<PlanVersion>().toCompareWith(2027))
    }

    @Test
    fun `an unrecognised plant goes by its temporary name`() {
        val unknown = Plant("u", "front", "lavender-s", 1.0, 1.0, 1.0, toIdentify = true, temporaryName = "Fioletowe")
        val garden = SAMPLE.copy(garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + unknown))
        assertEquals(listOf(unknown), garden.toIdentify)
        assertEquals("🪻 Fioletowe", garden.nameOf(Subject("lavender-s", "u")))
        val known = garden.copy(garden = garden.garden.copy(plants = SAMPLE.garden.plants + unknown.copy(toIdentify = false)))
        assertEquals("🪻 Lawenda", known.labelOf(known.garden.plants.last()))
        assertEquals("🪻 Lawenda Hidcote", known.labelOf(known.garden.plants.last().copy(variety = "Hidcote")))
    }

    @Test
    fun `plants to identify keep their numbers and order`() {
        fun tree(id: String, number: Int, y: Double, waits: Boolean = true) = Plant(id, "back", "apple-s", 2.0, y, 1.0, toIdentify = waits, identifyNumber = number)
        fun of(vararg trees: Plant) = SAMPLE.copy(garden = SAMPLE.garden.copy(plants = trees.toList()))
        val all = of(tree("c", 9, 30.0), tree("a", 1, 30.0), tree("b", 4, 30.0))
        assertEquals(listOf("Drzewko 01", "Drzewko 04", "Drzewko 09"), all.toIdentify.map(all::numbered))
        assertEquals("b", all.nextToIdentify(all.toIdentify[0])?.id)
        assertEquals("a", all.nextToIdentify(all.toIdentify[2])?.id)
        val left = of(tree("c", 9, 30.0), tree("a", 1, 30.0, waits = false))
        assertEquals(listOf("Drzewko 09"), left.toIdentify.map(left::numbered))
        assertNull(left.nextToIdentify(left.toIdentify[0]))
    }

    @Test
    fun `the history of a tool has the work done with it`() {
        val mower = SAMPLE.equipment.first { it.id == "q2" }
        val day = mower.entries.first().doneOn
        val mowing = Task("m1", TaskKind.Other, "Koszenie. Trawnik.", dueOn = day, doneOn = day.plusDays(1), equipmentId = "q2", cost = 5.0)
        val garden = SAMPLE.copy(tasks = listOf(mowing, mowing.copy(id = "m2", doneOn = null), mowing.copy(id = "m3", equipmentId = "q1")))
        assertEquals(listOf(day.plusDays(1), day, day.plusDays(12).minusYears(1)), garden.historyOf(mower).map { it.day })
        assertEquals(110.5, garden.historyOf(mower).sumOf { it.cost ?: 0.0 }, 0.001)
        // The end of the warranty is in the calendar, until the tool is retired.
        val end = mower.warrantyUntil!!
        assertEquals(listOf("🛡️ Kosiarka"), garden.entries(end, end, end.minusDays(20)).map(garden::brief))
        assertTrue(mower.warrantyEnds(end.minusDays(30)) && !mower.warrantyEnds(end.minusDays(31)) && !mower.warrantyEnds(end.plusDays(1)))
        val retired = garden.copy(equipment = listOf(mower.copy(status = EquipmentStatus.Retired)))
        assertEquals(emptyList<Entry>(), retired.entries(end, end, end))
        assertEquals(3, retired.historyOf(retired.equipment[0]).size)
        // Its photos are kept apart from those of the garden.
        val photos = shownPhotos(garden, emptyList())
        assertEquals(listOf("f-mower"), photos.of(Subject(""), About(equipmentId = "q2")).map { it.photo.id })
        assertFalse(garden.photosOf(photos, PhotoFilter()).any { it.photo.id == "f-mower" })
        assertEquals(listOf("Grabki", "Kosiarka", "Stary sekator"), garden.equipmentLike("", null, null).map { it.name })
        assertEquals(listOf("Kosiarka"), garden.equipmentLike("szopa", EquipmentCategory.Machine, EquipmentStatus.Working).map { it.name })
        assertEquals(listOf("1299,50 zł", "40 zł"), listOf(1299.5, 40.0).map(::money))
        assertEquals("hand_tool", EquipmentCategory.HandTool.id())
    }

    @Test
    fun `one-letter words are tied to the next one`() {
        fun shown(text: String) = tied(text).replace('\u00A0', '_')
        assertEquals("Zapisz narzędzia i_maszyny z_ogrodu", shown("Zapisz narzędzia i maszyny z ogrodu"))
        assertEquals("W_ogrodzie i_w_„U_cioci”, a_o_reszcie później", shown("W ogrodzie i w „U cioci”, a o reszcie później"))
        // Neither ends of longer words nor single letters that stand for something else.
        for (text in listOf("Róża i", "sekator ma 3 l", "wódz ogrodu", "Witamina C w", "a. pierwszy")) assertEquals(text, shown(text))
    }

    @Test
    fun `where drip lines and watered patches are`() {
        fun line(kind: WaterLineKind, vararg points: Pair<Double, Double>) = WaterLine("w", "front", "c", kind, points.map { LinePoint(it.first, it.second) })
        val pipe = line(WaterLineKind.Drip, 0.0 to 0.0, 4.0 to 0.0, 4.0 to 2.0)
        assertEquals(6.0, pipe.length, 1e-9)
        assertEquals(LinePoint(3.0, 0.0), pipe.middle)
        assertEquals(1.0, pipe.distance(2.0, 1.0), 1e-9)
        assertFalse(pipe.has(3.0, 0.5))
        // An L: its empty corner isn't watered.
        val patch = line(WaterLineKind.Watered, 0.0 to 0.0, 4.0 to 0.0, 4.0 to 1.0, 1.0 to 1.0, 1.0 to 4.0, 0.0 to 4.0)
        assertTrue(patch.has(0.5, 3.0) && patch.has(3.0, 0.5) && !patch.has(3.0, 3.0))
    }

    @Test
    fun `a circuit waters whole sections and beds, each on its own`() {
        fun cells(rows: IntRange, columns: IntRange) = rows.flatMap { r -> columns.map { c -> CellPosition(r, c) } }
        fun rectangle(id: String, x: Double, y: Double, width: Double, height: Double, circuit: String = "c") =
            WaterLine(id, "front", circuit, WaterLineKind.Watered, listOf(LinePoint(x, y), LinePoint(x + width, y), LinePoint(x + width, y + height), LinePoint(x, y + height)))
        val beds = listOf(Bed("b1", "front", "Pałac", Bed.Place(2.0, 5.0, 3.0, 4.0)), Bed("b2", "front", "☀️", Bed.Place(2.0, 1.5, 3.0, 1.0)), Bed("b3", "front", "Skrzynia", Bed.Place(2.0, 3.5, 3.0, 1.0)))
        // The first section goes around the greenhouse; the second has a hole, in which the third is.
        val sections = listOf(
            GardenSection("s1", 1, "Pałac", listOf(GardenSection.Place("front", cells(0..9, 1..5) - cells(0..0, 1..2).toSet()))),
            GardenSection("s2", 2, places = listOf(GardenSection.Place("front", cells(0..5, 10..15) - cells(2..3, 12..13).toSet()))),
            GardenSection("s3", 3, places = listOf(GardenSection.Place("front", cells(2..3, 12..13)))),
        )
        val area = Area("front", "Przód", 24, 12, cells(5..8, 2..4).map { Cell(it.row, it.col, Zone.Greenhouse) })
        val snapshot = SAMPLE.copy(garden = SAMPLE.garden.copy(areas = listOf(area), sections = sections), beds = beds)
        val ground = WaterableGround(snapshot, area)
        val other = rectangle("other", 1.0, 0.0, 5.0, 10.0, "c2")
        val before = Utilities(listOf(WaterCircuit("c", 3), WaterCircuit("c2", 4)), lines = listOf(rectangle("w1", 2.0, 5.0, 3.0, 4.0), rectangle("w2", 2.0, 1.5, 3.0, 1.0), rectangle("w3", 2.0, 3.5, 3.0, 1.0), other))
        fun Utilities.state() = Watering(ground, this, "c").let { w -> ground.sections.map { w.of(it) } + ground.beds.map { w.has(it) } }
        fun Utilities.mine() = lines.filter { it.circuitId == "c" }
        fun Utilities.section(i: Int, on: Boolean) = Watering(ground, this, "c").with(ground.sections[i], on)
        fun Utilities.bed(i: Int, on: Boolean) = Watering(ground, this, "c").with(ground.beds[i], on)
        val three = listOf(Share.None, Share.None, Share.None, true, true, true)
        assertEquals(three, before.state())
        assertEquals(18.0, before.mine().wateredMetres(), 1e-9)
        assertEquals(
            listOf(WateredPlace("Pałac (szklarnia, 12 m²)", "1. Pałac"), WateredPlace("☀️ (skrzynia lub grządka, 3 m²)", "1. Pałac"), WateredPlace("Skrzynia (skrzynia, 3 m²)", "1. Pałac")),
            snapshot.placesOf(before.mine()),
        )
        // The whole section on and off again leaves the beds.
        val whole = before.section(0, true)
        assertEquals(listOf(Share.Whole, Share.None, Share.None, true, true, true), whole.state())
        assertEquals(48.0, whole.mine().wateredMetres(), 1e-9)
        assertEquals("1. Pałac (cała strefa, 48 m²)", snapshot.placesOf(whole.mine()).first().name)
        assertEquals(before, whole.section(0, false))
        // Beds are chosen on their own also inside a watered section.
        assertEquals(listOf(Share.Whole, Share.None, Share.None, true, false, true), whole.bed(1, false).state())
        assertEquals(listOf(Share.None, Share.None, Share.None, true, false, true), whole.bed(1, false).section(0, false).state())
        assertEquals(three, before.bed(2, false).bed(2, true).state())
        // A section with a hole takes more than one outline, and none of them covers what is inside.
        val ring = before.section(1, true)
        assertEquals(listOf(Share.None, Share.Whole, Share.None, true, true, true), ring.state())
        assertEquals(18.0 + 32, ring.mine().wateredMetres(), 1e-9)
        assertEquals(before, ring.section(1, false))
        // One patch over everything is cut, and the beds under it stay.
        val all = Utilities(before.circuits, lines = listOf(rectangle("big", 0.0, 0.0, 16.0, 10.0), other))
        assertEquals(listOf(Share.Whole, Share.Whole, Share.Whole, false, false, false), all.state())
        val left = all.section(1, false)
        assertEquals(listOf(Share.Whole, Share.None, Share.Whole, false, false, false), left.state())
        assertEquals(160.0 - 32, left.mine().wateredMetres(), 1e-9)
        assertTrue(other in left.lines && left.lines.all { it.points.size in 3..500 })
        // Part of a section, drawn by hand over two beds.
        val part = Utilities(before.circuits, lines = listOf(rectangle("p", 2.0, 1.5, 3.0, 3.0)))
        assertEquals(listOf(Share.Part, Share.None, Share.None, false, true, true), part.state())
        assertEquals(listOf(Share.Part, Share.None, Share.None, false, false, true), part.bed(1, false).state())
        assertEquals(listOf(Share.Whole, Share.None, Share.None, false, true, true), part.section(0, true).state())
    }

    @Test
    fun `only changes of water and power are sent`() {
        val pipe = WaterLine("w", "front", "c1", WaterLineKind.Drip, listOf(LinePoint(0.0, 0.0), LinePoint(1.0, 0.0)))
        val before = Utilities(listOf(WaterCircuit("c1", 1), WaterCircuit("c2", 3)), listOf(UtilityPoint("u", UtilityKind.Tap, areaId = "front", x = 1.0, y = 1.0)), listOf(pipe))
        assertEquals(2, before.freeNumber)
        assertEquals(0, before.changesSince(before).size)
        assertEquals(UtilityChanges(listOf("c1"), emptyList(), emptyList(), listOf(pipe.copy(circuitId = null))), before.without("c1").changesSince(before))
    }

    @Test
    fun `a linked tap is where its mark is`() {
        val linked = SAMPLE.copy(utilities = Utilities(points = listOf(UtilityPoint("u1", UtilityKind.Tap, plantId = "apple", areaId = "back", x = 0.0, y = 0.0), UtilityPoint("u2", UtilityKind.Tank, plantId = "rose", areaId = "front", x = 4.0, y = 9.0))))
        // The rose is in the archive.
        assertEquals(listOf(listOf("front", 4.0, 3.0)), linked.utilitiesNow().points.map { listOf(it.areaId, it.x, it.y) })
    }

    @Test
    fun `everything in the garden is found by its words`() {
        val index = Index(SAMPLE, shownPhotos(SAMPLE, emptyList()))
        fun found(query: String) = index.find(query).mapValues { (_, all) -> all.map { it.key } }
        assertEquals(emptyMap<Module, List<String>>(), found(" l "))
        assertEquals(listOf("lavender-s"), found("LAWEND")[Module.Plants])
        // A note of a plant, not of its species.
        assertEquals(mapOf(Module.Plants to listOf("apple")), found("dziadka"))
        assertEquals(mapOf(Module.Photos to listOf("e1")), found("trawie szron"))
        assertEquals(listOf("o2"), found("zwiniete liscie")[Module.Health])
        assertEquals(listOf("nettle"), found("skrzyp pokrzyw")[Module.Products].orEmpty() + found("pokrzyw")[Module.Products].orEmpty())
        // Named so before those that only mention it; the retired one is still found.
        assertEquals(setOf(Module.Works, Module.Equipment, Module.Shopping), found("sekator").keys)
        assertEquals(listOf("i2"), found("sekator")[Module.Shopping])
        assertEquals(listOf("z1"), found("strefa 1")[Module.Sections])
        assertEquals(listOf("s2"), found("jez")[Module.Journal])
    }

    @Test
    fun `a forecast is old after an hour, also by a clock set back`() {
        val at = Instant.parse("2026-12-27T12:00:00Z")
        val coming = Coming("g1", Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"), at.toEpochMilli())
        val hour = Duration.ofHours(1)
        assertFalse(coming.olderThan(hour, at.plusSeconds(3599)))
        assertTrue(coming.olderThan(hour, at.plusSeconds(3600)))
        assertTrue(coming.olderThan(hour, at.minusSeconds(60)))
        assertTrue(coming.copy(at = null).olderThan(hour, at))
        val time = LocalDate.of(2026, 12, 27).atTime(9, 5)
        assertEquals("9:05", time.moment(LocalDate.of(2026, 12, 27)))
        assertEquals("27 gru, 9:05", time.moment(LocalDate.of(2026, 12, 28)))
    }

    @Test
    fun `the number of a circuit is written inside its outline, also of one like an L`() {
        fun outline(vararg points: Pair<Double, Double>) = WaterLine("w", "front", "c", WaterLineKind.Watered, points.map { LinePoint(it.first, it.second) })
        val l = outline(0.0 to 0.0, 6.0 to 0.0, 6.0 to 1.0, 1.0 to 1.0, 1.0 to 6.0, 0.0 to 6.0)
        assertFalse(l.has(l.middle.x, l.middle.y))
        val spots = l.spots()
        assertTrue(spots.size > 3)
        for ((x, y) in spots) assertTrue("$x $y", l.has(x, y))
        // The best one is the farthest from the edges.
        assertTrue(l.distance(spots[0].x, spots[0].y) >= 0.4)
        val pipe = WaterLine("p", "front", "c", WaterLineKind.Drip, listOf(LinePoint(0.0, 0.0), LinePoint(10.0, 0.0)))
        assertEquals(LinePoint(5.0, 0.0), pipe.spots().first())
        assertTrue(pipe.spots().size > 3)
    }

    @Test
    fun `a year counts each thing once, and tells none from unknown`() {
        val day = LocalDate.of(2025, 5, 10)
        val mower = Equipment(
            "m", "Kosiarka", EquipmentCategory.Machine, boughtOn = day, price = 1000.0,
            entries = listOf(Equipment.Entry("e1", EntryKind.Maintenance, day, "Ostrzenie noża", 80.0), Equipment.Entry("e2", EntryKind.Maintenance, day, "Czyszczenie")),
        )
        val garden = SAMPLE.copy(
            garden = SAMPLE.garden.copy(
                species = listOf(Species("rose", "Róża", "🌹", PlantKind.Flower)), archivedPlants = emptyList(),
                plants = List(3) { Plant("r${it + 1}", "front", "rose", 1.0, 1.0, 1.0, if (it < 2) day else null) },
            ),
            months = emptyList(),
            tasks = listOf(
                Task("spray", TaskKind.Spraying, plantId = "r1", dueOn = day, doneOn = day),
                Task("other rose", TaskKind.Spraying, plantId = "r2", dueOn = day, doneOn = day),
                Task("planting", TaskKind.Planting, speciesId = "rose", dueOn = day, doneOn = day),
                Task("service", TaskKind.Other, "Ostrzenie", equipmentId = "m", dueOn = day, doneOn = day, cost = 80.0),
                Task("fence", TaskKind.Other, "Płot", dueOn = day, doneOn = day.plusDays(1), cost = 20.5),
                Task("open", TaskKind.Watering, dueOn = day),
            ),
            health = Health(uses = listOf(Treatment("u", doneOn = day, speciesId = "rose", plantId = "r1"))),
            equipment = listOf(mower),
        )
        val year = garden.summaryOf(2025)
        assertEquals(listOf("fence", "other rose", "service"), year.works!!.map { it.id })
        assertEquals(1, year.treatments!!.size)
        assertEquals(2, year.marks)
        assertNull(year.plants)
        assertEquals(1, year.undated)
        assertEquals(1100.5, year.spent!!, 0.001)
        assertEquals(1, year.unpriced)

        val before = garden.summaryOf(2024)
        assertEquals(listOf(null, null, null), listOf(before.workCount, before.marks, before.spent))
        val after = garden.summaryOf(2026)
        assertEquals(listOf<Any?>(0, 0, 0.0), listOf(after.workCount, after.marks, after.spent))
        assertEquals(listOf(2026, 2025), garden.yearsWritten(LocalDate.of(2026, 1, 1)))
    }

    @Test
    fun `the kind of work is told by its words`() {
        val told = listOf("Podlać pomidory", "trzeba zasilić róże", "Wysiać rzodkiewkę", "zebrać jabłka", "Naprawić siatkę", "Umyć zbiornik", "Ustawić sadzonki", "Posadź czosnek").map(::kindIn)
        assertEquals(listOf(TaskKind.Watering, TaskKind.Fertilizing, TaskKind.Sowing, TaskKind.Harvesting, null, null, null, TaskKind.Planting), told)
    }

    @Test
    fun `plants close together are one group`() {
        fun plant(id: String, x: Double) = Plant(id, "a", "s", x, 1.0, 1.0)
        val plants = listOf(plant("a", 0.0), plant("b", 1.0), plant("c", 5.0), plant("d", 5.5), plant("e", 9.0))
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")), together(plants, 1.5).map { group -> group.plants.map { it.id } })
        assertEquals(0.5, together(plants, 1.5)[0].x, 0.0)
        assertEquals(5, together(plants, 0.3).size)
        assertEquals(1, together(plants, 20.0).size)
    }

    @Test
    fun `all of the plan stays as large as it fits`() {
        val camera = PlanCamera(PlanView(Area("a", "A", 10, 20), false))
        val (whole, short) = IntSize(1000, 2000) to IntSize(1000, 1000)
        // Shown while a panel took half of the screen.
        camera.resized(short)
        val small = camera.scale
        camera.resized(whole)
        assertEquals(small * 2, camera.scale, 0.01f)
        // The panel covers some of it again, and nothing gets smaller.
        camera.resized(short)
        assertEquals(small * 2, camera.scale, 0.01f)
        camera.resized(whole)
        // Come back to from a place shown closely.
        val before = camera.shown(false, false)
        camera.centreOn(3.0, 4.0)
        camera.resized(short)
        camera.put(before)
        assertEquals(small, camera.scale, 0.01f)
        camera.resized(whole)
        assertEquals(small * 2, camera.scale, 0.01f)
        // Moved by the user, it stays as they left it.
        camera.zoom(Offset(500f, 500f), Offset.Zero, 3f)
        val close = camera.scale
        camera.resized(short)
        camera.resized(whole)
        assertEquals(close, camera.scale, 0.01f)
    }

    @Test
    fun `all of a section is shown above its panel`() {
        val camera = PlanCamera(PlanView(Area("a", "A", 40, 40), false))
        val cells = (5..34).map { CellPosition(it, 2) }
        camera.resized(IntSize(1000, 2000))
        camera.show(cells)
        camera.resized(IntSize(1000, 1200))
        val (top, bottom) = camera.toScreen(2.0, 5.0) to camera.toScreen(3.0, 35.0)
        assertTrue(top.x >= 0 && top.y > 0 && bottom.x <= 1000 && bottom.y < 1200)
        assertTrue(bottom.y - top.y > 1000)
    }

    @Test
    fun `what happens in the sky is not work`() {
        fun task(id: String, notes: String) = Task(id, TaskKind.Other, notes, dueOn = LocalDate.of(2027, 2, 20))
        val moon = task("moon", "🌕 Półcieniowe zaćmienie Księżyca w Rybniku – noc z 20 na 21 lutego. Początek 20.02 o 22:12, maksimum 21.02 o 00:12, koniec o 02:13. Czas lokalny.")
        val sun = task("sun", "Częściowe zaćmienie Słońca w Gliwicach – początek 10:19, maksimum 11:19, koniec 12:21. Używaj okularów do zaćmień.")
        val spring = task("spring", "🌱 Równonoc wiosenna – początek astronomicznej wiosny o 21:24 czasu polskiego.")
        val works = listOf(
            task("w1", "Okryć rośliny przed zaćmieniem Księżyca."), task("w2", "Przygotować teleskop na zaćmienie Słońca"), task("w3", "Zamówić deski."),
            spring.copy(id = "w4", speciesId = "apple-s"), spring.copy(id = "w5", kind = TaskKind.Sowing),
        )
        val garden = SAMPLE.copy(garden = SAMPLE.garden.copy(location = Location("Rybnik", 50.1, 18.5, "Europe/Warsaw")), tasks = works + moon + sun + spring).withoutSky()
        assertEquals(works, garden.tasks)
        assertEquals(listOf("moon", "sun", "spring"), garden.sky.map { it.id })
        val (first, second, third) = garden.sky.map { garden.skyEvent(it)!! }
        assertEquals(listOf("🌕", "Półcieniowe zaćmienie Księżyca", "Rybnik", "początek 22:12, maksimum 00:12, koniec 02:13"), listOf(first.icon, first.name, first.place, first.hours))
        assertEquals(listOf("☀️", "Częściowe zaćmienie Słońca", "w Gliwicach", "początek 10:19, maksimum 11:19, koniec 12:21"), listOf(second.icon, second.name, second.place, second.hours))
        assertEquals(listOf("🌱", "Równonoc wiosenna", null, "początek 21:24"), listOf(third.icon, third.name, third.place, third.hours))
        val entries = garden.entries(moon.dueOn, moon.dueOn, moon.dueOn).filter(garden::isSky)
        assertEquals(3, entries.size)
        assertEquals(listOf("🌕 Zaćmienie Księżyca", "🌕 Zaćmienie", "Zaćmienie"), garden.labels(entries[0]))
        // The same written down as an event.
        assertTrue(garden.isSky(Entry.Occasion(GardenEvent("e", "zaćmienie księżyca", moon.dueOn))))
        assertFalse(garden.isSky(Entry.Occasion(GardenEvent("e", "Składanie szklarni 1", moon.dueOn))))
        assertEquals(listOf("🌰 Pomidory", "Siew"), garden.labels(Entry.Work(moon.dueOn, Task("s", TaskKind.Sowing, "Pomidory – w domu", dueOn = moon.dueOn))))
    }
}
