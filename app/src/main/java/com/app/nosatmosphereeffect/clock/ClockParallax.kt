package com.app.nosatmosphereeffect.clock

import android.app.KeyguardManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import kotlin.math.abs

/**
 * Tilt parallax for the wallpaper clock: the clock drifts a little against
 * the photo as the phone tilts, so it reads as floating above it.
 *
 * ## Kept cheap on purpose
 *
 * - Off unless the user turns it on ([ClockOverlayState.parallax]).
 * - The sensor runs only while a wallpaper engine that wants it is visible
 *   AND the phone is locked; unlocking, the screen going off or the engine
 *   hiding unregisters it at once.
 * - Game rotation vector (no magnetometer) at SENSOR_DELAY_UI, about 16 Hz.
 * - Low-passed, with a dead zone, and a frame is requested only when the
 *   offset has moved more than about a pixel. Only the clock's rectangle
 *   moves, so a parallax frame never redraws or re-uploads the digits.
 * - The rest position re-centres slowly, so holding the phone at any angle
 *   settles the clock back home.
 */
object ClockParallax : SensorEventListener {

    /** Current offset of the clock, as fractions of the screen. Read by any render thread. */
    @Volatile var offsetX: Float = 0f
        private set
    @Volatile var offsetY: Float = 0f
        private set

    private class Client(var wanted: Boolean, var visible: Boolean, val onMove: () -> Unit)

    private val lock = Any()
    private val clients = HashMap<Any, Client>()
    private var sensorManager: SensorManager? = null
    private var keyguard: KeyguardManager? = null
    private var registered = false

    private var restPitch = Float.NaN
    private var restRoll = 0f
    private var smoothX = 0f
    private var smoothY = 0f
    private var notifiedX = 0f
    private var notifiedY = 0f
    private val rotation = FloatArray(9)
    private val orientation = FloatArray(3)

    /** Called by each engine's clock runtime whenever its wish or visibility changes. */
    fun update(owner: Any, context: Context, wanted: Boolean, visible: Boolean, onMove: () -> Unit) {
        synchronized(lock) {
            // An engine that has never wanted parallax costs nothing: no
            // client, no system service lookups.
            if (!wanted && owner !in clients) return
            val client = clients.getOrPut(owner) { Client(wanted, visible, onMove) }
            client.wanted = wanted
            client.visible = visible
            if (sensorManager == null && wanted) {
                val app = context.applicationContext
                sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            }
            reevaluateLocked()
        }
    }

    fun remove(owner: Any) {
        synchronized(lock) {
            clients.remove(owner)
            reevaluateLocked()
        }
    }

    private fun locked(): Boolean = runCatching { keyguard?.isKeyguardLocked == true }.getOrDefault(false)

    private fun reevaluateLocked() {
        val active = clients.values.any { it.wanted && it.visible } && locked()
        if (active && !registered) {
            val manager = sensorManager ?: return
            val sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: return
            registered = runCatching {
                manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
            }.onFailure { Log.w(TAG, "Could not start tilt parallax", it) }.getOrDefault(false)
            restPitch = Float.NaN
        } else if (!active && registered) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        runCatching { sensorManager?.unregisterListener(this) }
        registered = false
        smoothX = 0f
        smoothY = 0f
        if (offsetX != 0f || offsetY != 0f) {
            offsetX = 0f
            offsetY = 0f
            notifiedX = 0f
            notifiedY = 0f
            notifyLocked()
        }
    }

    private fun notifyLocked() {
        for (client in clients.values) {
            if (client.visible) runCatching { client.onMove() }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        synchronized(lock) {
            if (!registered) return
            // Unlocking ends parallax: the home screen never pays for it.
            if (!locked()) {
                stopLocked()
                return
            }
            runCatching {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, orientation)
            }.onFailure { return }
            val pitch = orientation[1]
            val roll = orientation[2]
            if (restPitch.isNaN()) {
                restPitch = pitch
                restRoll = roll
            }
            // The rest pose follows slowly, so a new holding angle re-centres.
            restPitch += (pitch - restPitch) * REST_FOLLOW
            restRoll += (roll - restRoll) * REST_FOLLOW
            val tiltX = deadZone(((roll - restRoll) / MAX_TILT_RAD).coerceIn(-1f, 1f))
            val tiltY = deadZone(((pitch - restPitch) / MAX_TILT_RAD).coerceIn(-1f, 1f))
            smoothX += (tiltX * MAX_OFFSET_X - smoothX) * SMOOTHING
            smoothY += (-tiltY * MAX_OFFSET_Y - smoothY) * SMOOTHING
            offsetX = smoothX
            offsetY = smoothY
            if (abs(smoothX - notifiedX) > NOTIFY_STEP || abs(smoothY - notifiedY) > NOTIFY_STEP) {
                notifiedX = smoothX
                notifiedY = smoothY
                notifyLocked()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun deadZone(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude < DEAD_ZONE) return 0f
        return (magnitude - DEAD_ZONE) / (1f - DEAD_ZONE) * if (value < 0f) -1f else 1f
    }

    private const val TAG = "ClockParallax"
    /** Tilt, either way, that gives the full offset. */
    private const val MAX_TILT_RAD = 0.35f
    /** Largest drift, as fractions of the screen's width and height. */
    private const val MAX_OFFSET_X = 0.018f
    private const val MAX_OFFSET_Y = 0.010f
    private const val DEAD_ZONE = 0.06f
    private const val SMOOTHING = 0.18f
    private const val REST_FOLLOW = 0.012f
    /** About a pixel on a phone screen: smaller moves do not ask for a frame. */
    private const val NOTIFY_STEP = 0.0006f
}
