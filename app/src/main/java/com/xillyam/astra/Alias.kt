// ASTRA-ALIAS
package com.xillyam.astra

import android.content.Context
import org.json.JSONObject

/**
 * Raccourcis vocaux : « quand je dis zap c'est WhatsApp » -> « zap » est remplace par « whatsapp »
 * avant que la phrase passe dans les regles. Stocke dans les preferences privees de l'appli.
 */
object Alias {
    private const val PREFS = "astra_alias"
    private const val CLE = "alias"
    private const val MAX = 200

    private val APPRENDRE = Regex("^(?:quand|des que|si|lorsque) je (?:te )?(?:dis|dit) (.+?) (?:c est|ca veut dire|ca signifie|tu comprends|je veux dire|ca correspond a|tu fais|fais) (.+)$")
    private val LISTE = Regex("^(?:quels sont|liste|dis moi|lis) (?:mes|les) (?:alias|raccourcis)$")
    private val OUBLIER_TOUT = Regex("^(?:oublie|supprime|efface|enleve) (?:tous )?(?:mes|les) (?:alias|raccourcis)$")
    private val OUBLIER = Regex("^(?:oublie|supprime|efface|enleve) (?:l |le )?(?:alias|raccourci) (.+)$")
    private val INTERDIT = Regex("code|mot de passe|\\bpin\\b|\\d{4}")

    private fun charger(ctx: Context): JSONObject = try {
        JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE, "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    private fun sauver(ctx: Context, o: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE, o.toString()).apply()
    }

    /** Gere « quand je dis X c'est Y », « liste mes alias », « oublie l'alias X ». Null si ce n'est pas le cas. */
    fun apprendre(ctx: Context, texte: String): String? {
        val t = Normaliser.nettoyer(texte)
        if (t.isEmpty()) return null

        if (LISTE.matches(t)) {
            val o = charger(ctx)
            if (o.length() == 0) return "Tu n'as aucun raccourci."
            val l = ArrayList<String>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                l.add(k + " veut dire " + o.getString(k))
            }
            return "Tes raccourcis : " + l.take(8).joinToString(" ; ") + "."
        }
        if (OUBLIER_TOUT.matches(t)) {
            sauver(ctx, JSONObject())
            return "J'ai oublié tous tes raccourcis."
        }
        val mo = OUBLIER.find(t)
        if (mo != null) {
            val k = mo.groupValues[1].trim()
            val o = charger(ctx)
            if (!o.has(k)) return "Je n'ai pas de raccourci pour " + k + "."
            o.remove(k)
            sauver(ctx, o)
            return "Raccourci " + k + " oublié."
        }

        val m = APPRENDRE.find(t) ?: return null
        val x = m.groupValues[1].trim()
        val y = m.groupValues[2].trim()
        if (x.length < 2 || y.isEmpty() || x == y) return "Je n'ai pas compris le raccourci."
        if (INTERDIT.containsMatchIn(y)) return "Je ne retiens pas ça comme raccourci."
        val o = charger(ctx)
        if (!o.has(x) && o.length() >= MAX) return "Tu as déjà trop de raccourcis. Oublie-en un d'abord."
        o.put(x, y)
        sauver(ctx, o)
        Journal.ajouter("[alias] " + x + " -> " + y)
        return "C'est noté : quand tu dis " + x + ", je comprends " + y + "."
    }

    /** Remplace les raccourcis dans la phrase. Si rien ne correspond, la phrase d'origine est rendue intacte. */
    fun appliquer(ctx: Context, texte: String): String {
        val o = charger(ctx)
        if (o.length() == 0) return texte
        val t = Normaliser.nettoyer(texte)
        if (t.isEmpty()) return texte
        val cles = ArrayList<String>()
        val it = o.keys()
        while (it.hasNext()) cles.add(it.next())
        cles.sortByDescending { k -> k.length }
        val motif = Regex("(?<![a-z0-9])(" + cles.joinToString("|") { k -> Regex.escape(k) } + ")(?![a-z0-9])")
        if (!motif.containsMatchIn(t)) return texte
        val r = motif.replace(t) { mr -> o.optString(mr.groupValues[1], mr.groupValues[1]) }
        Journal.ajouter("[alias] " + t + " => " + r)
        return r
    }
}
