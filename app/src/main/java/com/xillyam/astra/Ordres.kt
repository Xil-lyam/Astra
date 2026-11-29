package com.xillyam.astra

import java.text.Normalizer
import java.util.Locale

// Règles locales : ordres compris sans IA (ni Whisper ni Groq).
object Ordres {
    fun norm(s: String): String {
        val d = Normalizer.normalize(s.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        return d.replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    private val ARRET = Regex("\\bstop\\b|\\b(eteins?|eteint|etein|etreinte?|etends)( astra| toi)\\b|\\beteindre astra\\b")
    private val PAUSE = Regex("\\b(pause|pauses|veille)\\b|\\barrete toi\\b|\\bne m ecoutes? plus\\b|\\barrete de m ecouter\\b|\\bmets toi en (pause|veille)\\b")
    private val MEDIA = Regex("\\b(musique|chanson|titre|morceau|video|lecture|film|podcast|son|radio)\\b")
    private val TOI = Regex("\\btoi\\b")

    fun arret(s: String): Boolean {
        val n = norm(s)
        if (!ARRET.containsMatchIn(n)) return false
        // « stop la musique » vise la musique, pas Astra
        return !(MEDIA.containsMatchIn(n) && !TOI.containsMatchIn(n))
    }

    fun pause(s: String): Boolean {
        val n = norm(s)
        if (!PAUSE.containsMatchIn(n)) return false
        // « mets la musique en pause » vise la musique, pas Astra
        if (MEDIA.containsMatchIn(n) && !TOI.containsMatchIn(n)) return false
        return true
    }
}
