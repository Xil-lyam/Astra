// ASTRA-PHOTOCARTE
package com.xillyam.astra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Image zoomable : pincer (via la fenetre) pour zoomer / retrecir, un doigt pour deplacer, double touche pour remettre. */
private class ZoomPhoto(c: Context) : ImageView(c) {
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

    /** Zoom autour du centre, de 0.5 (plus petit que la fenetre) a 6. */
    fun fixer(e: Float) {
        if (bw == 0 || width == 0) return
        val s0 = base * echelle
        val ne = e.coerceIn(0.5f, 6f)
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
 * Une photo touchee dans la fenetre des photos s'ouvre dans SA PROPRE petite fenetre flottante
 * (une seule par photo). On la deplace par le titre, on zoome / retrecit a deux doigts
 * ou avec − et +, et on la ferme avec X ou en la lancant vers le bas.
 */
object PhotoCarte {
    private class Carte(val racine: View, val wm: WindowManager)

    private val ui = Handler(Looper.getMainLooper())
    private val ouvertes = ConcurrentHashMap<Long, Carte>()

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun ouvrir(c: Context, id: Long) {
        val app = c.applicationContext
        if (!Settings.canDrawOverlays(app)) return
        ui.post {
            try {
                if (ouvertes.containsKey(id)) return@post
                creer(app, id)
            } catch (e: Exception) {
                Journal.ajouter("[photo] carte " + e.javaClass.simpleName)
            }
        }
    }

    private fun fermer(id: Long) {
        ui.post {
            val k = ouvertes.remove(id) ?: return@post
            Fenetres.retirer(k.racine, k.wm)
        }
    }

    fun fermerTout() {
        for (id in ouvertes.keys.toList()) fermer(id)
    }

    private fun bouton(c: Context, txt: String, action: () -> Unit): TextView = TextView(c).apply {
        text = txt
        textSize = 20f
        setTextColor(0xFF9ED8FF.toInt())
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 2))
        setOnClickListener { action() }
    }

    private fun creer(c: Context, id: Long) {
        val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = c.resources.displayMetrics

        val fond = GradientDrawable().apply {
            setColor(0xF006152B.toInt())
            cornerRadius = dp(c, 18).toFloat()
            setStroke(dp(c, 2), 0xFFFFD27A.toInt())
        }
        val r = ZoomBox(c).apply {
            orientation = LinearLayout.VERTICAL
            background = fond
            setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 10))
        }
        Transparence.enregistrer(c, fond)

        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(c).apply {
            text = "PHOTO · que veux-tu en faire ?"
            textSize = 12f
            setTextColor(0xFFFFB300.toInt())
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val zoom = ZoomPhoto(c)
        val corps = FrameLayout(c).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 260))
            addView(zoom, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val p = WindowManager.LayoutParams(
            (dm.widthPixels * 0.72f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.14f).toInt()
        p.y = dp(c, 140)

        // − et + : la fenetre entiere rapetisse / grandit
        val redim: (Float) -> Unit = { f ->
            p.width = (p.width * f).toInt().coerceIn(dp(c, 160), dm.widthPixels)
            corps.layoutParams.height = (corps.layoutParams.height * f).toInt()
                .coerceIn(dp(c, 90), (dm.heightPixels * 0.8f).toInt())
            corps.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
        }

        entete.addView(t)
        entete.addView(bouton(c, "−") { redim(0.8f) })
        entete.addView(bouton(c, "+") { redim(1.25f) })
        entete.addView(bouton(c, "X") { fermer(id) })
        r.addView(entete)
        r.addView(corps)
        r.addView(Transparence.curseur(c))

        // Deux doigts : on zoome / retrecit la photo dans la fenetre
        var ze0 = 1f
        r.onPinchStart = { ze0 = zoom.echelle }
        r.onPinch = { rx, ry ->
            val f = if (abs(rx - 1f) >= abs(ry - 1f)) rx else ry
            zoom.fixer(ze0 * f)
        }

        w.addView(r, p)
        // Le titre sert de poignee : glisser = deplacer, lancer vers le bas = fermer
        Fenetres.ajouter(c, w, r, p, t, corps, "pc") { ouvertes.remove(id) }
        ouvertes[id] = Carte(r, w)

        Photos.cache[id]?.let { zoom.montrer(it) }
        Thread {
            val b = Photos.miniature(c, id, 1600)
            if (b != null) ui.post { if (ouvertes.containsKey(id)) zoom.montrer(b) }
        }.start()
    }
}
