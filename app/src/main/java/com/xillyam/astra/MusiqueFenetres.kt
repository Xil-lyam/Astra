package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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

private const val I_LECTURE = 0
private const val I_PAUSE = 1
private const val I_SUIVANT = 2
private const val I_PRECEDENT = 3
private const val I_CROIX = 4

/** Symbole dessine (triangle, barres, croix) : meme rendu sur tous les telephones, sans emoji. */
private class Icone(c: Context, private var type: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9ED8FF.toInt()
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val chemin = Path()
    private val r = RectF()

    fun regler(t: Int) {
        if (type != t) {
            type = t
            invalidate()
        }
    }

    private fun triangle(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, cv: Canvas) {
        chemin.reset()
        chemin.moveTo(x1, y1)
        chemin.lineTo(x2, y2)
        chemin.lineTo(x3, y3)
        chemin.close()
        cv.drawPath(chemin, p)
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h) * 0.30f
        val cx = w / 2f
        val cy = h / 2f
        val rond = s * 0.18f
        p.style = Paint.Style.FILL
        when (type) {
            I_LECTURE -> triangle(cx - s * 0.7f, cy - s, cx + s, cy, cx - s * 0.7f, cy + s, cv)
            I_PAUSE -> {
                r.set(cx - s * 0.8f, cy - s, cx - s * 0.2f, cy + s)
                cv.drawRoundRect(r, rond, rond, p)
                r.set(cx + s * 0.2f, cy - s, cx + s * 0.8f, cy + s)
                cv.drawRoundRect(r, rond, rond, p)
            }
            I_SUIVANT -> {
                triangle(cx - s, cy - s, cx + s * 0.5f, cy, cx - s, cy + s, cv)
                r.set(cx + s * 0.6f, cy - s, cx + s * 1.0f, cy + s)
                cv.drawRoundRect(r, rond, rond, p)
            }
            I_PRECEDENT -> {
                triangle(cx + s, cy - s, cx - s * 0.5f, cy, cx + s, cy + s, cv)
                r.set(cx - s * 1.0f, cy - s, cx - s * 0.6f, cy + s)
                cv.drawRoundRect(r, rond, rond, p)
            }
            I_CROIX -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.34f
                cv.drawLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, p)
                cv.drawLine(cx + s * 0.8f, cy - s * 0.8f, cx - s * 0.8f, cy + s * 0.8f, p)
            }
        }
    }
}

/** Fenetre flottante du lecteur Musique : titre en cours, commandes et liste des titres. */
object MusiqueFenetres {
    @Volatile var visible = false
        private set

    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var titre: TextView? = null
    private var boutonLecture: Icone? = null
    private var conteneurListe: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var tailleListe = -1
    private var indexAffiche = -2
    private var versionAffichee = -1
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

    private fun bouton(c: Context, type: Int, action: () -> Unit): Icone =
        Icone(c, type).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(c, 44), 1f)
            setOnClickListener {
                action()
                ui.postDelayed({ majTexte() }, 500L)
            }
        }

    private fun creer(c: Context) {
        val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val dm = c.resources.displayMetrics
        val prefs = c.getSharedPreferences("astra", Context.MODE_PRIVATE)

        val fond = GradientDrawable().apply {
            setColor(0xF006152B.toInt())
            cornerRadius = dp(c, 18).toFloat()
            setStroke(dp(c, 2), 0xFF38BDFF.toInt())
        }
        val r = ZoomBox(c).apply {
            orientation = LinearLayout.VERTICAL
            background = fond
            setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 10))
        }

        Transparence.enregistrer(c, fond)
        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(c).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fermer = Icone(c, I_CROIX).apply {
            layoutParams = LinearLayout.LayoutParams(dp(c, 38), dp(c, 38))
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
        val bl = bouton(c, I_LECTURE) { Thread { Musique.basculer() }.start() }
        ligne.addView(bouton(c, I_PRECEDENT) { Thread { Musique.precedent() }.start() })
        ligne.addView(bl)
        ligne.addView(bouton(c, I_SUIVANT) { Thread { Musique.suivant() }.start() })

        val lc = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply {
            addView(lc)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("mf_h", dp(c, 190)))
        }

        r.addView(entete)
        r.addView(ligne)
        r.addView(sv)
        r.addView(Transparence.curseur(c))

        val p = WindowManager.LayoutParams(
            prefs.getInt("mf_w", (dm.widthPixels * 0.82f).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.09f).toInt()
        p.y = dp(c, 120)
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
            prefs.edit().putInt("mf_w", p.width).putInt("mf_h", sv.layoutParams.height).apply()
        }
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
        boutonLecture?.regler(if (Musique.joue()) I_PAUSE else I_LECTURE)
        val noms = Musique.titresListe()
        val cur = Musique.courantIndex()
        if (noms.size != tailleListe || cur != indexAffiche || Musique.version != versionAffichee) {
            tailleListe = noms.size
            indexAffiche = cur
            versionAffichee = Musique.version
            val lc = conteneurListe ?: return
            lc.removeAllViews()
            noms.forEachIndexed { i, n ->
                val ligneT = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                ligneT.addView(TextView(c).apply {
                    text = (i + 1).toString() + ". " + n
                    textSize = 14f
                    setTextColor(if (i == cur) 0xFFFFD27A.toInt() else 0xFFBFE3FF.toInt())
                    setPadding(dp(c, 6), dp(c, 7), dp(c, 6), dp(c, 7))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        Thread { Musique.lireIndex(i) }.start()
                        ui.postDelayed({ majTexte() }, 500L)
                    }
                })
                ligneT.addView(Icone(c, I_CROIX).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(c, 34), dp(c, 34))
                    setOnClickListener {
                        Thread { Musique.retirerNumero(i + 1) }.start()
                        ui.postDelayed({ majTexte() }, 500L)
                    }
                })
                lc.addView(ligneT)
            }
        }
    }
}
