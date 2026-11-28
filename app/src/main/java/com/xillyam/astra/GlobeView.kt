package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.Base64
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Planete en points, style hologramme.
 * Un doigt : tourner. Deux doigts : zoomer. Double toucher : recentrer.
 * Un toucher simple : appelle surTap (agrandir / reduire).
 */
class GlobeView(c: Context) : View(c) {
    var surTap: (() -> Unit)? = null

    private var lonCentre = -70f
    private var latCentre = 15f
    private var zoom = 1f
    private var vLon = 0f
    private var vLat = 0f
    private var touche = false
    private var derniere = 0L
    private var repos = 0L
    private var angAnneau = 0f

    private val pts: FloatArray
    private val proches: FloatArray
    private val loins: FloatArray

    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val points = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val grille = Path()
    private val clip = Path()
    private val ovale = RectF()

    private var px = 0f
    private var py = 0f
    private var pz = 0f

    init {
        val bits = Base64.decode(MASQUE, Base64.DEFAULT)
        var n = 0
        for (k in 0 until W * H) {
            if (((bits[k shr 3].toInt() shr (7 - (k and 7))) and 1) == 1) n++
        }
        pts = FloatArray(n * 3)
        proches = FloatArray(n * 2)
        loins = FloatArray(n * 2)
        var i = 0
        for (k in 0 until W * H) {
            if (((bits[k shr 3].toInt() shr (7 - (k and 7))) and 1) == 1) {
                val col = k % W
                val lig = k / W
                val lon = Math.toRadians(-180.0 + (col + 0.5) * 3.0)
                val lat = Math.toRadians(90.0 - (lig + 0.5) * 3.0)
                pts[i++] = (cos(lat) * sin(lon)).toFloat()
                pts[i++] = sin(lat).toFloat()
                pts[i++] = (cos(lat) * cos(lon)).toFloat()
            }
        }
    }

