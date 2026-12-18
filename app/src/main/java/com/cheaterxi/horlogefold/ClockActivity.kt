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

    private val foldListener = Consumer<WindowLayoutInfo> { info ->
        val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        // Plus de charnière visible = téléphone refermé, on passe sur le petit écran frontal
        if (f == null) resetUserRotation()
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
        if (small) resetUserRotation()
    }

    /**
     * Si l'autorisation « Modifier les paramètres système » est accordée et que la rotation auto
     * est coupée, on remet aussi la rotation mémorisée du téléphone en portrait : comme ça, le
     * petit écran reste en portrait même après avoir quitté l'horloge.
     */
    private fun resetUserRotation() {
        try {
            if (!Settings.System.canWrite(this)) return
            val autoRotate = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
            if (autoRotate) return
            if (Settings.System.getInt(contentResolver, Settings.System.USER_ROTATION, Surface.ROTATION_0) != Surface.ROTATION_0) {
                Settings.System.putInt(contentResolver, Settings.System.USER_ROTATION, Surface.ROTATION_0)
            }
        } catch (_: Exception) {}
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
        host.start(useHingeSensor = false)
    }

    override fun onStop() {
        tracker.removeWindowLayoutInfoListener(foldListener)
        host.stop()
        try { unregisterReceiver(lockReceiver) } catch (_: Exception) {}
        visible = false
        super.onStop()
    }

    companion object {
        const val EXTRA_AUTO = "auto"
        @Volatile var visible = false
    }
}
