package com.mwalczak.garden

import com.mwalczak.garden.data.Area
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Cell
import com.mwalczak.garden.data.CellPosition
import com.mwalczak.garden.data.CheckResult
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.Diagnosis
import com.mwalczak.garden.data.DocumentKind
import com.mwalczak.garden.data.EntryKind
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentCategory
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.Forecast
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.GardenSection
import com.mwalczak.garden.data.GrowingHints
import com.mwalczak.garden.data.Health
import com.mwalczak.garden.data.MonthWork
import com.mwalczak.garden.data.MonthWorks
import com.mwalczak.garden.data.MoonAdvice
import com.mwalczak.garden.data.Occurrence
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantCheck
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Problem
import com.mwalczak.garden.data.ProblemKind
import com.mwalczak.garden.data.Product
import com.mwalczak.garden.data.ProductCategory
import com.mwalczak.garden.data.Season
import com.mwalczak.garden.data.SeasonNote
import com.mwalczak.garden.data.Severity
import com.mwalczak.garden.data.ShoppingItem
import com.mwalczak.garden.data.ShoppingKind
import com.mwalczak.garden.data.Sighting
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Stage
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.Treatment
import com.mwalczak.garden.data.TreatmentEffect
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.Zone
import java.time.LocalDate

private val today: LocalDate = LocalDate.now()

private fun cells(rows: IntRange, cols: IntRange) = rows.flatMap { r -> cols.map { c -> CellPosition(r, c) } }

