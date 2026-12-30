package com.mwalczak.garden

import com.mwalczak.garden.data.Coming
import com.mwalczak.garden.data.Conditions
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.MowerReading
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.RainBirdReading
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.WeatherForecast
import com.mwalczak.garden.notices.Blades
import com.mwalczak.garden.notices.Choice
import com.mwalczak.garden.notices.Known
import com.mwalczak.garden.notices.Mode
import com.mwalczak.garden.notices.NoticeKind
import com.mwalczak.garden.notices.NoticeSettings
import com.mwalczak.garden.notices.Planned
import com.mwalczak.garden.notices.Planner
import com.mwalczak.garden.notices.Reminder
import com.mwalczak.garden.notices.Repeat
import com.mwalczak.garden.notices.Where
import com.mwalczak.garden.notices.changes
import com.mwalczak.garden.notices.kindOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ZONE = ZoneId.of("Europe/Warsaw")
private val DAY = LocalDate.of(2026, 5, 11)
private fun at(hour: Int, minute: Int = 0, day: LocalDate = DAY) = day.atTime(hour, minute).atZone(ZONE).toInstant().toEpochMilli()
private fun Long.local(): LocalDateTime = Instant.ofEpochMilli(this).atZone(ZONE).toLocalDateTime()

/** What to tell and when, worked out from the garden, the forecast and the choices. */
class NoticesTest {
    private val place = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw")
    private val garden = Snapshot(SAMPLE.garden.copy(location = place), emptyList(), emptyList())
    private fun choosing(vararg kinds: Pair<NoticeKind, Choice>) = kinds.fold(NoticeSettings(on = true)) { all, (kind, choice) -> all.choose("g1", kind, choice) }
    private fun forecast(vararg days: WeatherForecast.Day, at: Long = at(12)) = Coming("g1", place, at, WeatherForecast(WeatherForecast.Now(), days.toList()))
    private fun plan(settings: NoticeSettings, now: Long, snapshot: Snapshot = garden, weather: Coming? = null, reminders: List<Reminder> = emptyList(), sent: Set<String> = emptySet(), hours: Map<String, Int> = emptyMap()) =
        Planner(settings, Known("g1", snapshot, weather, hours), reminders, sent, now, ZONE).all()
    private fun List<Planned>.due(now: Long) = filter { it.at <= now }.mapNotNull { it.notice }

    /** Goes through the days from moment to moment, as alarms do, and gives what was told with its time. */
    private fun live(settings: NoticeSettings, from: Long, until: Long, snapshot: Snapshot = garden, weather: Coming? = null, reminders: List<Reminder> = emptyList()): List<Pair<LocalDateTime, String>> {
        val sent = HashSet<String>()
        val told = ArrayList<Pair<LocalDateTime, String>>()
        var now = from
        while (now <= until) {
            for (one in plan(settings, now, snapshot, weather, reminders, sent).filter { it.at <= now }) {
                one.notice?.let { told += now.local() to it.title }
                sent += one.ids
            }
            now = plan(settings, now, snapshot, weather, reminders, sent).minOfOrNull { it.at }?.coerceAtLeast(now + 60_000) ?: break
        }
        return told
    }

    @Test
    fun `nothing is told until it is chosen`() {
        val weather = forecast(WeatherForecast.Day(DAY.plusDays(1), tempMin = -4f, tempMax = 35f, precipitation = 60f, conditions = Conditions.Thunderstorm, gusts = 90f, hail = true))
        val busy = garden.copy(tasks = listOf(Task("a", TaskKind.Sowing, dueOn = DAY)))
        assertEquals(emptyList<Planned>(), plan(NoticeSettings(on = true), at(12), busy, weather))
        assertEquals(emptyList<Planned>(), plan(choosing(NoticeKind.Heat to Choice(Mode.Now, limit = 30)).copy(on = false), at(12), busy, weather))
        assertTrue(NoticeKind.entries.all { NoticeSettings().choice("g1", it).mode == Mode.Off })
        // Only what was chosen, though everything else happens too.
        val told = plan(choosing(NoticeKind.Cold to NoticeKind.Cold.first.copy(mode = Mode.At), NoticeKind.Version to Choice(Mode.Now)), at(18), busy, weather)
        assertEquals(listOf("🥶 Przymrozek: jutro minimum −4 °C"), told.mapNotNull { it.notice?.title })
    }

