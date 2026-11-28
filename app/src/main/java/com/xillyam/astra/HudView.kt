package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

class HudView(c: Context) : View(c) {
    private var toi = ""
    private var astra = ""
    private var nT = 0f
    private var nA = 0f
    private val d = resources.displayMetrics.density
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE; textSize = 13f * d
    }
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 10f * d
    }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d
    }
    private val fond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(178, 5, 17, 27) }
    private val grille = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(18, 0, 229, 255); strokeWidth = 1f }
    private val scan = Paint()
    private val barre = Paint()

    fun maj(txt: String) {
        val l = txt.lines()
        val t = l.lastOrNull { it.contains("Toi : ") }?.substringAfter("Toi : ") ?: ""
        val a = l.lastOrNull { it.contains("Astra : ") }?.substringAfter("Astra : ") ?: ""
        if (t != toi) { toi = t; nT = 0f }
        if (a != astra) { astra = a; nA = 0f }
    }

    private fun mk(texte: String, n: Float, w: Int, droite: Boolean): StaticLayout {
        var s = if (texte.isEmpty()) "-" else texte
        if (s.length > 110) s = s.take(110) + "..."
        val k = n.toInt().coerceAtMost(s.length)
        val cur = if (k < s.length && (System.currentTimeMillis() / 250) % 2 == 0L) "|" else ""
        val aff = s.substring(0, k) + cur
        return StaticLayout.Builder.obtain(aff, 0, aff.length, tp, w)
            .setAlignment(if (droite) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
            .build()
    }

    private fun coins(cv: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int, k: Float) {
        lp.color = col
        cv.drawLines(floatArrayOf(
            x, y, x + k, y,  x, y, x, y + k,
            x + w, y, x + w - k, y,  x + w, y, x + w, y + k,
            x, y + h, x + k, y + h,  x, y + h, x, y + h - k,
            x + w, y + h, x + w - k, y + h,  x + w, y + h, x + w, y + h - k
        ), lp)
    }

    private fun bloc(cv: Canvas, x: Float, y: Float, w: Float, titre: String,
                     sl: StaticLayout, droite: Boolean, col: Int, texte: Int) {
        val pad = 12f * d
        val hh = 20f * d
        val h = hh + sl.height + pad * 2
        cv.drawRect(x, y, x + w, y + h, fond)
        coins(cv, x, y, w, h, col, 14f * d)
        hp.color = col
        hp.textSize = 9f * d
        hp.textAlign = if (droite) Paint.Align.RIGHT else Paint.Align.LEFT
        cv.drawText(titre, if (droite) x + w - pad else x + pad, y + pad + 8f * d, hp)
        tp.color = texte
        tp.textSize = 12f * d
        cv.save()
        cv.translate(x + pad, y + pad + hh)
        sl.draw(cv)
        cv.restore()
    }

    override fun onDraw(cv: Canvas) {
        nT += 0.8f
        nA += 0.8f
        val t = System.nanoTime() / 1e9f
        val cyan = Color.parseColor("#65EFFF")
        val or = Color.parseColor("#FFC978")
        val W = width.toFloat()
        val H = height.toFloat()

        val pas = 34f * d
        var x = 0f
        while (x < W) { cv.drawLine(x, 0f, x, H, grille); x += pas }
        var y = 0f
        while (y < H) { cv.drawLine(0f, y, W, y, grille); y += pas }

        val sy = (t * 0.22f % 1f) * H
        scan.color = Color.argb(24, 0, 229, 255)
        cv.drawRect(0f, sy - 10f * d, W, sy, scan)
        scan.color = Color.argb(95, 0, 229, 255)
        cv.drawRect(0f, sy, W, sy + 2f * d, scan)

        coins(cv, 2f * d, 2f * d, W - 4f * d, H - 4f * d, cyan, 26f * d)

        hp.color = cyan
        hp.textAlign = Paint.Align.RIGHT
        cv.drawText(fmt.format(Date()), W - 10f * d, 20f * d, hp)
        hp.textSize = 8f * d
        cv.drawText("ASTRA OS", W - 10f * d, 32f * d, hp)
        hp.textSize = 10f * d

        val base = H - 26f * d
        for (i in 0 until 8) {
            val h = (0.25f + 0.75f * abs(sin(t * (1.1f + i * 0.37f) + i))) * 44f * d
            barre.color = Color.argb(if (i % 2 == 0) 200 else 120, 0, 229, 255)
            cv.drawRect(10f * d + i * 9f * d, base - h, 10f * d + i * 9f * d + 6f * d, base, barre)
        }
        hp.textAlign = Paint.Align.LEFT
        hp.textSize = 8f * d
        cv.drawText("SYS // ONLINE", 10f * d, H - 12f * d, hp)
        hp.textSize = 10f * d

        val w = W * 0.60f
        val iw = (w - 20f * d).toInt()
        val s1 = mk(toi, nT, iw, false)
        bloc(cv, 8f * d, 8f * d, w, "// UTILISATEUR", s1, false, cyan, Color.parseColor("#C9F8FF"))
        val s2 = mk(astra, nA, iw, true)
        val h2 = 18f * d + s2.height + 20f * d
        bloc(cv, W - w - 8f * d, H - h2 - 8f * d, w, "ASTRA //", s2, true, or, Color.parseColor("#FFE9B0"))
        postInvalidateOnAnimation()
    }
}
