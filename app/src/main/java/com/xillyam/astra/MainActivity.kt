package com.xillyam.astra

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class GearView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#38BDFF")
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(cv: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        p.strokeWidth = r * 0.14f
        cv.drawCircle(cx, cy, r * 0.42f, p)
        cv.drawCircle(cx, cy, r * 0.14f, p)
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            cv.drawLine(cx + r * 0.58f * cos(a).toFloat(), cy + r * 0.58f * sin(a).toFloat(),
                cx + r * 0.82f * cos(a).toFloat(), cy + r * 0.82f * sin(a).toFloat(), p)
        }
    }
}

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var cle: EditText
    private lateinit var etat: TextView
    private lateinit var journal: TextView
    private lateinit var defil: ScrollView
    private lateinit var reacteur: ArcReactor
    private lateinit var hud: HudView
    private lateinit var globe: GlobeView
    private var globeGrand = false
    private lateinit var taches: TachesView
    private lateinit var panneau: LinearLayout
    private lateinit var voile: View
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var autor: Autorisations
    private var derniereLongueur = 0
    private var panneauOuvert = false
    private lateinit var couche: FrameLayout
    private val vues = HashMap<Int, LinearLayout>()
    private val CYAN = Color.parseColor("#38BDFF")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun bouton(texte: String, action: () -> Unit): Button = Button(this).apply {
        text = texte
        setTextColor(CYAN)
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#16365A"), Color.parseColor("#07142A"))
        ).apply {
            setStroke(dp(1), Color.parseColor("#7FB4E6"))
            cornerRadius = dp(18).toFloat()
        }
        elevation = dp(7).toFloat()
        letterSpacing = 0.08f
        isAllCaps = true
        background = CoinCoupe(Color.parseColor("#16365A"), Color.parseColor("#07142A"), Color.parseColor("#7FB4E6"), dp(10).toFloat(), dp(1).toFloat())
        setOnClickListener { action() }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    v.animate().scaleX(0.96f).scaleY(0.96f).alpha(0.8f).setDuration(80).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).start()
            }
            false
        }
    }

    private val rafraichir = object : Runnable {
        override fun run() {
            val txt = Journal.texte()
            if (txt.length != derniereLongueur) {
                derniereLongueur = txt.length
                journal.text = Jarvis.colorier(txt)
                defil.post { defil.fullScroll(ScrollView.FOCUS_DOWN) }
            }
            hud.maj(txt)
            synchroniser()
            reacteur.actif = Journal.actif
            Jarvis.mode = if (!Journal.actif) 0 else if (Etat.parle) 3 else if (Etat.reflechit) 2 else 1
            etat.setTextColor(if (Jarvis.mode == 0) Color.parseColor("#FF8A70") else Jarvis.clair())
            val voirTaches = Etat.visibles()
            taches.visibility = if (voirTaches) View.VISIBLE else View.GONE
            defil.visibility = if (voirTaches) View.GONE else View.VISIBLE
            val nouvelEtat = if (!Journal.actif) "ASTRA EST ARRÊTÉE"
                else if (Etat.parle) "ASTRA PARLE... (touche pour couper)"
                else if (Etat.reflechit) "ANALYSE EN COURS..."
                else "EN ÉCOUTE : dis « Astra, ... »"
            if (etat.text.toString() != nouvelEtat) {
                etat.text = nouvelEtat
                etat.alpha = 0.25f
                etat.animate().alpha(1f).setDuration(300).start()
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun creerCarte(c: Cartes.Carte, rang: Int): LinearLayout {
        val card = ZoomBox(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#E610202B"), Color.parseColor("#E8051019"))
        ).apply {
            setStroke(dp(1), Color.parseColor("#6670E8FF"))
            cornerRadius = dp(18).toFloat()
        }
        Transparence.enregistrer(this, card.background as GradientDrawable)
        card.elevation = dp(8).toFloat()
        val titre = TextView(this).apply {
            textSize = 10f
            setTextColor(CYAN)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        val fermer = TextView(this).apply {
            text = "X"
            textSize = 13f
            setTextColor(CYAN)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { Cartes.retirer(c.id) }
        }
        val entete = LinearLayout(this)
        entete.orientation = LinearLayout.HORIZONTAL
        entete.gravity = Gravity.CENTER_VERTICAL
        entete.addView(titre, LinearLayout.LayoutParams(0, -2, 1f))
        entete.addView(fermer)
        var dx = 0f
        var dy = 0f
        entete.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { dx = card.x - e.rawX; dy = card.y - e.rawY; prise(card, true) }
                android.view.MotionEvent.ACTION_MOVE -> { card.x = e.rawX + dx; card.y = e.rawY + dy }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> prise(card, false)
            }
            true
        }
        val texte = EditText(this).apply {
            setTextColor(Color.parseColor("#D6ECFF"))
            typeface = Typeface.MONOSPACE
            textSize = 11f
            background = null
            gravity = Gravity.TOP
            maxLines = 9
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(10), dp(2), dp(10), dp(10))
            setText(c.texte)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { c.texte = s?.toString() ?: "" }
            })
        }
        card.addView(entete)
        card.addView(texte, LinearLayout.LayoutParams(-1, -2))
        card.tag = -1
        var zcw = 0
        var zch = 0
        card.onPinchStart = {
            zcw = card.width
            zch = texte.height
        }
        card.onPinch = { rx, ry ->
            val lpc = card.layoutParams
            lpc.width = (zcw * rx).toInt().coerceIn(dp(160), resources.displayMetrics.widthPixels)
            card.layoutParams = lpc
            texte.maxLines = Int.MAX_VALUE
            val lpt = texte.layoutParams
            lpt.height = (zch * ry).toInt().coerceIn(dp(50), dp(600))
            texte.layoutParams = lpt
        }
        card.translationX = dp(30 + rang * 16).toFloat()
        card.translationY = dp(180 + rang * 34).toFloat()
        apparition(card)
        return card
    }

    private fun prise(v: View, saisi: Boolean) {
        v.animate().cancel()
        if (saisi) {
            v.animate().scaleX(1.06f).scaleY(1.06f).alpha(0.92f).translationZ(dp(12).toFloat())
                .setDuration(120).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else {
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).translationZ(0f)
                .setDuration(380).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
        }
    }

    private fun apparition(v: View) {
        v.alpha = 0f
        v.scaleX = 0.7f
        v.scaleY = 0.7f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
    }

    private fun disparition(v: View, fin: () -> Unit) {
        v.animate().cancel()
        v.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(200)
            .withEndAction { fin() }.start()
    }

    private fun synchroniser() {
        synchroPhotos()
        val cs = Cartes.liste()
        val ids = cs.map { it.id }.toSet()
        for (id in vues.keys.toList()) {
            if (id !in ids) {
                val vv = vues.remove(id)
                if (vv != null) disparition(vv) { couche.removeView(vv) }
            }
        }
        for ((i, c) in cs.withIndex()) {
            val v = vues[c.id] ?: creerCarte(c, i).also {
                vues[c.id] = it
                couche.addView(it, FrameLayout.LayoutParams(dp(250), -2))
            }
            if (v.tag != c.rev) {
                v.tag = c.rev
                val tt = (v.getChildAt(0) as LinearLayout).getChildAt(0) as TextView
                tt.text = (if (c.epinglee) "ÉPINGLÉE · " else "") + c.titre
                val et = v.getChildAt(1) as EditText
                if (et.text.toString() != c.texte) et.setText(c.texte)
                val col = if (c.epinglee) Color.parseColor("#FFB300") else CYAN
                (v.background as GradientDrawable).setStroke(dp(1), col)
                tt.setTextColor(col)
            }
        }
    }

    private var panPhotos: LinearLayout? = null
    private var defilePhotos: android.widget.HorizontalScrollView? = null
    private var revPhotos = -1
    private var scrollPhotos = 0
    private var photoX = 0f
    private var photoY = 0f

    private fun bordurePhoto(sel: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(Color.argb(40, 0, 0, 0))
        setStroke(if (sel) dp(3) else dp(1), if (sel) Color.parseColor("#FFB300") else Color.argb(90, 0, 229, 255))
        cornerRadius = dp(6).toFloat()
    }

    private fun chargerPhoto(id: Long, img: android.widget.ImageView) {
        val c = Photos.cache[id]
        if (c != null) {
            img.setImageBitmap(c)
            return
        }
        Thread {
            val b = Photos.miniature(this, id)
            if (b != null) {
                Photos.cache[id] = b
                runOnUiThread { img.setImageBitmap(b) }
            }
        }.start()
    }

    private val cartesPhoto = HashMap<Long, LinearLayout>()

    private fun nettoyerPhotos() {
        val ok = Photos.detachees()
        for (id in cartesPhoto.keys.toList()) {
            if (id !in ok) {
                val vp = cartesPhoto.remove(id)
                if (vp != null) disparition(vp) { couche.removeView(vp) }
            }
        }
    }

    private fun cartePhoto(id: Long): LinearLayout {
        val card = ZoomBox(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#E61C2028"), Color.parseColor("#E809111B"))
        ).apply {
            setStroke(dp(1), Color.parseColor("#99FFB74D"))
            cornerRadius = dp(18).toFloat()
        }
        Transparence.enregistrer(this, card.background as GradientDrawable)
        card.elevation = dp(10).toFloat()
        val titre = TextView(this).apply {
            text = "PHOTO · que veux-tu en faire ?"
            textSize = 10f
            setTextColor(Color.parseColor("#FFB300"))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        val fermer = TextView(this).apply {
            text = "X"
            textSize = 13f
            setTextColor(Color.parseColor("#FFB300"))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { Photos.retirerDetachee(id) }
        }
        val entete = LinearLayout(this)
        entete.orientation = LinearLayout.HORIZONTAL
        entete.gravity = Gravity.CENTER_VERTICAL
        entete.addView(titre, LinearLayout.LayoutParams(0, -2, 1f))
        entete.addView(fermer)
        var dx = 0f
        var dy = 0f
        entete.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { dx = card.x - e.rawX; dy = card.y - e.rawY; prise(card, true) }
                android.view.MotionEvent.ACTION_MOVE -> { card.x = e.rawX + dx; card.y = e.rawY + dy }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> prise(card, false)
            }
            true
        }
        val img = android.widget.ImageView(this)
        img.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        val lp = LinearLayout.LayoutParams(dp(200), dp(200))
        lp.setMargins(dp(8), 0, dp(8), dp(10))
        card.addView(entete)
        card.addView(img, lp)
        var ziw = 0
        var zih = 0
        card.onPinchStart = {
            ziw = img.width
            zih = img.height
        }
        card.onPinch = { rx, ry ->
            val lpi = img.layoutParams
            lpi.width = (ziw * rx).toInt().coerceIn(dp(100), resources.displayMetrics.widthPixels)
            lpi.height = (zih * ry).toInt().coerceIn(dp(100), dp(700))
            img.layoutParams = lpi
        }
        Thread {
            val b = Photos.miniature(this, id, 640)
            if (b != null) runOnUiThread { img.setImageBitmap(b) }
        }.start()
        apparition(card)
        return card
    }

    private fun synchroPhotos() {
        if (Photos.rev == revPhotos) return
        revPhotos = Photos.rev
        nettoyerPhotos()
        defilePhotos?.let { scrollPhotos = it.scrollX }
        val premiere = panPhotos == null
        panPhotos?.let { couche.removeView(it) }
        panPhotos = null
        defilePhotos = null
        val ids = Photos.liste()
        if (ids.isEmpty()) return
        if (android.provider.Settings.canDrawOverlays(this)) return // ASTRA-UNE-FENETRE
        val choisie = Photos.choisie

        val pan = LinearLayout(this)
        pan.orientation = LinearLayout.VERTICAL
        pan.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#E610202B"), Color.parseColor("#E806121B"))
        ).apply {
            setStroke(dp(1), Color.parseColor("#5570E8FF"))
            cornerRadius = dp(18).toFloat()
        }
        Transparence.enregistrer(this, pan.background as GradientDrawable)
        pan.elevation = dp(8).toFloat()

        val titre = TextView(this).apply {
            text = if (choisie != null) "PHOTO CHOISIE · dis-moi quoi en faire" else "PHOTOS · touche pour choisir"
            textSize = 10f
            setTextColor(if (choisie != null) Color.parseColor("#FFB300") else CYAN)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        val fermer = TextView(this).apply {
            text = "X"
            textSize = 13f
            setTextColor(CYAN)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { Photos.fermerBandeau() }
        }
        val entete = LinearLayout(this)
        entete.orientation = LinearLayout.HORIZONTAL
        entete.gravity = Gravity.CENTER_VERTICAL
        entete.addView(titre, LinearLayout.LayoutParams(0, -2, 1f))
        entete.addView(fermer)
        var ddx = 0f
        var ddy = 0f
        entete.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { ddx = pan.translationX - e.rawX; ddy = pan.translationY - e.rawY; prise(pan, true) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> prise(pan, false)
                android.view.MotionEvent.ACTION_MOVE -> {
                    photoX = e.rawX + ddx
                    photoY = e.rawY + ddy
                    pan.translationX = photoX
                    pan.translationY = photoY
                }
            }
            true
        }

        val defile = android.widget.HorizontalScrollView(this)
        defile.isHorizontalScrollBarEnabled = false
        val rang = LinearLayout(this)
        rang.orientation = LinearLayout.HORIZONTAL
        rang.setPadding(dp(8), dp(4), dp(8), dp(10))
        for (id in ids) {
            val cadre = FrameLayout(this)
            cadre.setPadding(dp(3), dp(3), dp(3), dp(3))
            cadre.background = bordurePhoto(id == choisie)
            val img = android.widget.ImageView(this)
            img.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            cadre.addView(img, FrameLayout.LayoutParams(dp(104), dp(104)))
            var tx = 0f
            var ty = 0f
            var sortie: LinearLayout? = null
            cadre.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                        tx = e.rawX
                        ty = e.rawY
                        sortie = null
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (sortie == null && Math.abs(e.rawY - ty) > dp(28)) {
                            val c = cartePhoto(id)
                            cartesPhoto[id]?.let { couche.removeView(it) }
                            cartesPhoto[id] = c
                            couche.addView(c, FrameLayout.LayoutParams(-2, -2))
                            Photos.detacher(id)
                            v.parent.requestDisallowInterceptTouchEvent(true)
                            sortie = c
                        }
                        sortie?.let { c ->
                            val loc = IntArray(2)
                            couche.getLocationOnScreen(loc)
                            c.translationX = e.rawX - loc[0] - dp(108)
                            c.translationY = e.rawY - loc[1] - dp(40)
                        }
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
                        if (sortie != null) {
                            sortie = null
                            Photos.demander()
                        } else if (e.actionMasked == android.view.MotionEvent.ACTION_UP &&
                            Math.abs(e.rawX - tx) < dp(10) && Math.abs(e.rawY - ty) < dp(10)) {
                            Photos.choisir(id)
                        }
                    }
                }
                true
            }
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.setMargins(dp(3), 0, dp(3), 0)
            rang.addView(cadre, lp)
            chargerPhoto(id, img)
        }
        defile.addView(rang)
        pan.addView(entete)
        pan.addView(defile, LinearLayout.LayoutParams(-1, -2))

        val lp = FrameLayout.LayoutParams(-1, -2)
        lp.gravity = Gravity.BOTTOM
        lp.setMargins(dp(10), 0, dp(10), dp(90))
        couche.addView(pan, lp)
        pan.translationX = photoX
        pan.translationY = photoY
        panPhotos = pan
        defilePhotos = defile
        if (premiere) {
            pan.alpha = 0f
            pan.translationY = photoY + dp(60)
            pan.animate().alpha(1f).translationY(photoY).setDuration(350)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        val sx = if (choisie != null) scrollPhotos else 0
        defile.post { defile.scrollTo(sx, 0) }
    }

    private fun ouvrirPanneau() {
        panneauOuvert = true
        voile.visibility = View.VISIBLE
        voile.animate().alpha(1f).setDuration(200).start()
        panneau.animate().translationX(0f).setDuration(220).start()
    }

    private fun fermerPanneau() {
        panneauOuvert = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(cle.windowToken, 0)
        panneau.animate().translationX(-dp(300).toFloat()).setDuration(200).start()
        voile.animate().alpha(0f).setDuration(200).withEndAction { voile.visibility = View.GONE }.start()
    }

    override fun onBackPressed() {
        if (panneauOuvert) fermerPanneau() else super.onBackPressed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        prefs = getSharedPreferences("astra", Context.MODE_PRIVATE)

        val racine = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#020611"),
                    Color.parseColor("#06152B"),
                    Color.parseColor("#020712")
                )
            )
        }
        val colonne = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(30), dp(16), dp(16))
        }

        val titre = TextView(this).apply {
            text = "A S T R A"
            textSize = 28f
            setTextColor(Color.parseColor("#BFE3FF"))
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            letterSpacing = 0.28f
            gravity = Gravity.CENTER
            setShadowLayer(dp(12).toFloat(), 0f, 0f, Color.parseColor("#1E90FF"))
        }
        titre.post {
            titre.paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, titre.height.toFloat(),
                intArrayOf(Color.parseColor("#FFFFFF"), Color.parseColor("#9FB4CC"), Color.parseColor("#F2F7FF")),
                floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
            titre.invalidate()
        }
        Jarvis.glitch(titre)
        val rouage = GearView(this).apply { setOnClickListener { ouvrirPanneau() } }
        val barre = FrameLayout(this)
        barre.addView(titre, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        barre.addView(rouage, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.START or Gravity.CENTER_VERTICAL))

        reacteur = ArcReactor(this)
        hud = HudView(this)
        val cadre = FrameLayout(this)
        cadre.addView(JarvisAnneaux(this), FrameLayout.LayoutParams(dp(300), dp(300), Gravity.CENTER))
        cadre.addView(reacteur, FrameLayout.LayoutParams(dp(230), dp(230), Gravity.CENTER))
        cadre.addView(hud, FrameLayout.LayoutParams(-1, -1))
        cadre.addView(JarvisJauges(this), FrameLayout.LayoutParams(-1, -1))
        globe = GlobeView(this)
        cadre.addView(globe, FrameLayout.LayoutParams(dp(130), dp(130), Gravity.END or Gravity.CENTER_VERTICAL))
        globe.surTap = {
            globeGrand = !globeGrand
            if (globeGrand) {
                val dx = cadre.width / 2f - (globe.x + globe.width / 2f)
                val dy = cadre.height / 2f - (globe.y + globe.height / 2f)
                globe.animate().scaleX(2.4f).scaleY(2.4f)
                    .translationX(globe.translationX + dx).translationY(globe.translationY + dy)
                    .setDuration(280).start()
            } else {
                globe.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                    .setDuration(240).start()
            }
        }

        etat = TextView(this).apply {
            setTextColor(Color.parseColor("#9ED8FF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 12f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { AstraService.couper() }
        }

        val demarrer = bouton("DÉMARRER") {
            val k = cle.text.toString().trim()
            if (k.isNotEmpty()) prefs.edit().putString("cle", k).apply()
            if (prefs.getString("cle", "").isNullOrBlank() && BuildConfig.GROQ_KEY.isBlank()) {
                Toast.makeText(this, "Entre ta clé Groq dans les paramètres", Toast.LENGTH_LONG).show()
                ouvrirPanneau()
            } else {
                demarrerService()
            }
        }
        val arreter = bouton("ARRÊTER") {
            stopService(Intent(this, AstraService::class.java))
        }
        val ligne = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = { LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(6), dp(8), dp(6), dp(8)) } }
            addView(demarrer, lp())
            addView(arreter, lp())
        }

        journal = TextView(this).apply {
            setTextColor(Color.parseColor("#BFE3FF"))
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 13f
            setLineSpacing(dp(3).toFloat(), 1.04f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        defil = ScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(225, 3, 13, 21))
                setStroke(dp(1), Color.parseColor("#2A6FB0"))
                cornerRadius = dp(16).toFloat()
            }
            background = CoinCoupe(Color.argb(225, 3, 13, 21), Color.argb(225, 4, 18, 30), Color.parseColor("#2A8FD0"), dp(14).toFloat(), dp(1).toFloat())
            clipToPadding = false
            isFillViewport = true
            addView(journal)
        }
        taches = TachesView(this).apply { visibility = View.GONE }
        val zone = FrameLayout(this)
        zone.addView(defil, FrameLayout.LayoutParams(-1, -1))
        zone.addView(taches, FrameLayout.LayoutParams(-1, -1))

        colonne.addView(barre, LinearLayout.LayoutParams(-1, -2))
        colonne.addView(cadre, LinearLayout.LayoutParams(-1, dp(360)))
        colonne.addView(etat)
        colonne.addView(ligne)
        colonne.addView(zone, LinearLayout.LayoutParams(-1, 0, 1f))

        // QUESTION_ECRITE : champ pour écrire une question ou un ordre à Astra
        val champQ = EditText(this).apply {
            hint = "Écris une question ou un ordre"
            setHintTextColor(Color.parseColor("#5E86A8"))
            setTextColor(CYAN)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 3
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                requestFocus()
                val imm = this@MainActivity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(this, 0)
            }
        }
        var voixQ = false
        val btnVoix = TextView(this).apply {
            text = "🔇"
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { voixQ = !voixQ; text = if (voixQ) "🔊" else "🔇" }
        }
        val envoyerQ = {
            val q = champQ.text.toString().trim()
            if (q.isNotEmpty()) {
                champQ.setText("")
                fermerPanneau()
                Journal.ajouter("Toi : " + q)
                Thread {
                    val cleQ = (prefs.getString("cle", "") ?: "").trim().ifEmpty { BuildConfig.GROQ_KEY }
                    val rep = try { Agent.executer(this@MainActivity, cleQ, q) } catch (e: Exception) { "Je n'ai pas pu faire ça." }
                    Journal.ajouter("Astra : " + rep)
                    if (voixQ) Photos.parole?.invoke(rep)
                }.start()
            }
        }
        champQ.setOnEditorActionListener { _, _, _ -> envoyerQ(); true }
        val btnEnvoyer = bouton("ENVOYER") { envoyerQ() }
        val ligneQ = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(champQ, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(btnVoix)
            addView(btnEnvoyer, LinearLayout.LayoutParams(dp(96), dp(48)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        // ligneQ deplacee dans Parametres

        cle = EditText(this).apply {
            hint = "Clé Groq"
            setHintTextColor(Color.parseColor("#5E86A8"))
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("cle", ""))
        }
        fun champCle(indice: String, nom: String) = EditText(this).apply {
            hint = indice
            setHintTextColor(Color.parseColor("#5E86A8"))
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(nom, ""))
        }
        val cleOr = champCle("Clé OpenRouter (facultatif)", "cle_openrouter")
        val cleMi = champCle("Clé Mistral (facultatif)", "cle_mistral")
        val cleGe = champCle("Clé Gemini (facultatif)", "cle_gemini")
        val cleNv = champCle("Clé Nvidia (facultatif)", "cle_nvidia")
        val choixApi = listOf("Auto", "Nvidia", "Groq", "Mistral", "OpenRouter", "Gemini")
        val btnApi = bouton("API : " + prefs.getString("choix_api", "Auto")) {}
        btnApi.setOnClickListener {
            val suivant = choixApi[(choixApi.indexOf(prefs.getString("choix_api", "Auto")) + 1) % choixApi.size]
            prefs.edit().putString("choix_api", suivant).apply()
            btnApi.text = "API : " + suivant
        }
        val etiqNoms = TextView(this).apply {
            text = "NOMS EXACTS (un par ligne)"
            textSize = 11f
            setTextColor(Color.parseColor("#5E86A8"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, dp(6))
        }
        val noms = EditText(this).apply {
            hint = "Kei Tsukishima"
            setHintTextColor(Color.parseColor("#5E86A8"))
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(Noms.texte(this@MainActivity))
        }
        val enreg = bouton("ENREGISTRER") {
            prefs.edit().putString("cle", cle.text.toString().trim())
                .putString("cle_openrouter", cleOr.text.toString().trim())
                .putString("cle_mistral", cleMi.text.toString().trim())
                .putString("cle_gemini", cleGe.text.toString().trim())
                .putString("cle_nvidia", cleNv.text.toString().trim()).apply()
            Noms.sauver(this, noms.text.toString())
            Toast.makeText(this, "Clé enregistrée", Toast.LENGTH_SHORT).show()
            fermerPanneau()
        }
        val titreP = TextView(this).apply {
            text = "PARAMÈTRES"
            textSize = 18f
            setTextColor(Color.parseColor("#B9F7FF"))
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val etiquette = TextView(this).apply {
            text = "CLÉS API"
            textSize = 11f
            setTextColor(Color.parseColor("#5E86A8"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, 0)
        }
        val note = TextView(this).apply {
            text = "La clé reste sur ce téléphone."
            textSize = 11f
            setTextColor(Color.parseColor("#5E86A8"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(16), 0, 0)
        }
        val acces = bouton("ACTIVER L'ACCESSIBILITÉ") {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val etiqTransp = TextView(this).apply {
            text = "OPACITÉ DES FENÊTRES"
            textSize = 11f
            setTextColor(Color.parseColor("#3C7A86"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, dp(6))
        }
        val curTransp = Transparence.curseur(this, false)
        val etiqPin = TextView(this).apply {
            text = "CODE PIN DE L'ÉCRAN"
            textSize = 11f
            setTextColor(Color.parseColor("#3C7A86"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, dp(6))
        }
        val champPin = EditText(this).apply {
            hint = if (CodeStore.get(this@MainActivity).isNullOrEmpty()) "Aucun code enregistré" else "Code enregistré (tape pour changer)"
            setHintTextColor(Color.parseColor("#3C7A86"))
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                requestFocus()
                val imm = this@MainActivity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(this, 0)
            }
        }
        val btnPin = bouton("ENREGISTRER LE CODE") {
            val v = champPin.text.toString().trim()
            if (v.length < 4) {
                Toast.makeText(this, "Au moins 4 chiffres", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    CodeStore.save(this, v)
                    champPin.setText("")
                    champPin.hint = "Code enregistré (tape pour changer)"
                    Toast.makeText(this, "Code enregistré, chiffré sur ce téléphone", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Impossible d'enregistrer le code", Toast.LENGTH_LONG).show()
                }
            }
        }
        val btnPinEff = bouton("EFFACER LE CODE") {
            try { CodeStore.clear(this) } catch (e: Exception) { }
            champPin.hint = "Aucun code enregistré"
            Toast.makeText(this, "Code effacé", Toast.LENGTH_SHORT).show()
        }
        val btnEntrainement = bouton("second Cerveau") {
            fermerPanneau()
            if (!EntrainementFenetre.ouvrir(this@MainActivity)) Toast.makeText(this@MainActivity, "Autorise l'affichage par-dessus les autres applications, puis rouvre", Toast.LENGTH_LONG).show()
        }
        val etiqQ = TextView(this).apply {
            text = "ÉCRIRE À ASTRA"
            textSize = 11f
            setTextColor(Color.parseColor("#5E86A8"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, dp(6))
        }
        ligneQ.removeAllViews()
        ligneQ.orientation = LinearLayout.VERTICAL
        val rangQ = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(btnVoix)
            addView(btnEnvoyer, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        ligneQ.addView(champQ, LinearLayout.LayoutParams(-1, -2))
        ligneQ.addView(rangQ, LinearLayout.LayoutParams(-1, -2))
        val contenu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#061428"), Color.parseColor("#0A2140"))
            ).apply {
                setStroke(dp(1), Color.parseColor("#4C8FCF"))
            }
            setPadding(dp(20), dp(60), dp(20), dp(320))
            addView(titreP)
            addView(btnEntrainement, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
            addView(etiqQ)
            addView(ligneQ, LinearLayout.LayoutParams(-1, -2))
            addView(etiquette)
            addView(cle)
            addView(cleOr)
            addView(cleMi)
            addView(btnApi, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12); bottomMargin = dp(12) })
            addView(cleGe)
            addView(cleNv)
            addView(enreg, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(20) })
            addView(note)
            addView(acces, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(20) })
            addView(etiqTransp)
            addView(curTransp)
            addView(etiqPin)
            addView(champPin)
            addView(btnPin, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
            addView(btnPinEff, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
            addView(etiqNoms)
            addView(noms, LinearLayout.LayoutParams(-1, dp(110)))
        }
        panneau = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = contenu.background
            elevation = dp(18).toFloat()
            translationX = -dp(300).toFloat()
            isClickable = true
            addView(ScrollView(this@MainActivity).apply {
                isVerticalScrollBarEnabled = false
                isFillViewport = false
                addView(contenu)
            }, LinearLayout.LayoutParams(-1, -1))
        }
        contenu.background = null
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        voile = View(this).apply {
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { fermerPanneau() }
        }

        racine.addView(JarvisFond(this), FrameLayout.LayoutParams(-1, -1))
        racine.addView(CadreView(this), FrameLayout.LayoutParams(-1, -1))
        racine.addView(colonne, FrameLayout.LayoutParams(-1, -1))
        couche = FrameLayout(this)
        racine.addView(couche, FrameLayout.LayoutParams(-1, -1))
        Photos.ecouteur = { runOnUiThread { synchroPhotos() } }
        racine.addView(voile, FrameLayout.LayoutParams(-1, -1))
        racine.addView(panneau, FrameLayout.LayoutParams(dp(290), -1))
        if (!Jarvis.bootJoue) {
            Jarvis.bootJoue = true
            racine.addView(JarvisBoot(this, racine), FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(racine)
        autor = Autorisations(this)
        autor.demarrer()
    }

    override fun onResume() {
        super.onResume()
        if (::autor.isInitialized) autor.reprendre()
        handler.post(rafraichir)
        demandeFenetre()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(rafraichir)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        demandeFenetre()
    }

    private fun demandeFenetre() {
        val i = this.intent ?: return
        val quoi = i.getStringExtra("fenetre") ?: return
        i.removeExtra("fenetre")
        when (quoi) {
            "parametres" -> ouvrirPanneau()
            "cerveau" -> if (!EntrainementFenetre.ouvrir(this))
                Toast.makeText(this, "Autorise l'affichage par-dessus les autres applications, puis rouvre", Toast.LENGTH_LONG).show()
        }
    }

    private fun demarrerService() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val manquantes = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (manquantes.isNotEmpty()) {
            requestPermissions(manquantes.toTypedArray(), 1)
            return
        }
        lancer()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Autorisations.CODE) {
            autor.suite()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            lancer()
        } else {
            Toast.makeText(this, "Le micro est nécessaire", Toast.LENGTH_LONG).show()
        }
    }

    private fun lancer() {
        startForegroundService(Intent(this, AstraService::class.java))
    }
}
