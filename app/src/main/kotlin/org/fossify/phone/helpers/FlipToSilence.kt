package org.fossify.phone.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import org.fossify.commons.extensions.telecomManager

/** The ringing stops when the phone is turned with the screen down. The call goes on, it is not declined. */
class FlipToSilence(private val context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val flip = Flip()
    private var isListening = false

    fun start() {
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (isListening) return
        flip.reset()
        isListening = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (isListening) sensors?.unregisterListener(this)
        isListening = false
    }

    @SuppressLint("MissingPermission")
    override fun onSensorChanged(event: SensorEvent) {
        if (!flip.isTurned(event.values[2], event.timestamp / 1_000_000)) return
        stop()
        // the default calling app may do it
        runCatching { context.telecomManager.silenceRinger() }
        TouchHaptics.click(context)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** A phone that already lies with the screen down has to keep ringing, only turning it counts. */
    class Flip {
        private var wasUp = false
        private var downSince = 0L

        fun reset() {
            wasUp = false
            downSince = 0L
        }

        fun isTurned(z: Float, timeMs: Long): Boolean {
            if (z > UP) wasUp = true
            if (z > DOWN) {
                downSince = 0L
                return false
            }
            if (downSince == 0L) downSince = timeMs
            return wasUp && timeMs - downSince >= HOLD_MS
        }

        private companion object {
            const val UP = -3f
            const val DOWN = -8f
            const val HOLD_MS = 300L
        }
    }
}
