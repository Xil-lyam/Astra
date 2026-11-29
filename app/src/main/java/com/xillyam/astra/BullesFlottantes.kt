package com.xillyam.astra

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Deux petites fenetres transparentes (ta phrase et la reponse d'Astra) par-dessus les autres applis.
 * Elles laissent passer les touches et disparaissent toutes seules.
 * Elles passent par le service d'accessibilite : aucune autorisation en plus.
 */
object BullesFlottantes {
    private const val DUREE_MS = 7000L

    private val ui = Handler(Looper.getMainLooper())
    private val vues = arrayOfNulls<LinearLayout>(2)
    private val corps = arrayOfNulls<TextView>(2)
    private val cacher = arrayOf(Runnable { retirer(0) }, Runnable { retirer(1) })
    private var activites = 0
    private var initialise = false

    // Compte les ecrans d'Astra ouverts : pas de bulles par-dessus l'interface d'Astra elle-meme.
    fun init(svc: AstraAccess) {
        if (initialise) return
        initialise = true
        try {
            svc.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(a: Activity) { activites++ }
                override fun onActivityStopped(a: Activity) { activites = maxOf(0, activites - 1) }
                override fun onActivityCreated(a: Activity, b: Bundle?) {}
                override fun onActivityResumed(a: Activity) {}
                override fun onActivityPaused(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
        } catch (e: Exception) { }
    }

    fun nouvelleLigne(l: String) {
        val i = when {
            l.startsWith("Toi : ") -> 0
            l.startsWith("Astra : ") -> 1
            else -> return
        }
        val texte = l.substringAfter(" : ").trim()
        if (texte.isEmpty()) return
        ui.post {
            try { montrer(i, texte) } catch (e: Exception) { }
        }
    }

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    private fun creer(c: Context, i: Int): LinearLayout {
        val couleur = if (i == 0) 0xFF9ED8FF.toInt() else 0xFFFFD27A.toInt()
        val fond = GradientDrawable().apply {
            setColor(0x33020611)
            cornerRadius = dp(c, 12).toFloat()
            setStroke(dp(c, 1), (couleur and 0x00FFFFFF) or 0x88000000.toInt())
        }
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = fond
            setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 10))
        }
        val etiquette = TextView(c).apply {
            text = if (i == 0) "// UTILISATEUR" else "ASTRA //"
            textSize = 11f
            setTextColor(couleur)
            setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
            gravity = if (i == 0) Gravity.START else Gravity.END
        }
        val t = TextView(c).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(5f, 0f, 0f, 0xFF000000.toInt())
            gravity = if (i == 0) Gravity.START else Gravity.END
        }
        v.addView(etiquette)
        v.addView(t)
        corps[i] = t
        return v
    }

    private fun montrer(i: Int, texte: String) {
        if (activites > 0) return
        val svc = AstraAccess.instance ?: return
        val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (vues[i] == null) {
            val v = creer(svc, i)
            val larg = (svc.resources.displayMetrics.widthPixels * 0.72f).toInt()
            val p = WindowManager.LayoutParams(
                larg,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT)
            if (i == 0) {
                p.gravity = Gravity.TOP or Gravity.START
                p.x = dp(svc, 10)
                p.y = dp(svc, 80)
            } else {
                p.gravity = Gravity.BOTTOM or Gravity.END
                p.x = dp(svc, 10)
                p.y = dp(svc, 110)
            }
            wm.addView(v, p)
            vues[i] = v
        }
        corps[i]?.text = if (texte.length > 160) texte.take(160) + "…" else texte
        ui.removeCallbacks(cacher[i])
        ui.postDelayed(cacher[i], DUREE_MS)
    }

    private fun retirer(i: Int) {
        val v = vues[i] ?: return
        vues[i] = null
        corps[i] = null
        try {
            val svc = AstraAccess.instance
            val wm = (svc ?: v.context).getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (e: Exception) { }
    }
}
