package com.xillyam.astra

import java.text.Normalizer

/** Corrige les mots de commande mal entendus par Vosk, avant les règles locales. */
object Corrections {
    private val vocab = setOf(
        "luminosite", "lumiere", "sonnerie", "alarme", "minuteur", "minuterie", "bluetooth",
        "whatsapp", "youtube", "facebook", "musique", "appelle", "recherche", "traduis",
        "decris", "agrandis", "retrecis", "fenetres", "batterie", "stockage", "capitale",
        "kilometres", "celsius", "fahrenheit", "calcule", "multiplie", "galerie", "camera",
        "volume", "torche", "reveille", "lampe", "clignote", "capture", "photo", "video", "selfie",
        "silence", "ecran", "suivant", "precedent", "eteins", "allume", "baisse", "monte", "augmente",
        "diminue", "ouvre", "cherche", "desactive", "active", "reduis", "filme", "prends", "messenger", "wifi"
    )

    // Mots francais courants : jamais corriges, meme s'ils sonnent comme une commande.
    private val COURANTS = setOf(
        "film", "films", "mont", "monts", "monde", "coupe", "coupes", "lance", "lances", "base", "bases",
        "sans", "sens", "cent", "pris", "prix", "bans", "banc", "ecrit", "actif", "actifs", "acte", "actes",
        "ouvert", "ouvrir", "offre", "baisser", "monter", "photos", "videos", "cherchent", "ouvres"
    )

    private val phrases = listOf(
        Pair(Regex("(?i)\\b(?:blue ?tooth|bleu ?tooth|bleutooth|blutooth|blou ?tooth)\\b"), "bluetooth"),
        Pair(Regex("(?i)\\b(?:what'?s ?app|watt?s ?app|ouatsapp|ouatsap|what sapp)\\b"), "whatsapp"),
        Pair(Regex("(?i)\\byou ?tube\\b"), "youtube"),
        Pair(Regex("(?i)\\bface ?book\\b"), "facebook"),
        Pair(Regex("(?i)\\b(?:le )?(?:bon|banc|banque) (?:d[eé]c[eè]s|d[eé]chets?|d ?essais?|d'essais?|de test)\\b"), "banc d'essai"),
        Pair(Regex("(?i)\\bdu bts (?:dc|nedc|d ?c)\\b"), "du banc d'essai"),
        Pair(Regex("(?i)\\bcligne note\\b|\\bclignotes\\b|\\bcligner\\b"), "clignote"),
        Pair(Regex("(?i)\\bwhat'?s (?:ajeur|ajeure|a jour)\\b"), "whatsapp"),
        Pair(Regex("(?i)\\btik ?tok\\b"), "tiktok"),
        Pair(Regex("(?i)\\b(?:oui[ -]?fi|ouifi)\\b"), "wifi"),
        Pair(Regex("(?<=\\d) (?:foi|foie) (?=\\d)"), " fois ")
    )

    private val garde = Regex("\\b(?:envoie|ecris|dicte|message|sms|texto|messenger)\\b|\\bdis (?:a|lui|leur)\\b")
    private val jeton = Regex("^([^\\p{L}]*)(\\p{L}+)([^\\p{L}]*)$")

    private fun sansAccent(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    private fun cle(w: String): String = sansAccent(w).replace(Regex("[^a-z]"), "")

    private fun dist(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cout = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cout)
            }
            prev = cur
        }
        return prev[b.length]
    }

    fun appliquer(texte: String): String {
        try {
            if (garde.containsMatchIn(sansAccent(texte))) return texte
            var r = texte
            for (p in phrases) r = p.first.replace(r, p.second)
            val sortie = ArrayList<String>()
            for (w in r.split(" ")) {
                val m = jeton.find(w)
                if (m == null) { sortie.add(w); continue }
                val k = cle(m.groupValues[2])
                if (k.length < 4 || k in vocab || k in COURANTS) { sortie.add(w); continue }
                var trouve = ""
                var nb = 0
                for (v in vocab) {
                    if ((k.length >= 6 && Math.abs(v.length - k.length) <= 1 && dist(k, v) == 1) ||
                        Phonetique.cle(k) == Phonetique.cle(v)) { trouve = v; nb++ }
                }
                if (nb == 1) {
                    sortie.add(m.groupValues[1] + trouve + m.groupValues[3])
                    Journal.ajouter("[corr] " + m.groupValues[2] + " -> " + trouve)
                } else {
                    sortie.add(w)
                }
            }
            return sortie.joinToString(" ")
        } catch (e: Exception) {
            return texte
        }
    }
}
