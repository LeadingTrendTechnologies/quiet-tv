package tv.quiet.home

import java.io.IOException
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
    private val now = 1_700_000_000_000L
    private val annArbor = WeatherPlace(42.2804, -83.7430, now - 60_000L)

    @Test
    fun readsPlaceFromNetworkLookup() {
        val place = parsePlace(
            """
            {"success":true,"city":"Ann Arbor","latitude":42.2804,"longitude":-83.743}
            """.trimIndent(),
            now,
        )
        assertEquals(42.2804, place?.latitude)
        assertEquals(-83.743, place?.longitude)
        assertEquals(now, place?.fetchedAt)
    }

    @Test
    fun ignoresAFailedPlaceLookup() {
        assertNull(parsePlace("""{"success":false,"latitude":1,"longitude":2}""", now))
        assertNull(parsePlace("""{"success":true,"latitude":120,"longitude":0}""", now))
    }

    @Test
    fun readsCurrentConditionsAndRounds() {
        val weather = parseCurrent(
            """
            {"current":{"temperature_2m":72.5,"weather_code":2}}
            """.trimIndent(),
        )
        assertEquals(LocalWeather(73, "Partly cloudy"), weather)
        assertEquals(
            LocalWeather(72, "Clear"),
            parseCurrent("""{"current":{"temperature_2m":72.4,"weather_code":0}}"""),
        )
    }

    @Test
    fun namesTheSky() {
        assertEquals("Clear", weatherSky(0))
        assertEquals("Mainly clear", weatherSky(1))
        assertEquals("Partly cloudy", weatherSky(2))
        assertEquals("Overcast", weatherSky(3))
        assertEquals("Fog", weatherSky(45))
        assertEquals("Fog", weatherSky(48))
        assertEquals("Drizzle", weatherSky(53))
        assertEquals("Freezing drizzle", weatherSky(56))
        assertEquals("Rain", weatherSky(61))
        assertEquals("Freezing rain", weatherSky(67))
        assertEquals("Snow", weatherSky(73))
        assertEquals("Snow", weatherSky(77))
        assertEquals("Rain showers", weatherSky(81))
        assertEquals("Snow showers", weatherSky(85))
        assertEquals("Thunderstorm", weatherSky(95))
        assertEquals("Thunderstorm", weatherSky(99))
        assertNull(weatherSky(999))
    }

    @Test
    fun dropsAnUnknownSky() {
        assertNull(parseCurrent("""{"current":{"temperature_2m":70,"weather_code":999}}"""))
    }

    @Test
    fun choosesUnitsFromTheLocale() {
        assertTrue(usesFahrenheit(Locale.US))
        assertTrue(usesFahrenheit(Locale("en", "LR")))
        assertTrue(!usesFahrenheit(Locale.GERMANY))
        assertTrue(!usesFahrenheit(Locale.UK))
        assertTrue(!usesFahrenheit(Locale.ENGLISH))
    }

    @Test
    fun formatsTheLineUnderTheClock() {
        assertEquals("72°  Partly cloudy", formatWeather(LocalWeather(72, "Partly cloudy")))
    }

    @Test
    fun skipsThePlaceLookupWhenItIsStillFresh() {
        val urls = mutableListOf<String>()
        val refresh = refreshLocalWeather(annArbor, now, fahrenheit = true) { url ->
            urls += url
            """{"current":{"temperature_2m":68.2,"weather_code":0}}"""
        }
        assertEquals(listOf(forecastUrl(annArbor, fahrenheit = true)), urls)
        assertTrue(urls.single().contains("temperature_unit=fahrenheit"))
        assertEquals(annArbor, refresh.place)
        assertEquals(LocalWeather(68, "Clear"), refresh.weather)
    }

    @Test
    fun looksUpThePlaceAgainAfterADay() {
        val stale = annArbor.copy(fetchedAt = now - WEATHER_PLACE_MAX_AGE_MS)
        val urls = mutableListOf<String>()
        val refresh = refreshLocalWeather(stale, now, fahrenheit = false) { url ->
            urls += url
            if (url == WEATHER_PLACE_URL) {
                """{"success":true,"latitude":40.0,"longitude":-75.0}"""
            } else {
                """{"current":{"temperature_2m":18.2,"weather_code":61}}"""
            }
        }
        assertEquals(WEATHER_PLACE_URL, urls.first())
        assertTrue(urls.last().contains("temperature_unit=celsius"))
        assertEquals(WeatherPlace(40.0, -75.0, now), refresh.place)
        assertEquals(LocalWeather(18, "Rain"), refresh.weather)
    }

    @Test
    fun keepsTheSavedPlaceWhenTheLookupFails() {
        val stale = annArbor.copy(fetchedAt = now - WEATHER_PLACE_MAX_AGE_MS - 1)
        val refresh = refreshLocalWeather(stale, now, fahrenheit = true) { url ->
            if (url == WEATHER_PLACE_URL) throw IOException("down")
            """{"current":{"temperature_2m":72.4,"weather_code":2}}"""
        }
        assertEquals(stale, refresh.place)
        assertEquals(LocalWeather(72, "Partly cloudy"), refresh.weather)
    }

    @Test
    fun leavesTheReadingAloneWhenTheForecastFails() {
        val refresh = refreshLocalWeather(annArbor, now, fahrenheit = true) {
            throw IOException("down")
        }
        assertEquals(annArbor, refresh.place)
        assertNull(refresh.weather)
    }

    @Test
    fun staysQuietWithNoPlace() {
        val refresh = refreshLocalWeather(saved = null, nowMillis = now, fahrenheit = true) {
            throw IOException("down")
        }
        assertNull(refresh.place)
        assertNull(refresh.weather)
    }
}
