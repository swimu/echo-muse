package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime

enum class ClimateMode(val key: String) {
    OFF("off"), HEAT("heat"), COOL("cool"), AUTO("auto"), DRY("dry"), FAN("fan"),
}

data class StandbyClimate(
    val observedAt: Instant,
    val roomC: Double?,
    val mode: ClimateMode?,
    val setpointC: Double?,
) {
    fun isFresh(now: Instant): Boolean = now < observedAt.plusSeconds(7200)

    companion object {
        internal fun parse(params: JSONObject, now: Instant = Instant.now()): StandbyClimate = try {
            val observedAt = OffsetDateTime.parse(params.optString("observed_at")).toInstant()
            val room = params.temperature("room_c", -50.0..80.0)
            val mode = if (params.has("ac_mode")) {
                requireNotNull(ClimateMode.entries.firstOrNull { it.key == params.opt("ac_mode") })
            } else null
            val setpoint = params.temperature("setpoint_c", 0.0..50.0)
            val result = StandbyClimate(observedAt, room, mode, setpoint)
            require(room != null || mode != null)
            require(setpoint == null || mode != null)
            require(observedAt <= now.plusSeconds(120) && result.isFresh(now))
            result
        } catch (_: DateTimeException) {
            throw invalidClimate()
        } catch (_: IllegalArgumentException) {
            throw invalidClimate()
        }

        private fun JSONObject.temperature(key: String, range: ClosedFloatingPointRange<Double>): Double? {
            if (!has(key)) return null
            return requireNotNull(opt(key) as? Number).toDouble().also { require(it in range) }
        }

        private fun invalidClimate() = CommandFailure(
            "invalid_params", "Provide a recent observed_at with an offset, room_c and/or ac_mode, and optional numeric setpoint_c.",
        )
    }
}