    @Test
    fun `a cold night is told the evening before, once`() {
        val settings = choosing(NoticeKind.Cold to Choice(Mode.At, at = 18 * 60, before = 1, limit = 3))
        val weather = forecast(WeatherForecast.Day(DAY, tempMin = 5f), WeatherForecast.Day(DAY.plusDays(1), tempMin = 2f), WeatherForecast.Day(DAY.plusDays(2), tempMin = null))
        val planned = plan(settings, at(12), weather = weather).single()
        assertEquals(at(18), planned.at)
        // Above zero it isn't called a frost, and it is said how fresh the forecast is.
        assertEquals("🥶 Zimna noc: jutro minimum 2 °C", planned.notice!!.title)
        assertEquals("Piaseczno · prognoza z 12:00", planned.notice.text)
        assertEquals(listOf(DAY.plusDays(1), Where.Day), listOf(planned.notice.day, planned.notice.where))
        // The next forecast says the same.
        assertEquals(emptyList<Planned>(), plan(settings, at(20), weather = forecast(WeatherForecast.Day(DAY.plusDays(1), tempMin = 1f), at = at(19)), sent = planned.ids.toSet()))
        // This night's cold is told in the morning, but not once it has passed.
        val now = choosing(NoticeKind.Cold to Choice(Mode.Now, limit = 3))
        val night = forecast(WeatherForecast.Day(DAY, tempMin = -1f), at = at(6))
        assertEquals(listOf(1, 0), listOf(8, 12).map { plan(now, at(it), weather = night).size })
        // An old forecast says nothing.
        assertEquals(emptyList<Planned>(), plan(settings, at(18), weather = weather.copy(at = at(4))))
        // Chosen in the evening, it isn't told for the hour that has passed.
        assertEquals(emptyList<Planned>(), plan(settings.choose("g1", NoticeKind.Cold, settings.choice("g1", NoticeKind.Cold).copy(since = at(19))), at(19, 30), weather = weather.copy(at = at(19))))
    }

    @Test
    fun `what is seen in the forecast is told at once, but not in the quiet hours`() {
        val settings = choosing(NoticeKind.Wind to Choice(Mode.Now, limit = 50), NoticeKind.Hail to Choice(Mode.Now), NoticeKind.Storm to Choice(Mode.Now, loud = true))
        val weather = forecast(
            WeatherForecast.Day(DAY, gusts = 72f), WeatherForecast.Day(DAY.plusDays(1), wind = 55f, conditions = Conditions.Thunderstorm, hail = false), WeatherForecast.Day(DAY.plusDays(4), gusts = 99f), at = at(22),
        )
        val now = at(23)
        val planned = plan(settings, now, weather = weather)
        assertEquals(listOf("⛈️ Burza: jutro"), planned.due(now).map { it.title })
        // The wind waits for the morning; both days are told together.
        val wind = planned.single { it.notice?.kind == NoticeKind.Wind }
        assertEquals("💨 Silny wiatr: dzisiaj w porywach 72 km/h, jutro do 55 km/h", wind.notice!!.title)
        assertEquals(at(7, day = DAY.plusDays(1)), wind.at)
        assertEquals(2, wind.ids.size)
    }

    @Test
    fun `days without rain are counted only when all are known`() {
        val settings = choosing(NoticeKind.Dry to Choice(Mode.Now, limit = 3), NoticeKind.Rain to Choice(Mode.Now, limit = 20))
        fun days(vararg mm: Float?) = forecast(*mm.mapIndexed { i, one -> WeatherForecast.Day(DAY.plusDays(i.toLong()), precipitation = one) }.toTypedArray())
        val dry = plan(settings, at(12), weather = days(0f, 0.4f, 0f, 9f)).single()
        assertEquals("🏜️ Bez deszczu: 3 dni, do 13 maj", dry.notice!!.title)
        assertEquals(emptyList<Planned>(), plan(settings, at(12), weather = days(0f, null, 0f, 0f)))
        // The same spell isn't told again the next day.
        assertEquals(emptyList<Planned>(), plan(settings, at(12, day = DAY.plusDays(1)), weather = forecast(*(1L..4L).map { WeatherForecast.Day(DAY.plusDays(it), precipitation = 0f) }.toTypedArray(), at = at(12, day = DAY.plusDays(1))), sent = dry.ids.toSet()))
        assertEquals("🌧️ Intensywne opady: dzisiaj 20,5 mm", plan(settings, at(12), weather = days(20.5f, 0f)).single().notice!!.title)
    }

