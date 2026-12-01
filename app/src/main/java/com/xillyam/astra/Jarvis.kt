package com.xillyam.astra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** État partagé de l'interface Jarvis : les anneaux et le fond réagissent à ce que fait Astra. */
object Jarvis {
    /** 0 = arrêtée (rouge), 1 = en écoute, 2 = analyse, 3 = parle */
    @Volatile var mode = 1
    var bootJoue = false
    val CYAN: Int = Color.parseColor("#38BDFF")

    fun couleur(): Int = when (mode) {
        0 -> Color.parseColor("#FF5A3C")
        3 -> Color.parseColor("#BFF3FF")
        else -> CYAN
    }

    fun vitesse(): Float = when (mode) {
        0 -> 0.15f
        1 -> 1f
        2 -> 2.4f
        else -> 3.6f
    }
}

/** Fond : grille hexagonale, balayage radar, impulsion, coins de visée, colonnes de données hexadécimales. */
class JarvisFond(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val pScan = Paint()
    private val pLigne = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f * d }
    private val pCoin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = Color.argb(170, 56, 189, 255)
        strokeCap = Paint.Cap.SQUARE
    }
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 8f * d
        color = Color.argb(48, 120, 210, 255)
    }
    private val pPulse = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    private var grille: Bitmap? = null
    private val lignes = Array(26) { hex() }
    private var dernier = SystemClock.uptimeMillis()
    private var maj = 0L
    private var scan = 0f
    private var pulse = 0f
    private val hauteurScan = 70f * d

    private fun hex(): String {
        val s = StringBuilder()
        for (i in 0 until 6) s.append("0123456789ABCDEF"[(Math.random() * 16).toInt()])
        return s.toString()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        pScan.shader = LinearGradient(0f, 0f, 0f, hauteurScan,
            Color.TRANSPARENT, Color.argb(50, 56, 189, 255), Shader.TileMode.CLAMP)
        grille?.recycle()
        grille = null
        if (w <= 0 || h <= 0) return
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = Color.argb(26, 56, 189, 255)
        }
        val plein = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(14, 56, 189, 255)
        }
        val rayon = 26f * d
        val larg = (Math.sqrt(3.0) * rayon).toFloat()
        val alea = java.util.Random(7)
        val chemin = Path()
        var rang = 0
        var y = 0f
        while (y < h + rayon) {
            var x = if (rang % 2 == 1) larg / 2f else 0f
            while (x < w + larg) {
                chemin.reset()
                for (k in 0 until 6) {
                    val a = Math.toRadians(60.0 * k + 30.0)
                    val px = x + (rayon * cos(a)).toFloat()
                    val py = y + (rayon * sin(a)).toFloat()
                    if (k == 0) chemin.moveTo(px, py) else chemin.lineTo(px, py)
                }
                chemin.close()
                if (alea.nextInt(9) == 0) cv.drawPath(chemin, plein)
                cv.drawPath(chemin, trait)
                x += larg
            }
            y += rayon * 1.5f
            rang++
        }
        grille = bmp
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val dt = (now - dernier).coerceAtMost(100L)
        dernier = now
        val v = Jarvis.vitesse()
        val col = Jarvis.couleur()

        grille?.let { cv.drawBitmap(it, 0f, 0f, null) }

        // Balayage radar du haut vers le bas
        scan = (scan + dt * 0.00018f * (0.6f + v * 0.4f)) % 1f
        val y = scan * h
        cv.save()
        cv.translate(0f, y - hauteurScan)
        cv.drawRect(0f, 0f, w, hauteurScan, pScan)
        cv.restore()
        pLigne.color = col
        pLigne.alpha = 70
        cv.drawLine(0f, y, w, y, pLigne)

        // Impulsion qui part du réacteur
        if (Jarvis.mode != 0) {
            pulse = (pulse + dt * 0.00035f * v) % 1f
            pPulse.color = col
            pPulse.alpha = ((1f - pulse) * 70f).toInt()
            cv.drawCircle(w / 2f, 260f * d, pulse * w * 0.95f, pPulse)
        }

        // Coins de visée
        pCoin.color = col
        pCoin.alpha = 170
        val m = 8f * d
        val l = 22f * d
        cv.drawLine(m, m, m + l, m, pCoin); cv.drawLine(m, m, m, m + l, pCoin)
        cv.drawLine(w - m, m, w - m - l, m, pCoin); cv.drawLine(w - m, m, w - m, m + l, pCoin)
        cv.drawLine(m, h - m, m + l, h - m, pCoin); cv.drawLine(m, h - m, m, h - m - l, pCoin)
        cv.drawLine(w - m, h - m, w - m - l, h - m, pCoin); cv.drawLine(w - m, h - m, w - m, h - m - l, pCoin)

        // Colonnes de données qui défilent sur les bords
        if (now - maj > 140L) {
            lignes[(Math.random() * lignes.size).toInt()] = hex()
            maj = now
        }
        val hl = 14f * d
        val pos = now * 0.015f * (0.4f + 0.3f * v)
        val base = (pos / hl).toInt()
        val off = pos % hl
        val n = (h / hl).toInt() + 1
        for (i in 0..n) {
            val s = lignes[(i + base) % lignes.size]
            val yy = i * hl - off
            pTxt.textAlign = Paint.Align.LEFT
            cv.drawText(s, 3f * d, yy, pTxt)
            pTxt.textAlign = Paint.Align.RIGHT
            cv.drawText(s, w - 3f * d, yy, pTxt)
        }

        postInvalidateOnAnimation()
    }
}

