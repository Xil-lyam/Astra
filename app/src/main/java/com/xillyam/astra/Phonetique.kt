package com.xillyam.astra

import java.text.Normalizer

// Cle phonetique francaise : deux mots qui se prononcent pareil donnent la meme cle.
// Regles de prononciation (pas de liste de mots), donc valable pour la plupart des mots.
// API publique inchangee : cle(mot) et proche(a, b).
object Phonetique {
    private val ACCENTS = Regex("\\p{M}")
    private val NON_LETTRE = Regex("[^a-z]")
    private val DOUBLES = Regex("(.)\\1+")
    private const val VOY = "aeiouy"
    private const val MUETS = "stdpxzg"

    // Appliquees dans l'ordre. Symboles : 5 = ch, 1 = in, 2 = an, 3 = on, 9 = g dur, w = ou.
    private val ETAPES: List<Pair<Regex, String>> = listOf(
        Regex("^wh") to "w",
        Regex("sch|sh|tch|ch") to "5",
        Regex("ph") to "f",
        Regex("th") to "t",
        Regex("ck|kh") to "k",
        Regex("oo") to "w",
        Regex("ee") to "i",
        Regex("gn") to "n",
        Regex("qu|q") to "k",
        Regex("gu(?=[eiy])") to "9",
        Regex("ge(?=[aou])") to "j",
        Regex("ti(?=on)") to "si",
        Regex("eau|au") to "o",
        Regex("oeu|oe|eu") to "e",
        Regex("oin(?![aeiouyhmn])") to "w1",
        Regex("oi") to "wa",
        Regex("ou") to "w",
        Regex("(?:ain|aim|ein|eim|yn|ym|un|um|in|im)(?![aeiouyhmn])") to "1",
        Regex("ien(?![aeiouyhmn])") to "i1",
        Regex("(?:an|am|en|em)(?![aeiouyhmn])") to "2",
        Regex("(?:on|om)(?![aeiouyhmn])") to "3",
        Regex("ai|ei") to "e",
        Regex("y") to "i",
        Regex("c(?=[eiy])") to "s",
        Regex("c") to "k",
        Regex("g(?=[eiy])") to "j",
        Regex("x") to "ks",
        Regex("z") to "s",
        Regex("h") to ""
    )

    fun cle(mot: String): String {
        var s = mot.lowercase().replace("ç", "s").replace("œ", "oe").replace("æ", "ae")
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replace(ACCENTS, "").replace(NON_LETTRE, "")
        if (s.isEmpty()) return ""
        // x final muet (prix, deux, voix)
        if (s.length > 3 && s.endsWith("x")) s = s.dropLast(1)
        for ((r, b) in ETAPES) s = r.replace(s, b)
        s = DOUBLES.replace(s, "$1")
        // infinitif en -er : meme son que -e
        if (s.length > 3 && s.endsWith("er")) s = s.dropLast(1)
        // e muet et consonnes finales muettes, jusqu'a stabilite
        var avant: String
        var tours = 0
        do {
            avant = s
            if (s.length > 2 && s.endsWith("e") && s[s.length - 2] !in VOY) s = s.dropLast(1)
            if (s.length > 2 && s.last() in MUETS) s = s.dropLast(1)
            tours++
        } while (s != avant && tours < 4)
        return s.replace("9", "g")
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

    // Vrai si les deux textes se prononcent pareil (meme cle), ou presque pour les mots longs :
    // une lettre de difference des 6 lettres, deux des 10 lettres.
    fun proche(a: String, b: String): Boolean {
        val ca = cle(a)
        val cb = cle(b)
        if (ca.length < 2 || cb.length < 2) return false
        if (ca == cb) return true
        val m = minOf(ca.length, cb.length)
        if (m < 6) return false
        val d = dist(ca, cb)
        return d == 1 || (m >= 10 && d == 2)
    }
}
