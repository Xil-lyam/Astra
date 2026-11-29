#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_fenetres_anim.py
# Fenetres flottantes (musique, photos, choix de morceau) :
#  - apparition animee, fermeture animee
#  - glisse avec leger "appui", inertie et rebond sur les bords
#  - lancer tres vite vers le bas = la fenetre tombe et se ferme
#  - une fenetre reste toujours entierement visible a l'ecran
#  - ouverture en cascade (plusieurs fenetres ne se superposent plus)
#  - commande vocale : reduire / agrandir toutes les fenetres d'un coup
import os
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_NEW = BASE + "FenetresAnim.kt"
F_MUS = BASE + "MusiqueFenetres.kt"
F_PHO = BASE + "PhotosFenetre.kt"
F_CHO = BASE + "MusiqueChoix.kt"
F_AGENT = BASE + "Agent.kt"

if os.path.exists(F_NEW):
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)

textes = {}
for f in (F_MUS, F_PHO, F_CHO, F_AGENT):
    textes[f] = open(f, encoding="utf-8").read()


def erreur(msg):
    print("ERREUR : " + msg + " Rien modifié.")
    sys.exit(1)


def remplacer(f, ancien, nouveau, nom):
    n = textes[f].count(ancien)
    if n != 1:
        erreur("repère '%s' trouvé %d fois dans %s." % (nom, n, f))
    textes[f] = textes[f].replace(ancien, nouveau, 1)


