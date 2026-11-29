package com.xillyam.astra

import java.text.Normalizer

/** Convertit les nombres écrits en lettres en chiffres, pour que toutes les règles les comprennent. */
object Nombres {
    private val petits = mapOf(
        "zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4,
        "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10,
        "onze" to 11, "douze" to 12, "treize" to 13, "quatorze" to 14, "quinze" to 15,
        "seize" to 16, "vingt" to 20, "trente" to 30, "quarante" to 40,
        "cinquante" to 50, "soixante" to 60
    )
    private val gros = setOf("cent", "mille", "million")
    private val dizaines = setOf("vingt", "trente", "quarante", "cinquante", "soixante")
    private val unites = setOf(
        "heure", "heures", "h", "minute", "minutes", "min", "seconde", "secondes", "sec",
        "jour", "jours", "semaine", "semaines", "mois", "an", "ans", "kilometre", "kilometres",
        "km", "metre", "metres", "kilo", "kilos", "litre", "litres", "degre", "degres"
    )

    private fun nombre(w: String): Boolean = petits.containsKey(w) || w in gros

    private fun cle(w: String): String {
        val c = Normalizer.normalize(w.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z]"), "")
        return if (c == "vingts") "vingt" else if (c == "cents") "cent" else c
    }

    private fun valeur(run: List<String>): Long {
        var total = 0L
        var cur = 0L
        var prev = ""
        for (w in run) {
            when (w) {
                "et" -> { }
                "cent" -> cur = (if (cur == 0L) 1L else cur) * 100L
                "mille" -> { total += (if (cur == 0L) 1L else cur) * 1000L; cur = 0L }
                "million" -> { total += (if (cur == 0L) 1L else cur) * 1000000L; cur = 0L }
                "vingt" -> { if (prev == "quatre") cur = cur - 4L + 80L else cur += 20L }
                else -> cur += (petits[w]?.toLong() ?: 0L)
            }
            prev = w
        }
        return total + cur
    }

    private fun traiter(mots: List<String>, cles: List<String>): String {
        val sortie = ArrayList<String>()
        var i = 0
        while (i < mots.size) {
            val c = cles[i]
            if (c == "pour" && i + 1 < mots.size && cles[i + 1] == "cent") {
                sortie.add(mots[i]); sortie.add(mots[i + 1]); i += 2; continue
            }
            if (!nombre(c)) { sortie.add(mots[i]); i++; continue }
            var j = i + 1
            while (j < mots.size) {
                if (nombre(cles[j])) { j++; continue }
                if (cles[j] == "et" && j + 1 < mots.size && cles[j - 1] in dizaines &&
                    (cles[j + 1] == "un" || cles[j + 1] == "une" || cles[j + 1] == "onze")) { j += 2; continue }
                break
            }
            val run = cles.subList(i, j)
            val seul = run.size == 1 && (run[0] == "un" || run[0] == "une")
            if (seul && !(j < mots.size && cles[j] in unites)) sortie.add(mots[i])
            else sortie.add(valeur(run).toString())
            i = j
        }
        return sortie.joinToString(" ")
    }

    private fun post(r: String): String =
        r.replace(Regex("(?i)(\\d+) virgule (\\d+)"), "\$1,\$2")
            .replace(Regex("(?i)(\\d{1,2}) heures? et demie?\\b"), "\$1 heures 30")
            .replace(Regex("(?i)(\\d{1,2}) heures? et quart\\b"), "\$1 heures 15")

    /** Pour du texte déjà normalisé (minuscules, sans accents). */
    fun convertir(texte: String): String {
        val mots = texte.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ").split(" ")
        return post(traiter(mots, mots.map { cle(it) }))
    }

    /** Pour le texte brut : garde majuscules, accents et ponctuation, ne change que les nombres. */
    fun convertirBrut(texte: String): String {
        try {
            val base = texte.replace(Regex("(?i)\\b([dl])['’](un|une)\\b"), "\$1 \$2")
            val mots = ArrayList<String>()
            for (w in base.split(" ")) {
                if (w.contains("-")) {
                    val parts = w.split("-")
                    if (parts.all { nombre(cle(it)) || cle(it) == "et" }) { mots.addAll(parts); continue }
                }
                mots.add(w)
            }
            return post(traiter(mots, mots.map { cle(it) }))
        } catch (e: Exception) {
            return texte
        }
    }
}
