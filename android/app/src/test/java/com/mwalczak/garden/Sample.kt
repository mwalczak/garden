package com.mwalczak.garden

import com.mwalczak.garden.data.Area
import com.mwalczak.garden.data.Cell
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.Zone
import java.time.LocalDate

private val today: LocalDate = LocalDate.now()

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
        ),
        plants = listOf(
            Plant("apple", "front", "apple-s", 4.0, 3.0, 3.0, today.minusYears(3), "Od dziadka."),
            Plant("l1", "front", "lavender-s", 2.5, 10.5, 1.0, today.minusYears(2)),
            Plant("l2", "front", "lavender-s", 4.5, 10.5, 1.0, today.minusYears(2)),
            Plant("l3", "front", "lavender-s", 20.5, 11.0, 1.0),
            Plant("tomato", "back", "tomato-s", 2.0, 2.0, 0.5, today.minusMonths(2)),
        ),
    ),
    tasks = listOf(
        Task("t1", TaskKind.Watering, plantId = "tomato", dueOn = today.minusDays(1), repeatDays = 2),
        Task("t2", TaskKind.Pruning, "Usuń suche gałęzie.", speciesId = "apple-s", dueOn = today),
        Task("t3", TaskKind.Weeding, areaId = "front", dueOn = today.plusDays(6), repeatDays = 14),
        Task("t4", TaskKind.Fertilizing, speciesId = "apple-s", dueOn = today.minusDays(40), doneOn = today.minusDays(39)),
    ),
    photos = listOf(
        Photo("f1", "apple-s", "apple", today.minusYears(3).plusDays(3), "Świeżo posadzona"),
        Photo("f2", "apple-s", "apple", today.minusYears(2).minusDays(4)),
        Photo("f3", "apple-s", "apple", today.minusYears(1).plusDays(2)),
        Photo("f4", "apple-s", "apple", today.minusMonths(5)),
        Photo("f5", "apple-s", "apple", today.minusDays(9)),
        Photo("f6", "lavender-s", "l1", today.minusYears(1).minusDays(3)),
    ),
)
