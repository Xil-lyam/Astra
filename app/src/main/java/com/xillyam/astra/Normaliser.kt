package com.xillyam.astra

import java.text.Normalizer
import java.util.Locale

// Nettoie une phrase reconnue avant de la comparer aux regles :
// minuscules, sans accents, sans ponctuation, sans « Astra » ni formules de politesse.
object Normaliser {
    private val appelDebut = Regex("^(?:astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*\\s+")
    private val appelFin = Regex("\\s+(?:astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*$")
    private val debuts = Regex("^(?:s il te plait|s il vous plait|stp|svp|peux tu|tu peux|pourrais tu|tu pourrais|est ce que tu peux|est ce que tu pourrais|j aimerais que tu|je voudrais que tu|je veux que tu|je veux|je voudrais|j aimerais|maintenant|donc|alors|ok|d accord|allez|bon|et|aussi|encore|vite|please|me dire|me donner|donne moi|dis moi|dis)\\s+")
    private val fins = Regex("\\s+(?:s il te plait|s il vous plait|stp|svp|please|merci|maintenant|tout de suite|vite|la|pour moi|rapidement|d accord|ok)$")

    fun sansAccents(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun nettoyer(texte: String): String {
        var t = texte.lowercase(Locale.FRENCH).replace('’', '\'').replace('‘', '\'')
        t = sansAccents(t)
        t = t.replace("œ", "oe").replace("%", " pour cent ")
        // 7h30 -> 7 heures 30 ; 7:30 -> 7 heures 30
        t = Regex("(\\d{1,2})\\s?h(?:\\s?(\\d{2}))?\\b").replace(t) { r ->
            r.groupValues[1] + " heures " + r.groupValues[2]
        }
        t = Regex("(\\d{1,2}):(\\d{2})").replace(t) { r -> r.groupValues[1] + " heures " + r.groupValues[2] }
        t = t.replace(Regex("[^a-z0-9]+"), " ").trim()
        var i = 0
        while (i < 3) {
            val n = appelDebut.replace(t, "").trim()
            if (n == t) break
            t = n
            i++
        }
        i = 0
        while (i < 3) {
            val n = appelFin.replace(t, "").trim()
            if (n == t) break
            t = n
            i++
        }
        i = 0
        while (i < 6) {
            val n = debuts.replace(t, "").trim()
            if (n == t) break
            t = n
            i++
        }
        i = 0
        while (i < 4) {
            val n = fins.replace(t, "").trim()
            if (n == t) break
            t = n
            i++
        }
        return t
    }

    private val mots = mapOf(
        "zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5,
        "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
        "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20, "vingts" to 20,
        "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60
    )

    fun estNombre(tok: String): Boolean =
        tok.isNotEmpty() && (tok.all { it.isDigit() } || tok in mots || tok == "cent" || tok == "cents")

    // Convertit une suite de mots (« quatre vingt dix sept », « 12 ») en nombre ; null si incomprehensible.
    fun nombre(tokens: List<String>): Int? {
        if (tokens.isEmpty()) return null
        if (tokens.size == 1 && tokens[0].all { it.isDigit() }) return tokens[0].toIntOrNull()
        var total = 0
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok == "et") { i++; continue }
            if (tok.all { it.isDigit() }) return null
            if (tok == "quatre" && i + 1 < tokens.size && (tokens[i + 1] == "vingt" || tokens[i + 1] == "vingts")) {
                total += 80
                i += 2
                continue
            }
            if (tok == "cent" || tok == "cents") {
                total = if (total == 0) 100 else total * 100
                i++
                continue
            }
            val v = mots[tok] ?: return null
            total += v
            i++
        }
        return total
    }

    // Nombre forme par les mots juste avant la position fin (exclue).
    fun nombreAvant(tokens: List<String>, fin: Int): Int? {
        var debut = fin
        while (debut > 0 && (estNombre(tokens[debut - 1]) || (tokens[debut - 1] == "et" && debut - 2 >= 0 && estNombre(tokens[debut - 2]) && debut < fin && estNombre(tokens[debut])))) {
            debut--
        }
        if (debut == fin) return null
        return nombre(tokens.subList(debut, fin))
    }

    // Nombre forme par les mots a partir de la position debut.
    fun nombreApres(tokens: List<String>, debut: Int): Int? {
        var fin = debut
        while (fin < tokens.size && estNombre(tokens[fin])) fin++
        if (fin == debut) return null
        return nombre(tokens.subList(debut, fin))
    }
}
