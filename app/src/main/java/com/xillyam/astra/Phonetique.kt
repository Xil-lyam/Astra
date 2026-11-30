package com.xillyam.astra

import java.text.Normalizer

// Cle phonetique francaise : deux mots qui se prononcent pareil ont la meme cle.
// Les erreurs de Vosk sont phonetiques (« kevin » / « quevin »), pas orthographiques.
object Phonetique {
    private val ETAPES1 = listOf(
        "eau" to "o", "oeu" to "e", "ph" to "f", "qu" to "k", "ck" to "k", "th" to "t", "wh" to "w",
        "ch(?=[lr])" to "k", "ch" to "x", "sh" to "x", "gn" to "n", "gu(?=[eiy])" to "g",
        "ea(?=[nm])" to "a", "aul?t" to "o", "aux" to "o"
    ).map { Regex(it.first) to it.second }
    private val NAS1 = Regex("(ain|ein|in|im|un|um)(?![aeiouymn])")
    private val OU_VOY = Regex("ou(?=[aeio])")
    private val SIMPLES = listOf(
        "au" to "o", "ou" to "u", "oi" to "wa", "ai" to "e", "ei" to "e", "ay" to "e", "ey" to "e", "eu" to "e"
    )
    private val NAS2 = Regex("(an|am|en|em)(?![aeiouymn])")
    private val NAS3 = Regex("(on|om)(?![aeiouymn])")
    private val S_INTER = Regex("(?<=[aeiouy])s(?=[aeiouy])")
    private val C_DOUX = Regex("c(?=[eiy])")
    private val G_DOUX = Regex("g(?=[eiy])")
    private val DOUBLES = Regex("(.)\\1+")
    private val ACCENTS = Regex("\\p{M}")
    private val NON_LETTRE = Regex("[^a-z]")

    fun cle(mot: String): String {
        var s = mot.lowercase().replace("ç", "s")
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replace(ACCENTS, "").replace(NON_LETTRE, "")
        for ((r, b) in ETAPES1) s = r.replace(s, b)
        s = NAS1.replace(s, "1")
        s = OU_VOY.replace(s, "v")
        for ((a, b) in SIMPLES) s = s.replace(a, b)
        s = NAS2.replace(s, "a")
        s = NAS3.replace(s, "o")
        s = s.replace("h", "")
        s = S_INTER.replace(s, "z")
        s = C_DOUX.replace(s, "s").replace("c", "k")
        s = G_DOUX.replace(s, "j")
        s = s.replace("y", "i").replace("w", "v").replace("x", "ks")
        s = DOUBLES.replace(s, "$1")
        if (s.length > 3 && s.endsWith("ie")) s = s.dropLast(1)
        if (s.length > 3 && (s.last() == 's' || s.last() == 'z')) s = s.dropLast(1)
        if (s.length > 2 && s.endsWith("e") && s[s.length - 2] !in "aeiouy") s = s.dropLast(1)
        if (s.length > 3 && s.last() in "tdp") s = s.dropLast(1)
        return s
    }

    private fun dist(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + (if (a[i - 1] == b[j - 1]) 0 else 1))
                prev = tmp
            }
        }
        return d[b.length]
    }

    // Vrai si les deux textes se prononcent pareil (meme cle), ou presque pour les mots longs
    // (une seule lettre de difference entre cles de 6 lettres ou plus).
    fun proche(a: String, b: String): Boolean {
        val ca = cle(a)
        val cb = cle(b)
        if (ca.length < 2 || cb.length < 2) return false
        if (ca == cb) return true
        if (minOf(ca.length, cb.length) < 6) return false
        return dist(ca, cb) == 1
    }
}
