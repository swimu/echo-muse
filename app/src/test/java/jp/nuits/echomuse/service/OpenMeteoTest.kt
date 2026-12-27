package jp.nuits.echomuse.service

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OpenMeteoTest {
    @Test fun usesRegionalCoordinatesAndJapanTimeWithoutAnApiKey() {
        val kobe = OpenMeteo.requestUrl(WeatherLocation.KOBE)
        val osaka = OpenMeteo.requestUrl(WeatherLocation.OSAKA)
        assertEquals("api.open-meteo.com", kobe.host)
        assertTrue(kobe.query.contains("latitude=34.72&longitude=135.26"))
        assertTrue(osaka.query.contains("latitude=34.69&longitude=135.49"))
        assertTrue(kobe.query.contains("timezone=Asia/Tokyo&forecast_days=8"))
        assertFalse(kobe.query.contains("apikey"))
    }

    @Test fun showsOsakaOnlyOnWeekdayMornings() {
        val monday = LocalDate.of(2026, 12, 28)
        assertFalse(showsOsakaWeather(monday.atTime(4, 59)))
        assertTrue(showsOsakaWeather(monday.atTime(5, 0)))
        assertTrue(showsOsakaWeather(monday.plusDays(4).atTime(11, 59)))
        assertFalse(showsOsakaWeather(monday.atTime(12, 0)))
        assertFalse(showsOsakaWeather(monday.plusDays(5).atTime(8, 0)))
        assertFalse(showsOsakaWeather(monday.minusDays(1).atTime(8, 0)))
    }

    @Test fun parsesThreeForecastSectionsWithoutMistakingMissingRainChanceForZero() {
        val forecast = OpenMeteo.parse(response())
        assertEquals(CurrentWeather(5.4, 0, false), forecast.current)
        assertEquals(HourlyWeather(LocalDateTime.of(2026, 12, 27, 0, 0), 5.3, 0, null), forecast.hourly.first())
        assertEquals(0, forecast.hourly.last().rainChance)
        assertEquals(DailyWeather(LocalDate.of(2026, 12, 27), 12.0, 4.0, 3, 30), forecast.daily.single())
    }

    @Test fun rejectsMisalignedForecastArrays() {
        val broken = response()
        broken.getJSONObject("daily").put("time", org.json.JSONArray())
        assertThrows(IllegalArgumentException::class.java) { OpenMeteo.parse(broken) }
    }

    private fun response() = JSONObject(
        """
        {
          "current": { "temperature_2m": 5.4, "weather_code": 0, "is_day": 0 },
          "hourly": {
            "time": ["2026-12-27T00:00", "2026-12-27T01:00"],
            "temperature_2m": [5.3, 5.1],
            "weather_code": [0, 1],
            "precipitation_probability": [null, 0]
          },
          "daily": {
            "time": ["2026-12-27"],
            "temperature_2m_max": [12.0],
            "temperature_2m_min": [4.0],
            "weather_code": [3],
            "precipitation_probability_max": [30]
          }
        }
        """.trimIndent(),
    )
}
