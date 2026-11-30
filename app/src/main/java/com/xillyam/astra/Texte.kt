package com.xillyam.astra

import android.content.Context
import java.text.Normalizer
import java.util.Locale

// Point unique de nettoyage du texte reconnu.
//  - base() / mots() : primitive commune (minuscules, sans accents, sans ponctuation).
//  - corriger() puis propre() : chaine Corrections -> Alias -> Nombres, dans cet ordre, une seule fois.
// Normaliser.nettoyer / Epure.nettoyer restent appliques ensuite par les modules qui en ont besoin.
object Texte {
    private val ACCENTS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val DEBUTS = setOf("astra", "hey", "ok")

    fun base(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(ACCENTS, "").replace(NON_ALNUM, " ").trim()

    fun mots(s: String): List<String> {
        val l = base(s).split(" ").filter { it.isNotEmpty() }.toMutableList()
        while (l.isNotEmpty() && l[0] in DEBUTS) l.removeAt(0)
        return l
    }

    // 1. mots de commande mal entendus (bluetooth, whatsapp...)
    fun corriger(brut: String): String = Corrections.appliquer(brut)

    // 2. raccourcis vocaux, 3. nombres en chiffres (a appliquer au texte deja corrige)
    fun propre(ctx: Context, corrige: String): String =
        Nombres.convertirBrut(try { Alias.appliquer(ctx, corrige) } catch (e: Exception) { corrige })
}
