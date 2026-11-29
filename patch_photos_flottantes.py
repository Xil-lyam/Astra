#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_photos_flottantes.py
# 1) Fenetre flottante des photos (comme la musique) : PhotosFenetre.kt
# 2) "Envoie ca dans cette discussion" : lit la discussion WhatsApp/Messenger ouverte puis envoie la photo choisie
# 3) "Envoie ca a X sur WhatsApp" continue de marcher (outil partager_photo)
import os
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_PHO = BASE + "Photos.kt"
F_ACC = BASE + "AstraAccess.kt"
F_AGE = BASE + "Agent.kt"
F_FEN = BASE + "PhotosFenetre.kt"

textes = {}
for f in (F_PHO, F_ACC, F_AGE):
    textes[f] = open(f, encoding="utf-8").read()

if "fun dansDiscussion(" in textes[F_PHO] or os.path.exists(F_FEN):
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def remplacer(f, ancien, nouveau, nom):
    n = textes[f].count(ancien)
    if n != 1:
        print("ERREUR : repère '%s' trouvé %d fois dans %s. Rien modifié." % (nom, n, f))
        sys.exit(1)
    textes[f] = textes[f].replace(ancien, nouveau, 1)


# ================= Photos.kt =================
remplacer(F_PHO,
'''    fun partager(ctx: Context, appli: String, contact: String = "", consigne: String = ""): String {
''',
'''    fun partager(ctx: Context, appli: String, contact: String = "", consigne: String = "", revenir: Boolean = true): String {
''', "signature partager")

remplacer(F_PHO,
'''                    val r = acc.envoyerPhotoA(contact, pkg)
                    retour(ctx)
                    r
''',
'''                    val r = acc.envoyerPhotoA(contact, pkg)
                    if (revenir) retour(ctx)
                    r
''', "retour apres partage")

remplacer(F_PHO,
'''    private fun retour(ctx: Context) {
''',
'''    // "Envoie ca dans cette discussion" : lit la discussion WhatsApp ou Messenger ouverte, puis envoie la photo choisie.
    fun dansDiscussion(ctx: Context): String {
        if (uriChoisie() == null) return "Aucune photo n'est choisie. Touche une photo dans la fenêtre."
        val acc = AstraAccess.instance ?: return "L'accessibilité d'Astra n'est pas activée."
        val d = acc.discussionOuverte()
            ?: return "Je ne vois pas de discussion WhatsApp ou Messenger ouverte. Dis-moi à qui l'envoyer."
        Journal.ajouter("[photo] discussion lue : " + d.second + " (" + d.first + ")")
        val appli = if (d.first.startsWith("com.whatsapp")) "WhatsApp" else "Messenger"
        return partager(ctx, appli, d.second, "", false)
    }

    private fun retour(ctx: Context) {
''', "dansDiscussion")

remplacer(F_PHO,
'''        change()
        try {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                ctx.startActivity(i)
            }
        } catch (e: Exception) { }
        return "Voilà " + res.size + " photos. Fais défiler et touche celle que tu veux."
''',
'''        change()
        if (android.provider.Settings.canDrawOverlays(ctx)) {
            PhotosFenetre.afficher(ctx)
            return "Voilà " + res.size + " photos dans la fenêtre flottante. Touche celle que tu veux, puis dis-moi à qui l'envoyer ou dis : dans cette discussion."
        }
        try {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                ctx.startActivity(i)
            }
        } catch (e: Exception) { }
        return "Voilà " + res.size + " photos. Fais défiler et touche celle que tu veux."
''', "montrer photos")