    @Test
    fun `two sowings and three works come in one report`() {
        val works = garden.copy(
            tasks = listOf(
                Task("s1", TaskKind.Sowing, speciesId = "tomato-s", dueOn = DAY), Task("s2", TaskKind.Sowing, speciesId = "basil-s", dueOn = DAY),
                Task("w1", TaskKind.Fertilizing, speciesId = "apple-s", dueOn = DAY), Task("w2", TaskKind.Pruning, speciesId = "lavender-s", dueOn = DAY), Task("w3", TaskKind.Watering, dueOn = DAY),
                Task("late", TaskKind.Weeding, dueOn = DAY.minusDays(2)), Task("done", TaskKind.Sowing, dueOn = DAY, doneOn = DAY), Task("next", TaskKind.Sowing, dueOn = DAY.plusDays(1)),
            ),
            photos = listOf(Photo("p", "tomato-s", takenOn = DAY.minusYears(2)), Photo("q", "basil-s", takenOn = DAY.minusYears(1).minusDays(1))),
        )
        val report = Choice(Mode.Report)
        val settings = choosing(NoticeKind.Sowing to report, NoticeKind.Works to report, NoticeKind.Overdue to report, NoticeKind.Memories to report, NoticeKind.Today to report)
        val told = plan(settings, at(7), works).due(at(7)).single()
        assertEquals("☀️ Dziś w ogrodzie", told.title)
        assertEquals(
            listOf("🌰 Siew (2): 🍅 Pomidor, 🌱 Bazylia", "🌿 Pozostałe prace (3): Nawożenie: 🍎 Jabłoń, Przycinanie: 🪻 Lawenda, Podlewanie", "⏳ Zaległe (1): Pielenie", "📷 1 zdjęcie sprzed 2 lat: Pomidor"),
            told.text.lines(),
        )
        assertEquals(DAY, told.day)
        // Once a day, and never empty.
        assertEquals(listOf(DAY.atTime(7, 0), DAY.plusDays(1).atTime(7, 0)), live(settings, at(5), at(23, day = DAY.plusDays(1)), works).map { it.first })
        assertEquals(emptyList<Any>(), live(settings, at(5), at(23), garden))
        // The phone was off in the morning.
        assertEquals(emptyList<Any>(), plan(settings, at(16), works).due(at(16)))
        // Mind the forecast only when it is fresh.
        assertTrue(plan(settings, at(7), works, forecast(WeatherForecast.Day(DAY, 3f, 14f, 0f), at = at(6))).due(at(7)).single().text.startsWith("🌤️ od 3 do 14 °C · bez opadów\n"))
        assertEquals(told, plan(settings, at(7), works, forecast(WeatherForecast.Day(DAY, 3f, 14f, 0f), at = at(18, day = DAY.minusDays(1)))).due(at(7)).single())
    }

    @Test
    fun `work told on its own is gone once it is done or moved`() {
        val sow = Task("s1", TaskKind.Sowing, speciesId = "tomato-s", dueOn = DAY.plusDays(1))
        val settings = choosing(NoticeKind.Sowing to Choice(Mode.At, at = 8 * 60, before = 1))
        val planned = plan(settings, at(6), garden.copy(tasks = listOf(sow))).single()
        assertEquals(at(8), planned.at)
        assertEquals(listOf("🌰 Siew", "Jutro · 🍅 Pomidor", Where.Task, "s1"), planned.notice!!.run { listOf(title, text, where, about) })
        assertEquals(emptyList<Planned>(), plan(settings, at(6), garden.copy(tasks = listOf(sow.copy(doneOn = DAY)))))
        val moved = plan(settings, at(9), garden.copy(tasks = listOf(sow.copy(dueOn = DAY.plusDays(3)))), sent = planned.ids.toSet()).single()
        assertEquals(at(8, day = DAY.plusDays(2)), moved.at)
    }

    @Test
    fun `each task has one kind`() {
        assertEquals(
            listOf(NoticeKind.Sowing, NoticeKind.Planting, NoticeKind.Replanting, NoticeKind.Works, NoticeKind.Blades, NoticeKind.Inspection, NoticeKind.Maintenance, NoticeKind.Works),
            listOf(
                Task("1", TaskKind.Sowing, dueOn = DAY), Task("2", TaskKind.Planting, dueOn = DAY), Task("3", TaskKind.Planting, "Przesadź do większej doniczki", dueOn = DAY), Task("4", TaskKind.Pruning, dueOn = DAY),
                Task("5", TaskKind.Other, "Wymiana ostrzy", dueOn = DAY, equipmentId = "q"), Task("6", TaskKind.Other, "Serwis", dueOn = DAY, equipmentId = "q"), Task("7", TaskKind.Other, "Smarowanie, ostrzeżenie w instrukcji", dueOn = DAY, equipmentId = "q"),
                Task("8", TaskKind.Other, "Naostrz sekator", dueOn = DAY),
            ).map(::kindOf),
        )
    }

