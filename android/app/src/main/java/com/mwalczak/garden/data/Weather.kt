package com.mwalczak.garden.data

import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The weather of a past day where the garden is; null is not known, which is not 0. */
@Serializable
data class WeatherDay(
    val day: Day,
    val tempMin: Float? = null,
    val tempMax: Float? = null,
    /** In mm. */
    val precipitation: Float? = null,
    /** In cm. */
    val snowDepth: Float? = null,
)

/** The weather of the same dates in one year. */
@Serializable
data class WeatherPeriod(
    val from: Day,
    /** Yesterday, when the period isn't over. */
    val to: Day,
    val tempMin: Float? = null,
    val tempMax: Float? = null,
    val tempMean: Float? = null,
    val precipitation: Float? = null,
    val frostDays: Int? = null,
    val snowDays: Int? = null,
)

@Serializable
enum class Conditions(val label: String, val icon: String) {
    @SerialName("clear") Clear("bezchmurnie", "☀️"),
    @SerialName("partly_cloudy") PartlyCloudy("częściowe zachmurzenie", "⛅"),
    @SerialName("overcast") Overcast("pochmurno", "☁️"),
    @SerialName("fog") Fog("mgła", "🌫️"),
    @SerialName("drizzle") Drizzle("mżawka", "🌦️"),
    @SerialName("rain") Rain("deszcz", "🌧️"),
    @SerialName("snow") Snow("śnieg", "🌨️"),
    @SerialName("thunderstorm") Thunderstorm("burza", "⛈️"),
}

/** The weather now and in the coming days, from today. */
@Serializable
data class WeatherForecast(val now: Now, val days: List<Day> = emptyList()) {
    @Serializable
    data class Now(val temperature: Float? = null, val conditions: Conditions? = null)

    @Serializable
    data class Day(
        val day: com.mwalczak.garden.data.Day,
        val tempMin: Float? = null,
        val tempMax: Float? = null,
        /** In mm. */
        val precipitation: Float? = null,
        /** In %. */
        val precipitationChance: Float? = null,
        val conditions: Conditions? = null,
        /** The strongest wind and gust, in km/h. */
        val wind: Float? = null,
        val gusts: Float? = null,
        /** A thunderstorm may bring hail. */
        val hail: Boolean? = null,
    ) {
        val frost get() = tempMin != null && tempMin < 0

        /** One line for each thing; what isn't known is named, so that it isn't taken for none. */
        fun details(): List<String> = listOf(
            if (tempMin == null || tempMax == null) "Temperatura: brak danych" else "🌡️ od ${whole(tempMin)} do ${whole(tempMax)} °C",
            when (precipitation) {
                null -> "Opady: brak danych"
                0f -> "💧 bez opadów"
                else -> "💧 ${decimal(precipitation)} mm"
            } + (precipitationChance?.takeIf { precipitation != 0f || it > 0 }?.let { ", szansa ${it.toInt()}%" }.orEmpty()),
            if (wind == null) "Wiatr: brak danych" else "💨 wiatr do ${whole(wind)} km/h" + gusts?.let { ", w porywach ${whole(it)} km/h" }.orEmpty(),
        )
    }
}

/** E.g. "od −1 do 12 °C · deszcz 80%, 2,5 mm · możliwy przymrozek"; what isn't known is left out. */
fun WeatherForecast.Day.describe(): String = listOfNotNull(
    if (tempMin != null && tempMax != null) "od ${whole(tempMin)} do ${whole(tempMax)} °C" else null,
    if ((precipitation ?: 0f) > 0) listOfNotNull("${if (conditions == Conditions.Snow) "śnieg" else "opady"} ${decimal(precipitation!!)} mm", precipitationChance?.let { "szansa ${it.toInt()}%" }).joinToString(", ") else "bez opadów".takeIf { precipitation != null },
    "możliwy przymrozek".takeIf { frost },
).joinToString(" · ")

