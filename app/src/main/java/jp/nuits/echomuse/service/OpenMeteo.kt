package jp.nuits.echomuse.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

internal enum class WeatherLocation(val latitude: String, val longitude: String) {
    KOBE("34.72", "135.26"),
    OSAKA("34.69", "135.49"),
}

internal fun showsOsakaWeather(japanTime: LocalDateTime): Boolean =
    japanTime.dayOfWeek <= DayOfWeek.FRIDAY && japanTime.hour in 5..11

internal data class CurrentWeather(val temperature: Double, val code: Int, val isDay: Boolean)
internal data class HourlyWeather(val time: LocalDateTime, val temperature: Double, val code: Int, val rainChance: Int?)
internal data class DailyWeather(val date: LocalDate, val high: Double, val low: Double, val code: Int, val rainChance: Int?)

internal data class LocalWeather(
    val current: CurrentWeather,
    val hourly: List<HourlyWeather>,
    val daily: List<DailyWeather>,
)

internal object OpenMeteo {
    internal fun requestUrl(location: WeatherLocation): URI = URI(
        "https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}" +
            "&timezone=Asia%2FTokyo&forecast_days=8" +
            "&current=temperature_2m,weather_code,is_day" +
            "&hourly=temperature_2m,weather_code,precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
    )

    suspend fun fetch(location: WeatherLocation): LocalWeather? = withContext(Dispatchers.IO) {
        try {
            val connection = requestUrl(location).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.useCaches = false
                connection.setRequestProperty("Accept", "application/json")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val json = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parse(JSONObject(json))
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: DateTimeException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    internal fun parse(response: JSONObject): LocalWeather {
        val current = response.getJSONObject("current")
        val hourly = response.getJSONObject("hourly")
        val daily = response.getJSONObject("daily")
        val hourlyTimes = hourly.getJSONArray("time")
        val hourlyTemps = hourly.getJSONArray("temperature_2m").sameLengthAs(hourlyTimes)
        val hourlyCodes = hourly.getJSONArray("weather_code").sameLengthAs(hourlyTimes)
        val hourlyRain = hourly.getJSONArray("precipitation_probability").sameLengthAs(hourlyTimes)
        val days = daily.getJSONArray("time")
        val highs = daily.getJSONArray("temperature_2m_max").sameLengthAs(days)
        val lows = daily.getJSONArray("temperature_2m_min").sameLengthAs(days)
        val dailyCodes = daily.getJSONArray("weather_code").sameLengthAs(days)
        val dailyRain = daily.getJSONArray("precipitation_probability_max").sameLengthAs(days)
        val isDay = current.getInt("is_day")
        require(isDay == 0 || isDay == 1)
        return LocalWeather(
            CurrentWeather(current.getDouble("temperature_2m"), current.getInt("weather_code"), isDay == 1),
            List(hourlyTimes.length()) { index ->
                HourlyWeather(
                    LocalDateTime.parse(hourlyTimes.getString(index)),
                    hourlyTemps.getDouble(index),
                    hourlyCodes.getInt(index),
                    hourlyRain.rainChance(index),
                )
            },
            List(days.length()) { index ->
                DailyWeather(
                    LocalDate.parse(days.getString(index)),
                    highs.getDouble(index),
                    lows.getDouble(index),
                    dailyCodes.getInt(index),
                    dailyRain.rainChance(index),
                )
            },
        )
    }

    private fun JSONArray.sameLengthAs(times: JSONArray): JSONArray {
        require(length() == times.length() && length() > 0)
        return this
    }

    private fun JSONArray.rainChance(index: Int): Int? = if (isNull(index)) null
        else getInt(index).also { require(it in 0..100) }
}
