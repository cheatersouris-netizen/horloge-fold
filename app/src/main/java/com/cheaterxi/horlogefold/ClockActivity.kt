package com.cheaterxi.horlogefold

import android.app.Activity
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

    private val foldListener = Consumer<WindowLayoutInfo> { info ->
        val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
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
        tracker = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
        layout.setOnLongClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
    }

    override fun onStart() {
        super.onStart()
        tracker.addWindowLayoutInfoListener(this, mainExecutor, foldListener)
        host.start(useHingeSensor = false)
        Power.apply(window, this)
    }

    override fun onStop() {
        tracker.removeWindowLayoutInfoListener(foldListener)
        host.stop()
        super.onStop()
    }
}
