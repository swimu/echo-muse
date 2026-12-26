package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

class StandbyBriefingDataTest {
    private val now = Instant.parse("2026-12-28T03:00:00Z")

    @Test fun acceptsOnlyTheIntendedMemoDateAndPreservesLineBreaks() {
        val checklist = JSONObject().put("date", "2026-12-28").put("text", "Umbrella\nLight scarf")
        assertEquals("Umbrella\nLight scarf", StandbyMemo.parse(checklist, prep = false, now).text)
        assertThrows(CommandFailure::class.java) { StandbyMemo.parse(checklist, prep = true, now) }
        val prep = JSONObject().put("date", "2026-12-29").put("text", "")
        assertEquals("", StandbyMemo.parse(prep, prep = true, now).text)
    }

    @Test fun sortsTemperatureSamplesAndExcludesReadingsOlderThanTwelveHours() {
        val latest = point("2026-12-28T11:00:00+09:00", 22.0)
        val earlier = point("2026-12-28T00:00:00+09:00", 15.5)
        val expired = point("2026-12-27T23:59:00+09:00", 14.0)
        val points = JSONArray().put(latest).put(expired).put(earlier)
        val payload = JSONObject().put("points", points)
        assertEquals(listOf(15.5, 22.0), StandbyTemperatureHistory.parse(payload, now).points.map { it.celsius })
        points.put(latest)
        assertThrows(CommandFailure::class.java) { StandbyTemperatureHistory.parse(payload, now) }
    }

    private fun point(time: String, celsius: Double) = JSONObject()
        .put("at", time)
        .put("room_c", celsius)
}
