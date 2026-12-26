package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class StandbyClimateTest {
    private val now = Instant.parse("2026-12-27T23:00:00Z")

    @Test fun parsesKnownValuesAndExpiresByObservationTime() {
        val climate = StandbyClimate.parse(
            JSONObject()
                .put("observed_at", "2026-12-28T07:55:00+09:00")
                .put("room_c", 20.5)
                .put("ac_mode", "heat")
                .put("setpoint_c", 22),
            now,
        )
        assertEquals(20.5, climate.roomC)
        assertEquals(ClimateMode.HEAT, climate.mode)
        assertEquals(22.0, climate.setpointC)
        assertTrue(climate.isFresh(now))
        assertFalse(climate.isFresh(climate.observedAt.plusSeconds(7200)))
        assertThrows(CommandFailure::class.java) {
            StandbyClimate.parse(JSONObject().put("observed_at", now.toString()).put("room_c", "20"), now)
        }
    }

    @Test fun newerOffSnapshotReplacesHeatAndOlderUpdatesCannotRestoreIt() {
        val clock = Instant.now()
        val state = MutableStateFlow(EchoMuseUiState(pairedOwnerKey = "owner"))
        val handler = DeviceCommandHandler(state, { null }, { null }, {}) { null }
        val heat = JSONObject().put("observed_at", clock.minusSeconds(60).toString())
            .put("ac_mode", "heat").put("setpoint_c", 22)
        val off = JSONObject().put("observed_at", clock.toString()).put("ac_mode", "off")
        assertTrue(handler.executeDeviceCommand("display.climate", heat, "owner").getBoolean("applied"))
        assertTrue(handler.executeDeviceCommand("display.climate", off, "owner").getBoolean("applied"))
        assertFalse(handler.executeDeviceCommand("display.climate", heat, "owner").getBoolean("applied"))
        assertEquals(ClimateMode.OFF, state.value.standbyClimate?.mode)
        assertEquals(null, state.value.standbyClimate?.setpointC)
    }
}
