package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.min
import kotlin.math.sin

class ReactorView(c: Context) : View(c) {
    var actif = false
    var vif = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private fun al(c: Int, a: Float): Int = (c and 0x00FFFFFF) or (a.toInt().coerceIn(0, 255) shl 24)

    private fun anneau(cv: Canvas, cx: Float, cy: Float, r: Float, ep: Float,
                       n: Int, balayage: Float, depart: Float, col: Int, a: Float) {
        p.strokeWidth = ep
        p.color = al(col, a)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        for (k in 0 until n) cv.drawArc(rect, depart + k * 360f / n, balayage, false, p)
    }

    override fun onDraw(cv: Canvas) {
        val t = System.nanoTime() / 1e9f
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.92f
        val col = if (actif) 0xFF00E5FF.toInt() else 0xFF2A5560.toInt()
        val v = if (vif) 3f else 1f
        val pouls = if (actif) 0.5f + 0.5f * sin(t * (if (vif) 7f else 2f)) else 0.15f

        f.shader = RadialGradient(cx, cy, r * 0.6f,
            intArrayOf(al(col, 90f + 120f * pouls), al(col, 0f)), null, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r * 0.6f, f)
        f.shader = null
        f.color = al(col, 190f + 60f * pouls)
        cv.drawCircle(cx, cy, r * 0.13f * (1f + 0.2f * pouls), f)

        p.strokeWidth = 2f
        p.color = al(col, 120f)
        cv.drawCircle(cx, cy, r, p)
        anneau(cv, cx, cy, r * 0.88f, 10f, 6, 40f, t * 40f * v, col, 230f)
        anneau(cv, cx, cy, r * 0.70f, 6f, 3, 70f, -t * 70f * v, col, 200f)
        anneau(cv, cx, cy, r * 0.52f, 4f, 12, 14f, t * 110f * v, col, 170f)
        anneau(cv, cx, cy, r * 0.34f, 3f, 4, 50f, -t * 150f * v, col, 150f)
        postInvalidateOnAnimation()
    }
}
