package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Croix dessinee (meme rendu sur tous les telephones, sans emoji). */
private class CroixPhoto(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9ED8FF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(cv: Canvas) {
        val s = minOf(width, height) * 0.30f
        val cx = width / 2f
        val cy = height / 2f
        p.strokeWidth = s * 0.34f
        cv.drawLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, p)
        cv.drawLine(cx + s * 0.8f, cy - s * 0.8f, cx - s * 0.8f, cy + s * 0.8f, p)
    }
}

/** Image qu'on peut zoomer a deux doigts (via la fenetre), deplacer a un doigt, remettre par double touche. */
private class ZoomImage(c: Context) : ImageView(c) {
    var echelle = 1f
        private set
    private var base = 1f
    private var tx = 0f
    private var ty = 0f
    private var bw = 0
    private var bh = 0
    private var dx0 = 0f
    private var dy0 = 0f
    private val m = Matrix()
    private val detecteur = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            reinit()
            return true
        }
    })

    init { scaleType = ScaleType.MATRIX }

    fun montrer(b: Bitmap) {
        setImageBitmap(b)
        bw = b.width
        bh = b.height
        reinit()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        reinit()
    }

    private fun reinit() {
        if (bw == 0 || bh == 0 || width == 0 || height == 0) return
        base = minOf(width / bw.toFloat(), height / bh.toFloat())
        echelle = 1f
        tx = 0f
        ty = 0f
        borner()
        appliquer()
    }

    private fun borner() {
        val s = base * echelle
        val iw = bw * s
        val ih = bh * s
        tx = if (iw <= width) (width - iw) / 2f else tx.coerceIn(width - iw, 0f)
        ty = if (ih <= height) (height - ih) / 2f else ty.coerceIn(height - ih, 0f)
    }

    private fun appliquer() {
        val s = base * echelle
        m.reset()
        m.postScale(s, s)
        m.postTranslate(tx, ty)
        imageMatrix = m
    }

    /** Zoom autour du centre de la fenetre, de 1 (photo entiere) a 6. */
    fun fixer(e: Float) {
        if (bw == 0 || width == 0) return
        val s0 = base * echelle
        val ne = e.coerceIn(1f, 6f)
        val s1 = base * ne
        val px = (width / 2f - tx) / s0
        val py = (height / 2f - ty) / s0
        echelle = ne
        tx = width / 2f - px * s1
        ty = height / 2f - py * s1
        borner()
        appliquer()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        detecteur.onTouchEvent(e)
        if (e.pointerCount == 1) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx0 = e.x
                    dy0 = e.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> if (echelle > 1.01f) {
                    tx += e.x - dx0
                    ty += e.y - dy0
                    dx0 = e.x
                    dy0 = e.y
                    borner()
                    appliquer()
                }
            }
        }
        return true
    }
}

/**
 * Fenetre flottante des photos, UNE SEULE : la grille des photos, puis la photo touchee
 * s'ouvre en grand dans cette meme fenetre (pincer pour zoomer / rétrécir, glisser pour deplacer).
 */
object PhotosFenetre {
    @Volatile var visible = false
        private set

    private const val COLONNES = 3

    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var titre: TextView? = null
    private var grille: LinearLayout? = null
    private var defilement: ScrollView? = null
    private var zoomVue: ZoomImage? = null
    private var retourBtn: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var ctxApp: Context? = null
    @Volatile private var derniersIds: List<Long> = emptyList()
    private var dernierChoix: Long? = null
    private var choixConnu = false
    private val vignettes = ConcurrentHashMap<Long, ImageView>()
    private var permissionDemandee = false

    // Photo ouverte en grand dans la fenetre (null = on voit la grille)
    @Volatile private var idVu: Long? = null

