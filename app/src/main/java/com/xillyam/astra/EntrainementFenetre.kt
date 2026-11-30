// ASTRA-ENTRAINEMENT
package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Barre de progression : part du corpus deja apprise. */
private class BarreProgres(c: Context) : View(c) {
    var valeur = 0f
        set(v) {
            field = v
            invalidate()
        }
    private val fond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3338BDFF }
    private val plein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF38BDFF.toInt() }

    override fun onDraw(cv: Canvas) {
        val r = height / 2f
        cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, fond)
        val w = width * valeur.coerceIn(0f, 1f)
        if (w > 0f) cv.drawRoundRect(0f, 0f, maxOf(w, height.toFloat()), height.toFloat(), r, r, plein)
    }
}

/** Courbe de la perte : elle doit descendre au fil de l'apprentissage. */
private class CourbeView(c: Context) : View(c) {
    var points: List<Float> = emptyList()
        set(v) {
            field = v
            invalidate()
        }
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB300.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeJoin = Paint.Join.ROUND
    }
    private val grille = Paint().apply { color = 0x2238BDFF; strokeWidth = 2f }

    override fun onDraw(cv: Canvas) {
        cv.drawLine(0f, height - 1f, width.toFloat(), height - 1f, grille)
        cv.drawLine(0f, 1f, width.toFloat(), 1f, grille)
        val p = points
        if (p.size < 2) return
        val mn = p.minOrNull() ?: 0f
        val mx = p.maxOrNull() ?: 1f
        val ecart = maxOf(mx - mn, 0.05f)
        val chemin = Path()
        for (i in p.indices) {
            val x = width * i / (p.size - 1).toFloat()
            val y = height - 6f - (height - 12f) * (p[i] - mn) / ecart
            if (i == 0) chemin.moveTo(x, y) else chemin.lineTo(x, y)
        }
        cv.drawPath(chemin, trait)
    }
}

/** Section « Entrainement IA » : donnees accumulees, sessions, progression. */
object EntrainementFenetre {
    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var visible = false
    private var ctxApp: Context? = null
    private var permissionDemandee = false

    private var tvEtat: TextView? = null
    private var barre: BarreProgres? = null
    private var tvDonnees: TextView? = null
    private var tvModele: TextView? = null
    private var courbe: CourbeView? = null
    private var tvSessions: TextView? = null
    private var tvEchantillon: TextView? = null
    private var btnPause: TextView? = null
    private var btnReset: TextView? = null
    private var confirmeJusqua = 0L