    private val echelle = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom = (zoom * d.scaleFactor).coerceIn(0.7f, 3.2f)
            return true
        }
    })

    private val gestes = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            vLon = 0f
            vLat = 0f
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (echelle.isInProgress) return true
            val k = 0.4f / zoom
            lonCentre += dx * k
            latCentre = (latCentre - dy * k).coerceIn(-75f, 75f)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (echelle.isInProgress) return true
            vLon = (-vx * 0.12f / zoom).coerceIn(-400f, 400f)
            vLat = (vy * 0.12f / zoom).coerceIn(-300f, 300f)
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            surTap?.invoke()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoom = 1f
            latCentre = 15f
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touche = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touche = false
                repos = System.nanoTime()
            }
        }
        echelle.onTouchEvent(e)
        gestes.onTouchEvent(e)
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clip.reset()
        clip.addCircle(w / 2f, h / 2f, min(w, h) / 2f - 1f, Path.Direction.CW)
    }

    private fun proj(x: Float, y: Float, z: Float, cx: Float, cy: Float, r: Float,
                     cl: Float, sl: Float, cp: Float, sp: Float) {
        val x1 = x * cl - z * sl
        val z1 = x * sl + z * cl
        val y2 = y * cp - z1 * sp
        pz = y * sp + z1 * cp
        px = cx + r * x1
        py = cy - r * y2
    }

    override fun onDraw(cv: Canvas) {
        val now = System.nanoTime()
        val dt = if (derniere == 0L) 0f else ((now - derniere) / 1e9f).coerceAtMost(0.1f)
        derniere = now
        angAnneau += dt * 0.9f
        if (!touche) {
            lonCentre += vLon * dt
            latCentre += vLat * dt
            val fr = exp(-2.2f * dt)
            vLon *= fr
            vLat *= fr
            if ((now - repos) > 1_800_000_000L && abs(vLon) < 4f) {
                lonCentre -= 7f * dt
                latCentre += (14f - latCentre) * min(1f, dt * 0.5f)
            }
        }
        if (lonCentre > 180f) lonCentre -= 360f
        if (lonCentre < -180f) lonCentre += 360f
        latCentre = latCentre.coerceIn(-75f, 75f)

        val cx = width / 2f
        val cy = height / 2f
        val demi = min(width, height) / 2f
        val r = demi * 0.56f * zoom
        val lam = Math.toRadians(lonCentre.toDouble())
        val ph = Math.toRadians(latCentre.toDouble())
        val cl = cos(lam).toFloat()
        val sl = sin(lam).toFloat()
        val cp = cos(ph).toFloat()
        val sp = sin(ph).toFloat()

        cv.save()
        cv.clipPath(clip)

        f.shader = RadialGradient(cx, cy, r * 1.45f,
            intArrayOf(0x001E90FF, 0x001E90FF, 0x701E90FF, 0x001E90FF),
            floatArrayOf(0f, 0.62f, 0.69f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r * 1.45f, f)
        f.shader = null

        val a = r * 1.32f
        val b = r * 0.34f
        val ex = Math.cos(angAnneau.toDouble()).toFloat() * a
        val ey = sin(angAnneau) * b
        cv.save()
        cv.rotate(-24f, cx, cy)
        ovale.set(cx - a, cy - b, cx + a, cy + b)
        p.strokeWidth = (r * 0.03f).coerceAtLeast(1.5f)
        p.color = 0x553DB8FF
        cv.drawArc(ovale, 180f, 180f, false, p)
        if (ey < 0f) {
            f.color = 0xFFBFEFFF.toInt()
            cv.drawCircle(cx + ex, cy + ey, r * 0.045f, f)
        }
        cv.restore()

        f.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.35f, r * 1.5f,
            intArrayOf(0xFF1B5FA8.toInt(), 0xFF0A2850.toInt(), 0xFF030B1C.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, f)
        f.shader = null

        grille.reset()
        for (m in 0 until 12) {
            val lon = Math.toRadians(m * 30.0)
            var vis = false
            var k = -90
            while (k <= 90) {
                val la = Math.toRadians(k.toDouble())
                proj((cos(la) * sin(lon)).toFloat(), sin(la).toFloat(), (cos(la) * cos(lon)).toFloat(),
                    cx, cy, r, cl, sl, cp, sp)
                if (pz > 0f) {
                    if (vis) grille.lineTo(px, py) else { grille.moveTo(px, py); vis = true }
                } else {
                    vis = false
                }
                k += 6
            }
        }
        for (lat in -60..60 step 30) {
            val la = Math.toRadians(lat.toDouble())
            var vis = false
            var k = 0
            while (k <= 360) {
                val lon = Math.toRadians(k.toDouble())
                proj((cos(la) * sin(lon)).toFloat(), sin(la).toFloat(), (cos(la) * cos(lon)).toFloat(),
                    cx, cy, r, cl, sl, cp, sp)
                if (pz > 0f) {
                    if (vis) grille.lineTo(px, py) else { grille.moveTo(px, py); vis = true }
                } else {
                    vis = false
                }
                k += 6
            }
        }
        p.strokeWidth = 1f
        p.color = 0x553DB8FF
        cv.drawPath(grille, p)

        var nP = 0
        var nL = 0
        var i = 0
        while (i < pts.size) {
            val x = pts[i]
            val y = pts[i + 1]
            val z = pts[i + 2]
            i += 3
            val x1 = x * cl - z * sl
            val z1 = x * sl + z * cl
            val y2 = y * cp - z1 * sp
            val z2 = y * sp + z1 * cp
            if (z2 > 0f) {
                val sx = cx + r * x1
                val sy = cy - r * y2
                if (z2 > 0.45f) {
                    proches[nP++] = sx
                    proches[nP++] = sy
                } else {
                    loins[nL++] = sx
                    loins[nL++] = sy
                }
            }
        }
        points.strokeWidth = (r * 0.042f).coerceAtLeast(2f)
        points.color = 0x887FD0FF.toInt()
        cv.drawPoints(loins, 0, nL, points)
        points.color = 0xFFA6E6FF.toInt()
        cv.drawPoints(proches, 0, nP, points)

        p.strokeWidth = (r * 0.03f).coerceAtLeast(1.5f)
        p.color = 0xCC6FD8FF.toInt()
        cv.drawCircle(cx, cy, r, p)

        cv.save()
        cv.rotate(-24f, cx, cy)
        p.color = 0xDDBFEFFF.toInt()
        cv.drawArc(ovale, 0f, 180f, false, p)
        if (ey >= 0f) {
            f.color = 0xFFFFFFFF.toInt()
            cv.drawCircle(cx + ex, cy + ey, r * 0.055f, f)
        }
        cv.restore()

        cv.restore()
        postInvalidateOnAnimation()
    }

    companion object {
        private const val W = 120
        private const val H = 60
        private const val MASQUE = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAPAf8AAAAAAAAAAAAAAAA/f//AAAAAAAAAAAAAAAAAP/+AAAAAAPAAAAAAAAAAD/+AAAAAH//AAAAMAHwPA/+AAYAD////8AB/////4/gAB/v///////B////94eDgDj///////8B///+DgMAAPD//////94AYH/+D4AAALP/////+DAAAD//j8AADEf/////8CAAAB///+AAH///////+AAAAA///4AAA///////+AAAAAf//4AAB//f////8AAAAAf//gAABl4d////5gAAAAf/+AAAHBf8///9gAAAAAf/+AAAHAX+///8iAAAAAP/8AAAD8A////8MAAAAAD/4AAAH/8////8QAAAAAB8IAAAP/+9///8AAAAAAC8AAAAf//+v//8AAAAAAAcMAAA///fx/fwAAAAAAAchAAA////g8eAAAAAAAADgAAA///vA4XCAAAAAAAAwAAA///8AYDAAAAAAAAAR4AAf//+AYBAAAAAAAAAD8AAP//8AAEBAAAAAAAAD/gAAH/8AAGMAAAAAAAAD/gAAH/4AAE4AAAAAAAAH/wAAH/wAAG6AAAAAAAAH//AAD/gAACAHAAAAAAAD//AAD/gAABwDgAAAAAAD//AAD/gAAAAAAAAAAAAB/+AAD/iAAAAdAAAAAAAA/+AAD/mAAAB9gAAAAAAAf+AAD/EAAAD/gAAAAAAAf8AAB/EAAAP/wAAAAAAA/wAAB+AAAAP/4AAAAAAA/wAAB+AAAAP/4AAAAAAA/gAAA8AAAAP/4AAAAAAA+AAAAAAAAAEDwAAAAAAB+AAAAAAAAAABwCAAAAAB4AAAAAAAAAAAACAAAAAB4AAAAAAAAAAAAIAAAAABwAAAAAAAAAAAAAAAAAABgAAAAAAAAAAAAAAAAAAAgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAPAAAAAA////wAAAAAAAA/wAAH////////8AAAAf///////////////AA//////////////////////////////////////////////////////////////////////////////////////////////////"
    }
}
