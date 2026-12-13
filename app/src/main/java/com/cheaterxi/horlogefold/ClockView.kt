package com.cheaterxi.horlogefold

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.format.DateFormat
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Dessine l'horloge (digitale ou analogique) avec le moins de pixels allumés possible. */
class ClockView(ctx: Context) : View(ctx) {
    var analog = false
    var align = 0 // -1 gauche, 0 centre, 1 droite
    var scale = 0.85f
    var color = 0xFFE8E6E1.toInt()
    var showDate = true
    var showAlarm = true
    var nextAlarm: Long? = null

    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dateFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())

    private fun subText(): String {
        val parts = mutableListOf<String>()
        if (showDate) parts += dateFmt.format(Date())
        val a = nextAlarm
        if (showAlarm && a != null) parts += "réveil " + DateFormat.getTimeFormat(context).format(Date(a))
        return parts.joinToString("   ·   ")
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cal = Calendar.getInstance()
        val pad = min(w, h) * 0.05f
        val sub = subText()
        small.color = color
        small.alpha = 160
        small.textSize = (min(w, h) * 0.055f).coerceIn(24f, 56f)
        val subH = if (sub.isEmpty()) 0f else small.textSize * 2f
        val s = scale.coerceIn(0.3f, 1f)

        if (!analog) {
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            val txt = DateFormat.format(pattern, cal).toString()
            big.color = color
            big.textSize = 100f
            val ratio = big.measureText(txt) / 100f
            val size = min((w - 2 * pad) / ratio, (h - 2 * pad - subH) / 0.74f) * s
            big.textSize = size
            val tw = big.measureText(txt)
            val capH = size * 0.72f
            val top = (h - capH - subH) / 2f
            val x = when (align) {
                -1 -> pad
                1 -> w - pad - tw
                else -> (w - tw) / 2f
            }
            c.drawText(txt, x, top + capH, big)
            if (sub.isNotEmpty()) {
                small.textAlign = when (align) {
                    -1 -> Paint.Align.LEFT
                    1 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                val sx = when (align) {
                    -1 -> pad + size * 0.04f
                    1 -> w - pad
                    else -> w / 2f
                }
                c.drawText(sub, sx, top + capH + small.textSize * 1.7f, small)
            }
        } else {
            val r = min(w - 2 * pad, h - 2 * pad - subH) / 2f * s
            val cx = when (align) {
                -1 -> pad + r
                1 -> w - pad - r
                else -> w / 2f
            }
            val cy = (h - 2 * r - subH) / 2f + r
            line.color = color
            line.style = Paint.Style.STROKE
            for (i in 0 until 12) {
                val a = Math.toRadians(i * 30.0)
                val major = i % 3 == 0
                val r1 = r * (if (major) 0.84f else 0.91f)
                line.strokeWidth = max(2f, r * (if (major) 0.022f else 0.012f))
                c.drawLine(
                    cx + (sin(a) * r1).toFloat(), cy - (cos(a) * r1).toFloat(),
                    cx + (sin(a) * r).toFloat(), cy - (cos(a) * r).toFloat(), line
                )
            }
            val minute = cal.get(Calendar.MINUTE)
            val hour = cal.get(Calendar.HOUR) + minute / 60.0
            hand(c, cx, cy, hour * 30.0, r * 0.5f, max(4f, r * 0.035f))
            hand(c, cx, cy, minute * 6.0, r * 0.78f, max(3f, r * 0.02f))
            line.style = Paint.Style.FILL
            c.drawCircle(cx, cy, max(4f, r * 0.03f), line)
            line.style = Paint.Style.STROKE
            if (sub.isNotEmpty()) {
                small.textAlign = Paint.Align.CENTER
                c.drawText(sub, cx, cy + r + small.textSize * 1.6f, small)
            }
        }
    }

    private fun hand(c: Canvas, cx: Float, cy: Float, deg: Double, len: Float, width: Float) {
        val a = Math.toRadians(deg)
        line.strokeWidth = width
        c.drawLine(cx, cy, cx + (sin(a) * len).toFloat(), cy - (cos(a) * len).toFloat(), line)
    }
}
