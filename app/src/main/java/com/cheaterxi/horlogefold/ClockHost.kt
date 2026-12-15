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
import android.os.Handler
import android.os.Looper
import java.util.Calendar

/** Logique partagée entre l'appli et l'économiseur d'écran. */
class ClockHost(private val ctx: Context, val layout: ClockLayout) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
    private var windowFolded: Boolean? = null
    private var sensorFolded = false
    private var running = false
    private var sensorOn = false
    private var chargingOverride: Boolean? = null
    private val callObserver: (CallInfo?) -> Unit = { info ->
        val alarm = if (prefs.getBoolean("alarm_screen", true)) CallState.alarm else null
        val call = if (prefs.getBoolean("call_preview", true)) info else null
        val timer = if (prefs.getBoolean("timer_preview", true)) CallState.timer else null
        val shown = alarm ?: call ?: timer
        layout.setCall(shown)
        layout.setIcons(if (prefs.getBoolean("notif_icons", false)) CallState.icons else emptyList())
        if (shown != null) setBlackout(false)
    }

    /** Fenêtre de l'horloge (activité ou économiseur) pour régler la luminosité. */
    var window: Window? = null
    private var night = false
    private val handler = Handler(Looper.getMainLooper())

    // ---- Nuit noire : capteur de luminosité ----
    private var lightOn = false
    private var revealUntil = 0L
    private val goDark = Runnable { setBlackout(true) }
    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val lux = e.values[0]
            if (lux <= 1.5f) {
                if (!layout.blackout) {
                    handler.removeCallbacks(goDark)
                    val wait = (revealUntil - System.currentTimeMillis()).coerceAtLeast(0L) + 15_000L
                    handler.postDelayed(goDark, wait)
                }
            } else if (lux >= 4f) {
                handler.removeCallbacks(goDark)
                setBlackout(false)
            }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private fun setBlackout(b: Boolean) {
        if (b && (layout.hasOverlay || layout.lamp || System.currentTimeMillis() < revealUntil)) return
        layout.blackout = b
    }

    /** Un tap pendant la nuit noire rallume l'horloge 15 secondes. */
    fun reveal() {
        revealUntil = System.currentTimeMillis() + 15_000L
        setBlackout(false)
        handler.removeCallbacks(goDark)
        handler.postDelayed(goDark, 15_000L)
    }

    fun setLamp(on: Boolean) {
        layout.lamp = on
        if (on) setBlackout(false)
        applyStyle()
    }

    private fun isNight(): Boolean {
        if (!prefs.getBoolean("night_auto", false)) return false
        val start = prefs.getString("night_start", "23")?.toIntOrNull() ?: 23
        val end = prefs.getString("night_end", "7")?.toIntOrNull() ?: 7
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (start <= end) h in start until end else (h >= start || h < end)
    }

    /** Couleurs et luminosité selon le mode nuit et la lampe. */
    private fun applyStyle() {
        night = isNight()
        layout.applyPrefs(prefs, night)
        val w = window ?: return
        val override = when {
            layout.lamp -> (prefs.getInt("lamp_brightness", 50).coerceIn(5, 100) / 100f)
            night -> 0.0001f
            else -> null
        }
        Power.apply(w, ctx, override)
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
        applyStyle()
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
        if (prefs.getBoolean("dark_off", false)) {
            val ls = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
            if (ls != null) {
                sensorManager?.registerListener(lightListener, ls, SensorManager.SENSOR_DELAY_NORMAL)
                lightOn = true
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
        handler.removeCallbacks(goDark)
        if (lightOn) { sensorManager?.unregisterListener(lightListener); lightOn = false }
        layout.blackout = false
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
        if (isNight() != night) applyStyle()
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
    fun apply(w: Window, ctx: Context, override: Float? = null) {
        val p = PreferenceManager.getDefaultSharedPreferences(ctx)
        val lp = w.attributes
        // Courbe quadratique : 1 % du curseur = 0,01 % de luminosité, le plus bas permis par l'écran
        val v = p.getInt("brightness", 15).coerceIn(1, 100) / 100f
        lp.screenBrightness = override ?: (v * v).coerceAtLeast(0.0001f)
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
