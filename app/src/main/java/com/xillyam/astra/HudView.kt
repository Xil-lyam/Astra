package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

// JARVIS-UI v1
class HudView(c: Context) : View(c) {
    private var toi = ""
    private var astra = ""
    private var nT = 0f
    private var nA = 0f
    private val d = resources.displayMetrics.density
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
    private val fmtDate = SimpleDateFormat("EEE dd MMM yyyy", Locale.FRANCE)
    private var heureTxt = ""
    private var dateTxt = ""
    private var derSec = 0L
    private var batterie = -1
    private var charge = false
    private var tempBrute = -1
    private var reseau = "--"
    private var derInfo = 0L
    private var amp = 0.06f
    private val rect = RectF()
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE; textSize = 12f * d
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

    private fun infos(ms: Long) {
        val sec = ms / 1000L
        if (sec != derSec) {
            derSec = sec
            val dt = Date(ms)
            heureTxt = fmt.format(dt)
            dateTxt = fmtDate.format(dt).uppercase()
        }
        if (derInfo != 0L && ms - derInfo < 5000L) return
        derInfo = ms
        try {
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                batterie = if (lv >= 0 && sc > 0) lv * 100 / sc else -1
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charge = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                tempBrute = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            }
        } catch (e: Exception) {
        }
        reseau = try {
            if (Build.VERSION.SDK_INT >= 23) {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val cap = cm.getNetworkCapabilities(cm.activeNetwork)
                if (cap == null) "HORS LIGNE"
                else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) "WIFI"
                else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) "MOBILE"
                else "RESEAU"
            } else "--"
        } catch (e: Exception) {
            "--"
        }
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
        lp.strokeWidth = 2f * d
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
        lp.strokeWidth = 1f * d
        lp.color = Color.argb(70, Color.red(col), Color.green(col), Color.blue(col))
        cv.drawLine(x + pad, y + pad + 14f * d, x + w - pad, y + pad + 14f * d, lp)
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

    private fun etatTexte(): String =
        if (!Journal.actif) "EN ATTENTE"
        else if (Etat.parle) "REPONSE"
        else if (Etat.reflechit) "REFLEXION"
        else "ECOUTE"

    override fun onDraw(cv: Canvas) {
        nT += 0.8f
        nA += 0.8f
        val ms = System.currentTimeMillis()
        infos(ms)
        val t = System.nanoTime() / 1e9f
        val cyan = Color.parseColor("#65EFFF")
        val bleu = Color.parseColor("#2E7BFF")
        val or = Color.parseColor("#FFC978")
        val W = width.toFloat()
        val H = height.toFloat()

        val cible = if (!Journal.actif) 0.06f else if (Etat.parle) 1f else if (Etat.reflechit) 0.5f else 0.22f
        amp += (cible - amp) * 0.08f

        val pas = 34f * d
        var x = 0f
        while (x < W) { cv.drawLine(x, 0f, x, H, grille); x += pas }
        var y = 0f
        while (y < H) { cv.drawLine(0f, y, W, y, grille); y += pas }

        val rr = min(124f * d, min(W, H) / 2f - 6f * d)
        rect.set(W / 2f - rr, H / 2f - rr, W / 2f + rr, H / 2f + rr)
        lp.strokeWidth = 1f * d
        lp.color = Color.argb(110, 101, 239, 255)
        for (k in 0 until 6) cv.drawArc(rect, t * 8f + k * 60f, 28f, false, lp)
        lp.color = Color.argb(40, 46, 123, 255)
        cv.drawCircle(W / 2f, H / 2f, rr + 10f * d, lp)

        val sy = (t * 0.22f % 1f) * H
        scan.color = Color.argb(24, 0, 229, 255)
        cv.drawRect(0f, sy - 10f * d, W, sy, scan)
        scan.color = Color.argb(95, 0, 229, 255)
        cv.drawRect(0f, sy, W, sy + 2f * d, scan)

        coins(cv, 2f * d, 2f * d, W - 4f * d, H - 4f * d, cyan, 26f * d)

        hp.color = cyan
        hp.textAlign = Paint.Align.RIGHT
        hp.textSize = 11f * d
        cv.drawText(heureTxt, W - 10f * d, 20f * d, hp)
        hp.textSize = 8f * d
        cv.drawText(dateTxt, W - 10f * d, 32f * d, hp)
        cv.drawText("ASTRA OS", W - 10f * d, 44f * d, hp)
        hp.color = bleu
        cv.drawText("BAT " + (if (batterie >= 0) batterie.toString() + "%" else "--") + (if (charge) " +" else ""),
            W - 10f * d, 56f * d, hp)
        cv.drawText("NET " + reseau, W - 10f * d, 68f * d, hp)
        if (tempBrute > 0) {
            val deg = tempBrute / 10f
            val xT = W - 10f * d - hp.measureText("NET " + reseau) - 10f * d
            hp.color = if (deg >= 45f) Color.parseColor("#FF4D4D") else if (deg >= 40f) Color.parseColor("#FFB020") else cyan
            cv.drawText("TEMP " + Math.round(deg) + "°C", xT, 68f * d, hp)
            hp.color = bleu
        }

        val enl = if (Cerveau.bloque && Cerveau.enPause() > 0) 3 else if (Cerveau.enPause() > 0) 2 else 1
        val colR = when (enl) { 0 -> Color.GRAY; 1 -> Color.parseColor("#3DDC84"); 2 -> Color.parseColor("#FFB020"); else -> Color.parseColor("#FF4D4D") }
        barre.isAntiAlias = true
        barre.color = Color.argb(140, Color.red(colR), Color.green(colR), Color.blue(colR))
        cv.drawCircle(W - 15f * d, 80f * d, 5f * d, barre)
        hp.color = Color.argb(110, Color.red(colR), Color.green(colR), Color.blue(colR))
        hp.textAlign = Paint.Align.RIGHT
        hp.textSize = 6f * d
        cv.drawText((if (Mode.eco(context)) "ECO - " else "") + when (enl) { 0 -> "ECO"; 1 -> "IA OK"; 2 -> "IA LIMITE"; else -> "IA BLOQUEE" } + (if (enl >= 2) " - " + Cerveau.enPause() + " en pause" else ""), W - 26f * d, 82f * d, hp)
        val base = H - 26f * d
        for (i in 0 until 14) {
            val h = (0.18f + 0.82f * abs(sin(t * (1.1f + i * 0.37f) + i))) * amp * 44f * d + 2f * d
            barre.color = Color.argb(if (i % 2 == 0) 200 else 120, 0, 229, 255)
            val bx = 10f * d + i * 7f * d
            cv.drawRect(bx, base - h, bx + 5f * d, base, barre)
        }
        hp.color = cyan
        hp.textAlign = Paint.Align.LEFT
        hp.textSize = 8f * d
        cv.drawText("SYS // " + etatTexte(), 10f * d, H - 12f * d, hp)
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