    @Test
    fun `own reminders keep to their days`() {
        val settings = choosing(NoticeKind.Own to NoticeKind.Own.first.copy(mode = Mode.Now))
        val one = Reminder("r", "g1", "Sprawdź wilgotność w skrzyniach", DAY, 8 * 60, Repeat.Days, 3)
        val week = live(settings, at(5), at(12, day = DAY.plusDays(7)), reminders = listOf(one))
        assertEquals(listOf(0L, 3L, 6L).map { DAY.plusDays(it).atTime(8, 0) }, week.map { it.first })
        // Put off by an hour, only this one is.
        val off = one.copy(moved = mapOf(DAY to at(9)))
        assertEquals(listOf(DAY.atTime(9, 0), DAY.plusDays(3).atTime(8, 0)), live(settings, at(5), at(12, day = DAY.plusDays(3)), reminders = listOf(off)).map { it.first })
        // After it was told already, it is told again when it was put off.
        assertEquals(at(9), plan(settings, at(8, 5), reminders = listOf(off), sent = setOf("own r $DAY")).first().at)
        assertEquals(DAY.plusDays(3), plan(settings, at(5), reminders = listOf(one.copy(skipped = setOf(DAY)))).first().notice!!.day)
        assertEquals(emptyList<Planned>(), plan(settings, at(5), reminders = listOf(one.copy(paused = true))))
        // It has its own hour, so the quiet ones don't matter.
        assertEquals(at(23), plan(settings, at(5), reminders = listOf(one.copy(at = 23 * 60))).first().at)
        // The phone was off since yesterday: it is still told, but not one from before it was written.
        assertEquals("co 3 dni · 8:00, wczoraj", plan(settings, at(10, day = DAY.plusDays(1)), reminders = listOf(one)).due(at(10, day = DAY.plusDays(1))).single().text)
        assertEquals(DAY.plusDays(3), plan(settings, at(10), reminders = listOf(one.copy(since = at(9)))).first().notice!!.day)
    }

