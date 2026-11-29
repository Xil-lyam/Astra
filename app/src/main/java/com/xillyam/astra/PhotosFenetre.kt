package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap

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

/** Fenetre flottante des photos : on choisit une photo meme depuis une autre appli ou discussion. */
object PhotosFenetre {
    @Volatile var visible = false
        private set

    private const val COLONNES = 3

    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var titre: TextView? = null
    private var grille: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var ctxApp: Context? = null
    @Volatile private var derniersIds: List<Long> = emptyList()
    private var dernierChoix: Long? = null
    private var choixConnu = false
    private val vignettes = ConcurrentHashMap<Long, ImageView>()
    private var permissionDemandee = false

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
            ui.removeCallbacks(rafraichir)
            try { racine?.let { wm?.removeView(it) } } catch (e: Exception) { }
            racine = null
            titre = null
            grille = null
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
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fermer = CroixPhoto(c).apply {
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

        val g = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply {
            addView(g)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("pf_h", dp(c, 280)))
        }

        r.addView(entete)
        r.addView(sv)
        r.addView(Transparence.curseur(c))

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

        var zw0 = 0
        var zh0 = 0
        r.onPinchStart = {
            zw0 = p.width
            zh0 = sv.layoutParams.height
        }
        r.onPinch = { rx, ry ->
            p.width = (zw0 * rx).toInt().coerceIn(dp(c, 180), dm.widthPixels)
            sv.layoutParams.height = (zh0 * ry).toInt().coerceIn(dp(c, 80), (dm.heightPixels * 0.8f).toInt())
            sv.requestLayout()
            try { wm?.updateViewLayout(racine, p) } catch (ex: Exception) { }
        }
        r.onPinchEnd = {
            prefs.edit().putInt("pf_w", p.width).putInt("pf_h", sv.layoutParams.height).apply()
        }
        w.addView(r, p)
        racine = r
        titre = t
        grille = g
    }

    private fun maj() {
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
            titre?.text = if (choix == null) "Touche une photo" else "Photo choisie. Dis : envoie ça dans cette discussion"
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
                setOnClickListener {
                    Photos.choisir(id)
                    maj()
                }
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
