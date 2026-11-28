package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class ReactorView(c: Context) : View(c) {
    var actif = false
    var vif = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var radar: SweepGradient? = null
    private var a1 = 0f
    private var a2 = 0f
    private var a3 = 0f
    private var niv = 0f
    private var pen = 0f
    private var derniere = 0L

    private fun al(c: Int, a: Float): Int = (c and 0x00FFFFFF) or (a.toInt().coerceIn(0, 255) shl 24)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        radar = SweepGradient(w / 2f, h / 2f,
            intArrayOf(0x0000E5FF, 0x0000E5FF, 0x8000E5FF.toInt()), floatArrayOf(0f, 0.7f, 1f))
    }

    private fun arc(cv: Canvas, cx: Float, cy: Float, r: Float, ep: Float, n: Int,
                    bal: Float, dep: Float, col: Int, a: Float) {
        p.strokeWidth = ep
        p.color = al(col, a)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        for (k in 0 until n) cv.drawArc(rect, dep + k * 360f / n, bal, false, p)
    }

    override fun onDraw(cv: Canvas) {
        val now = System.nanoTime()
        val dt = if (derniere == 0L) 0f else ((now - derniere) / 1e9f).coerceAtMost(0.1f)
        derniere = now
        val t = now / 1e9f
        niv += ((if (Etat.parle && actif) 1f else 0f) - niv) * min(1f, dt * 6f)
        pen += ((if (Etat.reflechit && actif) 1f else 0f) - pen) * min(1f, dt * 6f)
        val v = (if (actif) 1f else 0.25f) + 3f * niv + 2f * pen
        a1 += dt * 12f * v
        a2 -= dt * 40f * v
        a3 += dt * 90f * v
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.95f
        val col = if (actif) 0xFF55EFFF.toInt() else 0xFF31515D.toInt()
        val voix = 0.55f + 0.45f * abs(sin(t * 9f) * sin(t * 4.3f + 1f))
        val pouls = if (actif) 0.5f + 0.5f * sin(t * (2.2f + 6f * niv)) else 0.15f

        f.shader = RadialGradient(cx, cy, r, intArrayOf(al(col, 70f + 80f * pouls + 60f * niv), al(col, 0f)),
            null, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, f)
        f.shader = null

        p.strokeWidth = 1.5f
        p.color = al(col, 155f)
        cv.drawCircle(cx, cy, r, p)
        for (i in 0 until 120) {
            val ang = Math.toRadians(i * 3.0 + a1)
            val long = i % 5 == 0
            val r2 = r * (if (long) 0.90f else 0.94f)
            p.strokeWidth = if (long) 3f else 1.5f
            p.color = al(col, if (long) 230f else 130f)
            cv.drawLine(cx + r * 0.98f * cos(ang).toFloat(), cy + r * 0.98f * sin(ang).toFloat(),
                cx + r2 * cos(ang).toFloat(), cy + r2 * sin(ang).toFloat(), p)
        }
        arc(cv, cx, cy, r * 0.82f, 5f, 3, 76f, a2, col, 205f)

        if (niv > 0.02f) {
            for (k in 0 until 3) {
                val ph = (t * 0.8f + k / 3f) % 1f
                p.strokeWidth = 2.5f
                p.color = al(col, (1f - ph) * 150f * niv)
                cv.drawCircle(cx, cy, r * (0.28f + 0.62f * ph), p)
            }
            for (i in 0 until 72) {
                val ang = Math.toRadians(i * 5.0 - a1 * 0.5)
                val e = niv * (0.25f + 0.75f * abs(sin(t * 7f + i * 0.7f) * sin(t * 3.1f + i * 1.9f))) * voix
                val r0 = r * 0.65f
                val r1 = r0 + r * (0.015f + 0.12f * e)
                p.strokeWidth = 3.5f
                p.color = al(col, 120f + 135f * e)
                cv.drawLine(cx + r0 * cos(ang).toFloat(), cy + r0 * sin(ang).toFloat(),
                    cx + r1 * cos(ang).toFloat(), cy + r1 * sin(ang).toFloat(), p)
            }
        } else {
            arc(cv, cx, cy, r * 0.74f, 3f, 1, 300f, -a2 * 1.5f, col, 160f)
        }

        if (actif) {
            val rd = radar
            if (rd != null) {
                cv.save()
                cv.rotate(a3, cx, cy)
                f.shader = rd
                cv.drawCircle(cx, cy, r * 0.62f, f)
                f.shader = null
                cv.restore()
            }
        }

        p.strokeWidth = 2f
        p.color = al(col, 180f)
        cv.drawCircle(cx, cy, r * 0.62f, p)
        arc(cv, cx, cy, r * 0.46f, r * 0.12f, 10, 24f, a1 * 2f, col, 200f)
        p.strokeWidth = 2f
        p.color = al(col, 220f)
        cv.drawCircle(cx, cy, r * 0.33f, p)
        cv.drawCircle(cx, cy, r * 0.27f, p)

        val taille = r * 0.29f * (1f + 0.18f * pouls + 0.32f * niv * voix)
        f.shader = RadialGradient(cx, cy, taille,
            intArrayOf(al(0xFFFFFFFF.toInt(), 255f), al(col, 200f + 50f * pouls), al(col, 0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, taille, f)
        f.shader = null
        postInvalidateOnAnimation()
    }
}