# ================= AstraAccess.kt =================
remplacer(F_ACC,
'''    // Ecran de partage de WhatsApp ou Messenger, deja ouvert avec la photo.
''',
'''    // Discussion WhatsApp ou Messenger actuellement a l'ecran : (paquet, nom du contact lu dans l'en-tete).
    fun discussionOuverte(): Pair<String, String>? {
        val rac = racine() ?: return null
        val pk = rac.packageName?.toString() ?: return null
        val wa = pk.startsWith("com.whatsapp")
        if (!wa && pk != "com.facebook.orca" && pk != "com.facebook.mlite") return null
        // une zone de saisie = on est bien dans une discussion
        if (parcourir(rac) { saisie(it) || it.isEditable } == null) return null
        val limite = (resources.displayMetrics.heightPixels * 0.2f).toInt()
        var titre: String? = null
        if (wa) {
            try {
                val l = rac.findAccessibilityNodeInfosByViewId(pk + ":id/conversation_contact_name")
                titre = l?.firstOrNull()?.text?.toString()?.trim()
            } catch (e: Exception) { }
        }
        if (titre.isNullOrBlank()) {
            var meilleur: String? = null
            var haut = Int.MAX_VALUE
            fun visite(n: AccessibilityNodeInfo?, prof: Int) {
                if (n == null || prof > 40) return
                if (!saisie(n) && !n.isEditable && n.isVisibleToUser) {
                    val t = n.text?.toString()?.trim() ?: ""
                    if (t.length in 2..40) {
                        val ln = norm(t)
                        val info = ln.startsWith("en ligne") || ln.startsWith("online") || ln.startsWith("actif") ||
                            ln.startsWith("active") || ln.startsWith("vu ") || ln.startsWith("derniere") ||
                            ln.startsWith("last seen") || ln.startsWith("ecrit") || ln.startsWith("typing") ||
                            ln.startsWith("appuyez") || ln.startsWith("tap ")
                        val r = android.graphics.Rect()
                        n.getBoundsInScreen(r)
                        if (!info && r.top >= 0 && r.bottom <= limite && r.top < haut) {
                            haut = r.top
                            meilleur = t
                        }
                    }
                }
                for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
            }
            visite(rac, 0)
            titre = meilleur
        }
        val nom = titre?.trim() ?: return null
        if (nom.isEmpty()) return null
        return Pair(pk, nom)
    }

    // Ecran de partage de WhatsApp ou Messenger, deja ouvert avec la photo.
''', "discussionOuverte")

# ================= Agent.kt =================
remplacer(F_AGE,
'''.put("consigne", p("string", "Pour ChatGPT : ce qu'il doit faire de la photo (améliorer, décrire...), sinon vide")),''',
'''.put("consigne", p("string", "Pour ChatGPT : ce qu'il doit faire de la photo (améliorer, décrire...), sinon vide")).put("discussion_actuelle", p("boolean", "true quand la personne dit dans cette discussion, ici ou à cette personne, alors qu'elle est dans une conversation WhatsApp ou Messenger. appli et contact restent vides")),''',
"definition partager_photo")

remplacer(F_AGE,
'''"partager_photo" -> return Photos.partager(ctx, a.optString("appli"), a.optString("contact"), a.optString("consigne"))''',
'''"partager_photo" -> return if (a.optBoolean("discussion_actuelle", false)) Photos.dansDiscussion(ctx) else Photos.partager(ctx, a.optString("appli"), a.optString("contact"), a.optString("consigne"))''',
"dispatch partager_photo")

remplacer(F_AGE,
'''Si le nom du contact manque, demande seulement « À qui ? ». ''',
'''Si le nom du contact manque, demande seulement « À qui ? ». Si la personne dit « envoie ça dans cette discussion », « envoie ça ici » ou « à cette personne » pendant qu'elle est dans une conversation WhatsApp ou Messenger, appelle partager_photo avec discussion_actuelle à true, sans demander de nom, puis dis à qui la photo est partie. ''',
"consigne discussion")

# ================= PhotosFenetre.kt =================
FENETRE = r'''package com.xillyam.astra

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
'''
open(F_FEN, "w", encoding="utf-8").write(FENETRE)

# ================= sauvegardes + ecriture =================
for f in (F_PHO, F_ACC, F_AGE):
    shutil.copy(f, f + ".bak_photos")
    open(f, "w", encoding="utf-8").write(textes[f])

print("Patch appliqué (sauvegardes en .bak_photos, nouveau fichier PhotosFenetre.kt).")
print("Ensuite : git add -A && git commit -m 'photos flottantes' && git push")
