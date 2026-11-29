#!/usr/bin/env python3
# patch_musique_choix.py - Astra musique :
#  - retirer un titre de la liste d'attente (croix dans la fenetre + commande vocale)
#  - fenetre de choix quand plusieurs morceaux ont le meme nom
#  - transparence reglable pour toutes les fenetres (curseur + commande vocale), memorisee
# A lancer APRES patch_zoom.py (la fenetre de choix utilise ZoomBox).
# Usage (depuis la racine du projet) : python patch_musique_choix.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."

TRANSPARENCE_KT = '''// ASTRA-TRANSPARENCE
package __PKG__

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Collections
import java.util.WeakHashMap

/** Transparence commune a toutes les fenetres d'Astra, reglable en direct et memorisee. */
object Transparence {
    private val ui = Handler(Looper.getMainLooper())
    private val fonds = Collections.newSetFromMap(WeakHashMap<GradientDrawable, Boolean>())

    fun valeur(c: Context): Float =
        c.applicationContext.getSharedPreferences("astra", Context.MODE_PRIVATE).getFloat("opacite", 0.7f)

    fun enregistrer(c: Context, d: GradientDrawable) {
        fonds.add(d)
        d.alpha = (valeur(c) * 255).toInt()
    }

    fun regler(c: Context, v: Float): String {
        val n = v.coerceIn(0.2f, 1.0f)
        c.applicationContext.getSharedPreferences("astra", Context.MODE_PRIVATE)
            .edit().putFloat("opacite", n).apply()
        ui.post { for (d in fonds.toList()) d.alpha = (n * 255).toInt() }
        return "Fenêtres réglées à " + (n * 100).toInt() + " pour cent d'opacité."
    }

    fun curseur(c: Context, etiquette: Boolean = true): View {
        val dens = c.resources.displayMetrics.density
        val ligne = LinearLayout(c)
        ligne.orientation = LinearLayout.HORIZONTAL
        ligne.gravity = Gravity.CENTER_VERTICAL
        ligne.setPadding(0, (4 * dens).toInt(), 0, 0)
        if (etiquette) {
            val t = TextView(c)
            t.text = "OPACITÉ"
            t.textSize = 10f
            t.setTextColor(0xFF7FB7D6.toInt())
            t.typeface = Typeface.MONOSPACE
            ligne.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val sb = SeekBar(c)
        sb.max = 80
        sb.progress = (valeur(c) * 100).toInt() - 20
        val teinte = ColorStateList.valueOf(0xFF38BDFF.toInt())
        sb.progressTintList = teinte
        sb.thumbTintList = teinte
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) regler(c, (20 + p) / 100f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        ligne.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return ligne
    }
}
'''

CHOIX_KT = '''// ASTRA-CHOIX
package __PKG__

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
'''

MUSIQUE_LOOP_OLD = '''            for (d in propres) {
                val p = trouver(c, d)
                if (p == null) {
                    rates.add(d)
                } else {
                    liste.add(p)
                    ajoutes.add(p.nom())
                }
            }
'''
MUSIQUE_LOOP_NEW = '''            val ambigus = ArrayList<Pair<String, List<Piste>>>()
            for (d in propres) {
                val cands = candidats(c, d)
                if (cands.isEmpty()) {
                    rates.add(d)
                } else if (cands.size == 1 || !Settings.canDrawOverlays(c)) {
                    liste.add(cands[0])
                    ajoutes.add(cands[0].nom())
                } else {
                    ambigus.add(Pair(d, cands))
                }
            }
'''
MUSIQUE_RATES_OLD = '''            if (rates.isNotEmpty()) sb.append("Je n'ai pas trouvé " + rates.joinToString(", ") + ". ")
'''
MUSIQUE_RATES_NEW = MUSIQUE_RATES_OLD + '''            if (ambigus.isNotEmpty()) {
                synchronized(enAttente) {
                    enAttente.clear()
                    enAttente.addAll(ambigus)
                }
                montrerSuivant(c)
                sb.append("J'ai trouvé plusieurs morceaux pour " + ambigus[0].first + ", choisis dans la fenêtre. ")
            }
'''

