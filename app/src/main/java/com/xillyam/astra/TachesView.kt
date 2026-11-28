package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View

class TachesView(c: Context) : View(c) {
    private val d = resources.displayMetrics.density
    private val cyan = Color.parseColor("#65EFFF")
    private val or = Color.parseColor("#FFC978")
    private val gris = Color.parseColor("#3C7A86")
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE; textSize = 11f * d; color = Color.parseColor("#C9F8FF")
    }
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d }
    private val fond = Paint().apply { color = Color.argb(178, 5, 17, 27) }
    private val barre = Paint()
    private val noms = mapOf(
        "ouvrir_appli" to "APPLI", "lampe" to "LAMPE", "minuteur" to "MINUTEUR",
        "alarme" to "ALARME", "heure_date" to "HEURE", "batterie" to "BATTERIE",
        "volume" to "VOLUME", "recherche_web" to "RECHERCHE", "envoyer_message" to "MESSAGE"
    )

    private fun coins(cv: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int, k: Float) {
        lp.color = col
        cv.drawLines(floatArrayOf(
            x, y, x + k, y,  x, y, x, y + k,
            x + w, y, x + w - k, y,  x + w, y, x + w, y + k,
            x, y + h, x + k, y + h,  x, y + h, x, y + h - k,
            x + w, y + h, x + w - k, y + h,  x + w, y + h, x + w, y + h - k
        ), lp)
    }

    override fun onDraw(cv: Canvas) {
        val l = Etat.taches.take(3)
        val n = l.size
        if (n == 0) return
        val t = System.nanoTime() / 1e9f
        val gap = 8f * d
        val w = (width - gap * (n - 1)) / n
        val h = height.toFloat()
        for (i in 0 until n) {
            val x = i * (w + gap)
            val tc = l[i]
            val enCours = !tc.fini && i == Etat.courant
            val col = if (tc.fini) cyan else if (enCours) or else gris
            cv.drawRect(x, 0f, x + w, h, fond)
            coins(cv, x, 0f, w, h, col, 12f * d)
            hp.color = col
            hp.textSize = 9f * d
            cv.drawText("TÂCHE " + (i + 1), x + 8f * d, 18f * d, hp)
            hp.textSize = 12f * d
            cv.drawText(noms[tc.nom] ?: tc.nom.uppercase(), x + 8f * d, 36f * d, hp)

            var txt = if (tc.fini) tc.res else if (tc.detail.isNotEmpty()) tc.detail else "..."
            if (txt.length > 90) txt = txt.take(90) + "..."
            val iw = (w - 16f * d).toInt().coerceAtLeast(20)
            val sl = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, iw).build()
            cv.save()
            cv.clipRect(x + 4f * d, 42f * d, x + w - 4f * d, h - 26f * d)
            cv.translate(x + 8f * d, 44f * d)
            sl.draw(cv)
            cv.restore()

            hp.textSize = 9f * d
            val st = if (tc.fini) "TERMINÉ" else if (enCours) "EN COURS" else "EN ATTENTE"
            cv.drawText(st, x + 8f * d, h - 14f * d, hp)
            val bx = x + 8f * d
            val bw = w - 16f * d
            val by = h - 9f * d
            barre.color = Color.argb(60, 0, 229, 255)
            cv.drawRect(bx, by, bx + bw, by + 3f * d, barre)
            barre.color = col
            if (tc.fini) {
                cv.drawRect(bx, by, bx + bw, by + 3f * d, barre)
            } else if (enCours) {
                val pos = (t * 0.9f % 1f) * bw
                cv.drawRect(bx + pos, by, bx + minOf(pos + bw * 0.3f, bw), by + 3f * d, barre)
            }
        }
        postInvalidateOnAnimation()
    }
}
