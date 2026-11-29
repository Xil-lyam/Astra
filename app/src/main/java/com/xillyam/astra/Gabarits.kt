package com.xillyam.astra

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Trouve(val id: String, val outil: String, val args: JSONObject)

// Modeles a trous appris a partir des phrases deja comprises : « envoie a {contact} sur WhatsApp {message} ».
object Gabarits {
    private val TEXTE = setOf("contact", "message", "nom", "requete", "surnom", "fait", "dossier", "filtre", "consigne")
    private val NOMBRE = setOf("pourcent", "jours", "secondes", "numero")
    private val LONGS = setOf("message", "requete", "fait", "consigne")
    private val appelDebut = Regex("^(?:astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*\\s+", RegexOption.IGNORE_CASE)
    private val trou = Regex("\\{([a-z_]+)\\}")
    private var cache: JSONArray? = null

    private class Zone(val debut: Int, val fin: Int, val nom: String)

    private fun fichier(ctx: Context) = File(ctx.filesDir, "gabarits.json")

    private fun charger(ctx: Context): JSONArray {
        cache?.let { return it }
        val a = try {
            val f = fichier(ctx)
            if (f.exists()) JSONArray(f.readText()) else JSONArray()
        } catch (e: Exception) { JSONArray() }
        cache = a
        return a
    }

    private fun sauver(ctx: Context, a: JSONArray) {
        cache = a
        try { fichier(ctx).writeText(a.toString()) } catch (e: Exception) { }
    }

    // Phrase lisible : memes lettres et majuscules, ponctuation remplacee par des espaces, sans « Astra » au debut.
    private fun clair(t: String): String {
        var s = t.replace('’', '\'').replace('‘', '\'')
        s = s.replace(Regex("[,;:.!?…«»\"{}]"), " ").trim()
        return appelDebut.replace(s, "").trim()
    }

    private fun litteral(s: String): String {
        if (s.isEmpty()) return ""
        val coeur = s.trim()
        if (coeur.isEmpty()) return "\\s+"
        var r = coeur.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString("\\s+") { Regex.escape(it) }
        if (s.startsWith(" ")) r = "\\s+" + r
        if (s.endsWith(" ")) r = r + "\\s+"
        return r
    }

    private fun noms(g: String): List<String> = trou.findAll(g).map { it.groupValues[1] }.toList()

    private fun versRegex(g: String): Regex {
        val sb = StringBuilder("^")
        var fin = 0
        for (m in trou.findAll(g)) {
            sb.append(litteral(g.substring(fin, m.range.first)))
            sb.append(if (m.groupValues[1] in NOMBRE) "(\\d{1,4})" else "(.{1,200}?)")
            fin = m.range.last + 1
        }
        sb.append(litteral(g.substring(fin)))
        sb.append("$")
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    // Appele quand une phrase vient d'etre apprise : en tire un modele a trous si possible.
    fun apprendre(ctx: Context, texte: String, outil: String, args: JSONObject) {
        try {
            val c = clair(texte)
            val zones = ArrayList<Zone>()
            val cles = args.keys()
            while (cles.hasNext()) {
                val k = cles.next()
                val nombre = k in NOMBRE
                if (!nombre && k !in TEXTE) continue
                val v = args.opt(k) ?: continue
                val s = if (nombre) v.toString() else clair(v.toString())
                if (s.isBlank() || (!nombre && s.length < 2)) continue
                val rx = if (nombre) {
                    Regex("(?<!\\d)" + Regex.escape(s) + "(?!\\d)")
                } else {
                    val mots = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    Regex("(?<![\\p{L}\\p{N}])" + mots.joinToString("\\s+") { Regex.escape(it) } + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                }
                val trouves = rx.findAll(c).toList()
                if (trouves.size != 1) continue
                zones.add(Zone(trouves[0].range.first, trouves[0].range.last + 1, k))
            }
            if (zones.isEmpty()) return
            zones.sortBy { it.debut }
            val sb = StringBuilder()
            var fin = 0
            var lettres = 0
            for (z in zones) {
                if (z.debut < fin) return
                val entre = c.substring(fin, z.debut)
                if (fin > 0 && !entre.any { it.isLetterOrDigit() }) return
                lettres += entre.count { it.isLetter() }
                sb.append(entre).append("{").append(z.nom).append("}")
                fin = z.fin
            }
            val reste = c.substring(fin)
            lettres += reste.count { it.isLetter() }
            sb.append(reste)
            if (lettres < 5) return
            val g = sb.toString()
            val liste = charger(ctx)
            if (liste.length() >= 300) return
            for (i in 0 until liste.length()) if (liste.getJSONObject(i).optString("g") == g) return
            val modele = JSONObject(args.toString())
            for (z in zones) modele.put(z.nom, "{" + z.nom + "}")
            liste.put(JSONObject().put("g", g).put("outil", outil).put("args", modele).put("n", lettres))
            sauver(ctx, liste)
            Journal.ajouter("[appris] modèle : " + g + " -> " + outil)
        } catch (e: Exception) { }
    }

    // Cherche un modele qui correspond a la phrase ; retourne l'outil et les parametres remplis.
    fun trouver(ctx: Context, texte: String): Trouve? {
        val c = clair(texte)
        if (c.isEmpty()) return null
        val liste = charger(ctx)
        val ordre = (0 until liste.length()).sortedByDescending { liste.getJSONObject(it).optInt("n", 0) }
        // Texte d'origine (avec sa ponctuation) pour les valeurs longues comme un message.
        val brut = texte.replace('’', '\'').replace('‘', '\'').trim()
        val blanc = brut.replace(Regex("[,;:.!?…«»\"{}]"), " ")
        val off = blanc.indexOf(c)
        for (idx in ordre) {
            val e = liste.getJSONObject(idx)
            val g = e.optString("g")
            val m = versRegex(g).find(c) ?: continue
            val ns = noms(g)
            val a = JSONObject(e.getJSONObject("args").toString())
            var ok = true
            val cles = ArrayList<String>()
            val ks = a.keys()
            while (ks.hasNext()) cles.add(ks.next())
            for (k in cles) {
                val v = a.optString(k)
                if (!(v.startsWith("{") && v.endsWith("}"))) continue
                val pos = ns.indexOf(v.substring(1, v.length - 1))
                if (pos < 0) continue
                var val0 = m.groupValues[pos + 1].trim()
                if (k in LONGS && off >= 0) {
                    val gr = m.groups[pos + 1]
                    if (gr != null && off + gr.range.last + 1 <= brut.length) {
                        val0 = brut.substring(off + gr.range.first, off + gr.range.last + 1).trim()
                    }
                }
                if (k in NOMBRE) {
                    val n = val0.toIntOrNull()
                    if (n == null) { ok = false } else { a.put(k, n) }
                } else {
                    if (val0.isEmpty() || val0.length > (if (k in LONGS) 200 else 40)) ok = false else a.put(k, val0)
                }
            }
            if (ok) return Trouve(g, e.optString("outil"), a)
        }
        return null
    }

    fun oublier(ctx: Context, id: String) {
        val liste = charger(ctx)
        val nv = JSONArray()
        for (i in 0 until liste.length()) {
            val e = liste.getJSONObject(i)
            if (e.optString("g") != id) nv.put(e)
        }
        sauver(ctx, nv)
    }

    fun vider(ctx: Context) {
        sauver(ctx, JSONArray())
    }
}
