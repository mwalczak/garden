package com.mwalczak.garden.notices

import com.mwalczak.garden.data.Coming
import com.mwalczak.garden.data.Conditions
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.WeatherForecast
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.decimal
import com.mwalczak.garden.data.describe
import com.mwalczak.garden.data.equipmentOf
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.inOrder
import com.mwalczak.garden.data.moment
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.whole
import com.mwalczak.garden.data.yearsBetween
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** A garden as the phone knows it. */
class Known(val garden: String, val snapshot: Snapshot?, val weather: Coming? = null, /** How long each mower has cut, by its card. */ val cutHours: Map<String, Int> = emptyMap())

/** A forecast older than this says too little about the coming night. */
private const val OLD = 12 * 60 * 60 * 1000L
private const val HOUR = 60 * 60 * 1000L
/** So far ahead things are planned; they are worked out anew at least every day. */
private const val AHEAD = 8L

/**
 * What a garden's user is to be told about from now on, or should have been already, worked out from what the phone knows. It is the
 * same each time: `sent` tells what was told, so nothing is repeated, and what is no longer true isn't here any more.
 */
class Planner(private val settings: NoticeSettings, private val known: Known, private val reminders: List<Reminder>, private val sent: Set<String>, private val now: Long, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val here = settings.of(known.garden)
    private val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    private val snapshot = known.snapshot
    private val open = snapshot?.tasks.orEmpty().filter { it.doneOn == null }.inOrder()

    private fun LocalDate.at(minutes: Int) = atStartOfDay().plusMinutes(minutes.toLong()).atZone(zone).toInstant().toEpochMilli()

    fun all(): List<Planned> {
        if (!settings.on) return emptyList()
        return (own() + tasks() + weather() + overdue() + moon() + memories() + blades() + report())
            .filter { one -> one.ids.any { it !in sent } && one.until > now }
    }

    /** When the forecast has to be looked at again, whatever it says now. */
    fun looks(): List<Long> = if (!settings.on) emptyList() else NoticeKind.entries.filter { it.group == NoticeGroup.Weather }.mapNotNull { choice(it, Mode.At) }.map { choice -> today.at(choice.at).let { if (it > now) it else today.plusDays(1).at(choice.at) } }

    private fun choice(kind: NoticeKind, mode: Mode? = null) = settings.choice(known.garden, kind).takeIf { it.mode != Mode.Off && (mode == null || it.mode == mode) }

    /** Moved out of the quiet hours, unless it may be told in them. */
    private fun heard(at: Long, choice: Choice): Long {
        if (choice.loud) return at
        val time = Instant.ofEpochMilli(at).atZone(zone)
        val quiet = settings.quietFor(time.hour * 60 + time.minute)
        return if (quiet == 0) at else time.toLocalDateTime().plusMinutes(quiet.toLong()).atZone(zone).toInstant().toEpochMilli()
    }

    /** Left out when it was due before the user asked for it. */
    private fun planned(choice: Choice, at: Long, until: Long, notice: Notice): Planned? =
        if (at < choice.since) null else Planned(notice.ids, heard(at, choice), maxOf(until, heard(at, choice) + HOUR), notice)

    private fun own(): List<Planned> {
        val choice = choice(NoticeKind.Own) ?: return emptyList()
        return reminders.filter { it.garden == known.garden }.flatMap { one ->
            one.ahead(now, zone).takeWhile { (day) -> day <= today.plusDays(AHEAD) || day in one.moved }.take(60).map { (day, at) ->
                // Put off, it is to be told anew.
                val id = "own ${one.id} $day" + one.moved[day]?.let { " $it" }.orEmpty()
                val late = day.takeIf { it != today && it !in one.moved }?.let { ", ${it.relative(today)}" }.orEmpty()
                val about = snapshot?.let { it.placeOf(Task("", TaskKind.Other, dueOn = day, speciesId = one.speciesId, plantId = one.plantId, sectionId = one.sectionId)) ?: it.equipment.firstOrNull { e -> e.id == one.equipmentId }?.name }
                planned(choice.copy(since = 0), at, at + 2 * 24 * HOUR, Notice(id, NoticeKind.Own, known.garden, one.text, listOfNotNull(about, one.describe().takeIf { one.repeat != Repeat.Once }, clock(one.at) + late).joinToString(" · "), Where.Reminders, day, one.id))
            }.toList()
        }.filterNotNull()
    }

    /** Each of its own, at the hour chosen for its kind. */
    private fun tasks(): List<Planned> = open.mapNotNull { task ->
        val choice = choice(kindOf(task), Mode.At) ?: return@mapNotNull null
        if (task.dueOn !in today..today.plusDays(AHEAD + choice.before) || silent(task)) return@mapNotNull null
        val (name, more) = task.heading()
        val `when` = if (choice.before == 0) null else task.dueOn.relative(today).replaceFirstChar { it.uppercase() }
        planned(
            choice, task.dueOn.minusDays(choice.before.toLong()).at(choice.at), task.dueOn.plusDays(1).at(0),
            Notice("task ${task.id} ${task.dueOn}", kindOf(task), known.garden, "${task.icon} $name", listOfNotNull(`when`, thingOf(task), more).joinToString(" · ").ifEmpty { "Na dziś" }, Where.Task, task.dueOn, task.id),
        )
    }

    private fun silent(task: Task) = task.equipmentId != null && task.equipmentId in here.silentTools
    private fun thingOf(task: Task) = snapshot?.run { placeOf(task) ?: equipmentOf(task)?.name }

    /** Enough of the forecast to tell something from it, from today on. */
    private val days: List<WeatherForecast.Day> = known.weather?.takeIf { it.at != null && now - it.at in 0..OLD }?.forecast?.days.orEmpty().filter { it.day >= today }

    private fun weather(): List<Planned> {
        val at = known.weather?.at ?: return emptyList()
        return NoticeKind.entries.filter { it.group == NoticeGroup.Weather && it != NoticeKind.Today }.mapNotNull { kind ->
            val choice = choice(kind)?.takeIf { it.mode == Mode.Now || it.mode == Mode.At } ?: return@mapNotNull null
            // What was seen in the forecast is told now, and of several days at once.
            if (kind == NoticeKind.Dry) {
                val spell = drySpell(choice.limit) ?: return@mapNotNull null
                // The same spell, seen again a day later.
                if (sent.any { id -> id.startsWith("dry ") && LocalDate.parse(id.substringAfterLast(' ')) > today.minusDays(choice.limit.toLong()) && known.garden in id }) return@mapNotNull null
                val told = if (choice.mode == Mode.Now) maxOf(now, choice.since) else today.at(choice.at).let { if (it < choice.since) today.plusDays(1).at(choice.at) else it }
                return@mapNotNull planned(choice, told, today.plusDays(2).at(0), warning(kind, "dry ${known.garden} $today", spell, at))
            }
            // A night's cold is over by the late morning.
            val of = days.filter { kind.isIn(it, choice.limit) && (kind != NoticeKind.Cold || it.day > today || now < today.at(WARMER)) }
            if (choice.mode == Mode.Now) {
                val soon = of.filter { it.day <= today.plusDays(SOON) && idOf(kind, it) !in sent }.ifEmpty { return@mapNotNull null }
                planned(choice, maxOf(now, choice.since), soon.last().day.plusDays(1).at(0), warning(kind, idOf(kind, soon.first()), soon, at).copy(with = soon.drop(1).map { idOf(kind, it) }))
            } else {
                // The next one; the later ones are seen from the next forecast.
                val next = of.firstOrNull { idOf(kind, it) !in sent && it.day.minusDays(choice.before.toLong()).at(choice.at) >= choice.since } ?: return@mapNotNull null
                planned(choice, next.day.minusDays(choice.before.toLong()).at(choice.at), next.day.plusDays(1).at(0), warning(kind, idOf(kind, next), listOf(next), at))
            }
        }
    }

    private fun idOf(kind: NoticeKind, day: WeatherForecast.Day) = "${kind.name} ${known.garden} ${day.day}"

    /** From the first full day on; null when it isn't known to be dry. */
    private fun drySpell(length: Int): List<WeatherForecast.Day>? = days.take(length).takeIf { it.size == length && it.all { day -> day.precipitation != null && day.precipitation < 1 } }

    private fun warning(kind: NoticeKind, id: String, of: List<WeatherForecast.Day>, at: Long): Notice {
        val place = snapshot?.garden?.location?.place
        val fresh = "prognoza z ${Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().moment(today)}"
        return Notice(id, kind, known.garden, "${kind.icon} ${told(kind, of)}", listOfNotNull(place, fresh).joinToString(" · ").replaceFirstChar { it.uppercase() }, Where.Day, of.first().day)
    }

    /** E.g. "Upał: jutro do 33 °C, śr., 2 lip do 34 °C". */
    private fun told(kind: NoticeKind, of: List<WeatherForecast.Day>): String {
        if (kind == NoticeKind.Dry) return "Bez deszczu: ${count(of.size, "dzień", "dni", "dni")}, do ${of.last().day.short(today)}"
        val name = when (kind) {
            // Above zero a cold night isn't yet a frost.
            NoticeKind.Cold -> if (of.any { it.frost }) "Przymrozek" else "Zimna noc"
            else -> kind.label
        }
        return "$name: " + of.joinToString(", ") { day -> listOfNotNull(day.day.relative(today), kind.valueOf(day)).joinToString(" ") }
    }

    private fun overdue(): List<Planned> {
        val choice = choice(NoticeKind.Overdue)?.takeIf { it.mode == Mode.At || it.mode == Mode.Weekly } ?: return emptyList()
        val late = late().ifEmpty { return emptyList() }
        val day = if (choice.mode == Mode.At) nextAt(choice) else nextWeekly(choice)
        return listOfNotNull(planned(choice, day.at(choice.at), day.plusDays(1).at(0), Notice("late ${known.garden} $day", NoticeKind.Overdue, known.garden, "⏳ Zaległe prace: ${late.size}", late.names(), Where.Day, day)))
    }

    private fun late() = open.filter { it.dueOn < today && !silent(it) }
    private fun List<Task>.names() = take(5).joinToString(", ") { task -> listOfNotNull(task.heading().first, thingOf(task)).joinToString(": ") } + if (size > 5) " i ${size - 5} więcej" else ""

    /** Today, until it has passed so long ago that the next day comes first. */
    private fun nextAt(choice: Choice) = if (now < today.at(choice.at) + LATE) today else today.plusDays(1)
    private fun nextWeekly(choice: Choice): LocalDate = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(choice.weekday))).let { if (it == today && now >= today.at(choice.at) + LATE) it.plusWeeks(1) else it }

    private fun moon(): List<Planned> {
        val choice = choice(NoticeKind.Moon, Mode.At) ?: return emptyList()
        return (0..AHEAD).map(today::plusDays).mapNotNull { day ->
            val (title, text) = moonOn(day) ?: return@mapNotNull null
            planned(choice, day.at(choice.at), day.plusDays(1).at(0), Notice("moon ${known.garden} $day", NoticeKind.Moon, known.garden, title, text, Where.Day, day))
        }
    }

    /** The quarter that begins on a day, with what tradition advises then. */
    private fun moonOn(day: LocalDate): Pair<String, String>? {
        val sky = skyOf(day, snapshot?.garden ?: return null)
        val phase = sky.phase.icon ?: return null
        return "$phase ${sky.phase.name}" to listOfNotNull(sky.quarter?.let { "${it.icon} ${it.name}: ${it.about}" }, "dzień odpoczynku".takeIf { sky.rest }).joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    private fun memories(): List<Planned> {
        val choice = choice(NoticeKind.Memories, Mode.Weekly) ?: return emptyList()
        val day = nextWeekly(choice)
        val text = memoriesOf(day, week = true) ?: return emptyList()
        return listOfNotNull(planned(choice, day.at(choice.at), day.plusDays(1).at(0), Notice("memories ${known.garden} $day", NoticeKind.Memories, known.garden, "📷 Ten tydzień w poprzednich latach", text, Where.Day, day)))
    }

    /** E.g. "3 zdjęcia sprzed roku: Pomidor, Dynia"; null without any. */
    private fun memoriesOf(day: LocalDate, week: Boolean): String? {
        val garden = snapshot ?: return null
        val shown = garden.photos.filter { !it.ofThing && it.takenOn < day }.groupBy { photo -> if (week) yearsBetween(photo.takenOn, day) else (day.year - photo.takenOn.year).takeIf { years -> photo.takenOn == day.minusYears(years.toLong()) } }
        return shown.entries.filter { it.key != null }.sortedBy { it.key }.joinToString(" · ") { (years, photos) ->
            val of = photos.mapNotNull { garden.species[it.speciesId]?.name }.distinct()
            "${photoCount(photos.size)} sprzed ${if (years == 1) "roku" else "$years lat"}" + (if (of.isEmpty()) "" else ": " + of.take(3).joinToString(", "))
        }.ifEmpty { null }
    }

    /** By the hours the mower has cut. */
    private fun blades(): List<Planned> {
        val choice = choice(NoticeKind.Blades, Mode.At) ?: return emptyList()
        return worn().mapNotNull { (one, hours) ->
            val day = nextAt(choice)
            planned(choice, day.at(choice.at), day.plusDays(1).at(0), Notice("blades ${one.id} ${here.blades[one.id]!!.from}", NoticeKind.Blades, known.garden, "🔪 Wymiana ostrzy: ${one.name}", "Od ostatniej wymiany kosiła $hours godz.", Where.Tool, about = one.id))
        }
    }

    /** Mowers whose blades have cut long enough, and how long. */
    private fun worn(): List<Pair<Equipment, Int>> = here.blades.mapNotNull { (id, rule) ->
        val hours = (known.cutHours[id] ?: return@mapNotNull null) - rule.from
        snapshot?.equipment?.firstOrNull { it.id == id && it.status != EquipmentStatus.Retired && id !in here.silentTools }?.takeIf { hours >= rule.every }?.let { it to hours }
    }

    /** One for all that was chosen for it; without anything to say it isn't told at all. */
    private fun report(): List<Planned> {
        if (NoticeKind.entries.none { choice(it, Mode.Report) != null }) return emptyList()
        return listOf(today, today.plusDays(1)).filter { it.at(here.reportAt) >= here.reportSince }.map { day ->
            val at = day.at(here.reportAt)
            val lines = if (day == today) reportLines() else emptyList()
            val id = "report ${known.garden} $day"
            Planned(listOf(id), at, at + LATE, if (lines.isEmpty()) null else Notice(id, NoticeKind.Report, known.garden, "☀️ Dziś w ogrodzie", lines.joinToString("\n"), Where.Day, day))
        }
    }

    private fun reportLines(): List<String> {
        fun on(kind: NoticeKind) = choice(kind, Mode.Report)
        val lines = ArrayList<String>()
        if (on(NoticeKind.Today) != null) days.firstOrNull { it.day == today }?.describe()?.ifEmpty { null }?.let { lines += "🌤️ $it" }
        for (kind in NoticeKind.entries.filter { it.group == NoticeGroup.Weather }) {
            val choice = on(kind) ?: continue
            // The coming night belongs to tomorrow in the forecast.
            val of = if (kind == NoticeKind.Dry) drySpell(choice.limit).orEmpty() else days.filter { it.day <= today.plusDays(1) && kind.isIn(it, choice.limit) }
            if (of.isNotEmpty()) lines += "${kind.icon} ${told(kind, of)}"
        }
        for (kind in listOf(NoticeKind.Sowing, NoticeKind.Planting, NoticeKind.Replanting, NoticeKind.Works, NoticeKind.Inspection, NoticeKind.Blades, NoticeKind.Maintenance)) {
            val choice = on(kind) ?: continue
            val due = open.filter { kindOf(it) == kind && !silent(it) && (it.dueOn == today || it.dueOn == today.plusDays(choice.before.toLong())) }
            for ((day, tasks) in due.groupBy { it.dueOn }) lines += "${kind.icon} ${kind.label}${if (day == today) "" else " " + day.relative(today)} (${tasks.size}): ${if (kind.group == NoticeGroup.Work && kind != NoticeKind.Works) tasks.things() else tasks.names()}"
            if (kind == NoticeKind.Blades) worn().forEach { (one, hours) -> lines += "${kind.icon} Wymiana ostrzy: ${one.name}, po $hours godz. koszenia" }
        }
        if (on(NoticeKind.Overdue) != null) late().takeIf { it.isNotEmpty() }?.let { lines += "⏳ Zaległe (${it.size}): ${it.names()}" }
        if (on(NoticeKind.Moon) != null) moonOn(today)?.let { (title, text) -> lines += listOf(title, text).filter { it.isNotEmpty() }.joinToString(". ") }
        if (on(NoticeKind.Memories) != null) memoriesOf(today, week = false)?.let { lines += "📷 $it" }
        return lines
    }

    /** What they are about; the kind is said already. */
    private fun List<Task>.things() = take(5).joinToString(", ") { thingOf(it) ?: it.heading().second ?: it.heading().first } + if (size > 5) " i ${size - 5} więcej" else ""

    private companion object {
        /** With "at once", what will be in so many days. */
        const val SOON = 2L
        /** What was to be told in the morning isn't told in the evening. */
        const val LATE = 8 * HOUR
        const val WARMER = 10 * 60
    }
}