    private val rafraichir = object : Runnable {
        override fun run() {
            if (!visible) return
            if (Photos.liste().isEmpty()) {
                masquer()
                return
            }
            maj()
            ui.postDelayed(this, 700L)
        }
    }

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun afficher(c: Context) {
        val app = c.applicationContext
        ctxApp = app
        if (!Settings.canDrawOverlays(app)) {
            Journal.ajouter("[photos] affichage par-dessus les autres applis non autorise")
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
                derniersIds = emptyList()
                choixConnu = false
                if (idVu != null) fermerPhoto()
                maj()
                ui.removeCallbacks(rafraichir)
                ui.postDelayed(rafraichir, 700L)
            } catch (e: Exception) {
                Journal.ajouter("[photos] fenetre " + e.javaClass.simpleName)
            }
        }
    }

    fun masquer() {
        ui.post {
            visible = false
            idVu = null
            ui.removeCallbacks(rafraichir)
            Fenetres.retirer(racine, wm)
            racine = null
            titre = null
            grille = null
            defilement = null
            zoomVue = null
            retourBtn = null
            vignettes.clear()
            derniersIds = emptyList()
        }
    }

    private fun bordure(c: Context, choisie: Boolean): GradientDrawable =
        GradientDrawable().apply {
            setColor(0x00000000)
            cornerRadius = dp(c, 8).toFloat()
            setStroke(dp(c, if (choisie) 3 else 1), if (choisie) 0xFFFFD27A.toInt() else 0x5538BDFF)
        }

    private fun bouton(c: Context, txt: String, taille: Float, action: () -> Unit): TextView = TextView(c).apply {
        text = txt
        textSize = taille
        setTextColor(0xFF9ED8FF.toInt())
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 2))
        setOnClickListener { action() }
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
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 3
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val retour = bouton(c, "‹ Photos", 14f) { fermerPhoto() }.apply { visibility = View.GONE }
        val fermer = CroixPhoto(c).apply {
            layoutParams = LinearLayout.LayoutParams(dp(c, 38), dp(c, 38))
            setOnClickListener { masquer() }
        }

        // Corps : la grille ET la photo en grand sont dans le meme cadre (une seule fenetre)
        val g = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply { addView(g) }
        val zoom = ZoomImage(c).apply { visibility = View.GONE }
        val corps = FrameLayout(c).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("pf_h", dp(c, 280)))
            addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(zoom, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val p = WindowManager.LayoutParams(
            prefs.getInt("pf_w", (dm.widthPixels * 0.86f).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.07f).toInt()
        p.y = dp(c, 90)
        params = p

        // Agrandir / rétrécir la fenetre : boutons − et +
        val redim: (Float) -> Unit = { f ->
            p.width = (p.width * f).toInt().coerceIn(dp(c, 180), dm.widthPixels)
            corps.layoutParams.height = (corps.layoutParams.height * f).toInt()
                .coerceIn(dp(c, 80), (dm.heightPixels * 0.8f).toInt())
            corps.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
            prefs.edit().putInt("pf_w", p.width).putInt("pf_h", corps.layoutParams.height).apply()
        }

        entete.addView(retour)
        entete.addView(t)
        entete.addView(bouton(c, "−", 20f) { redim(0.8f) })
        entete.addView(bouton(c, "+", 20f) { redim(1.25f) })
        entete.addView(fermer)

        r.addView(entete)
        r.addView(corps)
        r.addView(Transparence.curseur(c))

        // Deux doigts : grille -> on change la taille de la fenetre ; photo ouverte -> on zoome la photo
        var zw0 = 0
        var zh0 = 0
        var ze0 = 1f
        r.onPinchStart = {
            if (idVu != null) {
                ze0 = zoomVue?.echelle ?: 1f
            } else {
                zw0 = p.width
                zh0 = corps.layoutParams.height
            }
        }
        r.onPinch = { rx, ry ->
            if (idVu != null) {
                val f = if (abs(rx - 1f) >= abs(ry - 1f)) rx else ry
                zoomVue?.fixer(ze0 * f)
            } else {
                p.width = (zw0 * rx).toInt().coerceIn(dp(c, 180), dm.widthPixels)
                corps.layoutParams.height = (zh0 * ry).toInt().coerceIn(dp(c, 80), (dm.heightPixels * 0.8f).toInt())
                corps.requestLayout()
                Fenetres.recadrer(r)
                try { wm?.updateViewLayout(racine, p) } catch (ex: Exception) { }
            }
        }
        r.onPinchEnd = {
            if (idVu == null) prefs.edit().putInt("pf_w", p.width).putInt("pf_h", corps.layoutParams.height).apply()
        }
        w.addView(r, p)
        // La fenetre se glisse par le titre ; lancer vers le bas = fermer. `corps` suit les changements de taille.
        Fenetres.ajouter(c, w, r, p, t, corps, "pf") { masquer() }
        racine = r
        titre = t
        grille = g
        defilement = sv
        zoomVue = zoom
        retourBtn = retour
    }

    // La photo touchee s'ouvre en grand DANS la meme fenetre
    private fun ouvrirPhoto(c: Context, id: Long) {
        val z = zoomVue ?: return
        idVu = id
        Photos.choisir(id)
        defilement?.visibility = View.GONE
        z.visibility = View.VISIBLE
        retourBtn?.visibility = View.VISIBLE
        titre?.text = "Pince pour zoomer, double touche pour remettre. Dis : envoie ça dans cette discussion"
        Photos.cache[id]?.let { z.montrer(it) }
        Thread {
            val b = Photos.miniature(c, id, 1600)
            if (b != null) ui.post { if (idVu == id) zoomVue?.montrer(b) }
        }.start()
    }

    private fun fermerPhoto() {
        idVu = null
        zoomVue?.visibility = View.GONE
        defilement?.visibility = View.VISIBLE
        retourBtn?.visibility = View.GONE
        choixConnu = false
        maj()
    }

    private fun maj() {
        if (idVu != null) return
        val c = ctxApp ?: return
        val g = grille ?: return
        val ids = Photos.liste()
        val choix = Photos.choisie
        var refait = false
        if (ids != derniersIds) {
            derniersIds = ids
            reconstruire(c, g, ids)
            refait = true
        }
        if (refait || !choixConnu || choix != dernierChoix) {
            choixConnu = true
            dernierChoix = choix
            for ((id, iv) in vignettes) iv.background = bordure(c, id == choix)
            titre?.text = if (choix == null) "Touche une photo pour l'ouvrir" else "Photo choisie. Dis : envoie ça dans cette discussion"
        }
    }

    private fun reconstruire(c: Context, g: LinearLayout, ids: List<Long>) {
        g.removeAllViews()
        vignettes.clear()
        val hauteur = dp(c, 96)
        var ligne: LinearLayout? = null
        ids.forEachIndexed { i, id ->
            if (i % COLONNES == 0) {
                val nouvelle = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                g.addView(nouvelle)
                ligne = nouvelle
            }
            val iv = ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3))
                background = bordure(c, false)
                setOnClickListener { ouvrirPhoto(c, id) }
            }
            Photos.cache[id]?.let { iv.setImageBitmap(it) }
            vignettes[id] = iv
            ligne?.addView(iv, LinearLayout.LayoutParams(0, hauteur, 1f).apply {
                setMargins(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2))
            })
        }
        val reste = (COLONNES - ids.size % COLONNES) % COLONNES
        for (k in 0 until reste) {
            ligne?.addView(View(c), LinearLayout.LayoutParams(0, hauteur, 1f).apply {
                setMargins(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2))
            })
        }
        charger(c, ids)
    }

    private fun charger(c: Context, ids: List<Long>) {
        Thread {
            for (id in ids) {
                if (derniersIds !== ids) break
                val iv = vignettes[id] ?: continue
                val bm: Bitmap = Photos.cache[id]
                    ?: (Photos.miniature(c, id) ?: continue).also { Photos.cache[id] = it }
                ui.post { if (vignettes[id] === iv) iv.setImageBitmap(bm) }
            }
        }.start()
    }
}
