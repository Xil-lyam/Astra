package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// IA par regles : reconnait des phrases prevues d'avance et lance l'action, sans internet.
// Retourne null si aucune regle ne correspond : Agent.executer passe alors a l'IA en ligne.
class Regle(val nom: String, val motif: Regex, val action: (Context, String, MatchResult) -> String?)

object Regles {
    private fun outil(ctx: Context, nom: String, args: JSONObject = JSONObject()): String =
        Agent.faire(ctx, nom, args)

    private fun hasard(vararg choix: String): String = choix[(Math.random() * choix.size).toInt()]

    private fun jetons(t: String): List<String> = t.split(" ").filter { it.isNotEmpty() }

    // Duree totale en secondes (« 5 minutes », « une heure et demie », « 1 minute 30 »...). 0 si rien compris.
    private fun duree(t: String): Int {
        val tok = jetons(t)
        var total = 0
        for (i in tok.indices) {
            val unite = when (tok[i]) {
                "seconde", "secondes" -> 1
                "minute", "minutes" -> 60
                "heure", "heures" -> 3600
                else -> 0
            }
            if (unite == 0) continue
            if (unite == 3600 && i >= 1 && (tok[i - 1] == "demi" || tok[i - 1] == "demie")) { total += 1800; continue }
            if (unite == 3600 && i >= 2 && tok[i - 1] == "d" && tok[i - 2] == "quart") { total += 900; continue }
            val n = Normaliser.nombreAvant(tok, i)
            if (n != null) total += n * unite
            if (unite == 3600 && i + 2 < tok.size && tok[i + 1] == "et") {
                if (tok[i + 2] == "demie" || tok[i + 2] == "demi") total += 1800
                if (tok[i + 2] == "quart") total += 900
            }
            if (unite == 60 && i + 2 < tok.size && tok[i + 1] == "et" && (tok[i + 2] == "demie" || tok[i + 2] == "demi")) total += 30
        }
        return total
    }

    // ===== Ajouts locaux : outils d'Astra =====
    private fun pourcent(t: String): Int? {
        val tok = jetons(t)
        val i = tok.indexOf("cent")
        if (i < 2 || tok[i - 1] != "pour") return null
        val n = Normaliser.nombreAvant(tok, i - 1)
        return if (n != null && n in 0..100) n else null
    }

    private fun nombrePct(t: String): Int? {
        val p = pourcent(t)
        if (p != null) return p
        val tok = jetons(t)
        if (tok.isEmpty()) return null
        val n = Normaliser.nombreAvant(tok, tok.size)
        return if (n != null && n in 0..100) n else null
    }

    private val blagues = listOf(
        "Pourquoi les plongeurs plongent-ils toujours en arrière ? Parce que sinon ils tombent dans le bateau.",
        "Quel est le comble pour un électricien ? De ne pas être au courant.",
        "Que dit un escargot sur le dos d'une tortue ? Youpi !",
        "Pourquoi les poissons détestent l'ordinateur ? Parce qu'ils ont peur du net.",
        "Que fait une fraise sur un cheval ? Tagada, tagada.",
        "Pourquoi le livre de maths est-il triste ? Parce qu'il a trop de problèmes.",
        "Qu'est-ce qu'un crocodile qui surveille la pharmacie ? Un Lacoste garde-malade."
    )

