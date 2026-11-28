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

// JARVIS-UI v1
class ReactorView(c: Context) : View(c) {
    var actif = false
    var vif = false
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var radar: SweepGradient? = null
    private var halo: RadialGradient? = null
    private var noyau: RadialGradient? = null
    private var ticksFin = FloatArray(0)
    private var ticksLong = FloatArray(0)
    private var hexa = FloatArray(0)
    private var a1 = 0f
    private var a2 = 0f
    private var a3 = 0f
    private var niv = 0f
    private var pen = 0f
    private var derniere = 0L
    private val nbPart = 30
    private val partAng = FloatArray(nbPart) { it * 360f / nbPart + (it * 37 % 11) }
    private val partRay = FloatArray(nbPart) { 0.30f + 0.60f * ((it * 7) % 13) / 13f }
    private val partVit = FloatArray(nbPart) { (4f + ((it * 5) % 9) * 2.5f) * (if (it % 2 == 0) 1f else -1f) }

    private fun al(c: Int, a: Float): Int = (c and 0x00FFFFFF) or (a.toInt().coerceIn(0, 255) shl 24)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f * 0.95f
        radar = SweepGradient(cx, cy,
            intArrayOf(0x0038BDFF, 0x0038BDFF, 0x9955EFFF.toInt()), floatArrayOf(0f, 0.7f, 1f))
        halo = RadialGradient(cx, cy, r,
            intArrayOf(0xCC55EFFF.toInt(), 0x0055EFFF), null, Shader.TileMode.CLAMP)
        noyau = RadialGradient(cx, cy, r * 0.29f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xE055EFFF.toInt(), 0x0055EFFF),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        val fin = FloatArray(96 * 4)
        val lon = FloatArray(24 * 4)
        var iF = 0
        var iL = 0
        for (i in 0 until 120) {
            val ang = Math.toRadians(i * 3.0)
            val ca = cos(ang).toFloat()
            val sa = sin(ang).toFloat()
            val grand = i % 5 == 0
            val r2 = r * (if (grand) 0.90f else 0.94f)
            if (grand) {
                lon[iL] = cx + r * 0.98f * ca; lon[iL + 1] = cy + r * 0.98f * sa
                lon[iL + 2] = cx + r2 * ca; lon[iL + 3] = cy + r2 * sa
                iL += 4
            } else {
                fin[iF] = cx + r * 0.98f * ca; fin[iF + 1] = cy + r * 0.98f * sa
                fin[iF + 2] = cx + r2 * ca; fin[iF + 3] = cy + r2 * sa
                iF += 4
            }
        }
        ticksFin = fin
        ticksLong = lon
        val hx = FloatArray(6 * 4)
        val rh = r * 0.20f
        for (i in 0 until 6) {
            val s = Math.toRadians(i * 60.0)
            val e = Math.toRadians((i + 1) * 60.0)
            hx[i * 4] = cx + rh * cos(s).toFloat(); hx[i * 4 + 1] = cy + rh * sin(s).toFloat()
            hx[i * 4 + 2] = cx + rh * cos(e).toFloat(); hx[i * 4 + 3] = cy + rh * sin(e).toFloat()
        }
        hexa = hx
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
        val col = if (actif) 0xFF4DB8FF.toInt() else 0xFF31515D.toInt()
        val bleu = if (actif) 0xFF2E7BFF.toInt() else 0xFF22404A.toInt()
        val voix = 0.55f + 0.45f * abs(sin(t * 9f) * sin(t * 4.3f + 1f))
        val pouls = if (actif) 0.5f + 0.5f * sin(t * (2.2f + 6f * niv)) else 0.15f

        val hl = halo
        if (hl != null) {
            f.shader = hl
            f.alpha = (35f + 70f * pouls + 60f * niv).toInt().coerceIn(0, 255)
            cv.drawCircle(cx, cy, r, f)
            f.shader = null
            f.alpha = 255
        }

        p.strokeWidth = 1.5f * d
        p.color = al(col, 155f)
        cv.drawCircle(cx, cy, r, p)
        p.strokeWidth = 0.8f * d
        p.color = al(bleu, 120f)
        cv.drawCircle(cx, cy, r * 0.975f, p)