    @Test
    fun `days of months and years, and the change of time`() {
        val monthly = Reminder("r", "g1", "x", LocalDate.of(2026, 1, 31), 8 * 60, Repeat.Months)
        assertEquals(listOf(LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31), LocalDate.of(2026, 4, 30)), monthly.days(LocalDate.of(2026, 2, 1)).take(3).toList())
        assertEquals(LocalDate.of(2032, 2, 29), monthly.copy(first = LocalDate.of(2028, 2, 29), repeat = Repeat.Years, every = 4).days(LocalDate.of(2028, 3, 1)).first())
        assertEquals(listOf(LocalDate.of(2026, 2, 7)), monthly.copy(repeat = Repeat.Weeks).days(LocalDate.of(2026, 2, 1)).take(1).toList())
        // Eight o'clock stays eight o'clock.
        val daily = monthly.copy(repeat = Repeat.Days)
        assertEquals(listOf(8, 8), listOf(LocalDate.of(2026, 3, 28), LocalDate.of(2026, 3, 29)).map { daily.moment(it, ZONE).local().hour })
        assertNull(monthly.copy(repeat = Repeat.Once).next(at(8), ZONE))
        assertEquals(DAY.plusDays(1), daily.next(at(8), ZONE)!!.first)
    }

    @Test
    fun `blades by the date or by the hours of the mower`() {
        val tools = garden.copy(equipment = listOf(Equipment("q", "Robot"), Equipment("w", "Kosa")), tasks = listOf(Task("b", TaskKind.Other, "Wymiana ostrzy", dueOn = DAY, repeatDays = 60, equipmentId = "q"), Task("c", TaskKind.Other, "Nowy nóż", dueOn = DAY, equipmentId = "w")))
        val settings = choosing(NoticeKind.Blades to Choice(Mode.At, at = 9 * 60)).change("g1") { it.copy(silentTools = setOf("w"), blades = mapOf("q" to Blades(100, 300))) }
        // The date works without the mower being connected.
        assertEquals(listOf("🔧 Wymiana ostrzy"), plan(settings, at(9), tools).mapNotNull { it.notice?.title })
        assertEquals(1, plan(settings, at(9), tools, hours = mapOf("q" to 399)).size)
        val worn = plan(settings, at(9), tools.copy(tasks = emptyList()), hours = mapOf("q" to 412)).single()
        assertEquals("Od ostatniej wymiany kosiła 112 godz.", worn.notice!!.text)
        assertEquals(emptyList<Planned>(), plan(settings, at(9, day = DAY.plusDays(1)), tools.copy(tasks = emptyList()), hours = mapOf("q" to 420), sent = worn.ids.toSet()))
        // Changed: it is counted anew.
        val changed = settings.change("g1") { it.copy(blades = mapOf("q" to Blades(100, 420))) }
        assertEquals(emptyList<Planned>(), plan(changed, at(9), tools.copy(tasks = emptyList()), hours = mapOf("q" to 430), sent = worn.ids.toSet()))
        assertEquals(1, plan(changed, at(9), tools.copy(tasks = emptyList()), hours = mapOf("q" to 520), sent = worn.ids.toSet()).size)
    }

    @Test
    fun `watering ends only when the controller says so`() {
        fun read(minute: Int, active: List<Int>?, delay: Int? = 0, rain: Boolean? = false) = RainBirdReading(at(9, minute), "ESP-TM2", stations = listOf(1, 2, 3), active = active, delayDays = delay, rain = rain)
        assertEquals(emptySet<NoticeKind>(), changes(null, read(0, listOf(1))))
        assertEquals(setOf(NoticeKind.WateringStarted), changes(read(0, emptyList()), read(15, listOf(1))))
        // From section to section.
        assertEquals(emptySet<NoticeKind>(), changes(read(0, listOf(1)), read(15, listOf(2))))
        assertEquals(setOf(NoticeKind.WateringEnded), changes(read(0, listOf(2)), read(15, emptyList())))
        assertEquals(emptySet<NoticeKind>(), changes(read(0, listOf(2)), read(15, null)))
        // The phone was away for half a day.
        assertEquals(emptySet<NoticeKind>(), changes(read(0, listOf(2)), read(0, emptyList()).copy(at = at(21))))
        assertEquals(setOf(NoticeKind.RainHold), changes(read(0, emptyList()), read(15, emptyList(), delay = 2)))
        assertEquals(setOf(NoticeKind.RainHold), changes(read(0, emptyList()), read(15, emptyList(), rain = true)))
        assertEquals(emptySet<NoticeKind>(), changes(read(0, emptyList(), delay = 2), read(15, emptyList(), delay = 1)))
    }

    @Test
    fun `a mower back to charge has not ended its work`() {
        fun read(minute: Int, status: Int, online: Boolean? = true) = MowerReading(at(9, minute), "m", online = online, status = status)
        assertEquals(setOf(NoticeKind.Docked), changes(read(0, 1), read(15, 3)))
        assertEquals(setOf(NoticeKind.MowingEnded), changes(read(15, 3), read(30, 16)))
        assertEquals(setOf(NoticeKind.Docked, NoticeKind.MowingEnded), changes(read(0, 1), read(15, 7)))
        assertEquals(emptySet<NoticeKind>(), changes(read(0, 3), read(15, 1)))
        assertEquals(emptySet<NoticeKind>(), changes(read(0, 7), read(15, 16)))
        assertEquals(setOf(NoticeKind.MowerFailed), changes(read(0, 1), read(15, 12)))
        assertEquals(setOf(NoticeKind.MowerStuck), changes(read(0, 1), read(15, 6)))
        // The gateway doesn't hear it, so what it says is of long ago.
        assertEquals(emptySet<NoticeKind>(), changes(read(0, 1), read(15, 7, online = false)))
    }

    @Test
    fun `quiet hours over midnight and within a day`() {
        val night = NoticeSettings()
        assertEquals(listOf(9 * 60, 60, 0, 0), listOf(22 * 60, 6 * 60, 7 * 60, 12 * 60).map(night::quietFor))
        assertEquals(listOf(30, 0), listOf(13 * 60 + 30, 14 * 60).map(night.copy(quietFrom = 13 * 60, quietTo = 14 * 60)::quietFor))
        assertEquals(0, night.copy(quiet = false).quietFor(23 * 60))
    }
}
