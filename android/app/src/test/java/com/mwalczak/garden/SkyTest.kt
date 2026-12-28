package com.mwalczak.garden

import com.mwalczak.garden.data.Day
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.MoonPhase
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.about
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.moonTimes
import com.mwalczak.garden.data.on
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.sunTimes
import com.mwalczak.garden.data.withoutReminders
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same as the web app's tests of `sky.ts`, with the same almanac. */
class SkyTest {
    @Serializable
    private data class Times(val rise: String?, val set: String?)

    @Serializable
    private data class Change(val id: MoonPhase, val time: String)

    @Serializable
    private data class Row(val location: Location, val day: Day, val sun: Times, val moon: Times, val phase: Change?)

    private fun near(what: String, expected: String?, found: LocalTime?) {
        val close = if (expected == null || found == null) expected == null && found == null
        else Duration.between(LocalTime.parse(expected), found).abs() < Duration.ofMinutes(3)
        assertTrue("$what: $found, not $expected", close)
    }

    @Test
    fun `the sky follows the almanac`() {
        for (row in json.decodeFromString<List<Row>>(File("../../frontend/src/sky.test.json").readText())) {
            val at = "${row.location.place} ${row.day}"
            val (sun, moon) = sunTimes(row.day, row.location) to moonTimes(row.day, row.location)
            near("$at sunrise", row.sun.rise, sun.rise)
            near("$at sunset", row.sun.set, sun.set)
            near("$at moonrise", row.moon.rise, moon.rise)
            near("$at moonset", row.moon.set, moon.set)
            val phase = skyOf(row.day, SAMPLE.garden.copy(location = row.location)).phase
            near("$at phase", row.phase?.time, phase.time)
            if (row.phase != null) assertEquals(row.phase.id.label, phase.name)
        }
    }

    @Test
    fun `quarters last from the day of their phase to the day before the next`() {
        val warsaw = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw")
        val days = listOf("2026-12-23", "2026-12-24", "2026-12-29", "2026-12-30", "2027-01-06", "2027-01-07")
            .map { skyOf(LocalDate.parse(it), SAMPLE.garden.copy(location = warsaw, restPhases = listOf(MoonPhase.FullMoon))) }
        assertEquals(listOf("Owoc", "Korzeń", "Korzeń", "Uprawa", "Uprawa", "Liść"), days.map { it.quarter?.name })
        assertEquals(listOf(null, "🌕", null, "🌗", null, "🌑"), days.map { it.phase.icon })
        // A rest day gives no advice on sowing.
        assertEquals(listOf(false, true, false, false, false, false), days.map { it.rest })
        assertEquals("Od pełni do ostatniej kwadry.", days[1].quarter?.about)
    }

    @Test
    fun `work that only repeats a date of every year becomes its description`() {
        val day = LocalDate.parse("2027-05-14")
        val dates = listOf(YearlyDate("1", 5, 14, "Bonifacy", "❄️", "Zimny ogrodnik."), YearlyDate("2", 5, 15, "Zimna Zośka", "❄️"))
        fun work(id: String, notes: String?, day: LocalDate = LocalDate.parse("2027-05-14")) = Task(id, TaskKind.Protecting, notes, dueOn = day)
        val saint = work("a", "Zimni ogrodnicy – Bonifacy. Zabierz rozsadę do domu.")
        val zoska = work("b", "Zimna Zośka. Sprawdź prognozę.", day.plusDays(1))
        val own = listOf(work("c", "Osłoń pomidory. Bonifacy."), work("d", null), work("e", "Bonifacy.").copy(plantId = "p1"), work("f", "Bonifacy.").copy(kind = TaskKind.Other), work("g", "Bonifacy.").copy(doneOn = day), work("h", "Bonifacy", day.plusDays(9)),
            work("i", "Bonifacy. Osłoń pomidory."), work("j", "Zimni ogrodnicy – Bonifacy. Osłoń.").copy(cost = 20.0), work("k", "Zimni ogrodnicy – Bonifacy. Zdjęcie."))
        val shown = SAMPLE.copy(garden = SAMPLE.garden.copy(yearlyDates = dates), tasks = own + saint + zoska, photos = listOf(Photo("p", takenOn = day, taskId = "k"))).withoutReminders()
        assertEquals(own, shown.tasks)
        assertEquals("Zimny ogrodnik.\n\nZabierz rozsadę do domu.", shown.about(dates[0], day))
        assertEquals("Zimny ogrodnik.", shown.about(dates[0], day.plusYears(1)))
        assertEquals("Sprawdź prognozę.", shown.about(dates[1], day.plusDays(1)))
    }

    @Test
    fun `dates of every year`() {
        val dates = listOf(YearlyDate("1", 5, 12, "Pankracy", "❄️"), YearlyDate("2", 2, 29, "Rocznica", "🎂"), YearlyDate("3", 5, 12, "Imieniny", "🎂"))
        fun on(day: String) = dates.on(LocalDate.parse(day)).map { it.name }
        assertEquals(listOf("Pankracy", "Imieniny"), on("2026-05-12"))
        assertEquals(listOf("Pankracy", "Imieniny"), on("2027-05-12"))
        assertEquals(emptyList<String>(), listOf("2026-05-11", "2026-06-12", "2028-02-28", "2026-03-01").flatMap(::on))
        assertEquals(listOf("Rocznica", "Rocznica"), on("2026-02-28") + on("2028-02-29"))
    }

    @Test
    fun `a garden saved before the advice came from the server still has a sky`() {
        val sky = skyOf(LocalDate.parse("2026-12-24"), json.decodeFromString<Garden>("""{"id":"g","name":"Ogród","role":"owner"}"""))
        assertEquals(listOf("Pełnia", true, null), listOf(sky.phase.name, sky.rest, sky.quarter))
    }
}
