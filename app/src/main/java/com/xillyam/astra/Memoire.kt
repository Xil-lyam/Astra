package com.xillyam.astra

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// Memoire d'Astra : surnoms de contacts et petites preferences.
// Stockee dans les preferences privees de l'appli (rien dans la galerie ni sur GitHub).
object Memoire {
    private const val CLE = "memoire"
    private val SENSIBLE = Regex("(mot de passe|mdp|code pin|\\bpin\\b|iban|carte bancaire|cvv|\\d{6,})", RegexOption.IGNORE_CASE)

    private fun charger(ctx: Context): JSONObject {
        val s = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString(CLE, null)
        return try { if (s.isNullOrBlank()) JSONObject() else JSONObject(s) } catch (e: Exception) { JSONObject() }
    }

    private fun sauver(ctx: Context, o: JSONObject) {
        ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).edit().putString(CLE, o.toString()).apply()
    }

    private fun propre(t: String, max: Int): String =
        t.replace(Regex("[\\r\\n\\t]+"), " ").replace("\"", "'").trim().take(max)

    // Compte les envois : appli utilisee pour chaque contact.
    @Synchronized
    fun compter(ctx: Context, contact: String, appli: String) {
        val c = propre(contact, 60).lowercase(Locale.FRENCH)
        if (c.isEmpty() || appli.isEmpty()) return
        val o = charger(ctx)
        val u = o.optJSONObject("usage") ?: JSONObject()
        val e = u.optJSONObject(c) ?: JSONObject()
        e.put(appli, e.optInt(appli, 0) + 1)
        u.put(c, e)
        if (u.length() > 60) {
            val premier = u.keys().next()
            if (premier != c) u.remove(premier)
        }
        o.put("usage", u)
        sauver(ctx, o)
    }

    // Appli habituelle : au moins 3 envois, dont 70 % avec la meme appli.
    private fun habitudes(o: JSONObject): List<String> {
        val r = ArrayList<String>()
        val u = o.optJSONObject("usage") ?: return r
        val ks = u.keys()
        while (ks.hasNext()) {
            val c = ks.next()
            val e = u.optJSONObject(c) ?: continue
            var total = 0
            var meilleur = ""
            var nb = 0
            val ap = e.keys()
            while (ap.hasNext()) {
                val a = ap.next()
                val n = e.optInt(a, 0)
                total += n
                if (n > nb) {
                    nb = n
                    meilleur = a
                }
            }
            if (total >= 3 && nb * 10 >= total * 7) {
                r.add("pour écrire à " + c + ", appli habituelle : " + meilleur + " (n'en demande pas d'autre)")
            }
        }
        return r
    }

    fun surnoms(ctx: Context): Map<String, String> {
        val sn = charger(ctx).optJSONObject("surnoms") ?: return emptyMap()
        val r = HashMap<String, String>()
        for (k in sn.keys()) r[k] = sn.optString(k)
        return r
    }

    // Texte donne a l'IA a chaque demande.
    fun texte(ctx: Context): String {
        val o = charger(ctx)
        val sn = o.optJSONObject("surnoms") ?: JSONObject()
        val fa = o.optJSONArray("faits") ?: JSONArray()
        val parts = ArrayList<String>()
        val ks = sn.keys()
        while (ks.hasNext()) {
            val k = ks.next()
            parts.add("« " + k + " » désigne le contact " + sn.optString(k))
        }
        for (i in 0 until fa.length()) parts.add(fa.optString(i))
        parts.addAll(habitudes(o))
        return if (parts.isEmpty()) "rien pour l'instant" else parts.joinToString(" ; ")
    }

    @Synchronized
    fun retenir(ctx: Context, surnom: String, contact: String, fait: String): String {
        val s = propre(surnom, 40).lowercase(Locale.FRENCH)
        val c = propre(contact, 60)
        val f = propre(fait, 120)
        if (SENSIBLE.containsMatchIn(s + " " + c + " " + f)) {
            return "Je préfère ne pas retenir ça, c'est trop sensible."
        }
        val o = charger(ctx)
        var dit = ""
        if (s.isNotEmpty() && c.isNotEmpty()) {
            val sn = o.optJSONObject("surnoms") ?: JSONObject()
            if (!sn.has(s) && sn.length() >= 40) return "J'ai déjà trop de surnoms en mémoire, dis-moi lesquels oublier."
            sn.put(s, c)
            o.put("surnoms", sn)
            dit = "C'est noté, " + s + " c'est " + c + "."
        }
        if (f.isNotEmpty()) {
            val fa = o.optJSONArray("faits") ?: JSONArray()
            var existe = false
            for (i in 0 until fa.length()) if (fa.optString(i).equals(f, ignoreCase = true)) existe = true
            if (!existe) {
                if (fa.length() >= 30) return "J'ai déjà trop de choses en mémoire, dis-moi lesquelles oublier."
                fa.put(f)
            }
            o.put("faits", fa)
            if (dit.isEmpty()) dit = "C'est noté."
        }
        if (dit.isEmpty()) return "Qu'est-ce que je dois retenir ?"
        sauver(ctx, o)
        return dit
    }

    @Synchronized
    fun oublier(ctx: Context, sujet: String): String {
        val s = propre(sujet, 60).lowercase(Locale.FRENCH)
        if (s.isEmpty()) return "Qu'est-ce que je dois oublier ?"
        if (s == "tout") {
            ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).edit().remove(CLE).apply()
            return "J'ai tout oublié."
        }
        val o = charger(ctx)
        var n = 0
        val sn = o.optJSONObject("surnoms")
        if (sn != null && sn.has(s)) {
            sn.remove(s)
            n++
        }
        val fa = o.optJSONArray("faits")
        if (fa != null) {
            val nv = JSONArray()
            for (i in 0 until fa.length()) {
                val f = fa.optString(i)
                if (f.lowercase(Locale.FRENCH).contains(s)) n++ else nv.put(f)
            }
            o.put("faits", nv)
        }
        if (n == 0) return "Je n'ai rien retenu sur " + s + "."
        sauver(ctx, o)
        return "C'est oublié."
    }
}