NOUVEAU = '''package com.xillyam.astra

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Comportement commun des fenetres flottantes d'Astra :
 * apparition animee, glisse avec inertie, lancer vers le bas pour fermer,
 * toujours entierement visible a l'ecran, reduire / agrandir toutes les fenetres.
 */
object Fenetres {
    private class Entree(
        val ctx: Context,
        val wm: WindowManager,
        val vue: View,
        val p: WindowManager.LayoutParams,
        val sv: View?,
        val cle: String,
        val fermer: () -> Unit
    ) {
        var anim: ValueAnimator? = null
        var occupe = false
        var ferme = false
        var termine = false
    }

    private val ui = Handler(Looper.getMainLooper())
    private val ouvertes = CopyOnWriteArrayList<Entree>()

    // Vitesse (dp par seconde) au-dela de laquelle un lancer vers le bas ferme la fenetre
    private const val VITESSE_FERMETURE = 1500f

    private fun dp(e: Entree, v: Int): Int = (v * e.ctx.resources.displayMetrics.density).toInt()

    private fun ecran(e: Entree): IntArray {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = e.wm.currentWindowMetrics.bounds
            return intArrayOf(b.width(), b.height())
        }
        val dm = e.ctx.resources.displayMetrics
        return intArrayOf(dm.widthPixels, dm.heightPixels)
    }

    private fun largeur(e: Entree): Int = if (e.p.width > 0) e.p.width else e.vue.width

    private fun hauteur(e: Entree): Int {
        val h = e.vue.height
        return if (h > 0) h else e.vue.measuredHeight
    }

    // minX, maxX, minY, maxY : la fenetre entiere reste dans l'ecran
    private fun bornes(e: Entree): IntArray {
        val s = ecran(e)
        val m = dp(e, 6)
        val maxX = maxOf(m, s[0] - largeur(e) - m)
        val maxY = maxOf(m, s[1] - hauteur(e) - m)
        return intArrayOf(m, maxX, m, maxY)
    }

    private fun cadrer(e: Entree) {
        val b = bornes(e)
        e.p.x = e.p.x.coerceIn(b[0], b[1])
        e.p.y = e.p.y.coerceIn(b[2], b[3])
    }

    private fun maj(e: Entree) {
        try { e.wm.updateViewLayout(e.vue, e.p) } catch (ex: Exception) { }
    }

    private fun enlever(wm: WindowManager, vue: View) {
        try { wm.removeView(vue) } catch (ex: Exception) { }
    }

    /** A appeler juste apres wm.addView : apparition animee, glisse, cascade, garde la fenetre visible. */
    fun ajouter(
        c: Context, wm: WindowManager, vue: View, p: WindowManager.LayoutParams,
        poignee: View, sv: View?, cle: String, fermer: () -> Unit
    ) {
        val e = Entree(c.applicationContext, wm, vue, p, sv, cle, fermer)
        val n = ouvertes.size
        ouvertes.add(e)
        vue.alpha = 0f
        vue.scaleX = 0.86f
        vue.scaleY = 0.86f
        vue.post {
            p.x += n * dp(e, 22)
            p.y += n * dp(e, 34)
            cadrer(e)
            maj(e)
            vue.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(280).setInterpolator(OvershootInterpolator(1.1f)).start()
        }
        vue.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!e.occupe && !e.ferme) {
                val b = bornes(e)
                if (e.p.x < b[0] || e.p.x > b[1] || e.p.y < b[2] || e.p.y > b[3]) {
                    cadrer(e)
                    maj(e)
                }
            }
        }
        glisser(e, poignee)
    }

    /** A appeler pendant un redimensionnement a deux doigts : garde la fenetre dans l'ecran. */
    fun recadrer(vue: View) {
        val e = ouvertes.firstOrNull { it.vue === vue } ?: return
        cadrer(e)
    }

    /** Remplace wm.removeView : fermeture animee (fondu + reduction). */
    fun retirer(vue: View?, wm: WindowManager?) {
        if (vue == null || wm == null) return
        val e = ouvertes.firstOrNull { it.vue === vue }
        if (e == null || e.ferme) {
            enlever(wm, vue)
            return
        }
        e.ferme = true
        e.termine = true
        ouvertes.remove(e)
        e.anim?.cancel()
        vue.animate().cancel()
        vue.animate().alpha(0f).scaleX(0.88f).scaleY(0.88f)
            .setDuration(170).setInterpolator(AccelerateInterpolator())
            .withEndAction { enlever(wm, vue) }.start()
    }

    private fun elastique(v: Int, mn: Int, mx: Int): Int =
        if (v < mn) mn + ((v - mn) * 0.35f).toInt()
        else if (v > mx) mx + ((v - mx) * 0.35f).toInt()
        else v

    // La poignee bouge avec la fenetre : on mesure la vitesse avec les coordonnees de l'ecran
    private fun noterVitesse(vt: VelocityTracker?, ev: MotionEvent) {
        if (vt == null) return
        val ox = ev.rawX - ev.x
        val oy = ev.rawY - ev.y
        ev.offsetLocation(ox, oy)
        vt.addMovement(ev)
        ev.offsetLocation(-ox, -oy)
    }

    private fun glisser(e: Entree, poignee: View) {
        var x0 = 0
        var y0 = 0
        var tx = 0f
        var ty = 0f
        var vt: VelocityTracker? = null
        poignee.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    e.anim?.cancel()
                    e.occupe = true
                    x0 = e.p.x
                    y0 = e.p.y
                    tx = ev.rawX
                    ty = ev.rawY
                    vt?.recycle()
                    vt = VelocityTracker.obtain()
                    noterVitesse(vt, ev)
                    e.vue.animate().cancel()
                    e.vue.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.92f)
                        .setDuration(110).setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    noterVitesse(vt, ev)
                    val b = bornes(e)
                    e.p.x = elastique(x0 + (ev.rawX - tx).toInt(), b[0], b[1])
                    e.p.y = elastique(y0 + (ev.rawY - ty).toInt(), b[2], b[3])
                    maj(e)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    noterVitesse(vt, ev)
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle()
                    vt = null
                    e.vue.animate().cancel()
                    e.vue.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(200).setInterpolator(OvershootInterpolator(1.4f)).start()
                    if (ev.actionMasked == MotionEvent.ACTION_UP) relacher(e, vx, vy) else relacher(e, 0f, 0f)
                }
            }
            true
        }
    }

    private fun relacher(e: Entree, vx: Float, vy: Float) {
        val d = e.ctx.resources.displayMetrics.density
        if (vy > VITESSE_FERMETURE * d && vy > abs(vx) * 1.4f) {
            tomber(e, vx)
            return
        }
        val b = bornes(e)
        val dehors = e.p.x < b[0] || e.p.x > b[1] || e.p.y < b[2] || e.p.y > b[3]
        val cx = (e.p.x + vx * 0.16f).toInt().coerceIn(b[0], b[1])
        val cy = (e.p.y + vy * 0.16f).toInt().coerceIn(b[2], b[3])
        val dist = abs(cx - e.p.x) + abs(cy - e.p.y)
        val duree = (240 + dist / 4).coerceIn(240, 480).toLong()
        val interp: Interpolator = if (dehors) OvershootInterpolator(0.9f) else DecelerateInterpolator(1.6f)
        animerVers(e, cx, cy, duree, interp)
    }

    private fun animerVers(e: Entree, x1: Int, y1: Int, duree: Long, interp: Interpolator) {
        val xd = e.p.x
        val yd = e.p.y
        e.anim?.cancel()
        e.occupe = true
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = duree
        a.interpolator = interp
        a.addUpdateListener {
            val t = it.animatedValue as Float
            e.p.x = xd + ((x1 - xd) * t).toInt()
            e.p.y = yd + ((y1 - yd) * t).toInt()
            maj(e)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(an: Animator) {
                e.occupe = false
            }
        })
        e.anim = a
        a.start()
    }

    // Lancer tres vite vers le bas : la fenetre tombe, s'efface et se ferme
    private fun tomber(e: Entree, vx: Float) {
        e.ferme = true
        e.anim?.cancel()
        e.occupe = true
        e.p.flags = e.p.flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val s = ecran(e)
        val xd = e.p.x
        val yd = e.p.y
        val xf = xd + (vx * 0.12f).toInt()
        val yf = s[1] + dp(e, 40)
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 300
        a.interpolator = AccelerateInterpolator(1.4f)
        a.addUpdateListener {
            val t = it.animatedValue as Float
            e.p.x = xd + ((xf - xd) * t).toInt()
            e.p.y = yd + ((yf - yd) * t).toInt()
            e.vue.alpha = 1f - 0.85f * t
            maj(e)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(an: Animator) {
                terminer(e)
            }
        })
        e.anim = a
        a.start()
    }

    private fun terminer(e: Entree) {
        if (e.termine) return
        e.termine = true
        ouvertes.remove(e)
        try { e.fermer() } catch (ex: Exception) { Journal.ajouter("[fenetre] " + ex.javaClass.simpleName) }
        enlever(e.wm, e.vue)
    }

    /** Reduit ou agrandit toutes les fenetres ouvertes d'un coup (commande vocale). */
    fun taille(c: Context, action: String, pourcent: Int): String {
        val a = action.lowercase()
        val agrandir = a.startsWith("agr") || a.startsWith("zoom") || a.startsWith("gross") || a.startsWith("plus")
        val p = pourcent.coerceIn(5, 60)
        val f = if (agrandir) 1f + p / 100f else 1f - p / 100f
        val liste = ouvertes.toList().filter { !it.ferme }
        if (liste.isEmpty()) return "Aucune fenêtre n'est ouverte."
        ui.post { for (e in liste) redimensionner(e, f) }
        return if (agrandir) "J'ai agrandi les fenêtres de $p pour cent." else "J'ai réduit les fenêtres de $p pour cent."
    }

    private fun redimensionner(e: Entree, f: Float) {
        val s = ecran(e)
        val w0 = e.p.width
        val w1 = (w0 * f).toInt().coerceIn(dp(e, 180), s[0])
        val sv = e.sv
        val h0 = sv?.layoutParams?.height ?: 0
        val h1 = if (sv != null && h0 > 0) (h0 * f).toInt().coerceIn(dp(e, 60), (s[1] * 0.8f).toInt()) else h0
        e.anim?.cancel()
        e.occupe = true
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 340
        a.interpolator = DecelerateInterpolator(1.5f)
        a.addUpdateListener {
            val t = it.animatedValue as Float
            e.p.width = w0 + ((w1 - w0) * t).toInt()
            if (sv != null && h0 > 0) {
                sv.layoutParams.height = h0 + ((h1 - h0) * t).toInt()
                sv.requestLayout()
            }
            cadrer(e)
            maj(e)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(an: Animator) {
                e.occupe = false
                cadrer(e)
                maj(e)
                try {
                    val ed = e.ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).edit()
                    ed.putInt(e.cle + "_w", e.p.width)
                    if (sv != null && h0 > 0) ed.putInt(e.cle + "_h", sv.layoutParams.height)
                    ed.apply()
                } catch (ex: Exception) { Journal.ajouter("[fenetre] taille " + ex.javaClass.simpleName) }
            }
        })
        e.anim = a
        a.start()
    }
}
'''