        cv.save()
        cv.rotate(a1, cx, cy)
        p.strokeWidth = 1.2f * d
        p.color = al(col, 120f)
        cv.drawLines(ticksFin, p)
        p.strokeWidth = 2.4f * d
        p.color = al(col, 230f)
        cv.drawLines(ticksLong, p)
        cv.restore()

        arc(cv, cx, cy, r * 0.86f, 2.5f * d, 4, 58f, -a2 * 0.6f, bleu, 210f)
        arc(cv, cx, cy, r * 0.80f, 4f * d, 3, 76f, a2, col, 205f)
        p.strokeWidth = 0.8f * d
        p.color = al(col, 80f)
        cv.drawCircle(cx, cy, r * 0.74f, p)

        if (actif) {
            for (i in 0 until nbPart) {
                val ang = Math.toRadians((partAng[i] + t * partVit[i] * (0.5f + 0.25f * v)).toDouble())
                val rr = r * partRay[i]
                p.strokeWidth = (1.6f + (i % 3)) * d
                p.color = al(if (i % 4 == 0) bleu else col, 80f + 150f * abs(sin(t * 1.3f + i)))
                cv.drawPoint(cx + rr * cos(ang).toFloat(), cy + rr * sin(ang).toFloat(), p)
            }
        }

        if (niv > 0.02f) {
            for (k in 0 until 3) {
                val ph = (t * 0.8f + k / 3f) % 1f
                p.strokeWidth = 2.5f * d
                p.color = al(col, (1f - ph) * 150f * niv)
                cv.drawCircle(cx, cy, r * (0.28f + 0.62f * ph), p)
            }
            for (i in 0 until 72) {
                val ang = Math.toRadians(i * 5.0 - a1 * 0.5)
                val e = niv * (0.25f + 0.75f * abs(sin(t * 7f + i * 0.7f) * sin(t * 3.1f + i * 1.9f))) * voix
                val r0 = r * 0.65f
                val r1 = r0 + r * (0.015f + 0.12f * e)
                p.strokeWidth = 3.2f * d
                p.color = al(if (i % 3 == 0) bleu else col, 120f + 135f * e)
                cv.drawLine(cx + r0 * cos(ang).toFloat(), cy + r0 * sin(ang).toFloat(),
                    cx + r1 * cos(ang).toFloat(), cy + r1 * sin(ang).toFloat(), p)
            }
        } else if (pen > 0.02f) {
            arc(cv, cx, cy, r * 0.70f, 3f * d, 2, 50f, a3 * 0.8f, bleu, 220f * pen)
            arc(cv, cx, cy, r * 0.54f, 2f * d, 3, 40f, -a3 * 1.2f, col, 200f * pen)
        } else {
            arc(cv, cx, cy, r * 0.74f, 3f * d, 1, 300f, -a2 * 1.5f, col, 160f)
        }

        if (actif) {
            val rd = radar
            if (rd != null) {
                cv.save()
                cv.rotate(a3, cx, cy)
                f.shader = rd
                cv.drawCircle(cx, cy, r * 0.80f, f)
                f.shader = null
                p.strokeWidth = 1.5f * d
                p.color = al(col, 210f)
                cv.drawLine(cx, cy, cx + r * 0.80f, cy, p)
                cv.restore()
            }
        }

        p.strokeWidth = 2f * d
        p.color = al(col, 180f)
        cv.drawCircle(cx, cy, r * 0.62f, p)
        arc(cv, cx, cy, r * 0.46f, r * 0.12f, 10, 24f, a1 * 2f, col, 200f)
        p.strokeWidth = 2f * d
        p.color = al(col, 220f)
        cv.drawCircle(cx, cy, r * 0.33f, p)
        cv.drawCircle(cx, cy, r * 0.27f, p)

        cv.save()
        cv.rotate(a2 * 0.5f, cx, cy)
        p.strokeWidth = 1.5f * d
        p.color = al(0xFFFFFFFF.toInt(), 150f + 80f * pouls)
        cv.drawLines(hexa, p)
        cv.restore()

        val nc = noyau
        if (nc != null) {
            val s = 1f + 0.18f * pouls + 0.32f * niv * voix
            cv.save()
            cv.scale(s, s, cx, cy)
            f.shader = nc
            f.alpha = if (actif) 255 else 110
            cv.drawCircle(cx, cy, r * 0.29f, f)
            f.shader = null
            f.alpha = 255
            cv.restore()
        }
        postInvalidateOnAnimation()
    }
}
