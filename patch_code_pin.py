#!/usr/bin/env python3
# patch_code_pin.py - Astra :
#  1. champ "Code PIN de l'ecran" dans les parametres (tape au clavier, chiffre via CodeStore)
#  2. quand tu dis ton code a voix haute ("le mot de passe de l'ecran c'est ..."), Astra ne l'envoie
#     plus a l'IA et te dit de le taper dans les parametres
#  3. repare le mode traduction : le branchement dans Agent.executer manquait
# Usage (depuis la racine du projet) : python patch_code_pin.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."

AGENT_INTERPRETE_OLD = "    fun executer(ctx: Context, cle: String, texte: String): String {\n        val dmRoot = "
AGENT_INTERPRETE_NEW = ("    fun executer(ctx: Context, cle: String, texte: String): String {\n"
                        "        Interprete.traiter(cle, texte)?.let { return it }\n"
                        "        val dmRoot = ")

AGENT_PIN_OLD = "            return repRoot\n        }\n"
AGENT_PIN_NEW = AGENT_PIN_OLD + '''        // Code d'ecran dit a voix haute : on ne l'envoie jamais a l'IA.
        if (Regex("(mot de passe|code|pin)", RegexOption.IGNORE_CASE).containsMatchIn(texte) &&
            Regex("(écran|ecran|téléphone|telephone|déverrouill|deverrouill)", RegexOption.IGNORE_CASE).containsMatchIn(texte) &&
            Regex("(c'est|c est|retiens|retenir|enregistre|mémorise|memorise|souviens|note)", RegexOption.IGNORE_CASE).containsMatchIn(texte)) {
            return "Pour ta sécurité, je ne retiens pas ton code à la voix. Tape-le dans les paramètres, au champ code PIN de l'écran."
        }
'''

MAIN_VARS_ANCRE = "        panneau = LinearLayout(this).apply {\n"
MAIN_VARS_NEW = '''        val etiqPin = TextView(this).apply {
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
''' + MAIN_VARS_ANCRE
MAIN_VUES_ANCRE = "            addView(etiqNoms)\n"
MAIN_VUES_NEW = ('            addView(etiqPin)\n'
                 '            addView(champPin)\n'
                 '            addView(btnPin, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })\n'
                 '            addView(btnPinEff, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })\n'
                 + MAIN_VUES_ANCRE)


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


agent = trouver("Agent.kt")
main = trouver("MainActivity.kt")
if not agent or not main:
    sys.exit("ERREUR : Agent.kt ou MainActivity.kt introuvable. Lance depuis la racine du projet.")
if not trouver("CodeStore.kt"):
    sys.exit("ERREUR : CodeStore.kt introuvable.")

erreurs = []
sorties = {}


def preparer(src, liste, fichier):
    for ancre, nouveau, nom in liste:
        if src.count(ancre) != 1:
            erreurs.append("%s : %s" % (fichier, nom))
        else:
            src = src.replace(ancre, nouveau, 1)
    return src


# Agent.kt
s = lire(agent)
todo = []
if "Interprete.traiter(" not in s:
    todo.append((AGENT_INTERPRETE_OLD, AGENT_INTERPRETE_NEW, "branchement traduction"))
else:
    print("Agent.kt : branchement traduction deja present.")
if "Code d'ecran dit a voix haute" not in s:
    todo.append((AGENT_PIN_OLD, AGENT_PIN_NEW, "filtre code a voix haute"))
else:
    print("Agent.kt : filtre du code deja present.")
if todo:
    sorties[agent] = preparer(s, todo, "Agent.kt")

# MainActivity.kt
s = lire(main)
if "champPin" in s:
    print("MainActivity.kt : champ code PIN deja present.")
else:
    sorties[main] = preparer(s, [
        (MAIN_VARS_ANCRE, MAIN_VARS_NEW, "panneau (variables)"),
        (MAIN_VUES_ANCRE, MAIN_VUES_NEW, "panneau (vues)"),
    ], "MainActivity.kt")

if erreurs:
    print("ATTENTION : ancres introuvables, RIEN n'a ete modifie :")
    for e in erreurs:
        print("  -", e)
    print("Envoie-moi le fichier concerne (celui de ton projet, a jour).")
    sys.exit(1)

for f, t in sorties.items():
    shutil.copy(f, f + ".bak_pin")
    ecrire(f, t)
    print("Modifie :", os.path.basename(f))

print("\nTermine. Pousse sur GitHub pour compiler.")
print("En cas d'erreur, envoie les lignes qui commencent par 'e:'.")
