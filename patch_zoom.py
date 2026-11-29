#!/usr/bin/env python3
# patch_zoom.py - Astra : regler largeur et hauteur des fenetres en pincant (zoom / dezoom)
#  - fenetre flottante Musique (taille memorisee)
#  - cartes de notes et cartes photo dans l'app
# Usage (depuis la racine du projet) : python patch_zoom.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."

ZOOMBOX = '''// ASTRA-ZOOM
package __PKG__

import android.content.Context
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Conteneur qui detecte le pincement a deux doigts.
 * Pincer en travers regle la largeur, de haut en bas regle la hauteur,
 * en diagonale regle les deux.
 */
class ZoomBox(c: Context) : LinearLayout(c) {
    var onPinchStart: () -> Unit = {}
    var onPinch: (Float, Float) -> Unit = { _, _ -> }
    var onPinchEnd: () -> Unit = {}

    private var actif = false
    private var sx0 = 1f
    private var sy0 = 1f
    private val plancher = 48f * c.resources.displayMetrics.density

    private fun spanX(e: MotionEvent): Float = maxOf(abs(e.getX(0) - e.getX(1)), plancher)
    private fun spanY(e: MotionEvent): Float = maxOf(abs(e.getY(0) - e.getY(1)), plancher)

    private fun fin() {
        if (actif) {
            actif = false
            onPinchEnd()
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount >= 2) return true
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount >= 2) {
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fin()
                else -> {
                    if (!actif) {
                        actif = true
                        sx0 = spanX(e)
                        sy0 = spanY(e)
                        onPinchStart()
                    } else {
                        onPinch(spanX(e) / sx0, spanY(e) / sy0)
                    }
                }
            }
            return true
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) fin()
        return actif || super.onTouchEvent(e)
    }
}
'''

CABLAGE_MUSIQUE = '''        var zw0 = 0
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
'''

CABLAGE_CARTE = '''        var zcw = 0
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
'''

CABLAGE_PHOTO = '''        var ziw = 0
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
'''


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


def appliquer(chemin, liste):
    src = lire(chemin)
    shutil.copy(chemin, chemin + ".bak_zoom")
    manque = []
    for ancre, nouveau, nom in liste:
        if src.count(ancre) != 1:
            manque.append(nom)
            continue
        src = src.replace(ancre, nouveau, 1)
    if manque:
        print("ATTENTION %s : ancres introuvables : %s" % (os.path.basename(chemin), ", ".join(manque)))
        print("   Fichier NON modifie (restaure depuis .bak_zoom si besoin).")
        return False
    ecrire(chemin, src)
    return True


mus = trouver("MusiqueFenetres.kt")
main = trouver("MainActivity.kt")
if not mus or not main:
    sys.exit("ERREUR : MusiqueFenetres.kt ou MainActivity.kt introuvable. Lance depuis la racine du projet.")

pkg = re.search(r"^package\s+([\w.]+)", lire(main), re.M).group(1)

for d, dirs, files in os.walk(RACINE):
    dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
    for f in files:
        if f.endswith(".kt") and f != "ZoomBox.kt":
            if re.search(r"\bclass\s+ZoomBox\b", lire(os.path.join(d, f))):
                sys.exit("ERREUR : 'class ZoomBox' existe deja dans %s." % f)

ecrire(os.path.join(os.path.dirname(main), "ZoomBox.kt"), ZOOMBOX.replace("__PKG__", pkg))
print("Cree : ZoomBox.kt")

# --- fenetre musique ---
sm = lire(mus)
if "ZoomBox(c)" in sm:
    print("MusiqueFenetres : deja patche.")
else:
    ok = appliquer(mus, [
        ("        val dm = c.resources.displayMetrics\n",
         "        val dm = c.resources.displayMetrics\n        val prefs = c.getSharedPreferences(\"astra\", Context.MODE_PRIVATE)\n",
         "dm"),
        ("        val r = LinearLayout(c).apply {\n",
         "        val r = ZoomBox(c).apply {\n", "racine"),
        ("LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 190))",
         "LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt(\"mf_h\", dp(c, 190)))",
         "hauteur liste"),
        ("            (dm.widthPixels * 0.82f).toInt(),\n",
         "            prefs.getInt(\"mf_w\", (dm.widthPixels * 0.82f).toInt()),\n", "largeur"),
        ("        w.addView(r, p)\n", CABLAGE_MUSIQUE + "        w.addView(r, p)\n", "cablage"),
    ])
    if ok:
        print("MusiqueFenetres : zoom ajoute (taille memorisee).")

# --- cartes dans l'app ---
sa = lire(main)
if "ZoomBox(this)" in sa:
    print("MainActivity : deja patche.")
else:
    ok = appliquer(main, [
        ("    private fun creerCarte(c: Cartes.Carte, rang: Int): LinearLayout {\n        val card = LinearLayout(this)\n",
         "    private fun creerCarte(c: Cartes.Carte, rang: Int): LinearLayout {\n        val card = ZoomBox(this)\n",
         "creerCarte"),
        ("        card.tag = -1\n", "        card.tag = -1\n" + CABLAGE_CARTE, "cablage carte"),
        ("    private fun cartePhoto(id: Long): LinearLayout {\n        val card = LinearLayout(this)\n",
         "    private fun cartePhoto(id: Long): LinearLayout {\n        val card = ZoomBox(this)\n",
         "cartePhoto"),
        ("        card.addView(img, lp)\n", "        card.addView(img, lp)\n" + CABLAGE_PHOTO, "cablage photo"),
    ])
    if ok:
        print("MainActivity : zoom ajoute aux cartes de notes et aux cartes photo.")

print("\nTermine. Pousse sur GitHub pour compiler.")
print("En cas d'erreur, envoie les lignes qui commencent par 'e:'.")
