package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.File

// Classifieur local (Naive Bayes sur les mots), entraine sur appris.json.
// N'agit que pour des outils sans risque, avec un score eleve et une phrase apprise proche.
object Classifieur {
    const val SEUIL = 0.90
    const val SIM_MIN = 0.5
    private val SUR = setOf("lampe", "batterie", "heure_date", "capture_ecran")

    private class Ex(val outil: String, val args: JSONObject, val mots: Set<String>)

    private var exemples: List<Ex> = emptyList()
    private var marque = -1L

    private fun charger(ctx: Context) {
        val f = File(ctx.filesDir, "appris.json")
        val m = if (f.exists()) f.lastModified() + f.length() else 0L
        if (m == marque) return
        val l = ArrayList<Ex>()
        try {
            if (f.exists()) {
                val j = JSONObject(f.readText())
                val ks = j.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val o = j.optJSONObject(k) ?: continue
                    val outil = o.optString("outil")
                    if (outil.isEmpty()) continue
                    val mots = Texte.mots(k).toSet()
                    if (mots.isEmpty()) continue
                    val args = JSONObject(o.optJSONObject("args")?.toString() ?: "{}")
                    l.add(Ex(outil, args, mots))
                }
            }
        } catch (e: Exception) { }
        exemples = l
        marque = m
    }

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        val u = a.union(b).size
        return if (u == 0) 0.0 else a.intersect(b).size.toDouble() / u
    }

    // Jusqu'a n phrases apprises proches, avec leur outil, pour guider l'IA en ligne.
    fun proches(ctx: Context, texte: String, n: Int = 3): String {
        charger(ctx)
        val t = Texte.mots(texte).toSet()
        if (t.isEmpty()) return ""
        val l = exemples.map { Pair(jaccard(t, it.mots), it) }
            .filter { it.first >= 0.3 }.sortedByDescending { it.first }.take(n)
        if (l.isEmpty()) return ""
        return " (Phrases proches deja comprises : " +
            l.joinToString(" ; ") { it.second.mots.joinToString(" ") + " -> " + it.second.outil } + ".)"
    }

    fun essayer(ctx: Context, texte: String): String? {
        if (Regex("\\d").containsMatchIn(texte)) return null
        charger(ctx)
        val ex = exemples
        val classes = ex.map { it.outil }.toSet()
        if (classes.size < 2) return null
        val t = Texte.mots(texte).toSet()
        if (t.isEmpty()) return null
        val vocab = HashSet<String>()
        for (e in ex) vocab.addAll(e.mots)
        val connus = t.filter { it in vocab }
        if (connus.isEmpty() || connus.size * 2 < t.size) return null
        val v = vocab.size
        val logs = HashMap<String, Double>()
        for (c in classes) {
            val docs = ex.filter { it.outil == c }
            val cnt = HashMap<String, Int>()
            var total = 0
            for (d in docs) for (w in d.mots) { cnt[w] = (cnt[w] ?: 0) + 1; total++ }
            var lp = Math.log(docs.size.toDouble() / ex.size)
            for (w in connus) lp += Math.log(((cnt[w] ?: 0) + 1.0) / (total + v))
            logs[c] = lp
        }
        val mx = logs.values.maxOrNull() ?: return null
        val somme = logs.values.sumOf { Math.exp(it - mx) }
        val best = logs.entries.maxByOrNull { it.value }?.key ?: return null
        val p = 1.0 / somme
        if (best !in SUR || p < SEUIL) return null
        var proche: Ex? = null
        var sim = 0.0
        for (e in ex) {
            if (e.outil != best) continue
            val s = jaccard(t, e.mots)
            if (s > sim) { sim = s; proche = e }
        }
        if (proche == null || sim < SIM_MIN) return null
        Journal.ajouter("[classifieur] " + best + " p=" + (Math.round(p * 100) / 100.0) + " sim=" + (Math.round(sim * 100) / 100.0))
        return Agent.faire(ctx, best, JSONObject(proche.args.toString()))
    }
}
