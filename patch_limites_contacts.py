#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_limites_contacts.py
# 1) « ouvre <appli> » ne passe plus par l'IA (marche meme quand les modeles gratuits sont a leur limite)
# 2) Si tous les modeles sont a leur limite mais qu'un se libere dans moins de 20 s, Astra attend et reessaie
# 3) Messenger / WhatsApp : Astra n'exige plus que la personne soit dans les contacts du telephone
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_AGENT = BASE + "Agent.kt"
F_CERV = BASE + "Cerveau.kt"

textes = {}
for f in (F_AGENT, F_CERV):
    textes[f] = open(f, encoding="utf-8").read()

if "private fun essayer(" in textes[F_CERV]:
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


# ---------- 1) Agent.kt : ordre simple « ouvre <appli> » sans IA ----------
remplacer(F_AGENT,
r'''        LireMessages.lu = false
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system")''',
r'''        // Ordre simple « ouvre <appli> » : pas besoin de l'IA (marche meme si les modeles gratuits sont a leur limite).
        val simple = Regex("^(?:\\p{L}+[,.]?\\s+)?(?:ouvre|ouvrir|lance|lancer)\\s+(?:l'appli(?:cation)?\\s+|l'|le |la )?(\\p{L}{3,20}(?: \\p{L}{3,20})?)\\s*[.!]?$", RegexOption.IGNORE_CASE).find(texte.trim())
        if (simple != null) {
            val nomAppli = simple.groupValues[1]
            if (!Regex("^(message|messages|discussion|conversation|photo|photos|musique)").containsMatchIn(nomAppli.lowercase())) {
                val rep0 = try { AppLauncher.ouvrir(ctx, nomAppli) } catch (e: Exception) { "" }
                if (rep0.startsWith("J'ouvre")) {
                    Journal.ajouter("[ouvrir_appli] " + rep0)
                    return rep0
                }
            }
        }
        LireMessages.lu = false
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system")''',
"ouverture simple")

# ---------- 2) Agent.kt : contacts Messenger / WhatsApp hors telephone ----------
remplacer(F_AGENT,
'''        "Si la personne corrige ta dernière action (« non », « pas ça », « je voulais dire », « pas lui »)''',
'''        "Pour Messenger et WhatsApp, la personne n'est pas forcément dans les contacts du téléphone : si un nom est donné, appelle quand même l'outil avec ce nom tel qu'il a été dit (le plus proche des noms exacts connus s'il y en a un qui ressemble), sans dire qu'il n'est pas dans le téléphone et sans demander le nom exact. Seuls les SMS et les appels exigent un contact du téléphone. " +
        "Si la personne corrige ta dernière action (« non », « pas ça », « je voulais dire », « pas lui »)''',
"regle contacts messenger")

# ---------- 3) Cerveau.kt : attendre brievement puis reessayer ----------
remplacer(F_CERV,
'''    fun appeler(ctx: Context, corps: JSONObject, connexion: Int, lecture: Int, texte: Boolean = false): Resultat {
''',
'''    fun appeler(ctx: Context, corps: JSONObject, connexion: Int, lecture: Int, texte: Boolean = false): Resultat {
        val r = essayer(ctx, corps, connexion, lecture, texte)
        if (r.code != 429) return r
        // Tout est a sa limite : si un modele se libere dans moins de 20 s, on attend puis on reessaie une fois.
        val now = System.currentTimeMillis()
        val prochain = pause.values.filter { it > now }.minOrNull() ?: return r
        val attente = prochain - now
        if (attente > 20000L) return r
        Journal.ajouter("Cerveau : j'attends " + (attente / 1000 + 1) + " s")
        try { Thread.sleep(attente + 300L) } catch (e: InterruptedException) { return r }
        return essayer(ctx, corps, connexion, lecture, texte)
    }

    private fun essayer(ctx: Context, corps: JSONObject, connexion: Int, lecture: Int, texte: Boolean): Resultat {
''',
"appeler")

for f in textes:
    shutil.copy(f, f + ".bak_limites")
    open(f, "w", encoding="utf-8").write(textes[f])

print("Patch appliqué (sauvegardes en .bak_limites).")
print("Ensuite : git add -A && git commit -m 'limites et contacts' && git push")
