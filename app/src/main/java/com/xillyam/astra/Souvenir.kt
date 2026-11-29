package com.xillyam.astra

import android.content.Context
import java.text.Normalizer

object Souvenir {
    private val RETIENS = Regex("^(?:retiens|retenir|memorise|memoriser|enregistre|note|souviens toi|rappelle toi)(?: que| qu)? (.+)$")
    private val SURNOM = Regex("^(.+?) (?:c est|s appelle) (.+)$")
    private val PERSO = Regex("^(?:je|j|il|elle|on|nous|tu) ")
    private val SAVOIR = Regex("sais tu sur moi|ce que tu sais|ce que tu retiens|ce que tu as retenu|te souviens de moi")
    private val OUBLIE = Regex("^(?:oublie|oublier)(?: que| qu| le surnom| ca)? (.+)$")

    private fun sa(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").trim()

    private fun maj(t: String): String =
        t.split(" ").filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }

    fun contact(ctx: Context, nom: String): String {
        try {
            val k = sa(nom)
            for ((s, v) in Memoire.surnoms(ctx)) if (sa(s) == k) return v
        } catch (e: Exception) { }
        return nom
    }

    fun repondre(ctx: Context, n: String): String? {
        try {
            if (n.length > 150) return null
            if (SAVOIR.containsMatchIn(n)) {
                val t = Memoire.texte(ctx)
                return if (t == "rien pour l'instant") "Je ne sais encore rien sur toi." else "Voici ce que je sais : " + t
            }
            val r = RETIENS.find(n)
            if (r != null) {
                val reste = r.groupValues[1].trim()
                val s = SURNOM.find(reste)
                if (s != null && !PERSO.containsMatchIn(reste) &&
                    s.groupValues[1].split(" ").size <= 3 && s.groupValues[2].split(" ").size <= 3)
                    return Memoire.retenir(ctx, s.groupValues[1].trim(), maj(s.groupValues[2].trim()), "")
                return Memoire.retenir(ctx, "", "", reste)
            }
            val o = OUBLIE.find(n)
            if (o != null) {
                val sujet = o.groupValues[1].trim()
                if (sujet.startsWith("tout")) return "Pour tout effacer, je préfère le faire en ligne, avec une confirmation."
                if (sujet.length <= 40) return Memoire.oublier(ctx, sujet)
            }
        } catch (e: Exception) { }
        return null
    }
}
