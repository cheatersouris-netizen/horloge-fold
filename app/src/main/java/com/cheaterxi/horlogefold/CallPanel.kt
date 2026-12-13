package com.cheaterxi.horlogefold

import android.app.ActivityOptions
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Chronometer
import android.widget.LinearLayout
import android.widget.TextView

/** Aperçu de l'appel : appli, nom, durée et boutons de la notification d'appel. */
class CallPanel(ctx: Context) : LinearLayout(ctx) {
    private val appLine = TextView(ctx)
    private val name = TextView(ctx)
    private val chrono = Chronometer(ctx)
    private val buttons = LinearLayout(ctx)
    private var color = 0xFFE8E6E1.toInt()
    private var dim = 1f

    private fun dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        appLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        appLine.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        name.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        chrono.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        chrono.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        buttons.orientation = HORIZONTAL
        buttons.gravity = Gravity.CENTER
        for (v in listOf(appLine, name, chrono)) {
            v.gravity = Gravity.CENTER
            addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(buttons, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16f).toInt()
        })
    }

    fun style(c: Int, d: Float) {
        color = c
        dim = d.coerceIn(0.05f, 1f)
        alpha = dim
        appLine.setTextColor(c); appLine.alpha = 0.65f
        name.setTextColor(c)
        chrono.setTextColor(c); chrono.alpha = 0.8f
    }

    fun bind(info: CallInfo?) {
        if (info == null) {
            chrono.stop()
            visibility = View.GONE
            return
        }
        visibility = View.VISIBLE
        val state = if (info.incoming) "Appel entrant" else "Appel en cours"
        appLine.text = "${info.app}  ·  $state"
        name.text = info.title
        if (info.startedAt != null) {
            chrono.base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - info.startedAt)
            chrono.visibility = View.VISIBLE
            chrono.start()
        } else {
            chrono.stop()
            chrono.visibility = if (info.text.isNotEmpty()) View.VISIBLE else View.GONE
            chrono.text = info.text
        }
        buttons.removeAllViews()
        for (a in info.actions) {
            val b = TextView(context)
            b.text = a.title
            b.setTextColor(color)
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            b.gravity = Gravity.CENTER
            b.minHeight = dp(48f).toInt()
            b.setPadding(dp(22f).toInt(), 0, dp(22f).toInt(), 0)
            val stroke = (color and 0x00FFFFFF) or 0x66000000
            b.background = GradientDrawable().apply {
                cornerRadius = dp(24f)
                setStroke(dp(1f).toInt(), stroke)
            }
            b.setOnClickListener { send(a) }
            buttons.addView(b, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6f).toInt(); marginEnd = dp(6f).toInt()
            })
        }
        buttons.visibility = if (info.actions.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun send(a: android.app.Notification.Action) {
        try {
            val opts = if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle()
            } else null
            a.actionIntent?.send(context, 0, null, null, null, null, opts)
        } catch (_: Exception) {}
    }

    override fun onDetachedFromWindow() {
        chrono.stop()
        super.onDetachedFromWindow()
    }
}