fun whole(n: Float): String = decimal(n.roundToInt().toFloat())

/** `forecast` is null when nobody said where the garden is. */
@Serializable
data class WeatherToCome(val source: String, val forecast: WeatherForecast? = null)

/** `source` is shown with the data, as their licence asks. */
@Serializable
data class WeatherHistory(val source: String, val days: List<WeatherDay>)

@Serializable
data class WeatherYears(val source: String, val periods: List<WeatherPeriod>)

/** At most one digit after the comma, with a true minus. */
fun decimal(n: Float): String = "%.1f".format(POLISH, n).removeSuffix(",0").replace('-', '−').let { if (it == "−0") "0" else it }

/** What to say about a day; what isn't known is named, so that it isn't taken for none. */
fun WeatherDay.describe(): List<String> = listOfNotNull(
    if (tempMin == null || tempMax == null) "brak danych o temperaturze" else "🌡️ od ${decimal(tempMin)} do ${decimal(tempMax)} °C",
    "🥶 przymrozek".takeIf { tempMin != null && tempMin < 0 },
    when (precipitation) {
        null -> "brak danych o opadach"
        0f -> "bez opadów"
        else -> "🌧️ ${decimal(precipitation)} mm"
    },
    when {
        snowDepth == null -> "brak danych o śniegu"
        snowDepth >= 1 -> "❄️ śnieg ${decimal(snowDepth)} cm"
        else -> null
    },
)

enum class WeatherSpan(val label: String) {
    Month("Miesiąc"), Week("Tydzień"), One("Ten dzień");

    /** The first and the last day around `day`. */
    fun around(day: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        Month -> YearMonth.from(day).let { it.atDay(1) to it.atEndOfMonth() }
        Week -> day.minusDays(3) to day.plusDays(3)
        One -> day to day
    }
}

/** The forecast of a garden as it was last got, which stays when a newer one can't be. */
@Serializable
data class Coming(
    val garden: String,
    val place: Location,
    /** When it was got, in milliseconds since 1970; null when there is none yet. */
    val at: Long? = null,
    val forecast: WeatherForecast? = null,
    /** A newer one is on its way. */
    @Transient val asking: Boolean = false,
    /** The last try didn't succeed. */
    @Transient val failed: Boolean = false,
) {
    val got: LocalDateTime? get() = at?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() }

    /** Also when the phone's clock was set back. */
    fun olderThan(time: Duration, now: Instant = Instant.now()) = at == null || now.toEpochMilli() - at !in 0..<time.toMillis()
}

/** E.g. "14:05", or with the day when it wasn't today. */
fun LocalDateTime.moment(today: LocalDate = LocalDate.now()): String =
    (if (toLocalDate() == today) "" else "${toLocalDate().short(today)}, ") + "%d:%02d".format(hour, minute)

/**
 * The forecast, kept in `dir`, and the past weather seen since the app was started, by month, so that going from day to day is quick.
 * Another town than the garden's can be looked at for a while, until `back`; that isn't kept.
 */
class WeatherStore(private val dir: File, private val api: Api) {
    private data class Key(val garden: String, val place: Location, val month: YearMonth, /** The current month grows by a day. */ val asked: LocalDate)
    private val months = ConcurrentHashMap<Key, List<WeatherDay>>()
    private val _coming = MutableStateFlow<Coming?>(null)
    /** Of the garden on screen. */
    val coming: StateFlow<Coming?> = _coming
    private val _elsewhere = MutableStateFlow<Coming?>(null)
    /** Of the town looked at instead of the garden's. */
    val elsewhere: StateFlow<Coming?> = _elsewhere

    private fun file(garden: String) = File(dir, "weather-$garden.json")

    /** Keeps the forecast of a garden no older than an hour, as long as it is let run. */
    suspend fun keepFresh(garden: String, place: Location) {
        if (_coming.value?.isOf(garden, place) != true) {
            val saved = withContext(Dispatchers.IO) { runCatching { json.decodeFromString<Coming>(file(garden).readText()) }.getOrNull() }
            _coming.value = saved?.takeIf { it.isOf(garden, place) } ?: Coming(garden, place)
        }
        _coming.keepFresh(::refresh)
    }

