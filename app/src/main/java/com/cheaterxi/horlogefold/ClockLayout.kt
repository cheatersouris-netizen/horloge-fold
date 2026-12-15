package com.cheaterxi.horlogefold

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import java.io.File
import kotlin.math.min
import kotlin.random.Random

/** Écran noir : horloge en haut (ou plein écran à plat), images, aperçus, lampe. */
class ClockLayout(ctx: Context) : ViewGroup(ctx) {
    val clock = ClockView(ctx)
    private val side = ImageView(ctx)
    private val bottom = ImageView(ctx)
    private val call = CallPanel(ctx).apply { visibility = View.GONE }
    private val iconRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
    private val lampView = View(ctx).apply { setBackgroundColor(0xFFFFD6A0.toInt()); visibility = View.GONE }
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
    /** Lampe de chevet : partie du bas (plié) ou tout l'écran (à plat) en blanc chaud. */
    var lamp = false
        set(v) {
            if (field != v) { field = v; lampView.visibility = if (v) View.VISIBLE else View.GONE; requestLayout(); invalidate() }
        }
    /** Pièce dans le noir : plus aucun pixel allumé. */
    var blackout = false
        set(v) {
            if (field != v) { field = v; invalidate() }
        }
    val hasOverlay get() = callOn

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    init {
        setBackgroundColor(Color.BLACK)
        side.scaleType = ImageView.ScaleType.FIT_CENTER
        bottom.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(clock)
        addView(side)
        addView(bottom)
        addView(iconRow)
        addView(call)
        addView(lampView)
    }

    /** Affiche ou retire l'aperçu (réveil, appel ou minuteur). */
    fun setCall(info: CallInfo?) {
        call.style(clock.color, clock.dim)
        call.bind(info)
        callOn = info != null
        updateVisibility()
        requestLayout()
    }

    /** Petites icônes des applis qui ont des notifications non lues. */
    fun setIcons(icons: List<Icon>) {
        iconRow.removeAllViews()
        val s = dp(20f).toInt()
        for (ic in icons) {
            val v = ImageView(context)
            try { v.setImageIcon(ic) } catch (_: Exception) { continue }
            v.imageTintList = ColorStateList.valueOf(clock.color)
            v.alpha = 0.7f * clock.dim
            iconRow.addView(v, LinearLayout.LayoutParams(s, s).apply {
                marginStart = dp(7f).toInt(); marginEnd = dp(7f).toInt()
            })
        }
        iconRow.visibility = if (iconRow.childCount > 0) View.VISIBLE else View.GONE
        requestLayout()
    }

    fun applyPrefs(p: SharedPreferences, night: Boolean = false) {
        clock.analog = p.getString("style", "digital") == "analog"
        clock.align = when (p.getString("pos", "center")) {
            "left" -> -1
            "right" -> 1
            else -> 0
        }
        clock.scale = p.getInt("size", 85) / 100f
        clock.color = Color.parseColor(
            if (night) "#E0301E" else when (p.getString("color", "blanc")) {
                "gris" -> "#8A8780"
                "ambre" -> "#FFB347"
                "rouge" -> "#E0301E"
                else -> "#E8E6E1"
            }
        )
        clock.showDate = p.getBoolean("date", true)
        clock.showAlarm = p.getBoolean("alarm", true)
        clock.alarmCountdown = p.getBoolean("alarm_countdown", true)
        clock.showBattery = p.getBoolean("battery", true)
        val d = p.getInt("dim", 100) / 100f
        clock.dim = if (night) min(d, 0.6f) else d
        shift = p.getBoolean("shift", true)
        sideRight = p.getString("side_pos", "right") == "right"

        sideBmp = if (p.getBoolean("side_on", false)) load("side.png") else null
        bottomBmp = if (p.getBoolean("bottom_on", false)) load("bottom.png") else null
        side.setImageBitmap(sideBmp)
        bottom.setImageBitmap(bottomBmp)
        side.alpha = p.getInt("side_alpha", 70) / 100f * clock.dim
        bottom.alpha = p.getInt("bottom_alpha", 60) / 100f * clock.dim
        if (!shift) {
            for (v in listOf(clock, side, bottom, iconRow)) { v.translationX = 0f; v.translationY = 0f }
        }
        for (i in 0 until iconRow.childCount) {
            (iconRow.getChildAt(i) as? ImageView)?.let {
                it.imageTintList = ColorStateList.valueOf(clock.color); it.alpha = 0.7f * clock.dim
            }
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

    /** Vrai si le doigt est sur la partie posée à plat. */
    fun inBottomHalf(y: Float) = folded && y > height * hingeFrac

    /** Appelé chaque minute. */
    fun tick(nextAlarm: Long?, charging: Boolean, level: Int) {
        clock.nextAlarm = nextAlarm
        clock.charging = charging
        clock.level = level
        if (shift) {
            // Anti-marquage : l'horloge, les images et les icônes bougent de quelques pixels
            val d = min(width, height) * 0.012f
            for (v in listOf(clock, side, bottom, iconRow)) {
                v.translationX = Random.nextInt(-1, 2) * d
                v.translationY = Random.nextInt(-1, 2) * d
            }
        }
        clock.invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (blackout && !lamp) return
        super.dispatchDraw(canvas)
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
        val rowH = if (iconRow.visibility == View.VISIBLE) dp(36f).toInt() else 0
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
        place(clock, cl, 0, cr, topH - gap - rowH)
        if (rowH > 0) {
            iconRow.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY))
            val rw = iconRow.measuredWidth
            val x = cl + ((cr - cl) - rw) / 2
            iconRow.layout(x, topH - gap - rowH, x + rw, topH - gap)
        }
        if (bottom.visibility == View.VISIBLE) {
            place(bottom, pad, topH + gap + pad, w - pad, h - pad)
        }
        if (callOn) {
            // Plié : sur la partie posée à plat. À plat : sous l'horloge.
            place(call, pad, topH + gap, w - pad, h - pad)
        }
        if (lamp) {
            if (folded) place(lampView, 0, (h * hingeFrac).toInt(), w, h) else place(lampView, 0, 0, w, h)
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
