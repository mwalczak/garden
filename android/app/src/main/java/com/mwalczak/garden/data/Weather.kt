package com.mwalczak.garden.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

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
    )
}

/** E.g. "od −1 do 12 °C · deszcz 80%, 2,5 mm · możliwy przymrozek"; what isn't known is left out. */
fun WeatherForecast.Day.describe(): String = listOfNotNull(
    if (tempMin != null && tempMax != null) "od ${whole(tempMin)} do ${whole(tempMax)} °C" else null,
    if ((precipitation ?: 0f) > 0) listOfNotNull("${if (conditions == Conditions.Snow) "śnieg" else "opady"} ${decimal(precipitation!!)} mm", precipitationChance?.let { "szansa ${it.toInt()}%" }).joinToString(", ") else "bez opadów".takeIf { precipitation != null },
    "możliwy przymrozek".takeIf { tempMin != null && tempMin < 0 },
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

/** The weather seen since the app was started, by month, so that going from day to day is quick. */
class WeatherStore(private val api: Api) {
    private data class Key(val garden: String, val place: Location, val month: YearMonth, /** The current month grows by a day. */ val asked: LocalDate)
    private val months = ConcurrentHashMap<Key, List<WeatherDay>>()
    private val coming = ConcurrentHashMap<Pair<String, Location>, Pair<Instant, WeatherForecast?>>()

    /** The server doesn't ask for a newer one sooner either. */
    suspend fun forecast(garden: String, place: Location): WeatherForecast? {
        val known = coming[garden to place]?.takeIf { it.first > Instant.now().minusSeconds(30 * 60) }
        return if (known != null) known.second else api.weatherForecast(garden).forecast.also { coming[garden to place] = Instant.now() to it }
    }

    suspend fun month(garden: String, place: Location, month: YearMonth): List<WeatherDay> {
        val key = Key(garden, place, month, LocalDate.now())
        return months[key] ?: api.weather(garden, month.atDay(1), month.atEndOfMonth()).days.also { months[key] = it }
    }
}