    /** The same for the town looked at. */
    suspend fun keepElsewhereFresh() = _elsewhere.keepFresh(::refreshElsewhere)

    fun lookAt(garden: String, place: Location) {
        _elsewhere.value = Coming(garden, place)
    }

    fun back() {
        _elsewhere.value = null
    }

    private suspend fun StateFlow<Coming?>.keepFresh(refresh: suspend () -> Unit) {
        while (true) {
            if (value?.olderThan(FRESH) != false) refresh()
            val now = value
            val left = if (now == null || now.failed) RETRY else FRESH - Duration.between(Instant.ofEpochMilli(now.at ?: 0), Instant.now())
            delay(left.toMillis().coerceIn(1_000, FRESH.toMillis()))
        }
    }

    /** The forecast of a garden, also of one that isn't on screen; got anew when it is older than `age` and there is a connection. */
    suspend fun known(garden: String, place: Location, age: Duration? = null): Coming? {
        val shown = _coming.value?.takeIf { it.isOf(garden, place) }
        val kept = shown?.takeIf { it.at != null } ?: withContext(Dispatchers.IO) { runCatching { json.decodeFromString<Coming>(file(garden).readText()) }.getOrNull() }?.takeIf { it.isOf(garden, place) }
        if (age == null || kept?.olderThan(age) == false) return kept
        if (shown != null) {
            refresh()
            return _coming.value?.takeIf { it.isOf(garden, place) }
        }
        val new = try {
            Coming(garden, place, forecast = api.weatherForecast(garden).forecast, at = System.currentTimeMillis())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return kept
        }
        keep(new)
        return new
    }

    private suspend fun keep(new: Coming) = withContext(Dispatchers.IO) { runCatching { file(new.garden).writeText(json.encodeToString(Coming.serializer(), new)) } }

    /** Gets a new forecast now. What is known stays if that fails. */
    suspend fun refresh() = _coming.refresh({ api.weatherForecast(it.garden) }) { keep(it) }

    suspend fun refreshElsewhere() = _elsewhere.refresh({ api.weatherForecast(it.place) })

    private suspend fun MutableStateFlow<Coming?>.refresh(ask: suspend (Coming) -> WeatherToCome, keep: suspend (Coming) -> Unit = {}) {
        val asked = value?.takeIf { !it.asking } ?: return
        fun change(update: (Coming) -> Coming) = update { if (it?.isOf(asked.garden, asked.place) == true) update(it) else it }
        change { it.copy(asking = true) }
        try {
            val new = Coming(asked.garden, asked.place, forecast = ask(asked).forecast, at = System.currentTimeMillis())
            change { new }
            keep(new)
        } catch (e: Exception) {
            change { it.copy(asking = false, failed = e !is CancellationException) }
            if (e is CancellationException) throw e
        }
    }

    suspend fun forget() {
        _coming.value = null
        back()
        withContext(Dispatchers.IO) { dir.listFiles { f -> f.name.startsWith("weather-") }.orEmpty().forEach { it.delete() } }
    }

    private fun Coming.isOf(garden: String, place: Location) = this.garden == garden && this.place == place

    /** Of the garden's town or another one. */
    suspend fun month(garden: Garden, place: Location, month: YearMonth): List<WeatherDay> {
        val key = Key(garden.id, place, month, LocalDate.now())
        val (from, to) = month.atDay(1) to month.atEndOfMonth()
        return months[key] ?: (if (place == garden.location) api.weather(garden.id, from, to) else api.weather(place, from, to)).days.also { months[key] = it }
    }

    private companion object {
        val FRESH: Duration = Duration.ofHours(1)
        /** After a try that failed. */
        val RETRY: Duration = Duration.ofMinutes(10)
    }
}
