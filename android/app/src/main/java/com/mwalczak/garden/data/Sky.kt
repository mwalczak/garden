package com.mwalczak.garden.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.pow

// What the sky and folk tradition say about a day in the garden: the moon's phase and quarter, rest days, the "ice
// saints" of May, and when the sun and the moon rise and set. Only shown, never stored. The web app has the same in
// `sky.ts`; both are tested against its `sky.test.json`.
//
// The positions follow Jean Meeus, "Astronomical Algorithms", chapters 12, 13, 25 and 47. Phases come out right to
// a minute, and rising and setting to a minute or two (they depend on the weather and the horizon anyway).

data class Sign(val icon: String, val name: String, val about: String)

/** `time` only on the days of the main phases: when the moon changes. */
data class ShownPhase(val icon: String, val name: String, val time: LocalTime? = null)

/** `null`: it doesn't happen that day. */
data class RiseAndSet(val rise: LocalTime?, val set: LocalTime?)

data class Sky(
    val phase: ShownPhase,
    /** A day of a phase the garden rests on. */
    val rest: Boolean,
    /** The gardening quarter. */
    val quarter: Sign,
    val saint: Sign?,
)

private class Quarter(val icon: String, val name: String, val whole: String, val advice: String)

/** Which kind of plant a quarter favours, from the new moon on. */
private val QUARTERS = listOf(
    Quarter(
        "🍃", "Liść", "Od nowiu do pierwszej kwadry.",
        "Tradycyjnie czas na siew i sadzenie roślin liściowych: sałaty, szpinaku, kapusty i ziół.",
    ),
    Quarter(
        "🍎", "Owoc", "Od pierwszej kwadry do pełni.",
        "Tradycyjnie czas na siew i sadzenie roślin owocujących: pomidorów, ogórków, papryki, fasoli i grochu.",
    ),
    Quarter(
        "🥕", "Korzeń", "Od pełni do ostatniej kwadry.",
        "Tradycyjnie czas na rośliny korzeniowe i cebulowe oraz sadzenie bylin, krzewów i drzew.",
    ),
    Quarter(
        "🪏", "Uprawa", "Od ostatniej kwadry do nowiu.",
        "Tradycyjnie bez siewu i sadzenia: czas na pielenie, spulchnianie ziemi, kompost i przycinanie.",
    ),
)

/** Between the main phases, each of which begins a quarter. */
private val BETWEEN = listOf(
    ShownPhase("🌒", "Przybywający sierp"), ShownPhase("🌔", "Przybywający garbaty"),
    ShownPhase("🌖", "Ubywający garbaty"), ShownPhase("🌘", "Ubywający sierp"),
)
const val REST_DAY = "Dzień odpoczynku według kalendarza księżycowego – odłóż siew i sadzenie"

private const val COLD_DAYS = "Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić."
private val ICE_SAINTS = mapOf(
    12 to Sign("❄️", "Pankracy", COLD_DAYS),
    13 to Sign("❄️", "Serwacy", COLD_DAYS),
    14 to Sign("❄️", "Bonifacy", COLD_DAYS),
    15 to Sign("❄️", "Zimna Zośka", "Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki."),
)

/** The garden's time zone, or the phone's when nobody said where the garden is. */
val Location?.zone: ZoneId get() = this?.let { runCatching { ZoneId.of(it.timeZone) }.getOrNull() } ?: ZoneId.systemDefault()

fun skyOf(day: LocalDate, location: Location?, restPhases: List<MoonPhase>): Sky {
    val zone = location.zone
    val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val before = (elongation(start) / 90).toInt()
    // The day on which a quarter begins already belongs to it.
    val now = (elongation(end) / 90).toInt()
    val main = if (now == before) null else MoonPhase.entries[now]
    val rest = main != null && main in restPhases
    val quarter = QUARTERS[now]
    return Sky(
        phase = if (main == null) BETWEEN[now] else {
            val change = crossing(start, end) { (elongation(it) - now * 90 + 540).mod(360.0) - 180 }
            ShownPhase(main.icon, main.label, clock(change, end, zone))
        },
        rest = rest,
        quarter = Sign(quarter.icon, quarter.name, if (rest) quarter.whole else "${quarter.whole} ${quarter.advice}"),
        saint = ICE_SAINTS[day.dayOfMonth].takeIf { day.monthValue == 5 },
    )
}

fun sunTimes(day: LocalDate, location: Location): RiseAndSet = riseAndSet(day, location) { altitude(sun(it), it, location) + 0.833 }

