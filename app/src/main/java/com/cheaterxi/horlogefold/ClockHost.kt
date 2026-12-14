package com.cheaterxi.horlogefold

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Window
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager

/** Logique partagée entre l'appli et l'économiseur d'écran. */
class ClockHost(private val ctx: Context, val layout: ClockLayout) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
    private var windowFolded: Boolean? = null
    private var sensorFolded = false
    private var running = false
    private var sensorOn = false
    private var chargingOverride: Boolean? = null
    private val callObserver: (CallInfo?) -> Unit = { info ->
        val call = if (prefs.getBoolean("call_preview", true)) info else null
        val timer = if (prefs.getBoolean("timer_preview", true)) CallState.timer else null
        layout.setCall(call ?: timer)
    }
    private val battery = ctx.getSystemService(BatteryManager::class.java)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> chargingOverride = true
                Intent.ACTION_POWER_DISCONNECTED -> chargingOverride = false
                else -> chargingOverride = null
            }
            tick()
        }
    }

    private val sensorManager = ctx.getSystemService(SensorManager::class.java)
    private val hingeListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            sensorFolded = e.values[0] in 30f..150f
            updateFold()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** Le capteur de charnière sert quand l'API de pliage n'est pas disponible (économiseur d'écran). */
    fun start(useHingeSensor: Boolean) {
        if (running) stop()
        running = true
        layout.applyPrefs(prefs)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(ctx, receiver, f, ContextCompat.RECEIVER_EXPORTED)
        if (useHingeSensor) {
            val s = sensorManager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
            if (s != null) {
                sensorManager?.registerListener(hingeListener, s, SensorManager.SENSOR_DELAY_NORMAL)
                sensorOn = true
            }
        }
        CallState.observe(callObserver)
        callObserver(CallState.current)
        tick()
        updateFold()
    }

    fun stop() {
        if (!running) return
        running = false
        CallState.remove(callObserver)
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
        if (sensorOn) { sensorManager?.unregisterListener(hingeListener); sensorOn = false }
    }

    fun setWindowFold(folded: Boolean, frac: Float) {
        windowFolded = folded
        layout.hingeFrac = frac.coerceIn(0.3f, 0.7f)
        updateFold()
    }

    private fun updateFold() {
        layout.folded = when (prefs.getString("fold_mode", "auto")) {
            "always" -> true
            "never" -> false
            else -> windowFolded ?: sensorFolded
        }
    }

    fun tick() {
        val charging = chargingOverride ?: (battery?.isCharging ?: false)
        val level = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        layout.tick(Alarm.next(ctx), charging, if (level in 0..100) level else -1)
    }
}

object Alarm {
    fun next(ctx: Context): Long? =
        ctx.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime

    fun soon(ctx: Context, hours: Int): Boolean {
        val t = next(ctx) ?: return false
        val d = t - System.currentTimeMillis()
        return d in 0..hours * 3_600_000L
    }
}

object Power {
    /** Luminosité basse + fréquence d'écran la plus basse possible. */
    fun apply(w: Window, ctx: Context) {
        val p = PreferenceManager.getDefaultSharedPreferences(ctx)
        val lp = w.attributes
        // Courbe quadratique : 1 % du curseur = 0,01 % de luminosité, le plus bas permis par l'écran
        val v = p.getInt("brightness", 15).coerceIn(1, 100) / 100f
        lp.screenBrightness = (v * v).coerceAtLeast(0.0001f)
        val d = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        if (d != null) {
            val cur = d.mode
            d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .minByOrNull { it.refreshRate }
                ?.let { lp.preferredDisplayModeId = it.modeId }
        }
        w.attributes = lp
    }
}
