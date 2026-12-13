package com.cheaterxi.horlogefold

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.content.Intent
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.core.util.Consumer
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo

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
        auto = intent?.getBooleanExtra(EXTRA_AUTO, false) == true
        tracker = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
        layout.setOnLongClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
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
        Power.apply(window, this)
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