fun moonTimes(day: LocalDate, location: Location): RiseAndSet = riseAndSet(day, location) {
    val at = moon(it)
    // Seen from the ground rather than the centre of the earth, and bent by the air.
    altitude(at, it, location) - 0.7275 * at.parallax + 0.5667
}

private const val STEP = 20 * 60_000L

private fun riseAndSet(day: LocalDate, location: Location, height: (Long) -> Double): RiseAndSet {
    val zone = location.zone
    val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    var rise: LocalTime? = null
    var set: LocalTime? = null
    for (from in day.atStartOfDay(zone).toInstant().toEpochMilli() until end step STEP) {
        val to = minOf(from + STEP, end)
        val rising = height(from) < 0
        if (rising == height(to) < 0) continue
        if (rising) rise = rise ?: clock(crossing(from, to, height), end, zone)
        else set = set ?: clock(crossing(from, to) { -height(it) }, end, zone)
    }
    return RiseAndSet(rise, set)
}

/** When a function that rises through zero between two moments does so, to a second. */
private fun crossing(start: Long, end: Long, height: (Long) -> Double): Long {
    var from = start
    var to = end
    while (to - from > 1000) {
        val middle = (from + to) / 2
        if (height(middle) < 0) from = middle else to = middle
    }
    return to
}

/** Rounded to a minute, but never to the next day. */
private fun clock(time: Long, end: Long, zone: ZoneId): LocalTime =
    Instant.ofEpochMilli(minOf(time + 30_000, end - 1)).atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)

// ---- Where the sun and the moon are. Times are in milliseconds, angles in degrees.

private fun sin(degrees: Double) = kotlin.math.sin(Math.toRadians(degrees))
private fun cos(degrees: Double) = kotlin.math.cos(Math.toRadians(degrees))
private fun asin(x: Double) = Math.toDegrees(kotlin.math.asin(x))

private class Position(val longitude: Double, val latitude: Double, val parallax: Double = 0.0)

/** Centuries since 2000. Astronomical time runs about 70 seconds ahead of the clock in these decades. */
private fun centuries(time: Long) = (time / 86_400_000.0 + 2440587.5 + 70 / 86_400.0 - 2451545) / 36525

private fun sun(time: Long): Position {
    val t = centuries(time)
    val m = 357.5291092 + 35999.0502909 * t
    val centre = (1.914602 - 0.004817 * t) * sin(m) + (0.019993 - 0.000101 * t) * sin(2 * m) + 0.000289 * sin(3 * m)
    return Position(280.46646 + 36000.76983 * t + 0.0003032 * t * t + centre - 0.00569, 0.0)
}

/**
 * Multiples of D, M, M' and F, then millionths of a degree of longitude, and thousandths of a kilometre of distance
 * where they matter.
 */
private val MOON_LONGITUDE = listOf(
    intArrayOf(0, 0, 1, 0, 6288774, -20905355), intArrayOf(2, 0, -1, 0, 1274027, -3699111),
    intArrayOf(2, 0, 0, 0, 658314, -2955968), intArrayOf(0, 0, 2, 0, 213618, -569925),
    intArrayOf(0, 1, 0, 0, -185116, 48888), intArrayOf(0, 0, 0, 2, -114332, -3149),
    intArrayOf(2, 0, -2, 0, 58793, 246158), intArrayOf(2, -1, -1, 0, 57066, -152138),
    intArrayOf(2, 0, 1, 0, 53322, -170733), intArrayOf(2, -1, 0, 0, 45758, -204586),
    intArrayOf(0, 1, -1, 0, -40923, -129620), intArrayOf(1, 0, 0, 0, -34720, 108743),
    intArrayOf(0, 1, 1, 0, -30383, 104755), intArrayOf(2, 0, 0, -2, 15327, 10321), intArrayOf(0, 0, 1, 2, -12528, 0),
    intArrayOf(0, 0, 1, -2, 10980, 79661), intArrayOf(4, 0, -1, 0, 10675, -34782),
    intArrayOf(0, 0, 3, 0, 10034, -23210), intArrayOf(4, 0, -2, 0, 8548, -21636),
    intArrayOf(2, 1, -1, 0, -7888, 24208), intArrayOf(2, 1, 0, 0, -6766, 30824), intArrayOf(1, 0, -1, 0, -5163, 0),
    intArrayOf(1, 1, 0, 0, 4987, 0), intArrayOf(2, -1, 1, 0, 4036, 0), intArrayOf(2, 0, 2, 0, 3994, 0),
    intArrayOf(4, 0, 0, 0, 3861, 0), intArrayOf(2, 0, -3, 0, 3665, 0), intArrayOf(0, 1, -2, 0, -2689, 0),
    intArrayOf(2, 0, -1, 2, -2602, 0), intArrayOf(2, -1, -2, 0, 2390, 0), intArrayOf(1, 0, 1, 0, -2348, 0),
    intArrayOf(2, -2, 0, 0, 2236, 0), intArrayOf(0, 1, 2, 0, -2120, 0), intArrayOf(0, 2, 0, 0, -2069, 0),
    intArrayOf(2, -2, -1, 0, 2048, 0), intArrayOf(2, 0, 1, -2, -1773, 0), intArrayOf(2, 0, 0, 2, -1595, 0),
    intArrayOf(4, -1, -1, 0, 1215, 0), intArrayOf(0, 0, 2, 2, -1110, 0), intArrayOf(3, 0, -1, 0, -892, 0),
    intArrayOf(2, 1, 1, 0, -810, 0), intArrayOf(4, -1, -2, 0, 759, 0), intArrayOf(0, 2, -1, 0, -713, 0),
    intArrayOf(2, 2, -1, 0, -700, 0), intArrayOf(2, 1, -2, 0, 691, 0), intArrayOf(2, -1, 0, -2, 596, 0),
    intArrayOf(4, 0, 1, 0, 549, 0), intArrayOf(0, 0, 4, 0, 537, 0), intArrayOf(4, -1, 0, 0, 520, 0),
    intArrayOf(1, 0, -2, 0, -487, 0),
)

