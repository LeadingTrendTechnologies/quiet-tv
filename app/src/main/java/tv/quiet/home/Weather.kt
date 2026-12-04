package tv.quiet.home

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

internal const val WEATHER_PLACE_URL = "https://ipwho.is/"
internal const val WEATHER_PLACE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
internal const val WEATHER_REFRESH_MS = 30L * 60L * 1000L

private const val USER_AGENT = "Quiet (Google TV)"

private val FAHRENHEIT_COUNTRIES = setOf(
    "US",
    "BS",
    "BZ",
    "KY",
    "LR",
    "MH",
    "MM",
    "FM",
    "PW",
)

internal data class WeatherPlace(
    val latitude: Double,
    val longitude: Double,
    val fetchedAt: Long,
)

internal data class LocalWeather(
    val temperature: Int,
    val sky: String,
)

internal data class WeatherRefresh(
    val place: WeatherPlace?,
    val weather: LocalWeather?,
)

internal fun usesFahrenheit(locale: Locale): Boolean {
    return locale.country.uppercase(Locale.US) in FAHRENHEIT_COUNTRIES
}

internal fun weatherSky(code: Int): String? = when (code) {
    0 -> "Clear"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61, 63, 65 -> "Rain"
    66, 67 -> "Freezing rain"
    71, 73, 75, 77 -> "Snow"
    80, 81, 82 -> "Rain showers"
    85, 86 -> "Snow showers"
    95, 96, 99 -> "Thunderstorm"
    else -> null
}

internal fun formatWeather(weather: LocalWeather): String {
    return "${weather.temperature}°  ${weather.sky}"
}

internal fun parsePlace(json: String, nowMillis: Long): WeatherPlace? {
    if (Regex(""""success"\s*:\s*false""").containsMatchIn(json)) return null
    val latitude = jsonNumber(json, "latitude") ?: return null
    val longitude = jsonNumber(json, "longitude") ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return WeatherPlace(latitude, longitude, nowMillis)
}

internal fun parseCurrent(json: String): LocalWeather? {
    val temperature = jsonNumber(json, "temperature_2m") ?: return null
    val code = jsonNumber(json, "weather_code") ?: return null
    val sky = weatherSky(code.toInt()) ?: return null
    return LocalWeather(temperature.roundToInt(), sky)
}

internal fun forecastUrl(place: WeatherPlace, fahrenheit: Boolean): String {
    val latitude = String.format(Locale.US, "%.4f", place.latitude)
    val longitude = String.format(Locale.US, "%.4f", place.longitude)
    val unit = if (fahrenheit) "fahrenheit" else "celsius"
    return "https://api.open-meteo.com/v1/forecast" +
        "?latitude=$latitude&longitude=$longitude" +
        "&current=temperature_2m,weather_code&temperature_unit=$unit"
}

internal fun refreshLocalWeather(
    saved: WeatherPlace?,
    nowMillis: Long,
    fahrenheit: Boolean,
    fetch: (String) -> String = ::fetchWeatherText,
): WeatherRefresh {
    val fresh = saved != null && nowMillis - saved.fetchedAt < WEATHER_PLACE_MAX_AGE_MS
    val place = if (fresh) {
        saved
    } else {
        runCatching { parsePlace(fetch(WEATHER_PLACE_URL), nowMillis) }.getOrNull() ?: saved
    }
    if (place == null) return WeatherRefresh(place = null, weather = null)
    val weather = runCatching { parseCurrent(fetch(forecastUrl(place, fahrenheit))) }.getOrNull()
    return WeatherRefresh(place = place, weather = weather)
}

private fun fetchWeatherText(url: String): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept", "application/json")
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) throw IOException("weather http $code")
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private fun jsonNumber(json: String, key: String): Double? {
    val match = Regex(""""${Regex.escape(key)}"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
        .find(json)
        ?: return null
    return match.groupValues[1].toDoubleOrNull()
}
