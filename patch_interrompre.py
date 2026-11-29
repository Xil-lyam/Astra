#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_interrompre.py
# Interrompre Astra quand elle parle :
#  - par la voix : « stop », « arrête », « tais-toi », « silence », « chut », « ça suffit »
#    (plus besoin de dire « Astra » devant ; reaction plus rapide)
#  - en touchant le texte « ASTRA PARLE... » a l'ecran
#  - le seuil de detection s'adapte au volume de la voix d'Astra (moins de faux declenchements)
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_SERV = BASE + "AstraService.kt"
F_MAIN = BASE + "MainActivity.kt"

textes = {}
for f in (F_SERV, F_MAIN):
    textes[f] = open(f, encoding="utf-8").read()

if "fun couper()" in textes[F_SERV]:
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def erreur(msg):
    print("ERREUR : " + msg + " Rien modifié.")
    sys.exit(1)


def remplacer(f, ancien, nouveau, nom):
    n = textes[f].count(ancien)
    if n != 1:
        erreur("repère '%s' trouvé %d fois dans %s." % (nom, n, f))
    textes[f] = textes[f].replace(ancien, nouveau, 1)


# ---------- AstraService.kt ----------
remplacer(F_SERV,
'''        @Volatile var ordreAgent = ""
''',
'''        @Volatile var ordreAgent = ""
        @Volatile var coupeur: (() -> Unit)? = null
        fun couper() { coupeur?.invoke() }
''', "companion")

remplacer(F_SERV,
'''        ttsPret = true
        voix = { t ->''',
'''        ttsPret = true
        coupeur = {
            if (parle) {
                tts?.stop()
                finirParole()
                dernier = System.currentTimeMillis()
                Journal.ajouter("(parole interrompue)")
            }
        }
        voix = { t ->''', "onInit")

remplacer(F_SERV,
'''        voix = null
        actif = false''',
'''        voix = null
        coupeur = null
        actif = false''', "onDestroy")

remplacer(F_SERV,
'''        var prec2: ByteArray? = null
''',
'''        var prec2: ByteArray? = null
        var echo = 0.0
        var debutVu = 0L
''', "variables")

remplacer(F_SERV,
'''                    if (r2 > 2200.0 && maintenant - debutParle > 1200) {''',
'''                    // Seuil adaptatif : on mesure d'abord le volume de la voix d'Astra (1,5 s), puis on
                    // detecte une voix nettement plus forte (la tienne, pres du micro).
                    if (debutParle != debutVu) { debutVu = debutParle; echo = 0.0 }
                    val chaud = maintenant - debutParle < 1500
                    val seuilCoupe = if (chaud) 1.0e9 else maxOf(1800.0, echo * 2.2)
                    if (chaud) {
                        echo = if (echo == 0.0) r2 else echo * 0.75 + r2 * 0.25
                    } else if (r2 <= seuilCoupe) {
                        echo = echo * 0.98 + r2 * 0.02
                    }
                    if (r2 > seuilCoupe) {''', "seuil")

remplacer(F_SERV,
'''if (coupe.size() > 0 && (coupeSilence >= 5 || coupe.size() > 100000)) {''',
'''if (coupe.size() > 0 && (coupeSilence >= 3 || coupe.size() > 100000)) {''', "silence")

remplacer(F_SERV,
'''if (d.size > 12000 && maintenant - dernierCoupe > 3000) {''',
'''if (d.size > 12000 && maintenant - dernierCoupe > 1500) {''', "delai")

remplacer(F_SERV,
'''if (APPEL.containsMatchIn(t) && Regex("arr[eê]te|tais-toi|tais toi|silence|chut|stop").containsMatchIn(t)) {''',
'''val nbMots = t.trim().split(Regex("\\\\s+")).count { it.isNotEmpty() }
                                if (Regex("arr[eê]te|tais-toi|tais toi|silence|chut|stop|ça suffit|ca suffit").containsMatchIn(t) && (APPEL.containsMatchIn(t) || nbMots <= 5)) {''',
"mots d'arret")

# ---------- MainActivity.kt : toucher le texte d'etat pour couper ----------
remplacer(F_MAIN,
'''            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
''',
'''            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { AstraService.couper() }
''', "texte d'etat")

remplacer(F_MAIN,
'''else if (Etat.parle) "ASTRA PARLE..."''',
'''else if (Etat.parle) "ASTRA PARLE... (touche pour couper)"''', "libelle")

for f in textes:
    shutil.copy(f, f + ".bak_interrompre")
    open(f, "w", encoding="utf-8").write(textes[f])

print("Patch appliqué (sauvegardes en .bak_interrompre).")
print("Ensuite : git add -A && git commit -m 'interrompre astra' && git push")
