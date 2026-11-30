package com.xillyam.astra

import android.content.Context
import java.text.Normalizer

object Noms {
    fun texte(ctx: Context): String =
        ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString("noms", "") ?: ""

    fun liste(ctx: Context): List<String> =
        texte(ctx).split("\n").map { it.trim() }.filter { it.length >= 2 }

    fun sauver(ctx: Context, t: String) {
        ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).edit().putString("noms", t.trim()).apply()
        Vocab.vider()
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ").trim()

    private fun dist(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val c = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
        }
        return d[a.length][b.length]
    }

    // Renvoie le nom exact de la liste le plus proche de ce qui a ete dit, sinon le nom dit.
    fun exact(ctx: Context, dit: String): String {
        val d = norm(dit)
        if (d.isEmpty()) return dit
        val dm = d.split(" ")
        var meilleur: String? = null
        var score = Int.MAX_VALUE
        for (nom in liste(ctx)) {
            val n = norm(nom)
            val mots = n.split(" ")
            var total = 0
            var ok = true
            for (w in dm) {
                var m = 99
                for (x in mots) {
                    val dd = if (w.length >= 3 && x.length >= 3 && (x.contains(w) || w.contains(x))) 0 else minOf(dist(w, x), if (Phonetique.proche(w, x)) 1 else 99)
                    if (dd < m) m = dd
                }
                val permis = if (w.length <= 4) 1 else 2
                if (m > permis) { ok = false; break }
                total += m
            }
            if (!ok) continue
            val s = total * 100 + Math.abs(n.length - d.length)
            if (s < score) { score = s; meilleur = nom }
        }
        return meilleur ?: dit
    }
}
