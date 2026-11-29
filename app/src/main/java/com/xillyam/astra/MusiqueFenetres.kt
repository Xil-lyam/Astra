package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Fenetre flottante du lecteur Musique : titre en cours, commandes et liste des titres. */
object MusiqueFenetres {
    @Volatile var visible = false
        private set

    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var titre: TextView? = null
    private var boutonLecture: TextView? = null
    private var conteneurListe: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var tailleListe = -1
    private var indexAffiche = -2
    private var permissionDemandee = false
    private var ctxApp: Context? = null

    private val rafraichir = object : Runnable {
        override fun run() {
            if (!visible) return
            majTexte()
            ui.postDelayed(this, 1000L)
        }
    }

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun afficher(c: Context) {
        val app = c.applicationContext
        ctxApp = app
        if (!Settings.canDrawOverlays(app)) {
            Journal.ajouter("[musique] affichage par-dessus les autres applis non autorise")
            if (!permissionDemandee) {
                permissionDemandee = true
                try {
                    app.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + app.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
            }
            return
        }
        ui.post {
            try {
                if (racine == null) creer(app)
                visible = true
                tailleListe = -1
                majTexte()
                ui.removeCallbacks(rafraichir)
                ui.postDelayed(rafraichir, 1000L)
            } catch (e: Exception) {
                Journal.ajouter("[musique] fenetre " + e.javaClass.simpleName)
            }
        }
    }

    fun masquer() {
        ui.post {
            visible = false
            ui.removeCallbacks(rafraichir)
            try { racine?.let { wm?.removeView(it) } } catch (e: Exception) { }
            racine = null
            titre = null
            boutonLecture = null
            conteneurListe = null
        }
    }

    private fun bouton(c: Context, texte: String, action: () -> Unit): TextView =
        TextView(c).apply {
            text = texte
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFF9ED8FF.toInt())
            setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                action()
                ui.postDelayed({ majTexte() }, 500L)
            }
        }

    private fun creer(c: Context) {
        val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val dm = c.resources.displayMetrics

        val fond = GradientDrawable().apply {
            setColor(0xF006152B.toInt())
            cornerRadius = dp(c, 18).toFloat()
            setStroke(dp(c, 2), 0xFF38BDFF.toInt())
        }
        val r = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = fond
            setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 10))
        }

        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(c).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fermer = TextView(c).apply {
            text = "✕"
            textSize = 20f
            setTextColor(0xFF9ED8FF.toInt())
            setPadding(dp(c, 10), dp(c, 4), dp(c, 4), dp(c, 4))
            setOnClickListener { masquer() }
        }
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

        val ligne = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val bl = bouton(c, "▶") { Thread { Musique.basculer() }.start() }
        ligne.addView(bouton(c, "⏮") { Thread { Musique.precedent() }.start() })
        ligne.addView(bl)
        ligne.addView(bouton(c, "⏭") { Thread { Musique.suivant() }.start() })

        val lc = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply {
            addView(lc)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 190))
        }

        r.addView(entete)
        r.addView(ligne)
        r.addView(sv)

        val p = WindowManager.LayoutParams(
            (dm.widthPixels * 0.82f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.09f).toInt()
        p.y = dp(c, 120)
        params = p

        w.addView(r, p)
        racine = r
        titre = t
        boutonLecture = bl
        conteneurListe = lc
    }

    private fun majTexte() {
        val c = ctxApp ?: return
        val t = Musique.titreCourant()
        val a = Musique.artisteCourant()
        titre?.text = if (t.isEmpty()) "Aucune musique" else if (a.isEmpty()) t else t + " — " + a
        boutonLecture?.text = if (Musique.joue()) "⏸" else "▶"
        val noms = Musique.titresListe()
        val cur = Musique.courantIndex()
        if (noms.size != tailleListe || cur != indexAffiche) {
            tailleListe = noms.size
            indexAffiche = cur
            val lc = conteneurListe ?: return
            lc.removeAllViews()
            noms.forEachIndexed { i, n ->
                lc.addView(TextView(c).apply {
                    text = (i + 1).toString() + ". " + n
                    textSize = 14f
                    setTextColor(if (i == cur) 0xFFFFD27A.toInt() else 0xFFBFE3FF.toInt())
                    setPadding(dp(c, 6), dp(c, 7), dp(c, 6), dp(c, 7))
                    setOnClickListener {
                        Thread { Musique.lireIndex(i) }.start()
                        ui.postDelayed({ majTexte() }, 500L)
                    }
                })
            }
        }
    }
}
