#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_messenger.py
# Rend l'envoi de messages Messenger plus robuste dans AstraAccess.kt.
import shutil
import sys

F = "app/src/main/java/com/xillyam/astra/AstraAccess.kt"
t = open(F, encoding="utf-8").read()

if "fun attendreMessenger(" in t:
    # Reparation : une ancienne version du patch avait ajoute une 2e fonction boutonEnvoyer (conflit a la compilation)
    vieux_def = "    private fun boutonEnvoyer(n: AccessibilityNodeInfo): Boolean {\n        if (saisie(n) || n.isEditable) return false"
    vieux_appel = "parcourir(racine()) { n -> boutonEnvoyer(n) }"
    if vieux_def in t or vieux_appel in t:
        shutil.copy(F, F + ".bak_messenger_repar")
        t = t.replace(vieux_def, vieux_def.replace("boutonEnvoyer(", "boutonEnvoyerMessenger("), 1)
        t = t.replace(vieux_appel, "parcourir(racine()) { n -> boutonEnvoyerMessenger(n) }", 1)
        open(F, "w", encoding="utf-8").write(t)
        print("Réparation faite : conflit de nom boutonEnvoyer corrigé.")
    else:
        print("Déjà appliqué, rien à faire.")
    sys.exit(0)


def remplacer(ancien, nouveau, nom):
    global t
    n = t.count(ancien)
    if n != 1:
        print("ERREUR : repère '%s' trouvé %d fois. Rien modifié." % (nom, n))
        sys.exit(1)
    t = t.replace(ancien, nouveau, 1)


# 1) Fonctions utiles
remplacer(
'''    private fun correspond(label: String, cible: String, mot: String): Boolean {
''',
'''    // Barre "Demandez a Meta AI" / "Ask Meta AI or search" (le texte change selon la version de Messenger)
    private fun barreMeta(l: String): Boolean =
        l.startsWith("demandez a meta ai") || l.startsWith("demander a meta ai") ||
            l.startsWith("ask meta ai") ||
            (l.contains("meta ai") && (l.contains("recherch") || l.contains("search")))

    private fun enMessenger(): Boolean {
        val pk = racine()?.packageName?.toString() ?: return false
        return pk == "com.facebook.orca" || pk == "com.facebook.mlite"
    }

    private fun attendreMessenger(ms: Long): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) {
            if (enMessenger()) return true
            Thread.sleep(300)
        }
        return false
    }

    // Bouton Envoyer (surtout pas "Envoyer un j'aime")
    private fun boutonEnvoyerMessenger(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n) || n.isEditable) return false
        val l = norm(libelle(n))
        return l == "envoyer" || l == "send" || l == "envoyer le message" || l == "send message"
    }

    private fun correspond(label: String, cible: String, mot: String): Boolean {
''', "fonctions utiles")

# 2) Barre Meta AI : 3 endroits
remplacer(
'''!saisie(n) && !n.isEditable && (l.startsWith("demandez a meta ai") || l.startsWith("ask meta ai"))''',
'''!saisie(n) && !n.isEditable && barreMeta(l)''', "ouvrirMeta")

remplacer(
'''        if (l.startsWith("demandez a meta ai")) return false
''',
'''        if (barreMeta(l)) return false
''', "ligneConv")

remplacer(
'''rechercheBtn(n) || l.startsWith("demandez a meta ai") || l.startsWith("ask meta ai")''',
'''rechercheBtn(n) || barreMeta(l)''', "principal")

# 3) Attendre vraiment Messenger au premier plan (relance si besoin)
remplacer(
'''        attendre(8000) { racine() } ?: return diag("Messenger ne s'est pas ouvert.")
        Thread.sleep(1500)
''',
'''        if (!attendreMessenger(10000)) {
            try {
                val i = packageManager.getLaunchIntentForPackage("com.facebook.orca")
                    ?: packageManager.getLaunchIntentForPackage("com.facebook.mlite")
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                }
            } catch (e: Exception) { }
            if (!attendreMessenger(10000)) return diag("Messenger ne s'est pas ouvert.")
        }
        Thread.sleep(2000)
''', "ouverture Messenger")

# 4) Zone de message + saisie verifiee + bouton Envoyer verifie
remplacer(
'''        val zone = attendre(6000) { parcourir(racine()) { n -> saisie(n) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message.")
        ecrire(zone, message)
        Thread.sleep(1000)

        val env = attendre(4000) { parcourir(racine()) { n -> val l = norm(libelle(n)); l == "envoyer" || l == "send" } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        cliquer(env)
        return "Message envoyé à " + contact + "."
''',
'''        val zone = attendre(8000) { parcourir(racine()) { n -> (saisie(n) || n.isEditable) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message.")
        if (!ecrire(zone, message)) return diag("Je n'ai pas pu écrire le message dans Messenger.")
        Thread.sleep(1000)

        val env = attendre(6000) { parcourir(racine()) { n -> boutonEnvoyerMessenger(n) } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        if (!cliquer(env)) return diag("Je n'ai pas pu appuyer sur Envoyer.")
        return "Message envoyé à " + contact + "."
''', "fin de envoyer")

shutil.copy(F, F + ".bak_messenger")
open(F, "w", encoding="utf-8").write(t)
print("Patch appliqué (sauvegarde : %s.bak_messenger)." % F)
print("Ensuite : git add -A && git commit -m 'messenger robuste' && git push")