MUSIQUE_NOUVEAU = '''    // ---------- choix quand plusieurs morceaux correspondent ----------

    private val enAttente = ArrayList<Pair<String, List<Piste>>>()
    @Volatile private var choixCourant: List<Piste> = emptyList()

    private fun trouverTous(pistes: List<Piste>, requete: String): List<Piste> {
        val reqNorm = AstraAccess.norm(requete)
        val mots = reqNorm.split(" ").filter { it.length >= 2 && it !in MOTS_VIDES }
        if (mots.isEmpty()) return emptyList()
        val notes = ArrayList<Pair<Piste, Double>>()
        for (p in pistes) {
            val s = score(mots, reqNorm, p)
            if (s >= MIN_SCORE) notes.add(Pair(p, s))
        }
        notes.sortByDescending { it.second }
        val vus = HashSet<String>()
        val r = ArrayList<Piste>()
        for (n in notes) {
            val p = n.first
            val cle = p.titreNet + "|" + AstraAccess.norm(p.artiste) + "|" + (p.duree / 2000)
            if (vus.add(cle)) r.add(p)
            if (r.size >= 12) break
        }
        return r
    }

    // Tous les morceaux qui correspondent a la demande, les meilleurs d'abord, sans doublons exacts.
    fun candidats(c: Context, requete: String): List<Piste> {
        val a = trouverTous(index(c, false), requete)
        return if (a.isNotEmpty()) a else trouverTous(index(c, true), requete)
    }

    fun montrerSuivant(c: Context) {
        val x = synchronized(enAttente) { if (enAttente.isEmpty()) null else enAttente.removeAt(0) }
        if (x == null) {
            choixCourant = emptyList()
            MusiqueChoix.masquer()
            return
        }
        choixCourant = x.second
        MusiqueChoix.afficher(c, x.first, x.second)
    }

    fun annulerChoix() {
        synchronized(enAttente) { enAttente.clear() }
        choixCourant = emptyList()
        MusiqueChoix.masquer()
    }

    fun choisir(ctx: Context, p: Piste): String {
        val c = ctx.applicationContext
        ctxApp = c
        val rep = synchronized(this) {
            val lancer = !lit && !enPause
            liste.add(p)
            version++
            if (lancer) {
                if (jouerIndex(liste.size - 1)) "Je lance " + p.nom() + "." else "Je n'ai pas pu lancer la musique."
            } else {
                "Ajouté à la liste : " + p.nom() + "."
            }
        }
        if (Settings.canDrawOverlays(c)) MusiqueFenetres.afficher(c)
        montrerSuivant(c)
        return rep
    }

    fun choisirNumero(ctx: Context, n: Int): String {
        val l = choixCourant
        if (l.isEmpty()) return "Il n'y a pas de choix en cours."
        if (n < 1 || n > l.size) return "Je ne trouve pas ce numéro dans la fenêtre."
        return choisir(ctx, l[n - 1])
    }

'''
MUSIQUE_ANCRE_RETIRER = "    fun retirerJson(ctx: Context, a: JSONObject): String {\n"

FENETRE_ENTETE = "        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }\n"
FENETRE_SV = "        r.addView(sv)\n"
FENETRE_BLOC_OLD = '''            noms.forEachIndexed { i, n ->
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
'''
FENETRE_BLOC_NEW = '''            noms.forEachIndexed { i, n ->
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
'''

MAIN_PANNEAU = "        panneau = LinearLayout(this).apply {\n"
MAIN_PANNEAU_NEW = '''        val etiqTransp = TextView(this).apply {
            text = "OPACITÉ DES FENÊTRES"
            textSize = 11f
            setTextColor(Color.parseColor("#3C7A86"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(24), 0, dp(6))
        }
        val curTransp = Transparence.curseur(this, false)
''' + MAIN_PANNEAU
MAIN_ETIQ = "            addView(etiqNoms)\n"
MAIN_ETIQ_NEW = "            addView(etiqTransp)\n            addView(curTransp)\n" + MAIN_ETIQ

