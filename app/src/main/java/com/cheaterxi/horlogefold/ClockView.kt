package com.cheaterxi.horlogefold

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
    var dim = 1f // atténuation logicielle des couleurs (moins de lumière émise par l'OLED)
    var showDate = true
    var showAlarm = true
    var showBattery = true
    var alarmCountdown = true
    var nextAlarm: Long? = null
    var charging = false
    var level = -1

    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bolt = Path()
    private val dateFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())

    private fun subText(): String {
        val parts = mutableListOf<String>()
        if (showBattery && level >= 0) parts += if (lowBattery()) "$level %  à brancher" else "$level %"
        if (showDate) parts += dateFmt.format(Date())
        val a = nextAlarm
        if (showAlarm && a != null) {
            var s = "réveil " + DateFormat.getTimeFormat(context).format(Date(a))
            val left = a - System.currentTimeMillis()
            if (alarmCountdown && left in 0..86_400_000L) {
                val mins = ((left + 59_999) / 60_000).toInt()
                s += if (mins >= 60) " (dans ${mins / 60} h ${"%02d".format(mins % 60)})" else " (dans $mins min)"
            }
            parts += s
        }
        return parts.joinToString("   ·   ")
    }

    private fun lowBattery() = showBattery && !charging && level in 0..19

    private fun alphaOf(base: Int) = (base * dim.coerceIn(0.02f, 1f)).toInt().coerceIn(1, 255)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cal = Calendar.getInstance()
        val pad = min(w, h) * 0.05f
        val sub = subText()
        small.color = color
        small.alpha = alphaOf(160)
        small.textSize = (min(w, h) * 0.055f).coerceIn(24f, 56f)
        val hasSub = sub.isNotEmpty() || showBattery
        val subH = if (hasSub) small.textSize * 2f else 0f
        val s = scale.coerceIn(0.3f, 1f)

        if (!analog) {
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            val txt = DateFormat.format(pattern, cal).toString()
            big.color = color
            big.alpha = alphaOf(255)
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
            if (hasSub) {
                val anchor = when (align) {
                    -1 -> pad + size * 0.04f
                    1 -> w - pad
                    else -> w / 2f
                }
                drawSub(c, sub, anchor, top + capH + small.textSize * 1.7f, align)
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
            line.alpha = alphaOf(255)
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
            if (hasSub) drawSub(c, sub, cx, cy + r + small.textSize * 1.6f, 0)
        }
    }

    /** Ligne du bas : icône de batterie (éclair si en charge) puis le texte. */
    private fun drawSub(c: Canvas, sub: String, anchor: Float, baseline: Float, al: Int) {
        val sz = small.textSize
        val bw = if (showBattery) sz * 1.5f else 0f
        val gap = if (showBattery && sub.isNotEmpty()) sz * 0.5f else 0f
        val total = bw + gap + small.measureText(sub)
        var x = when (al) {
            -1 -> anchor
            1 -> anchor - total
            else -> anchor - total / 2f
        }
        if (showBattery) {
            drawBattery(c, x, baseline, sz)
            x += bw + gap
        }
        if (sub.isNotEmpty()) c.drawText(sub, x, baseline, small)
    }

    private fun drawBattery(c: Canvas, x: Float, baseline: Float, sz: Float) {
        val bw = sz * 1.3f
        val bh = sz * 0.66f
        val top = baseline - bh - sz * 0.02f
        line.color = if (lowBattery()) 0xFFFF453A.toInt() else color
        line.alpha = alphaOf(if (charging || lowBattery()) 230 else 140)
        line.style = Paint.Style.STROKE
        line.strokeWidth = max(1.5f, sz * 0.07f)
        c.drawRoundRect(x, top, x + bw, top + bh, sz * 0.12f, sz * 0.12f, line)
        line.style = Paint.Style.FILL
        c.drawRect(x + bw, top + bh * 0.3f, x + bw + sz * 0.12f, top + bh * 0.7f, line)
        if (charging) {
            val cx = x + bw / 2f
            bolt.reset()
            bolt.moveTo(cx + sz * 0.08f, top + bh * 0.1f)
            bolt.lineTo(cx - sz * 0.22f, top + bh * 0.56f)
            bolt.lineTo(cx - sz * 0.01f, top + bh * 0.56f)
            bolt.lineTo(cx - sz * 0.08f, top + bh * 0.9f)
            bolt.lineTo(cx + sz * 0.22f, top + bh * 0.44f)
            bolt.lineTo(cx + sz * 0.01f, top + bh * 0.44f)
            bolt.close()
            c.drawPath(bolt, line)
        } else if (level >= 0) {
            val inset = sz * 0.14f
            val fw = (bw - 2 * inset) * (level.coerceIn(0, 100) / 100f)
            c.drawRect(x + inset, top + inset, x + inset + fw, top + bh - inset, line)
        }
        line.style = Paint.Style.STROKE
    }

    private fun hand(c: Canvas, cx: Float, cy: Float, deg: Double, len: Float, width: Float) {
        val a = Math.toRadians(deg)
        line.strokeWidth = width
        c.drawLine(cx, cy, cx + (sin(a) * len).toFloat(), cy - (cos(a) * len).toFloat(), line)
    }
}