    private val rafraichir = object : Runnable {
        override fun run() {
            if (!visible) return
            maj()
            ui.postDelayed(this, 1000L)
        }
    }

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    /** Ouvre la section. Faux si l'autorisation d'affichage par-dessus les autres applis manque. */
    fun ouvrir(ctx: Context): Boolean {
        val app = ctx.applicationContext
        ctxApp = app
        if (!Settings.canDrawOverlays(app)) {
            if (!permissionDemandee) {
                permissionDemandee = true
                try {
                    app.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + app.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
            }
            return false
        }
        ui.post {
            try {
                if (racine == null) creer(app)
                visible = true
                maj()
                ui.removeCallbacks(rafraichir)
                ui.postDelayed(rafraichir, 1000L)
            } catch (e: Exception) {
                android.util.Log.e("Astra", "entrainement : fenetre", e)
            }
        }
        return true
    }

    fun masquer() {
        ui.post {
            visible = false
            ui.removeCallbacks(rafraichir)
            Fenetres.retirer(racine, wm)
            racine = null
            tvEtat = null
            barre = null
            tvDonnees = null
            tvModele = null
            courbe = null
            tvSessions = null
            tvEchantillon = null
            btnPause = null
            btnReset = null
        }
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

    private fun gros(c: Context, txt: String, action: () -> Unit): TextView = TextView(c).apply {
        text = txt
        textSize = 12f
        setTextColor(0xFF9ED8FF.toInt())
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(c, 6), dp(c, 10), dp(c, 6), dp(c, 10))
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 12).toFloat()
            setColor(0x2238BDFF)
            setStroke(dp(c, 1), 0x8838BDFF.toInt())
        }
        setOnClickListener { action() }
    }

    private fun etiquette(c: Context, txt: String): TextView = TextView(c).apply {
        text = txt
        textSize = 10f
        setTextColor(0xFF7FB7D6.toInt())
        typeface = Typeface.MONOSPACE
        setPadding(dp(c, 2), dp(c, 12), 0, dp(c, 3))
    }

    private fun texte(c: Context, taille: Float, couleur: Int = 0xFFFFFFFF.toInt()): TextView = TextView(c).apply {
        textSize = taille
        setTextColor(couleur)
        setLineSpacing(dp(c, 2).toFloat(), 1f)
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
            setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 10))
        }
        Transparence.enregistrer(c, fond)

        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(c).apply {
            text = "ENTRAÎNEMENT IA"
            textSize = 14f
            setTextColor(0xFFFFB300.toInt())
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        // Contenu defilant : on glisse vers le bas pour voir les sessions
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply {
            addView(col)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("en_h", dp(c, 420)))
        }

        tvEtat = texte(c, 15f, 0xFFFFFFFF.toInt()).apply { typeface = Typeface.DEFAULT_BOLD }
        barre = BarreProgres(c)
        tvDonnees = texte(c, 13f)
        tvModele = texte(c, 13f)
        courbe = CourbeView(c)
        tvSessions = texte(c, 12f, 0xFFBFE3FF.toInt()).apply { typeface = Typeface.MONOSPACE }
        tvEchantillon = texte(c, 13f, 0xFFBFE3FF.toInt())

        col.addView(tvEtat)
        col.addView(barre, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 10))
            .apply { topMargin = dp(c, 8) })
        col.addView(etiquette(c, "DONNÉES"))
        col.addView(tvDonnees)
        col.addView(etiquette(c, "MODÈLE"))
        col.addView(tvModele)
        col.addView(courbe, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 70))
            .apply { topMargin = dp(c, 6) })
        col.addView(etiquette(c, "SESSIONS"))
        col.addView(tvSessions)
        col.addView(etiquette(c, "CE QU'ASTRA ÉCRIT MAINTENANT"))
        col.addView(tvEchantillon)

        val rang = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val bLancer = gros(c, "LANCER") {
            val rep = Entrainement.lancerMaintenant(c)
            android.widget.Toast.makeText(c, rep, android.widget.Toast.LENGTH_SHORT).show()
        }
        btnPause = gros(c, "PAUSE") {
            Entrainement.mettreEnPause(c, !Entrainement.enPause(c))
            if (!Entrainement.enPause(c)) Entrainement.planifier(c, 2L)
            maj()
        }
        btnReset = gros(c, "RÉINITIALISER") {
            val now = System.currentTimeMillis()
            if (now < confirmeJusqua) {
                confirmeJusqua = 0L
                Entrainement.reinitialiser(c)
            } else {
                confirmeJusqua = now + 4000L
            }
            maj()
        }
        val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(c, 3), dp(c, 8), dp(c, 3), 0) } }
        rang.addView(bLancer, lp())
        rang.addView(btnPause, lp())
        rang.addView(btnReset, lp())

        val p = WindowManager.LayoutParams(
            prefs.getInt("en_w", (dm.widthPixels * 0.92f).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.04f).toInt()
        p.y = dp(c, 70)

        // SAISIE_ENTRAINEMENT : champ pour donner des textes à l'entraînement
        val saisie = android.widget.EditText(c).apply {
            hint = "Écris un texte pour entraîner Astra (un par ligne)"
            setHintTextColor(0xFF6FA3B8.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 5
            setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x2238BDFF)
                cornerRadius = dp(c, 8).toFloat()
                setStroke(dp(c, 1), 0x8838BDFF.toInt())
            }
        }
        val imm = c.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        val focus = { on: Boolean ->
            p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                      else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
        }
        saisie.setOnTouchListener { v, ev ->
            if (ev.action == android.view.MotionEvent.ACTION_DOWN) {
                focus(true)
                v.post { v.requestFocus(); imm.showSoftInput(v, 0) }
            }
            false
        }
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        val bAjout = gros(c, "AJOUTER") {
            val lignes = saisie.text.toString().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lignes.isEmpty()) {
                android.widget.Toast.makeText(c, "Écris d'abord un texte", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                saisie.setText("")
                try { imm.hideSoftInputFromWindow(saisie.windowToken, 0) } catch (ex: Exception) { }
                focus(false)
                Thread {
                    var ok = 0
                    var ign = 0
                    for (l in lignes) {
                        try { if (Corpus.noter(c, l)) ok++ else ign++ } catch (ex: Exception) { ign++ }
                    }
                    ui.post {
                        android.widget.Toast.makeText(c, "Ajouté : " + ok + ", ignoré : " + ign, android.widget.Toast.LENGTH_LONG).show()
                        if (ok > 0) { // LANCER_APRES_AJOUT
                            val rep = try { Entrainement.lancerMaintenant(c) } catch (ex: Exception) { "" }
                            if (rep.isNotEmpty()) android.widget.Toast.makeText(c, rep, android.widget.Toast.LENGTH_SHORT).show()
                        }
                        maj()
                    }
                }.start()
            }
        }
        col.addView(bAjout, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(c, 6); bottomMargin = dp(c, 8) })
        col.addView(saisie, 0)
        col.addView(etiquette(c, "DONNER UN TEXTE À ASTRA"), 0)

        // Agrandir / retrecir : boutons − et + (ou pincer a deux doigts)
        val redim: (Float) -> Unit = { f ->
            p.width = (p.width * f).toInt().coerceIn(dp(c, 220), dm.widthPixels)
            sv.layoutParams.height = (sv.layoutParams.height * f).toInt().coerceIn(dp(c, 120), (dm.heightPixels * 0.75f).toInt())
            sv.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
            prefs.edit().putInt("en_w", p.width).putInt("en_h", sv.layoutParams.height).apply()
        }
        entete.addView(t)
        entete.addView(bouton(c, "−", 20f) { redim(0.8f) })
        entete.addView(bouton(c, "+", 20f) { redim(1.25f) })
        entete.addView(bouton(c, "X", 18f) { masquer() })

        r.addView(entete)
        r.addView(sv)
        r.addView(rang)
        r.addView(Transparence.curseur(c))

        var zw0 = 0
        var zh0 = 0
        r.onPinchStart = {
            zw0 = p.width
            zh0 = sv.layoutParams.height
        }
        r.onPinch = { rx, ry ->
            p.width = (zw0 * rx).toInt().coerceIn(dp(c, 220), dm.widthPixels)
            sv.layoutParams.height = (zh0 * ry).toInt().coerceIn(dp(c, 120), (dm.heightPixels * 0.75f).toInt())
            sv.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
        }
        r.onPinchEnd = {
            prefs.edit().putInt("en_w", p.width).putInt("en_h", sv.layoutParams.height).apply()
        }

        w.addView(r, p)
        Fenetres.ajouter(c, w, r, p, t, sv, "en") { masquer() }
        racine = r
    }

    private fun duree(s: Int): String =
        if (s >= 60) (s / 60).toString() + " min " + (s % 60) + " s" else s.toString() + " s"

    private fun maj() {
        val c = ctxApp ?: return
        EntrainementStats.charger(c)
        val cp = Corpus.compter(c)
        val pct = if (cp.total > 0) cp.appris * 100 / cp.total else 0
        val enCours = Entrainement.enCours
        val pause = Entrainement.enPause(c)

        tvEtat?.text = when {
            enCours -> "En cours · pas " + Entrainement.pasSession + " · perte " + String.format(Locale.US, "%.2f", Entrainement.perteCourante)
            pause -> "En pause (manuelle)"
            else -> Entrainement.etat
        }
        tvEtat?.setTextColor(if (enCours) 0xFF7CFF9E.toInt() else if (pause || Entrainement.etat.startsWith("En pause")) 0xFFFFB300.toInt() else 0xFFFFFFFF.toInt())
        barre?.valeur = if (cp.total > 0) cp.appris / cp.total.toFloat() else 0f
        tvDonnees?.text = "Textes accumulés : " + cp.total + "\n" +
            "En attente d'apprentissage : " + cp.aApprendre + "\n" +
            "Déjà appris : " + cp.appris + " (" + pct + " %)\n" +
            "Doublons ignorés : " + cp.doublons

        val (sessions, points, echantillon) = EntrainementStats.instantane()
        val perteTxt = if (points.isNotEmpty()) String.format(Locale.US, "%.2f", points.last()) else "-"
        tvModele?.text = "Pas d'entraînement : " + EntrainementStats.pasTotal + "\n" +
            "Sessions : " + EntrainementStats.sessionsTotal + "\n" +
            "Perte moyenne : " + perteTxt + "  (plus c'est bas, mieux il prédit)"
        courbe?.points = points

        val f = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE)
        tvSessions?.text = if (sessions.isEmpty()) "Aucune session pour l'instant." else
            sessions.takeLast(8).reversed().joinToString("\n\n") {
                f.format(Date(it.debut)) + " · " + duree(it.duree) + "\n" +
                    it.pas + " pas · " + it.textes + " textes · perte " + String.format(Locale.US, "%.2f", it.perte) + "\n" +
                    it.raison
            }
        tvEchantillon?.text = if (echantillon.isBlank()) "Pas encore assez d'apprentissage." else "« " + echantillon + " »"

        btnPause?.text = if (pause) "REPRENDRE" else "PAUSE"
        btnReset?.text = if (System.currentTimeMillis() < confirmeJusqua) "CONFIRMER ?" else "RÉINITIALISER"
    }
}
