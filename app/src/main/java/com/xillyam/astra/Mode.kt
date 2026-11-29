package com.xillyam.astra

import android.content.Context
import java.text.Normalizer

object Mode {
    private const val CLE = "mode_eco"
    private val PLEIN = Regex("\\bmode (?:plein(?:e)? puissance|max|maximum|normal|complet|turbo|en ligne|online|connecte|hybride|full)\\b|\\bplein(?:e)? puissance\\b")
    private val ECO = Regex("\\bmode (?:economie|eco|economique|hors ligne|local|sans internet|offline|batterie)\\b|\\beconomise\\b|\\b(?:passe|mets|met|bascule|active|reste|restons) (?:en |sur |le |au )?(?:mode )?(?:economie|eco|hors ligne|local)\\b")
    private val QUEL = Regex("\\bquel mode\\b|\\bmode actuel\\b")

    fun eco(ctx: Context): Boolean = try {
        ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getBoolean(CLE, false)
    } catch (e: Exception) { false }

    private fun regler(ctx: Context, v: Boolean) {
        try { ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).edit().putBoolean(CLE, v).apply() } catch (e: Exception) { }
    }

    fun commande(ctx: Context, texte: String): String? {
        val n = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (n.length > 60) return null
        if (QUEL.containsMatchIn(n))
            return if (eco(ctx)) "Je suis en mode économie, en local." else "Je suis en mode plein puissance, local et en ligne."
        if (PLEIN.containsMatchIn(n)) {
            regler(ctx, false)
            return "Mode plein puissance activé. J'utilise le local et la connexion."
        }
        if (ECO.containsMatchIn(n)) {
            regler(ctx, true)
            return "Mode économie activé. Je reste en local, sans internet."
        }
        return null
    }
}
