package com.xillyam.astra

import android.content.Context

/** Pilote : commande vocale de n'importe quelle appli (retour, défiler, cliquer, taper...) via l'accessibilité. */
object Pilote {
    private const val SANS = "Active d'abord le service d'accessibilité d'Astra."

    private fun nettoyer(t: String): String {
        var n = AstraAccess.norm(t.replace("'", " ").replace("’", " "))
        n = n.replace(Regex("\\b(astra|astre|hastra|s il te plait|sil te plait|stp|sltp|svp|please)\\b"), " ")
        return n.replace(Regex("\\s+"), " ").trim()
    }

    private fun cible(c: String): String {
        var x = c.trim()
        val rx = Regex("^(le|la|les|l|un|une|du|de|des|sur|bouton|onglet|icone|lien|menu|case|option|champ)\\s+")
        while (true) {
            val y = rx.replace(x, "")
            if (y == x) break
            x = y
        }
        return x.trim()
    }

    fun traiter(ctx: Context, texte: String): String? {
        val n = nettoyer(texte)
        if (n.isEmpty()) return null
        if (Regex("mot de passe|\\bcode\\b|\\bpin\\b").containsMatchIn(n)) return null

        // Ecrire dans le champ : « tape bonjour », « écris ici bonjour »
        val brut = texte.trim()
        val rt = Regex("^(?:astra[ ,]+)?(?:tape|saisis|dicte)(?:\\s+ici)?\\s+(?!sur\\b)(.+)$", RegexOption.IGNORE_CASE).find(brut)
        val rt2 = Regex("^(?:astra[ ,]+)?[ée]cris\\s+(?:ici|dans\\s+(?:le|la)\\s+(?:champ|zone|barre(?:\\s+de\\s+recherche)?))\\s+(.+)$", RegexOption.IGNORE_CASE).find(brut)
        val aTaper = (rt ?: rt2)?.groupValues?.get(1)?.trim()
        if (aTaper != null && aTaper.isNotEmpty()) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.taper(aTaper, false)
        }

        // Enchainement : « retour puis clique sur Photos » (seulement si la 1re etape est une commande pilote)
        val etapes = brut.split(Regex("\\s+(?:puis|ensuite|et ensuite|et puis)\\s+", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }
        if (etapes.size in 2..5) {
            val r0 = traiter(ctx, etapes[0])
            if (r0 != null) {
                val suite = etapes.drop(1)
                Thread {
                    for (e in suite) {
                        try { Thread.sleep(1300L) } catch (x: Exception) { }
                        val r = try { traiter(ctx, e) } catch (x: Exception) { null }
                        if (r == null) {
                            Journal.ajouter("[pilote] étape non comprise : " + e)
                            break
                        }
                        Journal.ajouter("[pilote] " + r)
                    }
                }.start()
                return r0 + " Puis la suite."
            }
        }

        if (n.split(" ").size > 10) return null

        // Navigation
        val nav: String? = when {
            Regex("^(fais |va |reviens |appuie sur )?(retour|en arriere|page precedente)$").matches(n) -> "retour"
            Regex("^(fais |va |retourne |reviens |affiche |mets )?(a |sur |vers )?(l )?(ecran d )?accueil$").matches(n) -> "accueil"
            Regex("^(ouvre |affiche |montre )?(les )?(applis|applications|apps) recentes$|^(ouvre |affiche )?(le )?multitache$").matches(n) -> "recents"
            Regex("^(ouvre|affiche|montre|baisse|descends|tire)( moi)?( les| le| la| mes)?( volet des?)?( notifications?| volet)$").matches(n) -> "notifications"
            Regex("^(ouvre|affiche|montre)( les)? (reglages|parametres) rapides$").matches(n) -> "reglages"
            else -> null
        }
        if (nav != null) {
            val acc = AstraAccess.instance ?: return SANS
            val ok = acc.nav(nav)
            return if (!ok) "Je n'ai pas pu le faire." else when (nav) {
                "retour" -> "Retour."
                "accueil" -> "Accueil."
                "recents" -> "Voici les applis récentes."
                "notifications" -> "Voici les notifications."
                else -> "Voici les réglages rapides."
            }
        }

        // Pilote 2 : systeme, gestes, position, edition de texte
        PiloteGestes.traiter(ctx, n)?.let { return it }

        // Defiler
        if (Regex("^(fais )?(defile|defiler|scroll|scrolle|descends|descend|remonte|monte)( l ecran| la page| le fil| la liste)?( un peu| encore)?( vers| en)?( le)?( haut| bas)?$").matches(n)) {
            val acc = AstraAccess.instance ?: return SANS
            val haut = n.contains("haut") || n.startsWith("remonte") || n.startsWith("monte")
            return if (acc.defilerEcran(!haut)) (if (haut) "Je remonte." else "Je descends.") else "Je n'ai pas pu défiler."
        }

        // Appui long : « appui long sur Photos »
        val rl = Regex("^(appui long|appuie longuement|appuie long|maintiens appuye|maintiens)( sur)? (.+)$").find(n)
        if (rl != null) {
            val c = cible(rl.groupValues[3])
            if (c.isEmpty()) return null
            val acc = AstraAccess.instance ?: return SANS
            return acc.cliquerLibelle(c, true)
        }

        // Clic : « clique sur Paramètres », « appuie sur le bouton Suivant »
        val rc = Regex("^(clique|clic|appuie|appuies|touche|tape|presse)( une fois)? sur (.+)$").find(n)
        if (rc != null) {
            val c = cible(rc.groupValues[3])
            if (c.isEmpty()) return null
            val acc = AstraAccess.instance ?: return SANS
            if (c == "retour" || c == "accueil") return if (acc.nav(c)) (if (c == "retour") "Retour." else "Accueil.") else "Je n'ai pas pu le faire."
            return acc.cliquerLibelle(c, false)
        }

        // Champ de texte
        if (Regex("^(efface|vide|supprime)( tout)?( le| la)? (champ|texte|zone|barre de recherche)$").matches(n)) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.effacerChamp()
        }
        if (Regex("^(valide|valider|entree|touche entree|lance la recherche|fais la recherche)$").matches(n)) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.validerChamp()
        }

        // Lire l'ecran
        if (n.startsWith("lis") && n.contains("ecran") && n.split(" ").size <= 9) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.lireEcran()
        }
        return null
    }
}
// patch_pilote2 applique
