#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_parametres.py
import shutil
import sys

P = "app/src/main/java/com/xillyam/astra/MainActivity.kt"
s = open(P, encoding="utf-8").read()

if "val contenu = LinearLayout(this).apply {" in s:
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)

shutil.copy(P, P + ".bak_params")
print("Sauvegarde :", P + ".bak_params")

# ---------- 1) Panneau dans un ScrollView ----------
debut = "        panneau = LinearLayout(this).apply {\n"
fin = "            addView(noms, LinearLayout.LayoutParams(-1, dp(110)))\n        }\n"

i = s.find(debut)
j = s.find(fin, i) if i >= 0 else -1
if i < 0 or j < 0:
    print("ERREUR : bloc 'panneau = LinearLayout' introuvable. Rien modifié.")
    sys.exit(1)
j_end = j + len(fin)

bloc = s[i:j_end]
bloc = bloc.replace(debut, "        val contenu = LinearLayout(this).apply {\n", 1)
bloc = bloc.replace("            elevation = dp(18).toFloat()\n", "")
bloc = bloc.replace("            translationX = -dp(300).toFloat()\n", "")
bloc = bloc.replace("            isClickable = true\n", "")
bloc = bloc.replace(
    "setPadding(dp(20), dp(60), dp(20), dp(20))",
    "setPadding(dp(20), dp(60), dp(20), dp(320))",
)

ajout = """        panneau = LinearLayout(this).apply {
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
"""

s = s[:i] + bloc + ajout + s[j_end:]

# ---------- 2) Champ PIN : focus + clavier ----------
vieux = "            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD\n"
if s.count(vieux) != 1:
    print("ERREUR : ligne inputType du champ PIN introuvable ou ambiguë. Rien modifié.")
    shutil.copy(P + ".bak_params", P)
    sys.exit(1)

nouveau = vieux + """            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                requestFocus()
                val imm = this@MainActivity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(this, 0)
            }
"""
s = s.replace(vieux, nouveau, 1)

open(P, "w", encoding="utf-8").write(s)
print("Patch appliqué. Lance maintenant : git add -A && git commit -m 'parametres defilables' && git push")
