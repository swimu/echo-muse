package jp.nuits.echomuse.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import java.io.File

internal fun createNightDisplay(context: Context): NightDisplay {
    val handler = Handler(Looper.getMainLooper())
    val display = NightDisplay(File(context.filesDir, "night-display.json")) { delayMs, callback ->
        val task = Runnable(callback)
        handler.postDelayed(task, delayMs)
        return@NightDisplay { handler.removeCallbacks(task) }
    }
    // Keep listening for the process lifetime so display.status also works off-screen.
    val manager = context.getSystemService(SensorManager::class.java)
    val light = manager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    if (light != null) {
        manager.registerListener(object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                display.onLux(event.values[0])
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }, light, SensorManager.SENSOR_DELAY_NORMAL, handler)
    }
    return display
}
