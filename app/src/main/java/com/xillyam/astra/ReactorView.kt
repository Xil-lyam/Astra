package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class ReactorView(c: Context) : View(c) {
    var actif = false
    var vif = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var radar: SweepGradient? = null
    private var a1 = 0f
    private var a2 = 0f
    private var a3 = 0f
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
        val dt = if (derniere == 0L) 0f else (now - derniere) / 1e9f
        derniere = now
        val t = now / 1e9f
        val v = if (!actif) 0.25f else if (vif) 3f else 1f
        a1 += dt * 12f * v
        a2 -= dt * 40f * v
        a3 += dt * 90f * v
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.95f
        val col = if (actif) 0xFF00E5FF.toInt() else 0xFF2A5560.toInt()
        val pouls = if (actif) 0.5f + 0.5f * sin(t * (if (vif) 8f else 2.2f)) else 0.15f

        f.shader = RadialGradient(cx, cy, r, intArrayOf(al(col, 70f + 80f * pouls), al(col, 0f)),
            null, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, f)
        f.shader = null

        p.strokeWidth = 2f
        p.color = al(col, 200f)
        cv.drawCircle(cx, cy, r, p)
        for (i in 0 until 120) {
            val ang = Math.toRadians((i * 3.0 + a1))
            val long = i % 5 == 0
            val r2 = r * (if (long) 0.90f else 0.94f)
            p.strokeWidth = if (long) 3f else 1.5f
            p.color = al(col, if (long) 230f else 130f)
            cv.drawLine(cx + r * 0.98f * cos(ang).toFloat(), cy + r * 0.98f * sin(ang).toFloat(),
                cx + r2 * cos(ang).toFloat(), cy + r2 * sin(ang).toFloat(), p)
        }
        arc(cv, cx, cy, r * 0.82f, 8f, 3, 80f, a2, col, 220f)
        arc(cv, cx, cy, r * 0.74f, 3f, 1, 300f, -a2 * 1.5f, col, 160f)

        if (actif) {
            val rd = radar
            if (rd != null) {
                cv.save()
                cv.rotate(a3, cx, cy)
                f.shader = rd
                cv.drawCircle(cx, cy, r * 0.68f, f)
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

        f.shader = RadialGradient(cx, cy, r * 0.26f,
            intArrayOf(al(0xFFFFFFFF.toInt(), 255f), al(col, 200f + 50f * pouls), al(col, 0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r * 0.26f * (1f + 0.15f * pouls), f)
        f.shader = null
        postInvalidateOnAnimation()
    }
}
