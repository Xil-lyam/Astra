// ASTRA-CHOIX
package com.xillyam.astra

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Fenetre flottante : liste des morceaux qui correspondent a la demande, on touche le bon. */
object MusiqueChoix {
    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: ZoomBox? = null
    private var params: WindowManager.LayoutParams? = null

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    private fun duree(ms: Long): String {
        val s = (ms / 1000).toInt()
        val sec = s % 60
        return (s / 60).toString() + ":" + (if (sec < 10) "0" else "") + sec.toString()
    }

    private fun retirerVue() {
        try { racine?.let { wm?.removeView(it) } } catch (e: Exception) { }
        racine = null
    }

    fun masquer() {
        ui.post { retirerVue() }
    }

    fun afficher(c0: Context, demande: String, pistes: List<Musique.Piste>) {
        val c = c0.applicationContext
        ui.post {
            try {
                retirerVue()
                creer(c, demande, pistes)
            } catch (e: Exception) {
                Journal.ajouter("[musique] choix " + e.javaClass.simpleName)
            }
        }
    }

    private fun creer(c: Context, demande: String, pistes: List<Musique.Piste>) {
        val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val dm = c.resources.displayMetrics
        val prefs = c.getSharedPreferences("astra", Context.MODE_PRIVATE)

        val fond = GradientDrawable()
        fond.setColor(0xF006152B.toInt())
        fond.cornerRadius = dp(c, 18).toFloat()
        fond.setStroke(dp(c, 2), 0xFFFFD27A.toInt())
        Transparence.enregistrer(c, fond)

        val r = ZoomBox(c)
        r.orientation = LinearLayout.VERTICAL
        r.background = fond
        r.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 10))

        val entete = LinearLayout(c)
        entete.orientation = LinearLayout.HORIZONTAL
        entete.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(c)
        t.text = "Plusieurs morceaux pour « " + demande + " » : touche le bon"
        t.textSize = 14f
        t.setTextColor(0xFFFFD27A.toInt())
        t.maxLines = 3
        t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val fermer = TextView(c)
        fermer.text = "X"
        fermer.textSize = 16f
        fermer.setTextColor(0xFF9ED8FF.toInt())
        fermer.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6))
        fermer.setOnClickListener { Musique.annulerChoix() }
        entete.addView(t)
        entete.addView(fermer)

        var x0 = 0
        var y0 = 0
        var tx = 0f
        var ty = 0f
        t.setOnTouchListener { _, e ->
            val p = params
            if (p != null) {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { x0 = p.x; y0 = p.y; tx = e.rawX; ty = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        p.x = x0 + (e.rawX - tx).toInt()
                        p.y = y0 + (e.rawY - ty).toInt()
                        try { wm?.updateViewLayout(racine, p) } catch (ex: Exception) { }
                    }
                }
            }
            true
        }

        val lc = LinearLayout(c)
        lc.orientation = LinearLayout.VERTICAL
        pistes.forEachIndexed { i, p ->
            val ligne = TextView(c)
            val art = if (p.artiste.isEmpty()) "" else " — " + p.artiste
            ligne.text = (i + 1).toString() + ". " + p.titre + art + "  ·  " + duree(p.duree)
            ligne.textSize = 14f
            ligne.setTextColor(0xFFBFE3FF.toInt())
            ligne.setPadding(dp(c, 6), dp(c, 9), dp(c, 6), dp(c, 9))
            ligne.setOnClickListener {
                Thread {
                    val rep = Musique.choisir(c, p)
                    AstraService.voix?.invoke(rep)
                }.start()
            }
            lc.addView(ligne)
        }
        val sv = ScrollView(c)
        sv.addView(lc)
        sv.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("mc_h", dp(c, 230)))

        r.addView(entete)
        r.addView(sv)
        r.addView(Transparence.curseur(c))

        val p = WindowManager.LayoutParams(
            prefs.getInt("mc_w", (dm.widthPixels * 0.88f).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.06f).toInt()
        p.y = dp(c, 90)
        params = p

        var zw0 = 0
        var zh0 = 0
        r.onPinchStart = {
            zw0 = p.width
            zh0 = sv.layoutParams.height
        }
        r.onPinch = { rx, ry ->
            p.width = (zw0 * rx).toInt().coerceIn(dp(c, 180), dm.widthPixels)
            sv.layoutParams.height = (zh0 * ry).toInt().coerceIn(dp(c, 60), (dm.heightPixels * 0.8f).toInt())
            sv.requestLayout()
            try { wm?.updateViewLayout(racine, p) } catch (ex: Exception) { }
        }
        r.onPinchEnd = {
            prefs.edit().putInt("mc_w", p.width).putInt("mc_h", sv.layoutParams.height).apply()
        }

        w.addView(r, p)
        racine = r
    }
}
