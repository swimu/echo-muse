package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CommandFailure
import jp.nuits.muse.protocol.GadgetStateStore
import jp.nuits.muse.protocol.SavedPairing
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NightDisplayTest {
    @get:Rule val temp = TemporaryFolder()

    private class Clock : DimTimer {
        private data class Task(val time: Long, val callback: () -> Unit)
        private val tasks = mutableListOf<Task>()
        private var now = 0L

        override fun schedule(delayMs: Long, callback: () -> Unit): () -> Unit {
            val task = Task(now + delayMs, callback)
            tasks.add(task)
            return { tasks.remove(task) }
        }

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val task = tasks.minByOrNull { it.time } ?: break
                if (task.time > end) break
                now = task.time
                tasks.remove(task)
                task.callback()
            }
            now = end
        }
    }

    @Test fun cyclesModesAndPersistsOnlySettings() {
        val file = temp.root.resolve("night.json")
        val display = NightDisplay(file, Clock())
        assertEquals(NightSettings(), display.state.value.settings)
        assertNull(display.state.value.ambientLux)
        assertFalse(display.state.value.nightActive)
        assertTrue(display.cycle().nightActive)
        assertEquals(DimMode.NIGHT, NightDisplay(file, Clock()).state.value.settings.mode)
        assertEquals(DimMode.DAY, display.cycle().settings.mode)
        assertFalse(display.state.value.nightActive)
        assertEquals(DimMode.AUTO, display.cycle().settings.mode)

        display.onLux(12f)
        val updated = display.update(JSONObject("""{"night_percent":73,"dark_lux":0,"bright_lux":1}"""))
        val reopened = NightDisplay(file, Clock()).state.value
        assertEquals(NightSettings(DimMode.AUTO, 73, 0, 1), reopened.settings)
        assertEquals(updated.settings, reopened.settings)
        assertNull(reopened.ambientLux)
        for (broken in listOf("{", "{}", """{"mode":"night","night_percent":0,"dark_lux":5,"bright_lux":5}""")) {
            file.writeText(broken)
            assertEquals(NightSettings(), NightDisplay(file, Clock()).state.value.settings)
        }
    }

    @Test fun usesTimersEvenWithoutAnotherSensorEventAndCancelsInterruptedTransitions() {
        val clock = Clock()
        val display = NightDisplay(temp.root.resolve("night.json"), clock)
        display.onLux(0f)
        clock.advance(3999)
        assertFalse(display.state.value.nightActive)
        display.onLux(6f)
        clock.advance(4000)
        assertFalse(display.state.value.nightActive)

        display.onLux(5f)
        clock.advance(2000)
        display.onLux(3f) // A change within the same band must not restart the timer.
        clock.advance(1999)
        assertFalse(display.state.value.nightActive)
        display.onLux(Float.NaN)
        display.onLux(Float.POSITIVE_INFINITY)
        clock.advance(1)
        assertTrue(display.state.value.nightActive)
        assertEquals(3f, display.state.value.ambientLux)

        display.onLux(15f)
        clock.advance(999)
        assertTrue(display.state.value.nightActive)
        display.onLux(14f)
        clock.advance(1000)
        assertTrue(display.state.value.nightActive)
        display.onLux(20f)
        clock.advance(1000)
        assertFalse(display.state.value.nightActive)
    }

    @Test fun thresholdChangesReevaluateTheLastOnChangeReading() {
        val clock = Clock()
        val display = NightDisplay(temp.root.resolve("night.json"), clock)
        display.onLux(8f)
        clock.advance(5000)
        assertFalse(display.state.value.nightActive)
        display.update(JSONObject("""{"dark_lux":8}"""))
        clock.advance(3999)
        assertFalse(display.state.value.nightActive)
        clock.advance(1)
        assertTrue(display.state.value.nightActive)
        display.update(JSONObject("""{"dark_lux":1,"bright_lux":8}"""))
        clock.advance(1000)
        assertFalse(display.state.value.nightActive)
    }

    @Test fun interpolatesDimLevelsAndKeepsCallsReadable() {
        for ((percent, brightness, opacity) in listOf(
            Triple(0, 0.004f, 0.8f), Triple(50, 0.022f, 0.6f), Triple(100, 0.04f, 0.4f),
        )) {
            val state = NightDisplayState(NightSettings(DimMode.NIGHT, percent))
            assertEquals(brightness, state.levels(false).brightness, 0.00001f)
            assertEquals(opacity, state.levels(false).opacity, 0.00001f)
            assertEquals(DimLevels(0.15f, 0f), state.levels(true))
            val day = state.copy(settings = state.settings.copy(mode = DimMode.DAY), autoNight = true)
            assertEquals(DimLevels(-1f, 0f), day.levels(true))
            assertEquals(DimLevels(-1f, 0f), day.levels(false))
        }
    }

    @Test fun pairedCommandsRoundTripAndRejectBadUpdatesWithoutChangingSettings() {
        val pairing = pairedStore()
        val file = temp.root.resolve("night.json")
        val display = NightDisplay(file, Clock())
        val handler = handler(pairing, display)
        val owner = pairing.loadPairing()!!.pairingId
        val status = "display.status"
        val update = "display.set_night_mode"
        for (command in listOf(status, update)) {
            for (caller in listOf(null, "other")) {
                assertEquals("unpaired", assertThrows(CommandFailure::class.java) {
                    handler.executeDeviceCommand(command, JSONObject(), caller)
                }.code)
            }
        }
        assertTrue(handler.executeDeviceCommand(status, JSONObject(), owner).isNull("ambient_lux"))
        display.onLux(7.6f)
        val result = handler.executeDeviceCommand(update, JSONObject(
            """{"mode":"night","night_percent":100,"dark_lux":8,"bright_lux":10000}""",
        ), owner)
        assertEquals("night", result.getString("mode"))
        assertTrue(result.getBoolean("night_active"))
        assertEquals(8, result.getInt("ambient_lux"))
        assertEquals(100, result.getInt("night_percent"))
        assertEquals(8, result.getInt("dark_lux"))
        assertEquals(10000, result.getInt("bright_lux"))
        val saved = file.readText()
        for (bad in listOf(
            "{}", """{"mode":"off"}""", """{"mode":null}""", """{"night_percent":-1}""",
            """{"night_percent":101}""", """{"night_percent":1.5}""", """{"night_percent":"2"}""",
            """{"dark_lux":-1}""", """{"dark_lux":10000}""", """{"bright_lux":0}""",
            """{"bright_lux":7}""", """{"bright_lux":10001}""",
        )) {
            assertEquals("invalid_params", assertThrows(CommandFailure::class.java) {
                handler.executeDeviceCommand(update, JSONObject(bad), owner)
            }.code)
        }
        assertEquals(saved, file.readText())
        val queried = handler.executeDeviceCommand(status, JSONObject(), owner)
        assertEquals(result.keys().asSequence().associateWith { result.get(it) },
            queried.keys().asSequence().associateWith { queried.get(it) })
        val newPairing = pairedStore()
        val afterPairing = handler(newPairing, NightDisplay(file, Clock()))
        val updated = afterPairing.executeDeviceCommand(update, JSONObject("""{"mode":"day"}"""),
            newPairing.loadPairing()!!.pairingId)
        assertEquals("day", updated.getString("mode"))
        assertFalse(updated.getBoolean("night_active"))
        assertEquals(100, updated.getInt("night_percent"))
        assertEquals(8, updated.getInt("dark_lux"))
        assertEquals(10000, updated.getInt("bright_lux"))
    }

    @Test fun failedReplacementReturnsFixedErrorAndDoesNotPublishSettings() {
        val pairing = pairedStore()
        val file = temp.newFolder("night.json")
        file.resolve("keep").writeText("unchanged")
        val display = NightDisplay(file, Clock())
        val error = assertThrows(CommandFailure::class.java) {
            handler(pairing, display).executeDeviceCommand("display.set_night_mode",
                JSONObject("""{"mode":"night"}"""), pairing.loadPairing()!!.pairingId)
        }
        assertEquals("storage_error", error.code)
        assertEquals("Could not save night settings", error.message)
        assertEquals(NightSettings(), display.state.value.settings)
        assertEquals("unchanged", file.resolve("keep").readText())
        assertFalse(temp.root.listFiles()!!.any { it.extension == "tmp" })
    }

    private fun pairedStore() = GadgetStateStore(temp.newFolder()).apply {
        saveNewPairing(SavedPairing("test", "refresh", "device", "", "", "", "", 0, "none", "gadget-123abc"))
    }

    private fun handler(pairing: GadgetStateStore, display: NightDisplay) =
        DeviceCommandHandler(MutableStateFlow(EchoMuseUiState()), { pairing }, { null }, {}) { display }
}