private val REPLANT = Regex("przesad", RegexOption.IGNORE_CASE)
private val BLADE = Regex("ostrz(?!e[gż])|\\bnoż[ey]", RegexOption.IGNORE_CASE)
private val INSPECT = Regex("przegląd|serwis", RegexOption.IGNORE_CASE)

/** The one kind a task belongs to, so that nobody is told of it twice. */
fun kindOf(task: Task): NoticeKind {
    val words = task.notes.orEmpty()
    return when {
        task.equipmentId != null && BLADE in words -> NoticeKind.Blades
        task.equipmentId != null && INSPECT in words -> NoticeKind.Inspection
        task.equipmentId != null -> NoticeKind.Maintenance
        REPLANT in words -> NoticeKind.Replanting
        task.kind == TaskKind.Sowing -> NoticeKind.Sowing
        task.kind == TaskKind.Planting -> NoticeKind.Planting
        else -> NoticeKind.Works
    }
}

/** Whether a warning is about a day. What isn't known is no reason to warn, nor to say that nothing will happen. */
private fun NoticeKind.isIn(day: WeatherForecast.Day, limit: Int): Boolean = when (this) {
    NoticeKind.Cold -> day.tempMin != null && day.tempMin < limit
    NoticeKind.Heat -> day.tempMax != null && day.tempMax > limit
    NoticeKind.Storm -> day.conditions == Conditions.Thunderstorm
    NoticeKind.Hail -> day.hail == true
    NoticeKind.Wind -> (day.gusts ?: day.wind)?.let { it > limit } == true
    NoticeKind.Rain -> day.precipitation != null && day.precipitation > limit
    else -> false
}

private fun NoticeKind.valueOf(day: WeatherForecast.Day): String? = when (this) {
    NoticeKind.Cold -> "minimum ${decimal(day.tempMin!!)} °C"
    NoticeKind.Heat -> "do ${decimal(day.tempMax!!)} °C"
    NoticeKind.Wind -> if (day.gusts != null) "w porywach ${whole(day.gusts)} km/h" else "do ${whole(day.wind!!)} km/h"
    NoticeKind.Rain -> "${decimal(day.precipitation!!)} mm"
    else -> null
}