# ---- Ancien code de deplacement, identique dans les 3 fenetres : on le supprime ----
ANCIEN_GLISSE = r'''        var x0 = 0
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
'''
RETIRER_ANCIEN = "try { racine?.let { wm?.removeView(it) } } catch (e: Exception) { }"
RETIRER_NOUVEAU = "Fenetres.retirer(racine, wm)"

for f, cle, fermer in (
    (F_MUS, "mf", "{ masquer() }"),
    (F_PHO, "pf", "{ masquer() }"),
    (F_CHO, "mc", "{ Musique.annulerChoix() }"),
):
    remplacer(f, ANCIEN_GLISSE, "", "ancien déplacement")
    remplacer(f, RETIRER_ANCIEN, RETIRER_NOUVEAU, "removeView")
    remplacer(f, "        w.addView(r, p)\n",
              "        w.addView(r, p)\n        Fenetres.ajouter(c, w, r, p, t, sv, \"" + cle + "\") " + fermer + "\n",
              "addView")
    remplacer(f, "            sv.requestLayout()\n",
              "            sv.requestLayout()\n            Fenetres.recadrer(r)\n", "pincement")

# ---- Agent.kt : commande vocale pour reduire / agrandir toutes les fenetres ----
remplacer(F_AGENT,
'''            JSONObject().put("pourcent", p("integer", "Opacité de 20 (très transparent) à 100 (opaque)")), listOf("pourcent")))
''',
'''            JSONObject().put("pourcent", p("integer", "Opacité de 20 (très transparent) à 100 (opaque)")), listOf("pourcent")))
        .put(outil("fenetres_taille", "Réduit ou agrandit en même temps toutes les fenêtres flottantes ouvertes d'Astra (musique, photos, choix de morceau). Pour « rétrécis les fenêtres », « réduis les fenêtres », « agrandis les fenêtres », « zoome les fenêtres ».",
            JSONObject().put("action", p("string", "reduire ou agrandir")).put("pourcent", p("integer", "De combien en pourcentage, 20 si non précisé")), listOf("action")))
''', "outil taille")
remplacer(F_AGENT,
'''            "transparence_fenetres" -> return Transparence.regler(ctx, a.optInt("pourcent", 70) / 100f)
''',
'''            "transparence_fenetres" -> return Transparence.regler(ctx, a.optInt("pourcent", 70) / 100f)
            "fenetres_taille" -> return Fenetres.taille(ctx, a.optString("action", "reduire"), a.optInt("pourcent", 20))
''', "faire taille")

for f in textes:
    shutil.copy(f, f + ".bak_fenetres")
    open(f, "w", encoding="utf-8").write(textes[f])
open(F_NEW, "w", encoding="utf-8").write(NOUVEAU)

print("Patch appliqué (sauvegardes en .bak_fenetres).")
print("Ensuite : git add -A && git commit -m 'fenetres animees' && git push")
