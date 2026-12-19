package com.cheaterxi.horlogefold

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.provider.Settings
import android.view.Surface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.core.util.Consumer
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlin.math.abs

class ClockActivity : Activity() {
    private lateinit var layout: ClockLayout
    private lateinit var host: ClockHost
    private lateinit var tracker: WindowInfoTrackerCallbackAdapter
    private var auto = false
    private var sawHalfOpen = false
    private var wasLocked = false

    /** Comme un habillage de l'écran de verrouillage : au déverrouillage, on rend la main. */
    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> wasLocked = true
                Intent.ACTION_USER_PRESENT -> if (wasLocked) finishAndRemoveTask()
            }
        }
    }

    /**
     * Charnière : dès qu'on referme (sous 30°), on passe en portrait AVANT que le petit écran
     * s'allume, et on remet la rotation mémorisée du téléphone en portrait (si autorisé).
     */
    private var hinge: Sensor? = null
    private val hingeListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.values[0] < 30f) closingToCover()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private fun closingToCover() {
        resetUserRotation(this)
        scheduleRotationReset(this)
        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private val foldListener = Consumer<WindowLayoutInfo> { info ->
        val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        // Plus de charnière visible = téléphone refermé, on passe sur le petit écran frontal
        if (f == null) closingToCover()
        if (f?.state == FoldingFeature.State.HALF_OPENED) {
            sawHalfOpen = true
        } else if (auto && sawHalfOpen) {
            // Lancée automatiquement : se ferme quand on déplie complètement ou qu'on referme
            finish()
        }
        if (f != null && f.state == FoldingFeature.State.HALF_OPENED &&
            f.orientation == FoldingFeature.Orientation.HORIZONTAL
        ) {
            val h = if (layout.height > 0) layout.height else window.decorView.height
            host.setWindowFold(true, if (h > 0) f.bounds.exactCenterY() / h else 0.5f)
        } else {
            host.setWindowFold(false, 0.5f)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false)
        layout = ClockLayout(this)
        setContentView(layout)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        host = ClockHost(this, layout)
        host.window = window
        applyOrientation(resources.configuration)
        auto = intent?.getBooleanExtra(EXTRA_AUTO, false) == true
        tracker = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
        // Tap simple : on retire l'horloge comme un habillage (retour à l'écran de verrouillage).
        // Appui maintenu 1,5 s : réglages, ou lampe de chevet sur la partie posée à plat.
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var longDone = false
        var lampZone = false
        val openSettings = Runnable {
            longDone = true
            layout.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            if (lampZone) host.setLamp(!layout.lamp)
            else startActivity(Intent(this, SettingsActivity::class.java))
        }
        layout.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; longDone = false
                    lampZone = layout.lamp || (layout.inBottomHalf(e.y) &&
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean("lamp", true))
                    v.postDelayed(openSettings, 1_500L)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) v.removeCallbacks(openSettings)
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(openSettings)
                    val tap = !longDone && e.eventTime - e.downTime < 400 &&
                        abs(e.x - downX) <= slop && abs(e.y - downY) <= slop
                    if (tap) when {
                        layout.lamp -> host.setLamp(false)
                        layout.blackout -> host.reveal()
                        else -> finishAndRemoveTask()
                    }
                }
                MotionEvent.ACTION_CANCEL -> v.removeCallbacks(openSettings)
            }
            true
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation(newConfig)
    }

    /**
     * Petit écran frontal (téléphone refermé) : on force le portrait, même avec la rotation
     * automatique coupée. Sur le grand écran intérieur, on laisse le choix au système.
     */
    private fun applyOrientation(c: Configuration) {
        val small = c.smallestScreenWidthDp in 1 until 600
        val want = if (small) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                   else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (requestedOrientation != want) requestedOrientation = want
        if (small) resetUserRotation(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        sawHalfOpen = false
    }

    override fun onStart() {
        super.onStart()
        visible = true
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) wasLocked = true
        ContextCompat.registerReceiver(
            this, lockReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_EXPORTED
        )
        tracker.addWindowLayoutInfoListener(this, mainExecutor, foldListener)
        val sm = getSystemService(SensorManager::class.java)
        hinge = sm?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE, true) ?: sm?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        hinge?.let { sm?.registerListener(hingeListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        host.start(useHingeSensor = false)
    }

    override fun onStop() {
        tracker.removeWindowLayoutInfoListener(foldListener)
        getSystemService(SensorManager::class.java)?.unregisterListener(hingeListener)
        host.stop()
        try { unregisterReceiver(lockReceiver) } catch (_: Exception) {}
        visible = false
        lastSeen = android.os.SystemClock.elapsedRealtime()
        super.onStop()
    }

    companion object {
        const val EXTRA_AUTO = "auto"
        @Volatile var visible = false
        @Volatile var lastSeen = 0L

        /**
         * Rotation auto coupée : Android garde en mémoire la dernière orientation (paysage) et
         * la réapplique sur le petit écran. Avec l'autorisation « Modifier les paramètres
         * système », on la remet en portrait.
         */
        fun resetUserRotation(ctx: Context, why: String = "") {
            try {
                val cr = ctx.contentResolver
                val can = Settings.System.canWrite(ctx)
                val autoRot = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
                val before = Settings.System.getInt(cr, Settings.System.USER_ROTATION, -1)
                var after = before
                if (can && autoRot == 0 && before != Surface.ROTATION_0) {
                    Settings.System.putInt(cr, Settings.System.USER_ROTATION, Surface.ROTATION_0)
                    after = Settings.System.getInt(cr, Settings.System.USER_ROTATION, -1)
                }
                if (why.isNotEmpty() || before != after) log(ctx, "$why autorisé=$can rotAuto=$autoRot rotation $before→$after")
            } catch (e: Exception) {
                log(ctx, "$why erreur ${e.javaClass.simpleName}")
            }
        }

        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        private var lastSchedule = 0L

        /**
         * Quand on referme, Android (mode table / pliage) remet lui-même l'ancienne rotation
         * juste APRÈS la fermeture complète. On repasse donc plusieurs fois derrière lui.
         */
        fun scheduleRotationReset(ctx: Context) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastSchedule < 5_000L) return
            lastSchedule = now
            val app = ctx.applicationContext
            for (d in longArrayOf(400L, 1_000L, 2_000L, 3_500L, 6_000L)) {
                main.postDelayed({ resetUserRotation(app, "fermé +${d}ms") }, d)
            }
        }

        /** Petit journal visible dans les réglages, pour comprendre si ça coince encore. */
        fun log(ctx: Context, line: String) {
            val p = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date())
            val all = (listOf("$t $line") + (p.getString("rot_log", "") ?: "").lines().filter { it.isNotBlank() }).take(12)
            p.edit().putString("rot_log", all.joinToString("\n")).apply()
        }
    }
}
