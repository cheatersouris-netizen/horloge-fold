package com.cheaterxi.horlogefold

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import java.io.File
import kotlin.math.min
import kotlin.random.Random

/** Écran noir : horloge en haut (ou plein écran à plat), image optionnelle sur le côté et en bas. */
class ClockLayout(ctx: Context) : ViewGroup(ctx) {
    val clock = ClockView(ctx)
    private val side = ImageView(ctx)
    private val bottom = ImageView(ctx)
    private val call = CallPanel(ctx).apply { visibility = View.GONE }
    private var callOn = false
    private var sideBmp: Bitmap? = null
    private var bottomBmp: Bitmap? = null
    private var sideRight = true
    private var shift = true

    var hingeFrac = 0.5f
        set(v) {
            if (field != v) { field = v; requestLayout() }
        }
    var folded = false
        set(v) {
            if (field != v) { field = v; updateVisibility(); requestLayout() }
        }

    init {
        setBackgroundColor(Color.BLACK)
        side.scaleType = ImageView.ScaleType.FIT_CENTER
        bottom.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(clock)
        addView(side)
        addView(bottom)
        addView(call)
    }

    /** Affiche ou retire l'aperçu (appel en priorité, sinon minuteur). */
    fun setCall(info: CallInfo?) {
        call.style(clock.color, clock.dim)
        call.bind(info)
        callOn = info != null
        updateVisibility()
        requestLayout()
    }

    fun applyPrefs(p: SharedPreferences) {
        clock.analog = p.getString("style", "digital") == "analog"
        clock.align = when (p.getString("pos", "center")) {
            "left" -> -1
            "right" -> 1
            else -> 0
        }
        clock.scale = p.getInt("size", 85) / 100f
        clock.color = Color.parseColor(
            when (p.getString("color", "blanc")) {
                "gris" -> "#8A8780"
                "ambre" -> "#FFB347"
                "rouge" -> "#E0301E"
                else -> "#E8E6E1"
            }
        )
        clock.showDate = p.getBoolean("date", true)
        clock.showAlarm = p.getBoolean("alarm", true)
        clock.showBattery = p.getBoolean("battery", true)
        clock.dim = p.getInt("dim", 100) / 100f
        shift = p.getBoolean("shift", true)
        sideRight = p.getString("side_pos", "right") == "right"

        sideBmp = if (p.getBoolean("side_on", false)) load("side.png") else null
        bottomBmp = if (p.getBoolean("bottom_on", false)) load("bottom.png") else null
        side.setImageBitmap(sideBmp)
        bottom.setImageBitmap(bottomBmp)
        side.alpha = p.getInt("side_alpha", 70) / 100f * clock.dim
        bottom.alpha = p.getInt("bottom_alpha", 60) / 100f * clock.dim
        if (!shift) {
            for (v in listOf(clock, side, bottom)) { v.translationX = 0f; v.translationY = 0f }
        }
        call.style(clock.color, clock.dim)
        updateVisibility()
        requestLayout()
        clock.invalidate()
    }

    private fun load(name: String): Bitmap? {
        val f = File(context.filesDir, name)
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    private fun updateVisibility() {
        side.visibility = if (sideBmp != null) View.VISIBLE else View.GONE
        bottom.visibility = if (bottomBmp != null && folded && !callOn) View.VISIBLE else View.GONE
    }

    /** Appelé chaque minute. */
    fun tick(nextAlarm: Long?, charging: Boolean, level: Int) {
        clock.nextAlarm = nextAlarm
        clock.charging = charging
        clock.level = level
        if (shift) {
            // Anti-marquage : l'horloge et les images bougent chacune de quelques pixels
            val d = min(width, height) * 0.012f
            for (v in listOf(clock, side, bottom)) {
                v.translationX = Random.nextInt(-1, 2) * d
                v.translationY = Random.nextInt(-1, 2) * d
            }
        }
        clock.invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val topH = when {
            folded -> (h * hingeFrac).toInt()
            callOn -> (h * 0.6f).toInt()
            else -> h
        }
        val gap = if (folded) (h * 0.03f).toInt() else 0
        val pad = (min(w, h) * 0.03f).toInt()
        var cl = 0
        var cr = w
        if (side.visibility == View.VISIBLE) {
            val sw = (w * 0.3f).toInt()
            if (sideRight) {
                place(side, w - sw, pad, w - pad, topH - gap - pad)
                cr = w - sw
            } else {
                place(side, pad, pad, sw, topH - gap - pad)
                cl = sw
            }
        }
        place(clock, cl, 0, cr, topH - gap)
        if (bottom.visibility == View.VISIBLE) {
            place(bottom, pad, topH + gap + pad, w - pad, h - pad)
        }
        if (callOn) {
            // Plié : sur la partie posée à plat. À plat : sous l'horloge.
            place(call, pad, topH + gap, w - pad, h - pad)
        }
    }

    private fun place(v: View, l: Int, t: Int, r: Int, b: Int) {
        val ww = (r - l).coerceAtLeast(0)
        val hh = (b - t).coerceAtLeast(0)
        v.measure(
            MeasureSpec.makeMeasureSpec(ww, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(hh, MeasureSpec.EXACTLY)
        )
        v.layout(l, t, l + ww, t + hh)
    }
}