/** Anneaux tournants autour du réacteur : plus rapides quand Astra réfléchit ou parle, rouges quand elle est arrêtée. */
class JarvisAnneaux(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val rect = RectF()
    private var a1 = 0f
    private var a2 = 0f
    private var a3 = 0f
    private var dernier = SystemClock.uptimeMillis()

    override fun onDraw(cv: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - dernier).coerceAtMost(100L)
        dernier = now
        val v = Jarvis.vitesse()
        a1 = (a1 + dt * 0.020f * v) % 360f
        a2 = (a2 - dt * 0.032f * v) % 360f
        a3 = (a3 + dt * 0.008f * v) % 360f
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val col = Jarvis.couleur()

        // Anneau extérieur : 3 grands arcs
        p.color = col
        p.alpha = 190
        p.strokeWidth = 2.5f * d
        rect.set(cx - r * 0.94f, cy - r * 0.94f, cx + r * 0.94f, cy + r * 0.94f)
        for (i in 0 until 3) cv.drawArc(rect, a1 + i * 120f, 70f, false, p)

        // Anneau intermédiaire : petits arcs, sens inverse
        p.alpha = 120
        p.strokeWidth = 1.2f * d
        rect.set(cx - r * 0.87f, cy - r * 0.87f, cx + r * 0.87f, cy + r * 0.87f)
        for (i in 0 until 12) cv.drawArc(rect, a2 + i * 30f, 16f, false, p)

        // Graduations
        p.alpha = 150
        for (i in 0 until 72) {
            val ang = Math.toRadians(a3 + i * 5.0)
            val grand = i % 6 == 0
            val r0 = r * (if (grand) 0.76f else 0.79f)
            val r1 = r * 0.82f
            cv.drawLine(
                cx + (r0 * cos(ang)).toFloat(), cy + (r0 * sin(ang)).toFloat(),
                cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), p
            )
        }
        postInvalidateOnAnimation()
    }
}

/** Rectangle aux coins coupés (style HUD), dégradé + trait lumineux. Remplace les coins arrondis. */
class CoinCoupe(
    private val c1: Int,
    private val c2: Int,
    private val trait: Int,
    private val coupe: Float,
    private val epais: Float
) : Drawable() {
    private val pF = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pT = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pL = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val chemin = Path()

    override fun onBoundsChange(b: Rect) {
        val l = b.left + epais
        val t = b.top + epais
        val r = b.right - epais
        val bt = b.bottom - epais
        chemin.reset()
        chemin.moveTo(l + coupe, t)
        chemin.lineTo(r, t)
        chemin.lineTo(r, bt - coupe)
        chemin.lineTo(r - coupe, bt)
        chemin.lineTo(l, bt)
        chemin.lineTo(l, t + coupe)
        chemin.close()
        pF.shader = LinearGradient(b.left.toFloat(), 0f, b.right.toFloat(), 0f, c1, c2, Shader.TileMode.CLAMP)
    }

    override fun draw(cv: Canvas) {
        cv.drawPath(chemin, pF)
        pL.color = trait
        pL.alpha = 45
        pL.strokeWidth = epais * 3f
        cv.drawPath(chemin, pL)
        pT.color = trait
        pT.strokeWidth = epais
        cv.drawPath(chemin, pT)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Séquence de démarrage : texte machine à écrire, barre de progression, fondu. Une seule fois par lancement. */
class JarvisBoot(c: Context, private val parent: ViewGroup) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val lignes = listOf(
        "ASTRA OS  //  DÉMARRAGE",
        "NOYAU VOCAL ............. OK",
        "MODULE D'ÉCOUTE ......... EN LIGNE",
        "LIAISON NEURONALE ....... OK",
        "TOUS LES SYSTÈMES SONT OPÉRATIONNELS"
    )
    private val debut = SystemClock.uptimeMillis()
    private val total = 2600L
    private val fondu = 500L
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 12f * d
    }
    private val pBarre = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pCadre = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }

    override fun onDraw(cv: Canvas) {
        val t = SystemClock.uptimeMillis() - debut
        if (t > total + fondu) {
            post { parent.removeView(this) }
            return
        }
        val a = if (t <= total) 255 else (255 * (1f - (t - total) / fondu.toFloat())).toInt().coerceIn(0, 255)
        cv.drawColor(Color.argb(a, 2, 6, 17))

        var reste = (t / 12L).toInt()
        var y = height * 0.40f
        pTxt.color = Color.argb(a, 120, 220, 255)
        for (l in lignes) {
            if (reste <= 0) break
            cv.drawText(l.take(reste), 24f * d, y, pTxt)
            reste -= l.length + 8
            y += 22f * d
        }

        val x0 = 24f * d
        val x1 = width - 24f * d
        val yb = height * 0.40f + 22f * d * (lignes.size + 1)
        val prog = (t.toFloat() / total).coerceIn(0f, 1f)
        pCadre.color = Color.argb(a, 56, 189, 255)
        cv.drawRect(x0, yb, x1, yb + 8f * d, pCadre)
        pBarre.color = Color.argb(a, 56, 189, 255)
        cv.drawRect(x0, yb, x0 + (x1 - x0) * prog, yb + 8f * d, pBarre)

        postInvalidateOnAnimation()
    }
}