/** A garden for tests. */
val SAMPLE = Snapshot(
    Garden(
        "g1", "Zielony Zakątek", "owner",
        areas = listOf(
            Area("front", "Przed domem", 24, 12, (0 until 24).flatMap { c -> (0 until 12).map { r -> Cell(r, c, if (c in 9..13 && r < 6) Zone.House else if (r in 6..7) Zone.Path else if (r > 9) Zone.Flowerbed else Zone.Grass) } }),
            Area("back", "Za domem", 6, 8),
        ),
        species = listOf(
            Species("apple-s", "Jabłoń", "🍎", PlantKind.Tree, "Przycinaj w lutym."),
            Species("lavender-s", "Lawenda", "🪻", PlantKind.Flower),
            Species("tomato-s", "Pomidor", "🍅", PlantKind.Vegetable),
            Species("basil-s", "Bazylia", "🌱", PlantKind.Herb),
            Species("rose-s", "Róża", "🌹", PlantKind.Flower, archivedAt = today.minusDays(60)),
        ),
        plants = listOf(
            Plant("apple", "front", "apple-s", 4.0, 3.0, 3.0, today.minusYears(3), "Od dziadka."),
            Plant("l1", "front", "lavender-s", 2.5, 10.5, 1.0, today.minusYears(2)),
            Plant("l2", "front", "lavender-s", 4.5, 10.5, 1.0, today.minusYears(2)),
            Plant("l3", "front", "lavender-s", 20.5, 11.0, 1.0),
            Plant("tomato", "back", "tomato-s", 2.0, 2.0, 0.5, today.minusMonths(2)),
        ),
        archivedPlants = listOf(
            Plant("rose", "front", "rose-s", 4.0, 9.0, 1.0, today.minusYears(2), "Przemarzła.", archivedAt = today.minusDays(60)),
        ),
        growingHints = GrowingHints(
            GrowingHints.Stages("Coś szybkiego przed główną uprawą, np. rzodkiewka przed pomidorami.", "Najważniejsza uprawa sezonu, np. pomidory.", "Po zbiorach, np. facelia na poprawę gleby."),
            listOf(GrowingHints.Tastes(listOf("pomidor"), words = listOf("słodki", "kwaśny", "soczysty", "aromatyczny", "mączysty", "wodnisty", "wyrazisty")), GrowingHints.Tastes(words = listOf("słodki", "kwaśny"))),
        ),
        moonAdvice = MoonAdvice(
            listOf(
                MoonAdvice.Quarter("🍃", "Liść", "Od nowiu do pierwszej kwadry.", "Czas na sałatę."),
                MoonAdvice.Quarter("🍎", "Owoc", "Od pierwszej kwadry do pełni.", "Czas na pomidory."),
                MoonAdvice.Quarter("🥕", "Korzeń", "Od pełni do ostatniej kwadry.", "Czas na marchew."),
                MoonAdvice.Quarter("🪏", "Uprawa", "Od ostatniej kwadry do nowiu.", "Czas na pielenie."),
            ),
            "Dzień odpoczynku – odłóż siew i sadzenie",
        ),
        yearlyDates = listOf(YearlyDate("d1", today.monthValue, today.dayOfMonth, "Pankracy", "❄️", "Zimny ogrodnik.")),
        sections = listOf(
            GardenSection("z1", 1, "Warzywnik", listOf(GardenSection.Place("back", cells(1..4, 0..3)), GardenSection.Place("front", cells(0..1, 17..21) + cells(2..4, 17..18)))),
            GardenSection("z2", 2, places = listOf(GardenSection.Place("front", cells(9..11, 0..6)))),
        ),
    ),
    tasks = listOf(
        Task("t1", TaskKind.Watering, plantId = "tomato", dueOn = today.minusDays(1), repeatDays = 2),
        Task("t2", TaskKind.Pruning, "Usuń suche gałęzie.", speciesId = "apple-s", dueOn = today),
        Task("t3", TaskKind.Weeding, areaId = "front", dueOn = today.plusDays(6), repeatDays = 14),
        Task("t5", TaskKind.Other, "Kontrola (Mszyce).", plantId = "tomato", dueOn = today, occurrenceId = "o2"),
        Task("t4", TaskKind.Fertilizing, speciesId = "apple-s", dueOn = today.minusDays(40), doneOn = today.minusDays(39)),
        Task("y1", TaskKind.Protecting, "Pień owinięty agrowłókniną.", speciesId = "apple-s", dueOn = today.minusYears(1).minusDays(6), doneOn = today.minusYears(1)),
        Task("y2", TaskKind.Weeding, areaId = "front", dueOn = today.minusYears(1), doneOn = today.minusYears(1)),
        Task("y3", TaskKind.Watering, plantId = "tomato", dueOn = today.minusYears(1), doneOn = today.minusYears(1)),
        Task("y4", TaskKind.Other, "Naprawa płotu.", dueOn = today.minusYears(1), doneOn = today.minusYears(1)),
    ),
    photos = listOf(
        Photo("f1", "apple-s", "apple", today.minusYears(3).plusDays(3), "Świeżo posadzona"),
        Photo("f2", "apple-s", "apple", today.minusYears(2).minusDays(4)),
        Photo("f3", "apple-s", "apple", today.minusYears(1).plusDays(2)),
        Photo("f4", "apple-s", "apple", today.minusMonths(5)),
        Photo("f5", "apple-s", "apple", today.minusDays(9)),
        Photo("f6", "lavender-s", "l1", today.minusYears(1).minusDays(3), sectionId = "z2"),
        // Of the species, but of no plant in particular.
        Photo("f7", "tomato-s", null, today.minusDays(100)),
        Photo("h1", "tomato-s", "tomato", today.minusDays(12), occurrenceId = "o2"),
        Photo("h2", "tomato-s", "tomato", today.minusDays(5), occurrenceId = "o2", checkId = "c1"),
        Photo("e1", takenOn = today.minusDays(70), notes = "Szron na trawie", eventId = "e1"),
        Photo("e2", "apple-s", "apple", today.minusDays(70), eventId = "e1"),
        Photo("w1", takenOn = today.minusDays(39), taskId = "t4"),
        Photo("w2", takenOn = today.minusYears(1), taskId = "y1"),
    ),
    health = Health(
        products = listOf(
            Product("soap", "Szare mydło", null, "mszyce", 0.5, "l", today.plusYears(1)),
            Product("old", "Topsin", "tiofanat metylowy", "choroby grzybowe", 20.0, "ml", today.minusDays(30)),
            Product("empty", "Polysect", usedUpOn = today.minusDays(300)),
            Product(
                "nettle", "Gnojówka z pokrzywy", purpose = "wzmacnianie warzyw", amount = 4.0, unit = "l", expiresOn = today.plusDays(12), notes = "Rozcieńczać 1:10.",
                category = ProductCategory.Fertilizer, homemade = true, ingredients = "1 kg pokrzywy\n10 l wody", recipe = "1. Zalej pokrzywy wodą.\n2. Mieszaj co dzień.", preparationTime = "2 tygodnie",
                batches = listOf(Product.Batch("ba1", today.minusDays(60), 8.0, "l"), Product.Batch("ba2", today.minusDays(20), 9.5, "l", "Dodany skrzyp.")),
            ),
        ),
        problems = listOf(
            Problem("aphids", "Mszyce", ProblemKind.Pest, "Lepki nalot i zwinięte liście."),
            Problem("scab", "Parch jabłoni", ProblemKind.Disease),
        ),
        occurrences = listOf(
            Occurrence("o1", "apple-s", "apple", "scab", Diagnosis.Confirmed, today.minusYears(1).plusDays(20), resolvedOn = today.minusYears(1).plusDays(40), status = OccurrenceStatus.Resolved),
            Occurrence("o3", problemId = "scab", diagnosis = Diagnosis.Suspected, sectionId = "z1", noticedYear = 2023, noticedMonth = 5, status = OccurrenceStatus.Watched),
            Occurrence(
                "o2", "tomato-s", "tomato", "aphids", Diagnosis.Suspected, today.minusDays(12), "Zwinięte liście u góry.", Severity.Moderate,
                treatments = listOf(Treatment("tr1", "o2", today.minusDays(10), "oprysk od spodu liści", "soap", "20 ml na 1 l wody")),
                checks = listOf(PlantCheck("c1", "o2", checkedOn = today.minusDays(5), result = CheckResult.Improved, severity = Severity.Mild)),
            ),
        ),
        uses = listOf(Treatment("u1", null, today.minusDays(3), "podlewanie", "nettle", "1 l na 10 l wody", effect = TreatmentEffect.Helped, sectionId = "z1")),
        preventiveChecks = listOf(PlantCheck("c2", null, "apple-s", "apple", "scab", today.minusDays(200), CheckResult.NoSymptoms)),
        forecasts = listOf(
            Forecast("apple", "scab", today.year + 1, today.plusDays(25), today.plusDays(15), listOf(Forecast.Past("o1", today.minusYears(1).plusDays(20)))),
        ),
    ),
    months = listOf(
        MonthWorks(
            today.monthValue,
            listOf("Usuń z drzew zaschnięte owoce (mumie)", "Sprawdź, czy potrzebny jest pierwszy oprysk drzew owocowych", "Naostrz sekator").mapIndexed { i, work -> MonthWork("m${i + 1}", work, today.year - 1) },
        ),
    ),
    events = listOf(
        GardenEvent("e1", "Pierwszy przymrozek", today.minusDays(70), "Minus 3 stopnie nad ranem."),
        GardenEvent("e2", "Pierwszy krokus", LocalDate.of(2019, 3, 2), firstSign = true), GardenEvent("e3", "Pierwszy krokus", LocalDate.of(2021, 2, 24), firstSign = true),
    ),
    beds = listOf(
        Bed(
            "b1", "front", "Skrzynia przy tarasie", Bed.Place(1.0, 1.0, 3.0, 2.0),
            listOf(
                Crop("k1", "b1", "tomato-s", today.year, Stage.Main, notes = "Dwa krzaki obok siebie", eventIds = listOf("e1")),
                Crop("k2", "b1", "tomato-s", today.year - 1, Stage.Main, LocalDate.of(today.year - 1, 5, 10), LocalDate.of(today.year - 1, 9, 20)),
                Crop("k3", "b1", "lavender-s", today.year - 1, Stage.After, LocalDate.of(today.year - 1, 9, 25)),
            ),
        ),
        Bed("b2", "front", "Szklarnia, lewa strona"),
    ),
    shopping = listOf(
        ShoppingItem("i1", "Lawenda wąskolistna", ShoppingKind.Plant, 3.0, "szt.", "Do rabaty przy tarasie."),
        ShoppingItem("i2", "Sekator", ShoppingKind.Accessory),
        ShoppingItem("i3", "Biohumus", ShoppingKind.Product, 1.0, "l", boughtOn = today.minusDays(2)),
    ),
    equipment = listOf(
        Equipment("q1", "Grabki", EquipmentCategory.HandTool),
        Equipment(
            "q2", "Kosiarka", EquipmentCategory.Machine, manufacturer = "Stihl", model = "RMA 339", boughtOn = today.minusYears(2).plusDays(20), price = 1299.5, warrantyUntil = today.plusDays(20),
            keptIn = "Szopa, lewa strona", entries = listOf(Equipment.Entry("w1", EntryKind.Maintenance, today.minusDays(12), "Ostrzenie noża", 40.0), Equipment.Entry("w2", EntryKind.Repair, today.minusYears(1), "Wymiana linki", 65.5)),
            documents = listOf(Equipment.Document("d1", DocumentKind.Receipt, "Paragon", true)), photos = listOf(Photo("f-mower", takenOn = today.minusDays(30), equipmentId = "q2")),
        ),
        Equipment("q3", "Stary sekator", EquipmentCategory.HandTool, EquipmentStatus.Retired),
    ),
    seasonNotes = listOf(
        SeasonNote("n1", 2025, "Większe odstępy między krzakami", "tomato-s", "tomato"),
        SeasonNote("n2", today.year, "Okryć lawendę przed pierwszym mrozem", eventId = "e1"),
    ),
    sightings = listOf(
        Sighting("s1", null, today.minusDays(3), today.minusDays(3), "f2"),
        Sighting("s2", "Jeż", LocalDate.of(2025, 6, 1), LocalDate.of(2025, 8, 31)),
        Sighting("s3", "Sójka", photoId = "f4"),
        Sighting("s4", "Wróbel", seasons = Season.entries),
    ),
)
