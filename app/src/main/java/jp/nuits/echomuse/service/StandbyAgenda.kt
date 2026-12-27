package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal val standbyZone: ZoneId = ZoneId.of("Asia/Tokyo")
private const val STANDBY_DAY_START_HOUR = 5

internal fun standbyDate(time: ZonedDateTime): LocalDate =
    time.withZoneSameInstant(standbyZone).minusHours(STANDBY_DAY_START_HOUR.toLong()).toLocalDate()

data class StandbyEvent(
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val color: String? = null,
)

data class StandbyAgenda(
    val date: LocalDate,
    val fetchedAt: Instant,
    val expiresAt: Instant,
    val events: List<StandbyEvent>,
) {
    internal fun eventsOn(day: LocalDate, now: Instant): List<StandbyEvent>? {
        if (now >= expiresAt || day !in date..date.plusDays(1)) return null
        val startOfDay = day.atStartOfDay(standbyZone).toInstant()
        val endOfDay = day.plusDays(1).atStartOfDay(standbyZone).toInstant()
        return events.filter { it.start < endOfDay && it.end > startOfDay }
    }

    companion object {
        internal fun parse(params: JSONObject, now: Instant = Instant.now()): StandbyAgenda = try {
            val date = LocalDate.parse(params.optString("date"))
            val today = now.atZone(standbyZone).toLocalDate()
            val fetched = OffsetDateTime.parse(params.optString("fetched_at")).toInstant()
            val expires = OffsetDateTime.parse(params.optString("expires_at")).toInstant()
            val items = requireNotNull(params.optJSONArray("events"))
            val first = date.atStartOfDay(standbyZone).toInstant()
            val until = date.plusDays(2).atStartOfDay(standbyZone)
            val latestExpiry = until.plusHours(STANDBY_DAY_START_HOUR.toLong()).toInstant()
            require(date in today.minusDays(1)..today && !fetched.isAfter(now.plusSeconds(120)))
            require(expires > now && expires > fetched && expires <= latestExpiry && items.length() <= 100)
            val events = List(items.length()) { index ->
                val item = requireNotNull(items.optJSONObject(index))
                val title = sanitizeDisplayText(item.opt("title") as? String ?: "").trim()
                val start = OffsetDateTime.parse(item.optString("start")).toInstant()
                val end = OffsetDateTime.parse(item.optString("end")).toInstant()
                val allDay = item.opt("all_day") as? Boolean
                val color = item.opt("color") as? String
                require(title.isNotEmpty() && title.length <= 200 && start < end && end > first &&
                    start < until.toInstant())
                require(!item.has("all_day") || allDay != null)
                require(!item.has("color") || color?.matches(eventColor) == true)
                StandbyEvent(title, start, end, allDay == true, color)
            }
            StandbyAgenda(date, fetched, expires, events.sortedBy { it.start })
        } catch (_: DateTimeException) {
            throw invalidAgenda()
        } catch (_: IllegalArgumentException) {
            throw invalidAgenda()
        }

        private fun invalidAgenda() = CommandFailure(
            "invalid_params", "Provide a JST date, offset timestamps, a current expiry, and up to 100 valid events with optional #RRGGBB colors.",
        )

        private val eventColor = Regex("#[0-9A-Fa-f]{6}")
    }
}