OUTILS = {
    "musique_retirer": '''        .put(outil("musique_retirer", "Retire un titre de la liste d'attente de la musique. numero (position dans la liste) ou titre ; sans précision, retire le titre en cours.",
            JSONObject().put("numero", p("integer", "Position du titre dans la liste, 0 si non donnée")).put("titre", p("string", "Titre à retirer, vide si numéro donné")),
            emptyList()))
''',
    "musique_choisir": '''        .put(outil("musique_choisir", "Choisit un morceau dans la fenêtre de choix quand plusieurs morceaux correspondent à la demande (le premier, le deuxième, numéro 3...).",
            JSONObject().put("numero", p("integer", "Numéro du morceau dans la fenêtre de choix")), listOf("numero")))
''',
    "transparence_fenetres": '''        .put(outil("transparence_fenetres", "Règle la transparence des fenêtres flottantes d'Astra.",
            JSONObject().put("pourcent", p("integer", "Opacité de 20 (très transparent) à 100 (opaque)")), listOf("pourcent")))
''',
}
CASES = {
    "musique_retirer": '            "musique_retirer" -> return Musique.retirerJson(ctx, a)\n',
    "musique_choisir": '            "musique_choisir" -> return Musique.choisirNumero(ctx, a.optInt("numero", 0))\n',
    "transparence_fenetres": '            "transparence_fenetres" -> return Transparence.regler(ctx, a.optInt("pourcent", 70) / 100f)\n',
}
CONSIGNE = ('        "Pour retirer un titre de la liste d\'attente de la musique, appelle musique_retirer (numero ou titre ; sans précision, le titre en cours). '
            'Quand une fenêtre de choix propose plusieurs morceaux et que la personne dit lequel (le premier, le deuxième, numéro 3), appelle musique_choisir. '
            'Pour changer la transparence des fenêtres, appelle transparence_fenetres. " +\n')


