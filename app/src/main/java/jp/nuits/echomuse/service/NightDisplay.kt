package jp.nuits.echomuse.service

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException
import org.json.JSONObject

internal enum class DimMode(val key: String) {
    AUTO("auto"), NIGHT("night"), DAY("day");

    fun next() = entries[(ordinal + 1) % entries.size]
}

internal data class NightSettings(
    val mode: DimMode = DimMode.AUTO,
    val percent: Int = 0,
    val darkLux: Int = 5,
    val brightLux: Int = 15,
) {
    init {
        require(percent in 0..100 && darkLux >= 0 && brightLux in 1..10000 && darkLux < brightLux)
    }

    fun updated(params: JSONObject): NightSettings {
        require(params.length() > 0 && params.keys().asSequence().all { it in fields })
        fun integer(key: String, fallback: Int): Int {
            if (!params.has(key)) return fallback
            val value = (params.opt(key) as? Number)?.toDouble()
            require(value != null && value in 0.0..10000.0 && value % 1.0 == 0.0)
            return value.toInt()
        }
        return NightSettings(
            mode = if (params.has("mode")) {
                DimMode.entries.firstOrNull { it.key == params.opt("mode") }
                    ?: throw IllegalArgumentException("Unknown dim mode")
            } else mode,
            percent = integer("night_percent", percent),
            darkLux = integer("dark_lux", darkLux),
            brightLux = integer("bright_lux", brightLux),
        )
    }

    fun toJson() = JSONObject().put("mode", mode.key).put("night_percent", percent)
        .put("dark_lux", darkLux).put("bright_lux", brightLux)

    companion object {
        val fields = setOf("mode", "night_percent", "dark_lux", "bright_lux")
    }
}

internal data class NightDisplayState(
    val settings: NightSettings,
    val ambientLux: Float? = null,
    val autoNight: Boolean = false,
) {
    val nightActive: Boolean
        get() = when (settings.mode) {
            DimMode.AUTO -> autoNight
            DimMode.NIGHT -> true
            DimMode.DAY -> false
        }

    fun toJson() = settings.toJson().put("night_active", nightActive)
        .put("ambient_lux", ambientLux?.roundToInt() ?: JSONObject.NULL)

    fun levels(inCall: Boolean): DimLevels {
        if (!nightActive) return DimLevels(-1f, 0f)
        if (inCall) return DimLevels(0.15f, 0f)
        val fraction = settings.percent / 100f
        return DimLevels(0.004f + 0.036f * fraction, 0.8f - 0.4f * fraction)
    }
}

internal data class DimLevels(val brightness: Float, val opacity: Float)

// Returns a cancellation function. The callback runs asynchronously, not inside schedule().
internal fun interface DimTimer {
    fun schedule(delayMs: Long, callback: () -> Unit): () -> Unit
}

internal class NightDisplay(private val file: File, private val timer: DimTimer) {
    private val lock = Any()
    private val current = MutableStateFlow(NightDisplayState(load()))
    val state = current.asStateFlow()
    private var pending: Transition? = null

    private class Transition(val night: Boolean) {
        var cancel: (() -> Unit)? = null
    }

    fun cycle(): NightDisplayState = synchronized(lock) {
        val settings = current.value.settings
        save(settings.copy(mode = settings.mode.next()))
    }

    fun update(params: JSONObject): NightDisplayState = synchronized(lock) {
        save(current.value.settings.updated(params))
    }

    fun onLux(lux: Float) {
        if (!lux.isFinite()) return
        synchronized(lock) {
            current.value = current.value.copy(ambientLux = lux)
            evaluate()
        }
    }

    private fun evaluate() {
        val state = current.value
        val lux = state.ambientLux
        val target = when {
            lux == null -> null
            !state.autoNight && lux <= state.settings.darkLux -> true
            state.autoNight && lux >= state.settings.brightLux -> false
            else -> null
        }
        if (pending?.night == target) return
        cancelTransition()
        if (target == null) return

        val transition = Transition(target)
        pending = transition
        transition.cancel = timer.schedule(if (target) 4000L else 1000L) {
            synchronized(lock) {
                if (pending === transition) {
                    pending = null
                    current.value = current.value.copy(autoNight = transition.night)
                }
            }
        }
    }

    private fun cancelTransition() {
        pending?.cancel?.invoke()
        pending = null
    }

    private fun load(): NightSettings = try {
        val json = JSONObject(file.readText())
        require(NightSettings.fields.all { json.has(it) })
        NightSettings().updated(json)
    } catch (_: IOException) {
        NightSettings()
    } catch (_: JSONException) {
        NightSettings()
    } catch (_: IllegalArgumentException) {
        NightSettings()
    } catch (_: SecurityException) {
        NightSettings()
    }

    // Called with lock held: publish nothing until the durable write and replacement succeed.
    private fun save(settings: NightSettings): NightDisplayState {
        val tmp = Files.createTempFile(file.absoluteFile.parentFile!!.toPath(), "night-display-", ".tmp")
        try {
            tmp.toFile().outputStream().use {
                it.write(settings.toJson().toString().toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            Files.move(tmp, file.toPath(), REPLACE_EXISTING)
        } finally {
            tmp.toFile().delete()
        }
        val previous = current.value.settings
        if (settings.darkLux != previous.darkLux || settings.brightLux != previous.brightLux) cancelTransition()
        current.value = current.value.copy(settings = settings)
        evaluate()
        return current.value
    }
}
