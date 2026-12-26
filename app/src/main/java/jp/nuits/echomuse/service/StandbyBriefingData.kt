package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

data class StandbyMemo(val date: LocalDate, val text: String) {
    companion object {
        internal fun parse(params: JSONObject, prep: Boolean, now: Instant = Instant.now()): StandbyMemo = try {
            val date = LocalDate.parse(params.optString("date"))
            val today = now.atZone(standbyZone).toLocalDate()
            val expected = today.plusDays(if (prep) 1 else 0)
            val text = requireNotNull(params.opt("text") as? String)
            require(date == expected && text.length <= 200)
            StandbyMemo(date, sanitizeDisplayText(text).trim())
        } catch (_: DateTimeException) {
            throw invalidMemo(prep)
        } catch (_: IllegalArgumentException) {
            throw invalidMemo(prep)
        }

        private fun invalidMemo(prep: Boolean): CommandFailure {
            val day = if (prep) "tomorrow" else "today"
            return CommandFailure("invalid_params", "Provide $day's JST date and a text string of at most 200 characters.")
        }
    }
}

data class TemperaturePoint(val time: Instant, val celsius: Double)

data class StandbyTemperatureHistory(val points: List<TemperaturePoint>) {
    companion object {
        internal val window: Duration = Duration.ofHours(12)

        internal fun parse(params: JSONObject, now: Instant = Instant.now()): StandbyTemperatureHistory = try {
            val input = requireNotNull(params.optJSONArray("points"))
            require(input.length() in 1..720)
            val points = List(input.length()) { index ->
                val item = requireNotNull(input.optJSONObject(index))
                val time = OffsetDateTime.parse(item.optString("at")).toInstant()
                val celsius = requireNotNull(item.opt("room_c") as? Number).toDouble()
                require(celsius in -50.0..80.0 && time <= now.plusSeconds(120))
                TemperaturePoint(time, celsius)
            }.sortedBy { it.time }
            require(points.zipWithNext().all { (first, second) -> first.time < second.time })
            val relevant = points.dropWhile { it.time < now.minus(window) }
            require(relevant.isNotEmpty())
            StandbyTemperatureHistory(relevant)
        } catch (_: DateTimeException) {
            throw invalidHistory()
        } catch (_: IllegalArgumentException) {
            throw invalidHistory()
        }

        private fun invalidHistory() = CommandFailure(
            "invalid_params", "Provide up to 720 distinct ISO 8601 timestamped room_c readings and at least one from the last 12 hours.",
        )
    }
}
