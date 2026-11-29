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

    val liste: List<Regle> = listOf(
        Regle("heure", Regex("^(?:quelle heure (?:est il|il est|on est)|il est quelle heure|l heure|tu as l heure|t as l heure)$")) { _, _, _ ->
            "Il est " + SimpleDateFormat("HH 'heures' mm", Locale.FRENCH).format(Date()) + "."
        },
        Regle("date", Regex("^(?:on est quel jour|quel jour (?:on est|sommes nous|est on|est ce)|quelle est la date|quelle date (?:on est|sommes nous)|la date|quel jour sommes nous)(?: aujourd hui)?$")) { _, _, _ ->
            "Nous sommes le " + SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRENCH).format(Date()) + "."
        },
        Regle("batterie", Regex("^(?=.*\\bbatterie\\b)(?=.*\\b(?:combien|quel|quelle|niveau|reste|pourcentage|etat)\\b)")) { ctx, _, _ ->
            outil(ctx, "batterie")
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