    val liste: List<Regle> = listOf(
        *ModifsVoix.regles.toTypedArray(),
        Regle("fenetre_ouvrir", FenetresVocales.ouverture) { ctx, _, m ->
            FenetresVocales.ouvrirDepuis(ctx, m.groupValues[1])
        },
        Regle("fenetre_fermer", FenetresVocales.fermeture) { _, _, _ -> FenetresVocales.fermerTout() },
        Regle("choix", Regex("^(?:(?:choisis|decide|decides|tranche)(?: pour moi)?|tu choisis|lequel (?:tu preferes|preferes tu|tu choisis|choisis tu))(?: entre)? (.+)$")) { _, _, m ->
            val opts = m.groupValues[1].split(Regex("\\s+ou bien\\s+|\\s+ou\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (opts.size < 2) null else {
                val c = opts.random()
                hasard("Je choisis $c.", "Moi, je prendrais $c.", "Je dirais $c.", "Va pour $c.")
            }
        },
        // ----- Luminosite -----
        Regle("luminosite_max", Regex("^(?=.*\\bluminosite\\b)(?=.*\\b(?:maximum|max|a fond|a 100)\\b)")) { ctx, _, _ ->
            outil(ctx, "luminosite", JSONObject().put("action", "regler").put("pourcent", 100))
        },
        Regle("luminosite_min", Regex("^(?=.*\\bluminosite\\b)(?=.*\\b(?:minimum|min|au plus bas|tout en bas)\\b)")) { ctx, _, _ ->
            outil(ctx, "luminosite", JSONObject().put("action", "regler").put("pourcent", 5))
        },
        Regle("luminosite_valeur", Regex("^(?!.*\\b(?:monte|monter|augmente|augmenter|baisse|baisser|diminue|diminuer|plus|moins)\\b)(?=.*\\bluminosite\\b)(?=.*\\b(?:a|sur|au niveau|regle|regler|mets|met)\\b)")) { ctx, t, _ ->
            val n = nombrePct(t)
            if (n == null) null else outil(ctx, "luminosite", JSONObject().put("action", "regler").put("pourcent", n))
        },
        // ----- Volume sonnerie / alarme -----
        Regle("volume_flux", Regex("^(?=.*\\b(?:son|volume|sonnerie)\\b)(?=.*\\b(sonnerie|alarme)\\b)")) { ctx, t, m ->
            val flux = m.groupValues[1]
            val action = when {
                Regex("\\b(?:coupe|couper|mute|silence|silencieux|zero)\\b").containsMatchIn(t) -> "couper"
                Regex("\\b(?:remets|remet|remettre|reactive|retablis)\\b").containsMatchIn(t) -> "remettre"
                Regex("\\b(?:monte|monter|augmente|augmenter|plus fort|plus haut)\\b").containsMatchIn(t) -> "monter"
                Regex("\\b(?:baisse|baisser|diminue|diminuer|moins fort|moins haut|plus bas)\\b").containsMatchIn(t) -> "baisser"
                else -> ""
            }
            if (action.isNotEmpty()) {
                outil(ctx, "volume_reglage", JSONObject().put("action", action).put("flux", flux))
            } else {
                val n = pourcent(t)
                if (n == null) null else outil(ctx, "volume_reglage", JSONObject().put("action", "niveau").put("flux", flux).put("pourcent", n))
            }
        },
        // ----- Musique -----
        Regle("musique_pause", Regex("^(?=.*\\b(?:musique|chanson|morceau|titre|lecture)\\b)(?=.*\\b(?:pause|arrete|arreter|stop|stoppe|coupe|couper)\\b)(?!.*\\b(?:joue|jouer|cherche|lance)\\b)")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "pause"))
        },
        Regle("musique_info", Regex("^(?:qu est ce qui joue|c est quoi cette (?:musique|chanson)|c est quoi ce (?:morceau|titre)|qu est ce que j ecoute|quelle (?:musique|chanson) (?:est ce|joue|c est)(?: en ce moment)?|quel (?:morceau|titre) (?:est ce|joue|c est)(?: en ce moment)?)$")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "info"))
        },
        Regle("musique_liste", Regex("^(?:(?:montre|affiche|donne|dis|lis)(?: moi)? )?(?:la |ma )?(?:liste|playlist|file d attente)(?: de lecture| de musique)?$|^qu est ce qu il y a (?:dans|sur) (?:la |ma )?(?:liste|playlist)$")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "liste"))
        },
        Regle("musique_bibliotheque", Regex("^(?:(?:montre|affiche|donne|liste|dis|ouvre)(?: moi)? )?(?:ma bibliotheque|mes musiques|mes chansons|la bibliotheque)(?: (?:de|d|du|des) (.+))?$")) { ctx, _, m ->
            outil(ctx, "musique_bibliotheque", JSONObject().put("filtre", m.groupValues[1]))
        },
        Regle("musique_bibliotheque2", Regex("^(?:quelles|quels) (?:musiques|chansons|morceaux|titres) (?:j ai|ai je|y a t il|il y a)(?: (?:de|d|du|des) (.+))?$")) { ctx, _, m ->
            outil(ctx, "musique_bibliotheque", JSONObject().put("filtre", m.groupValues[1]))
        },
        Regle("musique_doublons", Regex("^(?:supprime|enleve|retire|efface|vire)(?: moi)? (?:tous )?les doublons(?: de (?:la |ma )?(?:musique|playlist|liste|bibliotheque))?$")) { ctx, _, _ ->
            outil(ctx, "musique_doublons")
        },
        Regle("musique_choisir", Regex("^(?:choisis|choisir|prends|prend|joue|selectionne|je prends|je veux)? ?(?:le |la )?(?:numero|choix|n) (.+)$")) { ctx, _, m ->
            val n = Normaliser.nombre(jetons(m.groupValues[1]))
            if (n == null || n !in 1..99) null else outil(ctx, "musique_choisir", JSONObject().put("numero", n))
        },
        // ----- Reseau (secours sans root) -----
        Regle("reseau", Regex("^(?=.*\\b(wifi|wi fi|bluetooth|blue tooth)\\b)(?=.*\\b(allume|allumer|active|activer|mets|met|ouvre|coupe|couper|desactive|desactiver|eteins|eteindre|ferme)\\b)")) { ctx, _, m ->
            val quoi = if (m.groupValues[1].contains("tooth")) "bluetooth" else "wifi"
            val allumer = m.groupValues[2] in listOf("allume", "allumer", "active", "activer", "mets", "met", "ouvre")
            outil(ctx, "wifi_bluetooth", JSONObject().put("quoi", quoi).put("allumer", allumer))
        },
        // ----- Photos, fenetres -----
        Regle("fermer_photos", Regex("^(?:ferme|fermer|enleve|enlever|cache|cacher|masque)(?: moi)? (?:les |la |mes )?(?:photos?|galerie|images?)$")) { ctx, _, _ ->
            outil(ctx, "fermer_photos")
        },
        Regle("transparence", Regex("^(?!.*\\b(?:enleve|supprime|retire|sans)\\b)(?=.*\\bfenetres?\\b)(?=.*\\btransparen\\w*\\b)")) { ctx, t, _ ->
            val n = nombrePct(t) ?: 70
            outil(ctx, "transparence_fenetres", JSONObject().put("pourcent", n))
        },
        // ----- Memoire -----
        Regle("oublier", Regex("^(?:oublie|efface)(?: moi)? (?:ce que tu sais (?:sur|de)|tout (?:sur|de)|le surnom|le fait que) (.+)$")) { ctx, _, m ->
            outil(ctx, "oublier", JSONObject().put("sujet", m.groupValues[1]))
        },
        // ----- Traduction en direct -----
        Regle("traduction_stop", Regex("^(?:arrete|arreter|stop|coupe|couper|termine|fin de)(?: la)?(?: traduction| interprete| interpretation)(?: en direct| live)?$|^(?:arrete|arreter) de traduire$|^c est fini la traduction$")) { ctx, _, _ ->
            outil(ctx, "traduction_live", JSONObject().put("langue", "anglais").put("arreter", true))
        },
        Regle("traduction_start", Regex("^(?=.*\\b(?:traduis|traduire|traduction|interprete)\\b)(?=.*\\b(?:direct|live|simultanee|conversation|discussion)\\b)(?=.*\\b(?:en|vers) (anglais|espagnol|allemand|italien|portugais|arabe|chinois|japonais|russe|turc|neerlandais|coreen)\\b)")) { ctx, _, m ->
            outil(ctx, "traduction_live", JSONObject().put("langue", m.groupValues[1]).put("arreter", false))
        },
        // ----- Messages, appel, Claude, statut -----
        Regle("lire_messages", Regex("^(?:(?:lis|lit|lire|donne|dis|montre)(?: moi)? )?(?:mes |les )?(?:derniers |nouveaux )?messages?(?: recus)?$|^(?:j ai|est ce que j ai|ai je) (?:des |de )?(?:nouveaux |derniers )?messages?(?: recus)?$|^(?:qui m a (?:ecrit|envoye un message)|j ai recu quoi)$")) { ctx, _, _ ->
            LireMessages.lu = false
            outil(ctx, "lire_messages")
        },
        Regle("effacer_message", Regex("^(?:efface|supprime|annule|retire)(?: moi)? (?:le |mon )?(?:dernier )?message(?: que j ai envoye| envoye)?$")) { ctx, _, _ ->
            outil(ctx, "effacer_dernier_message")
        },
        Regle("annuler_appel", Regex("^(?:annule|annuler|stop|arrete)(?: moi)? (?:l |cet )?appel$")) { ctx, _, _ ->
            outil(ctx, "annuler_appel")
        },
        Regle("etat_claude", Regex("^(?:ou en est claude|claude a fini|claude a t il fini|est ce que claude a fini|tu as des nouvelles de claude)$")) { ctx, _, _ ->
            outil(ctx, "etat_claude")
        },
        Regle("statut_vues", Regex("^(?=.*\\bstatut\\b)(?=.*\\b(?:vues?|vu|regarde)\\b)")) { ctx, _, _ ->
            outil(ctx, "vues_statut_whatsapp")
        },
        // ----- Conversation et petits jeux -----
        Regle("blague", Regex("^(?:(?:raconte|dis|fais)(?: moi)? (?:une |ta |encore une )?(?:blague|histoire drole)(?: drole)?|une blague|fais moi rire|encore une blague)$")) { _, _, _ ->
            blagues.random()
        },
        Regle("pile_face", Regex("^(?:pile ou face|lance une piece|fais un pile ou face)$")) { _, _, _ ->
            hasard("Pile !", "Face !")
        },
        Regle("de", Regex("^(?:lance|jette|tire) (?:un |le )?de$")) { _, _, _ ->
            "Le dé est tombé sur " + (1..6).random() + "."
        },
        Regle("nombre_hasard", Regex("^(?:donne |choisis |tire |dis )?(?:moi )?un nombre (?:au hasard |aleatoire )?entre (.+) et (.+)$")) { _, _, m ->
            val a = Normaliser.nombre(jetons(m.groupValues[1]))
            val b = Normaliser.nombre(jetons(m.groupValues[2]))
            if (a == null || b == null || b < a) null else "Je choisis " + (a..b).random() + "."
        },
        Regle("capacites", Regex("^(?:tu sais faire quoi|que sais tu faire|qu est ce que tu sais faire|tu peux faire quoi|a quoi tu sers|que peux tu faire|aide)$")) { _, _, _ ->
            "Je peux ouvrir des applis, gérer la musique, régler le volume et la luminosité, mettre un minuteur ou une alarme, appeler, envoyer des messages, prendre des photos, et répondre à tes questions."
        },
        Regle("heure", Regex("^(?:quelle heure (?:est il|il est|on est)|il est quelle heure|l heure|tu as l heure|t as l heure)$")) { _, _, _ ->
            "Il est " + SimpleDateFormat("HH 'heures' mm", Locale.FRENCH).format(Date()) + "."
        },
        Regle("date", Regex("^(?:on est quel jour|quel jour (?:on est|sommes nous|est on|est ce)|quelle est la date|quelle date (?:on est|sommes nous)|la date|quel jour sommes nous)(?: aujourd hui)?$")) { _, _, _ ->
            "Nous sommes le " + SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRENCH).format(Date()) + "."
        },
        Regle("batterie", Regex("^(?=.*\\bbatterie\\b)(?=.*\\b(?:combien|quel|quelle|niveau|reste|pourcentage|etat)\\b)")) { ctx, _, _ ->
            outil(ctx, "batterie")
        },
        Regle("lampe_clignote", Regex("^(?=.*\\b(?:lampe|torche|flash)\\b)(?=.*\\bclignot\\w*)")) { ctx, t, _ ->
            val mots = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5,
                "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
                "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20)
            val w = Regex("\\b(\\w+) fois\\b").find(Texte.base(t))?.groupValues?.get(1)
            val n = w?.toIntOrNull() ?: w?.let { mots[it] } ?: 3
            outil(ctx, "lampe_clignote", JSONObject().put("fois", n))
        },
        Regle("lampe", Regex("^(?=.*\\b(?:lampe|torche)\\b)(?=.*\\b(allume|allumer|mets|met|active|eteins|eteindre|eteint|coupe|couper|desactive|arrete)\\b)")) { ctx, _, m ->
            val verbe = m.groupValues[1]
            val allumer = verbe in listOf("allume", "allumer", "mets", "met", "active")
            outil(ctx, "lampe", JSONObject().put("allumer", allumer))
        },
        // Volume : a fond / niveau precis
        Regle("volume_niveau", Regex("^(?=.*\\b(?:son|volume)\\b)(?=.*\\b(?:a fond|au maximum|au max|maximum|a 100)\\b)")) { ctx, _, _ ->
            outil(ctx, "volume_reglage", JSONObject().put("action", "niveau").put("flux", "musique").put("pourcent", 100))
        },
        Regle("volume_pourcent", Regex("^(?=.*\\b(?:son|volume)\\b)(?=.*\\b(?:a|au) ((?:\\w+ ?){1,4}?) pour cent)")) { ctx, t, _ ->
            val tok = jetons(t)
            val i = tok.indexOf("cent")
            val n = if (i >= 2) Normaliser.nombreAvant(tok, i - 1) else null
            if (n == null || n !in 0..100) null
            else outil(ctx, "volume_reglage", JSONObject().put("action", "niveau").put("flux", "musique").put("pourcent", n))
        },
        Regle("volume_couper", Regex("^(?:coupe|couper|mets|met|mute|desactive)(?: moi)? (?:le )?(?:son|volume)(?: a zero)?$|^(?:mets|met) (?:le )?(?:son|volume) a zero$|^en silencieux$")) { ctx, _, _ ->
            outil(ctx, "volume_reglage", JSONObject().put("action", "couper").put("flux", "musique"))
        },
        Regle("volume_remettre", Regex("^(?:remets|remet|remettre|reactive|reactives|retablis) (?:le )?(?:son|volume)$")) { ctx, _, _ ->
            outil(ctx, "volume_reglage", JSONObject().put("action", "remettre").put("flux", "musique"))
        },
        Regle("volume_monter", Regex("^(?=.*\\b(?:son|volume)\\b)(?=.*\\b(?:monte|monter|augmente|augmenter|plus fort|plus haut)\\b)")) { ctx, _, _ ->
            outil(ctx, "volume_reglage", JSONObject().put("action", "monter").put("flux", "musique"))
        },
        Regle("volume_baisser", Regex("^(?=.*\\b(?:son|volume)\\b)(?=.*\\b(?:baisse|baisser|diminue|diminuer|moins fort|moins haut|plus bas)\\b)")) { ctx, _, _ ->
            outil(ctx, "volume_reglage", JSONObject().put("action", "baisser").put("flux", "musique"))
        },
        Regle("minuteur", Regex("\\b(?:minuteur|minuterie|timer|compte a rebours)\\b")) { ctx, t, _ ->
            val s = duree(t)
            if (s <= 0) null else outil(ctx, "minuteur", JSONObject().put("secondes", s))
        },
        Regle("alarme", Regex("\\b(?:reveille moi|reveil|alarme|reveiller)\\b")) { ctx, t, _ ->
            val tok = jetons(t)
            val i = tok.indexOfFirst { it == "heure" || it == "heures" }
            val h0: Int? = if (i > 0) Normaliser.nombreAvant(tok, i) else null
            if (h0 == null || h0 !in 0..23) {
                null
            } else {
                var h: Int = h0
                var min = 0
                if (i + 2 < tok.size && tok[i + 1] == "et" && (tok[i + 2] == "demie" || tok[i + 2] == "demi")) {
                    min = 30
                } else if (i + 2 < tok.size && tok[i + 1] == "et" && tok[i + 2] == "quart") {
                    min = 15
                } else if (i + 3 < tok.size && tok[i + 1] == "moins" && tok[i + 2] == "le" && tok[i + 3] == "quart") {
                    h = (h + 23) % 24
                    min = 45
                } else {
                    val n = Normaliser.nombreApres(tok, i + 1)
                    if (n != null && n in 0..59) min = n
                }
                if (h < 12 && ("soir" in tok || ("apres" in tok && "midi" in tok))) h += 12
                outil(ctx, "alarme", JSONObject().put("heure", h).put("minute", min))
            }
        },
        // Musique (« pause » et « arrete » sont deja geres par AstraService)
        Regle("musique_suivant", Regex("^(?:(?:passe|mets|met|joue|va)(?: au| a la| le| la)? )?(?:(?:morceau|chanson|titre|musique|piste) )?(?:suivant|suivante|prochain|prochaine)(?: (?:morceau|chanson|titre|musique|piste))?$|^next$")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "suivant"))
        },
        Regle("musique_precedent", Regex("^(?:(?:reviens|retourne|passe|mets|met|joue|va)(?: au| a la| le| la)? )?(?:(?:morceau|chanson|titre|musique|piste) )?(?:precedent|precedente|d avant)(?: (?:morceau|chanson|titre|musique|piste))?$")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "precedent"))
        },
        Regle("musique_reprise", Regex("^(?:reprends|reprend|remets|remet|relance|relances|continue|continues|redemarre|reprendre|remettre)(?: la)? (?:musique|chanson|morceau|lecture)$")) { ctx, _, _ ->
            outil(ctx, "musique_controle", JSONObject().put("action", "lecture"))
        },
        Regle("capture", Regex("^(?!.*\\bvideo\\b)(?:.*\\b)?(?:capture(?: d)? ecran|screenshot|(?:fais|fait|prends|prend) (?:une )?capture)\\b")) { ctx, _, _ ->
            outil(ctx, "capture_ecran")
        },
        // Reponses perso
        Regle("bonjour", Regex("^(?:bonjour|salut|coucou|hello|bonsoir|hey)$")) { _, _, _ ->
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (h >= 18 || h < 4) hasard("Bonsoir !", "Bonsoir, je t'écoute.") else hasard("Bonjour !", "Salut, je t'écoute.")
        },
        Regle("merci", Regex("^(?:merci|merci beaucoup|merci bien|c est gentil)$")) { _, _, _ ->
            hasard("Avec plaisir !", "De rien.", "Je t'en prie.")
        },
        Regle("nom", Regex("^(?:comment tu t appelles|tu t appelles comment|comment t appelles tu|c est quoi ton nom|quel est ton nom|qui es tu|tu es qui)$")) { _, _, _ ->
            "Je m'appelle Astra, ton assistant vocal."
        },
        Regle("ca_va", Regex("^(?:comment ca va|comment vas tu|comment tu vas|tu vas bien|ca va|ca va bien)$")) { _, _, _ ->
            hasard("Ça va très bien, merci.", "Je vais bien, merci !")
        },
        Regle("presence", Regex("^(?:tu es la|tu m entends|tu m ecoutes|tu m entends bien)$")) { _, _, _ ->
            "Oui, je t'écoute."
        },
        Regle("bonne_nuit", Regex("^(?:bonne nuit|bonne soiree|bonne journee|a demain|a plus tard|a plus|au revoir)$")) { _, _, _ ->
            hasard("À bientôt !", "À plus tard !")
        }
    )

    fun traiter(ctx: Context, texte: String): String? {
        val t = Normaliser.nettoyer(texte)
        if (t.isEmpty()) return null
        for (r in liste) {
            val m = r.motif.find(t) ?: continue
            val rep = r.action(ctx, t, m)
            if (rep != null) return rep
        }
        return null
    }
}
