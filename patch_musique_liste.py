#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_musique_liste.py
# Ajoute : "enlève les doublons de la liste" (outil musique_doublons)
# Améliore : "enlève cette musique" quand rien ne joue, et rafraîchissement de la fenêtre.
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_MUS = BASE + "Musique.kt"
F_AGE = BASE + "Agent.kt"
F_FEN = BASE + "MusiqueFenetres.kt"

textes = {}
for f in (F_MUS, F_AGE, F_FEN):
    textes[f] = open(f, encoding="utf-8").read()

if "fun retirerDoublons()" in textes[F_MUS]:
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def remplacer(f, ancien, nouveau, nom):
    t = textes[f]
    n = t.count(ancien)
    if n != 1:
        print("ERREUR : repère '%s' trouvé %d fois dans %s. Rien modifié." % (nom, n, f))
        sys.exit(1)
    textes[f] = t.replace(ancien, nouveau, 1)


# ---------- Musique.kt ----------
remplacer(F_MUS,
'''            if (i < 0 || i >= liste.size) return "Je ne trouve pas " + titre + " dans la liste."
''',
'''            if (titre.isEmpty() && num !in 1..liste.size && courant < 0) return "Aucun titre en cours : dis-moi le numéro ou le nom du titre à retirer."
            if (i < 0 || i >= liste.size) return "Je ne trouve pas " + (if (titre.isEmpty()) "ce titre" else titre) + " dans la liste."
''', "message retirerJson")

remplacer(F_MUS,
'''    fun controleJson(ctx: Context, a: JSONObject): String {
''',
'''    // Garde un seul exemplaire de chaque titre (meme titre + meme artiste). Le titre en cours est toujours garde.
    @Synchronized
    fun retirerDoublons(): String {
        if (liste.size < 2) return "Il n'y a pas de doublons dans la liste."
        val l = liste.toList()
        val garde = HashMap<String, Int>()
        for (i in l.indices) {
            val p = l[i]
            val k = (if (p.titreNet.isEmpty()) p.id.toString() else p.titreNet) + "|" + AstraAccess.norm(p.artiste)
            val deja = garde[k]
            if (deja == null || i == courant) garde[k] = i
        }
        val aGarder = garde.values.toHashSet()
        val retires = ArrayList<String>()
        var nouveauCourant = -1
        var pos = 0
        for (i in l.indices) {
            if (i in aGarder) {
                if (i == courant) nouveauCourant = pos
                pos++
            } else {
                retires.add(l[i].nom())
            }
        }
        if (retires.isEmpty()) return "Il n'y a pas de doublons dans la liste."
        for (i in l.indices.reversed()) {
            if (i !in aGarder) liste.removeAt(i)
        }
        courant = if (courant >= 0) nouveauCourant else -1
        version++
        val n = retires.size
        val noms = retires.distinct()
        return "J'ai retiré " + n + (if (n > 1) " doublons" else " doublon") + " : " +
            noms.take(3).joinToString(", ") + (if (noms.size > 3) "..." else "") +
            ". Il reste " + liste.size + (if (liste.size > 1) " titres." else " titre.")
    }

    fun controleJson(ctx: Context, a: JSONObject): String {
''', "controleJson")

remplacer(F_MUS,
'''        if (act.startsWith("pause")) return mettrePause()
''',
'''        if (act.startsWith("doubl")) return retirerDoublons()
        if (act.startsWith("pause")) return mettrePause()
''', "action doublons")

# ---------- Agent.kt ----------
remplacer(F_AGE,
'''Pour retirer un titre de la liste d'attente de la musique, appelle musique_retirer (numero ou titre ; sans précision, le titre en cours). ''',
'''Pour retirer un titre de la liste d'attente de la musique, appelle musique_retirer (numero ou titre ; sans précision, le titre en cours). Pour enlever les titres en double de la liste (« enlève les doublons »), appelle musique_doublons. ''',
"consigne musique_retirer")

remplacer(F_AGE,
'''        .put(outil("musique_choisir",''',
'''        .put(outil("musique_doublons", "Retire de la liste d'attente de la musique les titres en double (même titre et même artiste) et garde un seul exemplaire de chacun.",
            JSONObject().put("confirmer", p("boolean", "Toujours true")),
            emptyList()))
        .put(outil("musique_choisir",''',
"definition outil")

remplacer(F_AGE,
'''            "musique_retirer" -> return Musique.retirerJson(ctx, a)
''',
'''            "musique_retirer" -> return Musique.retirerJson(ctx, a)
            "musique_doublons" -> return Musique.retirerDoublons()
''', "dispatch")

# ---------- MusiqueFenetres.kt ----------
remplacer(F_FEN,
'''    private var indexAffiche = -2
''',
'''    private var indexAffiche = -2
    private var versionAffichee = -1
''', "variable version")

remplacer(F_FEN,
'''        if (noms.size != tailleListe || cur != indexAffiche) {
            tailleListe = noms.size
            indexAffiche = cur
''',
'''        if (noms.size != tailleListe || cur != indexAffiche || Musique.version != versionAffichee) {
            tailleListe = noms.size
            indexAffiche = cur
            versionAffichee = Musique.version
''', "condition rafraichissement")

# ---------- tout est bon : sauvegardes puis ecriture ----------
for f in (F_MUS, F_AGE, F_FEN):
    shutil.copy(f, f + ".bak_liste")
    open(f, "w", encoding="utf-8").write(textes[f])

print("Patch appliqué (sauvegardes en .bak_liste).")
print("Ensuite : git add -A && git commit -m 'musique doublons' && git push")
