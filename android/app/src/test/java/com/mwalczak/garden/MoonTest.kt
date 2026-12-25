package com.mwalczak.garden

import com.mwalczak.garden.data.daySigns
import com.mwalczak.garden.data.elongation
import com.mwalczak.garden.data.quarterOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The same as the web app's tests of `moon.ts`. */
class MoonTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun quarters(vararg days: String) = days.map { quarterOf(LocalDate.parse(it), warsaw) }

    @Test
    fun `moon quarters follow the almanac`() {
        // New moon, first quarter, full moon and last quarter, from an ephemeris.
        listOf("2026-12-09T00:51:46Z", "2026-12-17T05:42:36Z", "2026-12-24T01:28:09Z", "2026-12-30T18:59:25Z").forEachIndexed { quarter, time ->
            val off = (elongation(Instant.parse(time)) - quarter * 90 + 540) % 360 - 180
            assertEquals(0.0, off, 0.05)
        }
        // A quarter holds from the day it begins to the day before the next one, whatever the year.
        assertEquals(listOf(0, 1, 1, 2, 2, 3), quarters("2026-12-16", "2026-12-18", "2026-12-23", "2026-12-25", "2026-12-29", "2027-01-01"))
        assertEquals(listOf(3, 0), quarters("2040-05-10", "2040-05-12"))
    }

    @Test
    fun `ice saints come every May next to the moon`() {
        val days = listOf("2026-05-11", "2026-05-12", "2026-05-13", "2026-05-14", "2027-05-15", "2026-05-16", "2026-06-13")
        assertEquals(
            listOf(null, "Pankracy", "Serwacy", "Bonifacy", "Zimna Zośka", null, null),
            days.map { daySigns(LocalDate.parse(it), warsaw).getOrNull(1)?.name },
        )
    }
}
