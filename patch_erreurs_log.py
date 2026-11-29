#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_erreurs_log.py
# Ajoute Journal.erreur(...) : les erreurs qui etaient avalees en silence
# apparaissent maintenant dans le journal d'Astra (et dans logcat), sans spam.
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_JOURNAL = BASE + "Journal.kt"

textes = {}


def lire(f):
    if f not in textes:
        textes[f] = open(f, encoding="utf-8").read()
    return textes[f]


if "fun erreur(" in lire(F_JOURNAL):
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def erreur(msg):
    print("ERREUR : " + msg + " Rien modifié.")
    sys.exit(1)


# 1) Journal.kt : la fonction erreur() (anti-spam : meme erreur ignoree pendant 10 s)
ancre = r'''    fun texte(): String = lignes.joinToString("\n")'''
if lire(F_JOURNAL).count(ancre) != 1:
    erreur("repère introuvable dans Journal.kt.")
nouveau = '''    private var derniere = ""
    private var tDerniere = 0L

    fun erreur(quoi: String, e: Throwable) {
        val msg = "[erreur " + quoi + "] " + e.javaClass.simpleName +
            (e.message?.let { ": " + it.take(60) } ?: "")
        try { android.util.Log.e("Astra", msg, e) } catch (x: Throwable) { }
        val now = System.currentTimeMillis()
        if (msg == derniere && now - tDerniere < 10000) return
        derniere = msg
        tDerniere = now
        ajouter(msg)
    }

''' + ancre
textes[F_JOURNAL] = lire(F_JOURNAL).replace(ancre, nouveau, 1)

VIDE = "catch (e: Exception) { }"


def journaliser(f, repere, nom):
    t = lire(f)
    if t.count(repere) != 1:
        erreur("repère '%s' trouvé %d fois dans %s." % (repere, t.count(repere), f))
    i = t.index(repere)
    j = t.find(VIDE, i)
    if j < 0 or j - i > 600:
        erreur("catch vide introuvable après '%s' dans %s." % (repere, f))
    textes[f] = t[:j] + 'catch (e: Exception) { Journal.erreur("' + nom + '", e) }' + t[j + len(VIDE):]


# 2) Les endroits ou une erreur etait avalee et qui comptent vraiment
journaliser(BASE + "AstraAccess.kt", "n.performAction(AccessibilityNodeInfo.ACTION_PASTE)", "coller texte")
journaliser(BASE + "AstraAccess.kt", "Cartes.poser(titre,", "cartes")
journaliser(BASE + "ClaudeAppli.kt", "if (s.isNotEmpty()) rep = s", "retour claude")
journaliser(BASE + "Cerveau.kt", "liste = (connus + autres).take(8)", "modèles openrouter")
journaliser(BASE + "SystemeAstra.kt", "wm.isWifiEnabled = allumer", "wifi")

# 3) Lecture des notifications (une seule ligne)
f = BASE + "AstraNotif.kt"
ancien = "try { LireMessages.noter(sbn) } catch (e: Exception) { }"
if lire(f).count(ancien) != 1:
    erreur("repère notifications introuvable dans AstraNotif.kt.")
textes[f] = lire(f).replace(
    ancien,
    'try { LireMessages.noter(sbn) } catch (e: Exception) { Journal.erreur("notification", e) }', 1)

for f, t in textes.items():
    shutil.copy(f, f + ".bak_erreurs")
    open(f, "w", encoding="utf-8").write(t)

print("Patch appliqué (sauvegardes en .bak_erreurs).")
print("Ensuite : git add -A && git commit -m 'journal erreurs' && git push")
