package com.kushalarvindo.dinoscreener

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.Window
import android.view.WindowManager

internal fun SharedPreferences.autoBrightness(): Boolean =
    getBoolean("autoBrightness", !contains("brightness"))

/** A listener belongs to one visible clock window and never writes device settings. */
internal class ClockBrightness(
    context: Context,
    private val window: Window,
    private val dimTarget: android.view.View? = null
) : SensorEventListener {
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val handler = Handler(Looper.getMainLooper())
    private val curve = RoomLightCurve()
    private var retainedLight = 1f
    private val targetView get() = dimTarget ?: window.decorView.findViewById<android.view.View>(android.R.id.content)
    private var listening = false
    private var pending = false

    private val step = object : Runnable {
        override fun run() {
            pending = false
            if (!listening) return
            val percent = curve.advance()
            if (percent >= 0) {
                applyLevel(percent / 100f * retainedLight)
                if (targetView?.alpha != 1f) targetView?.alpha = 1f
            }
            if (curve.settling()) schedule()
        }
    }

    fun start(prefs: SharedPreferences) {
        if (!prefs.autoBrightness()) {
            applyLevel(prefs.getInt("brightness", 85).coerceIn(5, 100) / 100f)
            return
        }
        applyLevel(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        retainedLight = RoomLightCurve.retainedLight(prefs.getInt("autoDim", 0))
        // Follow system brightness with a visual trim on the clock view until a sensor reading arrives.
        targetView?.alpha = retainedLight
        val light = sensors.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return
        listening = sensors.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL, handler)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!listening) return
        curve.observe(event.values[0])
        if (window.attributes.screenBrightness < 0f) {
            handler.removeCallbacks(step)
            step.run()
        } else if (!pending && curve.settling()) {
            schedule()
        }
    }

    private fun schedule() {
        pending = true
        handler.postDelayed(step, 200L)
    }

    private fun applyLevel(level: Float) {
        val params = window.attributes
        if (params.screenBrightness == level) return
        params.screenBrightness = level
        window.attributes = params
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun stop() {
        if (listening) sensors.unregisterListener(this)
        listening = false
        targetView?.alpha = 1f
        handler.removeCallbacks(step)
        pending = false
        applyLevel(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }
}
