package com.mwalczak.garden.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin

// What the sky and folk tradition say about a day in the garden: the moon's quarter and the "ice saints" of May.
// Only shown, never stored. The web app has the same in `moon.ts`.

data class DaySign(val icon: String, val name: String, val about: String)

/** Which kind of plant a quarter favours, from the new moon on. */
private val QUARTERS = listOf(
    DaySign("🍃", "Liść", "Od nowiu do pierwszej kwadry. Tradycyjnie czas na siew i sadzenie roślin liściowych: sałaty, szpinaku, kapusty i ziół."),
    DaySign("🍎", "Owoc", "Od pierwszej kwadry do pełni. Tradycyjnie czas na siew i sadzenie roślin owocujących: pomidorów, ogórków, papryki, fasoli i grochu."),
    DaySign("🥕", "Korzeń", "Od pełni do ostatniej kwadry. Tradycyjnie czas na rośliny korzeniowe i cebulowe oraz sadzenie bylin, krzewów i drzew."),
    DaySign("🪏", "Uprawa", "Od ostatniej kwadry do nowiu. Tradycyjnie bez siewu i sadzenia: czas na pielenie, spulchnianie ziemi, kompost i przycinanie."),
)

private const val COLD_DAYS = "Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić."
private val ICE_SAINTS = mapOf(
    12 to DaySign("❄️", "Pankracy", COLD_DAYS),
    13 to DaySign("❄️", "Serwacy", COLD_DAYS),
    14 to DaySign("❄️", "Bonifacy", COLD_DAYS),
    15 to DaySign("❄️", "Zimna Zośka", "Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki."),
)

/** The largest periodic terms of the moon's longitude: multiples of D, M, M' and F, and millionths of a degree. */
private val MOON_TERMS = listOf(
    intArrayOf(0, 0, 1, 0, 6288774), intArrayOf(2, 0, -1, 0, 1274027), intArrayOf(2, 0, 0, 0, 658314),
    intArrayOf(0, 0, 2, 0, 213618), intArrayOf(0, 1, 0, 0, -185116), intArrayOf(0, 0, 0, 2, -114332),
    intArrayOf(2, 0, -2, 0, 58793), intArrayOf(2, -1, -1, 0, 57066), intArrayOf(2, 0, 1, 0, 53322),
    intArrayOf(2, -1, 0, 0, 45758), intArrayOf(0, 1, -1, 0, -40923), intArrayOf(1, 0, 0, 0, -34720),
    intArrayOf(0, 1, 1, 0, -30383), intArrayOf(2, 0, 0, -2, 15327), intArrayOf(0, 0, 1, 2, -12528),
    intArrayOf(0, 0, 1, -2, 10980), intArrayOf(4, 0, -1, 0, 10675), intArrayOf(0, 0, 3, 0, 10034),
    intArrayOf(4, 0, -2, 0, 8548), intArrayOf(2, 1, -1, 0, -7888), intArrayOf(2, 1, 0, 0, -6766),
    intArrayOf(1, 0, -1, 0, -5163), intArrayOf(1, 1, 0, 0, 4987), intArrayOf(2, -1, 1, 0, 4036),
)

/**
 * How far the moon is ahead of the sun, in degrees from 0 (new moon) to 360. After Jean Meeus, "Astronomical
 * Algorithms", chapters 25 and 47; the quarters come out right to a few minutes.
 */
fun elongation(time: Instant): Double {
    fun sine(degrees: Double) = sin(Math.toRadians(degrees))
    // Astronomical time runs about 70 seconds ahead of the clock in these decades.
    val t = (time.epochSecond / 86_400.0 + 2440587.5 + 70 / 86_400.0 - 2451545) / 36525
    val d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t * t
    val sun = 357.5291092 + 35999.0502909 * t - 0.0001536 * t * t
    val moon = 134.9633964 + 477198.8675055 * t + 0.0087414 * t * t
    val f = 93.272095 + 483202.0175233 * t - 0.0036539 * t * t
    val ahead = d + 0.0057 - 1.914602 * sine(sun) - 0.019993 * sine(2 * sun) - 0.000289 * sine(3 * sun) +
        MOON_TERMS.sumOf { (a, b, c, e, size) -> size / 1e6 * sine(a * d + b * sun + c * moon + e * f) }
    return ahead.mod(360.0)
}

/** The quarter of a day, from 0 (after the new moon) to 3. The day on which a quarter begins already belongs to it. */
fun quarterOf(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int =
    (elongation(day.plusDays(1).atStartOfDay(zone).toInstant()) / 90).toInt()

/** The day's moon quarter, and the ice saint if it has one. */
fun daySigns(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<DaySign> =
    listOfNotNull(QUARTERS[quarterOf(day, zone)], ICE_SAINTS[day.dayOfMonth].takeIf { day.monthValue == 5 })
