package jp.nuits.echomuse.service

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import jp.nuits.echomuse.BuildConfig
import jp.nuits.muse.protocol.CommandFailure
import jp.nuits.muse.protocol.GadgetStateStore
import org.json.JSONObject

internal class DeviceCommandHandler(
    private val _state: MutableStateFlow<EchoMuseUiState>,
    private val store: () -> GadgetStateStore?,
    private val appContext: () -> Context?,
    private val closeSoundPlayer: () -> Unit,
    private val nightDisplay: () -> NightDisplay?,
) {
    private fun GadgetStateStore.matchesPairing(owner: String) = loadPairing()?.pairingId == owner

    internal fun executeDeviceCommand(
        name: String,
        params: JSONObject,
        ownerKey: String? = null,
        onBeforeStateUpdateForTest: (() -> Unit)? = null,
    ): JSONObject {
        return when (name) {
            "display.status", "display.set_night_mode" -> {
                if (ownerKey == null || store()?.matchesPairing(ownerKey) != true) {
                    throw CommandFailure("unpaired", "unpaired")
                }
                val display = nightDisplay() ?: throw CommandFailure("unavailable", "device unavailable")
                if (name == "display.status") display.state.value.toJson()
                else {
                    val updated = try {
                        display.update(params)
                    } catch (_: IllegalArgumentException) {
                        throw CommandFailure("invalid_params", "Specify valid night settings with dark_lux below bright_lux")
                    } catch (_: IOException) {
                        throw CommandFailure("storage_error", "Could not save night settings")
                    } catch (_: SecurityException) {
                        throw CommandFailure("storage_error", "Could not save night settings")
                    }
                    updated.toJson()
                }
            }
            in MediaControls.descriptions -> {
                if (ownerKey == null || store()?.matchesPairing(ownerKey) != true) {
                    throw CommandFailure("unpaired", "unpaired")
                }
                val ctx = appContext() ?: throw CommandFailure("unavailable", "device unavailable")
                if (!MediaControls.hasAccess(ctx)) throw CommandPermissions.missingAccess()
                MediaControls.execute(ctx, name)
            }
            "audio.set_volume", "display.set_brightness" -> {
                val value = (params.opt("percent") as? Number)?.toDouble()
                if (value == null || value !in 0.0..100.0 || value % 1.0 != 0.0) {
                    throw CommandFailure("invalid_params", "percent must be an integer from 0 to 100")
                }
                if (ownerKey == null || store()?.matchesPairing(ownerKey) != true) {
                    throw CommandFailure("unpaired", "unpaired")
                }
                val ctx = appContext() ?: throw CommandFailure("unavailable", "device unavailable")
                val payload = JSONObject()
                if (name == "audio.set_volume") {
                    val audio = ctx.getSystemService(AudioManager::class.java)
                        ?: throw CommandFailure("unavailable", "audio unavailable")
                    if (audio.isVolumeFixed) throw CommandFailure("unsupported", "volume is fixed")
                    val stream = AudioManager.STREAM_MUSIC
                    val max = audio.getStreamMaxVolume(stream)
                    audio.setStreamVolume(stream, EchoMuseRuntime.levelForPercent(value.toInt(), max), 0)
                    val actual = audio.getStreamVolume(stream)
                    if (actual == 0) closeSoundPlayer()
                    payload.put("percent", (actual * 100.0 / max).roundToInt())
                        .put("level", actual).put("max_level", max)
                } else {
                    if (!Settings.System.canWrite(ctx)) {
                        throw CommandPermissions.missingAccess()
                    }
                    val resolver = ctx.contentResolver
                    val level = EchoMuseRuntime.levelForPercent(value.toInt(), 255).coerceAtLeast(1)
                    if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level) ||
                        !Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    ) throw CommandFailure("failed", "could not set manual brightness")
                    val display = nightDisplay()?.state?.value
                    val nightActive = display?.nightActive ?: false
                    payload.put("percent", value.toInt()).put("level", level)
                        .put("night_dim_enabled", nightActive)
                        .put("mode", display?.settings?.mode?.key ?: DimMode.AUTO.key)
                        .put("night_active", nightActive)
                }
                payload
            }
            "echomuse.health" -> {
                val rt = Runtime.getRuntime()
                val s = _state.value
                JSONObject()
                    .put("sdk_version", BuildConfig.MUSE_GADGET_SDK_VERSION)
                    .put("uptime_seconds", SystemClock.elapsedRealtime() / 1000L)
                    .put("jvm_used_mb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024))
                    .put("wake_word_enabled", s.wakeWordEnabled)
                    .put("wake_listening_active", s.wakeListeningActive)
                    .put("hardware_mic_muted", s.hardwareMicMuted)
            }
            "display.card", "display.agenda", "display.climate",
            "display.checklist", "display.prep_note", "display.temperature_history" -> {
                val st = store()
                if (ownerKey != null && st != null && !st.matchesPairing(ownerKey)) {
                    throw CommandFailure("unpaired", "unpaired")
                }
                val text = sanitizeDisplayText(params.optString("text", "")).trim().take(200)
                val agenda = if (name == "display.agenda") StandbyAgenda.parse(params) else null
                val climate = if (name == "display.climate") StandbyClimate.parse(params) else null
                val checklist = if (name == "display.checklist") StandbyMemo.parse(params, prep = false) else null
                val prep = if (name == "display.prep_note") StandbyMemo.parse(params, prep = true) else null
                val history = if (name == "display.temperature_history") StandbyTemperatureHistory.parse(params) else null
                onBeforeStateUpdateForTest?.invoke()
                var accepted = true
                var applied = false
                _state.update { prev ->
                    val ownerValid = ownerKey == null ||
                        ((st == null || st.matchesPairing(ownerKey)) &&
                            (prev.pairedOwnerKey == ownerKey || (st == null && prev.pairedOwnerKey.isEmpty())))
                    accepted = ownerValid
                    val currentAgenda = prev.standbyAgenda
                    val currentClimate = prev.standbyClimate
                    val currentHistory = prev.standbyTemperatureHistory
                    applied = ownerValid && (agenda == null || currentAgenda == null ||
                        agenda.fetchedAt > currentAgenda.fetchedAt) &&
                        (climate == null || currentClimate == null || climate.observedAt > currentClimate.observedAt) &&
                        (history == null || currentHistory == null ||
                            history.points.last().time > currentHistory.points.last().time)
                    when {
                        !applied -> prev
                        agenda != null -> prev.copy(standbyAgenda = agenda)
                        climate != null -> prev.copy(standbyClimate = climate)
                        checklist != null -> prev.copy(standbyChecklist = checklist)
                        prep != null -> prev.copy(standbyPrepNote = prep)
                        history != null -> prev.copy(standbyTemperatureHistory = history)
                        else -> prev.copy(pinnedNotice = text)
                    }
                }
                if (!accepted) {
                    throw CommandFailure("unpaired", "unpaired")
                } else if (name != "display.card") {
                    JSONObject().put("applied", applied)
                } else {
                    JSONObject().put("pinned", text)
                }
            }
            else -> throw CommandFailure("unsupported", "unknown command: $name")
        }
    }
}