/** The same multiples, then millionths of a degree of latitude. */
private val MOON_LATITUDE = listOf(
    intArrayOf(0, 0, 0, 1, 5128122), intArrayOf(0, 0, 1, 1, 280602), intArrayOf(0, 0, 1, -1, 277693),
    intArrayOf(2, 0, 0, -1, 173237), intArrayOf(2, 0, -1, 1, 55413), intArrayOf(2, 0, -1, -1, 46271),
    intArrayOf(2, 0, 0, 1, 32573), intArrayOf(0, 0, 2, 1, 17198), intArrayOf(2, 0, 1, -1, 9266),
    intArrayOf(0, 0, 2, -1, 8822), intArrayOf(2, -1, 0, -1, 8216), intArrayOf(2, 0, -2, -1, 4324),
    intArrayOf(2, 0, 1, 1, 4200),
)

private fun moon(time: Long): Position {
    val t = centuries(time)
    val mean = 218.3164477 + 481267.88123421 * t - 0.0015786 * t * t
    val d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t * t
    val m = 357.5291092 + 35999.0502909 * t - 0.0001536 * t * t
    val n = 134.9633964 + 477198.8675055 * t + 0.0087414 * t * t
    val f = 93.272095 + 483202.0175233 * t - 0.0036539 * t * t
    fun angle(term: IntArray) = term[0] * d + term[1] * m + term[2] * n + term[3] * f
    // The earth's orbit is slowly getting rounder.
    val round = 1 - 0.002516 * t
    var longitude = 3958 * sin(119.75 + 131.849 * t) + 1962 * sin(mean - f) + 318 * sin(53.09 + 479264.29 * t)
    var distance = 385000.56
    for (term in MOON_LONGITUDE) {
        longitude += term[4] * round.pow(abs(term[1])) * sin(angle(term))
        if (term[5] != 0) distance += term[5] / 1000.0 * cos(angle(term))
    }
    val latitude = MOON_LATITUDE.sumOf { it[4] * sin(angle(it)) }
    return Position(mean + longitude / 1e6, latitude / 1e6, asin(6378.14 / distance))
}

/** How far the moon is ahead of the sun, from 0 (new moon) to 360. */
private fun elongation(time: Long): Double = (moon(time).longitude - sun(time).longitude).let { it - 360 * floor(it / 360) }

/** How high it stands above the horizon, seen from the centre of the earth. */
private fun altitude(at: Position, time: Long, location: Location): Double {
    val tilt = 23.4392911 - 0.0130042 * centuries(time)
    val declination = asin(sin(at.latitude) * cos(tilt) + cos(at.latitude) * sin(tilt) * sin(at.longitude))
    val ascension = Math.toDegrees(
        atan2(sin(at.longitude) * cos(tilt) - sin(at.latitude) / cos(at.latitude) * sin(tilt), cos(at.longitude)),
    )
    val turned = 280.46061837 + 360.98564736629 * (time / 86_400_000.0 + 2440587.5 - 2451545)
    return asin(
        sin(location.latitude) * sin(declination) +
            cos(location.latitude) * cos(declination) * cos(turned + location.longitude - ascension),
    )
}
