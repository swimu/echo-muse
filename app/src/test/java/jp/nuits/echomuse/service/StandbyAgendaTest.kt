package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class StandbyAgendaTest {
    private val now = Instant.parse("2026-12-27T23:00:00Z")

    private fun payload(events: JSONArray = JSONArray()) = JSONObject()
        .put("date", "2026-12-28")
        .put("fetched_at", "2026-12-28T07:55:00+09:00")
        .put("expires_at", "2026-12-28T13:00:00+09:00")
        .put("events", events)

    @Test fun acceptsAnEmptySnapshotButRejectsAnExpiredOne() {
        assertTrue(StandbyAgenda.parse(payload(), now).events.isEmpty())
        val expired = payload().put("expires_at", "2026-12-28T08:00:00+09:00")
        assertEquals("invalid_params", assertThrows(CommandFailure::class.java) {
            StandbyAgenda.parse(expired, now)
        }.code)
    }

    @Test fun preservesOptionalCalendarColorsAndRejectsInvalidValues() {
        val event = JSONObject()
            .put("title", "Lunch")
            .put("start", "2026-12-28T12:00:00+09:00")
            .put("end", "2026-12-28T13:00:00+09:00")
        val events = JSONArray().put(event)
        assertEquals(null, StandbyAgenda.parse(payload(events), now).events.single().color)
        event.put("color", "#33b679")
        assertEquals("#33b679", StandbyAgenda.parse(payload(events), now).events.single().color)
        event.put("color", "#FF33B679")
        assertThrows(CommandFailure::class.java) { StandbyAgenda.parse(payload(events), now) }
    }

    @Test fun rejectsTheWholeSnapshotWhenAnEventIsMalformed() {
        val event = JSONObject()
            .put("title", "ランチ")
            .put("start", "2026-12-28T12:00:00+09:00")
            .put("end", "2026-12-28T13:00:00+09:00")
        val valid = JSONArray().put(event)
        assertEquals("ランチ", StandbyAgenda.parse(payload(valid), now).events.single().title)
        val invalid = valid.put(JSONObject().put("title", "Missing timestamps"))
        assertThrows(CommandFailure::class.java) { StandbyAgenda.parse(payload(invalid), now) }
    }
}
