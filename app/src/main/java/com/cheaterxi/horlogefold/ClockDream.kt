package com.cheaterxi.horlogefold

import android.service.dreams.DreamService
import androidx.preference.PreferenceManager

/** Économiseur d'écran : Android le lance tout seul pendant la charge. */
class ClockDream : DreamService() {
    private var host: ClockHost? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val p = PreferenceManager.getDefaultSharedPreferences(this)
        if (p.getBoolean("dream_alarm_only", false) && !Alarm.soon(this, 12)) {
            finish()
            return
        }
        isInteractive = false
        isFullscreen = true
        isScreenBright = p.getInt("brightness", 15) > 30
        val l = ClockLayout(this)
        setContentView(l)
        host = ClockHost(this, l).also { it.window = window }
        window?.let { Power.apply(it, this) }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        active = true
        host?.start(useHingeSensor = true)
    }

    override fun onDreamingStopped() {
        host?.stop()
        active = false
        super.onDreamingStopped()
    }

    companion object {
        @Volatile var active = false
    }
}
