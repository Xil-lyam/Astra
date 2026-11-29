#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_whatsapp.py
# Rend l'envoi de messages WhatsApp plus fiable (AstraAccess.kt et WhatsApp.kt).
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_ACC = BASE + "AstraAccess.kt"
F_WA = BASE + "WhatsApp.kt"

textes = {}
for f in (F_ACC, F_WA):
    textes[f] = open(f, encoding="utf-8").read()

if "fun correspondComplet(" in textes[F_ACC]:
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def remplacer(f, ancien, nouveau, nom):
    n = textes[f].count(ancien)
    if n != 1:
        print("ERREUR : repère '%s' trouvé %d fois dans %s. Rien modifié." % (nom, n, f))
        sys.exit(1)
    textes[f] = textes[f].replace(ancien, nouveau, 1)


# 1) WhatsApp.kt : utiliser la liste "NOMS EXACTS" comme pour Messenger
remplacer(F_WA,
'''lancer(ctx) { it.envoyerWhatsApp(contact, message) }''',
'''lancer(ctx) { it.envoyerWhatsApp(Noms.exact(ctx, contact), message) }''',
"noms exacts")

# 2) AstraAccess.kt : fonction de correspondance complete
remplacer(F_ACC,
'''    fun envoyerWhatsApp(contact: String, message: String): String {
''',
'''    // Le libelle contient le nom complet du contact (evite de choisir un autre contact au meme prenom)
    private fun correspondComplet(label: String, cible: String): Boolean {
        val l = norm(label)
        if (l.isEmpty() || l.startsWith("rechercher") || l.startsWith("search")) return false
        return l.contains(cible)
    }

    fun envoyerWhatsApp(contact: String, message: String): String {
''', "correspondComplet")

# 3) Chercher d'abord le nom complet, puis seulement le prenom
remplacer(F_ACC,
'''        val res = attendre(6000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
        } ?: return diag("Je ne trouve pas " + contact + " dans WhatsApp.")
''',
'''        val res = attendre(5000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspondComplet(libelle(n), cible) }
        } ?: attendre(4000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
        } ?: return diag("Je ne trouve pas " + contact + " dans WhatsApp.")
''', "recherche contact")

# 4) Zone de message : accepte aussi les champs editables
remplacer(F_ACC,
'''        val zone = attendre(6000) { parcourir(racine()) { n -> saisie(n) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message WhatsApp.")
''',
'''        val zone = attendre(8000) { parcourir(racine()) { n -> (saisie(n) || n.isEditable) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message WhatsApp.")
''', "zone de message")

# 5) Ne plus dire "envoye" si le clic sur Envoyer a echoue
remplacer(F_ACC,
'''        } ?: return diag("Je ne trouve pas le bouton Envoyer de WhatsApp.")
        cliquer(env)
        return "Message WhatsApp envoyé à " + contact + "."
''',
'''        } ?: return diag("Je ne trouve pas le bouton Envoyer de WhatsApp.")
        if (!cliquer(env)) return diag("Je n'ai pas pu appuyer sur Envoyer dans WhatsApp.")
        return "Message WhatsApp envoyé à " + contact + "."
''', "bouton envoyer")

for f in (F_ACC, F_WA):
    shutil.copy(f, f + ".bak_whatsapp")
    open(f, "w", encoding="utf-8").write(textes[f])

print("Patch appliqué (sauvegardes en .bak_whatsapp).")
print("Ensuite : git add -A && git commit -m 'whatsapp fiable' && git push")