def lire(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def ecrire(p, t):
    with open(p, "w", encoding="utf-8") as f:
        f.write(t)


def trouver(nom):
    for d, dirs, files in os.walk(RACINE):
        dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
        if nom in files:
            return os.path.join(d, nom)
    return None


def preparer(src, liste, nom_fichier, erreurs):
    for ancre, nouveau, nom in liste:
        if src.count(ancre) != 1:
            erreurs.append("%s : %s" % (nom_fichier, nom))
        else:
            src = src.replace(ancre, nouveau, 1)
    return src


f_mus = trouver("Musique.kt")
f_fen = trouver("MusiqueFenetres.kt")
f_main = trouver("MainActivity.kt")
f_agent = trouver("Agent.kt")
f_zoom = trouver("ZoomBox.kt")
for nom, f in (("Musique.kt", f_mus), ("MusiqueFenetres.kt", f_fen), ("MainActivity.kt", f_main), ("Agent.kt", f_agent)):
    if not f:
        sys.exit("ERREUR : %s introuvable. Lance depuis la racine du projet." % nom)
if not f_zoom:
    sys.exit("ERREUR : ZoomBox.kt introuvable. Lance d'abord patch_zoom.py.")

for d, dirs, files in os.walk(RACINE):
    dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
    for f in files:
        if f.endswith(".kt") and f not in ("Transparence.kt", "MusiqueChoix.kt"):
            t = lire(os.path.join(d, f))
            for nom in ("Transparence", "MusiqueChoix"):
                if re.search(r"\bobject\s+" + nom + r"\b", t):
                    sys.exit("ERREUR : 'object %s' existe deja dans %s." % (nom, f))

pkg = re.search(r"^package\s+([\w.]+)", lire(f_main), re.M).group(1)
erreurs = []
sorties = {}

# Musique.kt
s = lire(f_mus)
if "fun candidats(" in s:
    print("Musique.kt : deja patche.")
else:
    sorties[f_mus] = preparer(s, [
        (MUSIQUE_LOOP_OLD, MUSIQUE_LOOP_NEW, "boucle de recherche"),
        (MUSIQUE_RATES_OLD, MUSIQUE_RATES_NEW, "message ambigu"),
        (MUSIQUE_ANCRE_RETIRER, MUSIQUE_NOUVEAU + MUSIQUE_ANCRE_RETIRER, "fonctions de choix"),
    ], "Musique.kt", erreurs)

# MusiqueFenetres.kt
s = lire(f_fen)
if "Transparence." in s:
    print("MusiqueFenetres.kt : deja patche.")
else:
    sorties[f_fen] = preparer(s, [
        (FENETRE_ENTETE, "        Transparence.enregistrer(c, fond)\n" + FENETRE_ENTETE, "fond"),
        (FENETRE_SV, FENETRE_SV + "        r.addView(Transparence.curseur(c))\n", "curseur"),
        (FENETRE_BLOC_OLD, FENETRE_BLOC_NEW, "liste avec croix"),
    ], "MusiqueFenetres.kt", erreurs)

# MainActivity.kt
s = lire(f_main)
if "Transparence." in s:
    print("MainActivity.kt : deja patche.")
else:
    sorties[f_main] = preparer(s, [
        ("        card.elevation = dp(8).toFloat()\n",
         "        Transparence.enregistrer(this, card.background as GradientDrawable)\n        card.elevation = dp(8).toFloat()\n",
         "carte de note"),
        ("        card.elevation = dp(10).toFloat()\n",
         "        Transparence.enregistrer(this, card.background as GradientDrawable)\n        card.elevation = dp(10).toFloat()\n",
         "carte photo"),
        ("        pan.elevation = dp(8).toFloat()\n",
         "        Transparence.enregistrer(this, pan.background as GradientDrawable)\n        pan.elevation = dp(8).toFloat()\n",
         "bande photos"),
        (MAIN_PANNEAU, MAIN_PANNEAU_NEW, "panneau (variables)"),
        (MAIN_ETIQ, MAIN_ETIQ_NEW, "panneau (curseur)"),
    ], "MainActivity.kt", erreurs)

# Agent.kt
s = lire(f_agent)
ajouter = [n for n in OUTILS if ('"%s"' % n) not in s]
if not ajouter:
    print("Agent.kt : outils deja presents.")
else:
    liste = [
        ("\n\n    private fun ressembleEchec(",
         "\n" + "".join(OUTILS[n] for n in ajouter) + "\n    private fun ressembleEchec(", "liste des outils"),
        ("        when (nom) {\n",
         "        when (nom) {\n" + "".join(CASES[n] for n in ajouter), "faire()"),
        ('        "Applis installées : "', CONSIGNE + '        "Applis installées : "', "consigne systeme"),
    ]
    sorties[f_agent] = preparer(s, liste, "Agent.kt", erreurs)

if erreurs:
    print("ATTENTION : ancres introuvables, RIEN n'a ete modifie :")
    for e in erreurs:
        print("  -", e)
    print("Envoie-moi le fichier concerne (celui de ton projet, a jour).")
    sys.exit(1)

dossier = os.path.dirname(f_main)
ecrire(os.path.join(dossier, "Transparence.kt"), TRANSPARENCE_KT.replace("__PKG__", pkg))
ecrire(os.path.join(dossier, "MusiqueChoix.kt"), CHOIX_KT.replace("__PKG__", pkg))
print("Crees : Transparence.kt, MusiqueChoix.kt")
for f, texte in sorties.items():
    shutil.copy(f, f + ".bak_choix")
    ecrire(f, texte)
    print("Modifie :", os.path.basename(f))
if f_agent in sorties:
    print("Agent.kt : outils ajoutes :", ", ".join(ajouter))

print("\nTermine. Pousse sur GitHub pour compiler.")
print("En cas d'erreur, envoie les lignes qui commencent par 'e:'.")
