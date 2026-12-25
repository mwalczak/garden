package com.mwalczak.garden

import com.mwalczak.garden.data.Day
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.MoonPhase
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.moonTimes
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.sunTimes
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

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
            val phase = skyOf(row.day, row.location, emptyList()).phase
            near("$at phase", row.phase?.time, phase.time)
            if (row.phase != null) assertEquals(row.phase.id.label, phase.name)
        }
    }

    @Test
    fun `quarters last from the day of their phase to the day before the next`() {
        val warsaw = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw")
        val days = listOf("2026-12-23", "2026-12-24", "2026-12-29", "2026-12-30", "2027-01-06", "2027-01-07")
            .map { skyOf(LocalDate.parse(it), warsaw, listOf(MoonPhase.FullMoon)) }
        assertEquals(listOf("Owoc", "Korzeń", "Korzeń", "Uprawa", "Uprawa", "Liść"), days.map { it.quarter.name })
        assertEquals(listOf(null, "🌕", null, "🌗", null, "🌑"), days.map { it.phase.icon })
        // A rest day gives no advice on sowing.
        assertEquals(listOf(false, true, false, false, false, false), days.map { it.rest })
        assertEquals("Od pełni do ostatniej kwadry.", days[1].quarter.about)
    }

    @Test
    fun `ice saints come every May`() {
        val days = listOf("2026-05-11", "2026-05-12", "2026-05-13", "2026-05-14", "2027-05-15", "2026-05-16", "2026-06-13")
        assertEquals(
            listOf(null, "Pankracy", "Serwacy", "Bonifacy", "Zimna Zośka", null, null),
            days.map { skyOf(LocalDate.parse(it), null, emptyList()).saint?.name },
        )
    }
}
