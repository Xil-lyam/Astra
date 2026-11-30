package com.xillyam.astra

import android.content.Context
import java.io.File

/** Corrige les phrases mal entendues grâce aux mots déjà vus dans le corpus d'Astra. */
object Historique {
    private var freq = HashMap<String, Int>()
    private var taille = -1L
    private var proteges = HashSet<String>()
    private var protT = 0L

    private fun mots(t: String): List<String> =
        t.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.isNotEmpty() }

    @Synchronized
    private fun charger(ctx: Context) {
        try {
            val f = File(File(ctx.filesDir, "entrainement"), "corpus.tsv")
            if (!f.exists() || f.length() == taille) return
            taille = f.length()
            val m = HashMap<String, Int>()
            f.forEachLine { l ->
                val p = l.split("\t", limit = 5)
                if (p.size == 5) for (w in mots(p[4])) m[w] = (m[w] ?: 0) + 1
            }
            freq = m
        } catch (e: Exception) { }
        if (System.currentTimeMillis() - protT > 600000L) {
            protT = System.currentTimeMillis()
            try {
                val s = HashSet<String>()
                for (n in Noms.liste(ctx)) s.addAll(mots(n.toString()))
                proteges = s
            } catch (e: Exception) { }
        }
    }

    private fun distance(a: String, b: String): Int {
        var prec = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cout = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prec[j] + 1, cur[j - 1] + 1, prec[j - 1] + cout)
            }
            prec = cur
        }
        return prec[b.length]
    }

    // Plus la phrase contient de mots que tu emploies souvent, plus le score monte.
    private fun score(t: String): Double {
        val ws = mots(t)
        if (ws.isEmpty()) return -1.0e9
        var s = 0.0
        for (w in ws) {
            val c = freq[w] ?: 0
            s += if (c > 0) 1.0 + minOf(3.0, Math.log(c.toDouble())) else -1.0
        }
        return s / ws.size
    }

    private fun corriger(t: String): String {
        if (Banc.reconnu(t)) return t
        val ws = mots(t)
        val sortie = ArrayList<String>()
        for (w in ws) {
            var mot = w
            if (w.length >= 4 && (freq[w] ?: 0) == 0 && w !in proteges && w.none { it.isDigit() }) {
                val maxD = if (w.length >= 7) 2 else 1
                var meilleur: String? = null
                var bd = 99
                var bf = 0
                for ((c, n) in freq) {
                    if (n < 3 || Math.abs(c.length - w.length) > maxD) continue
                    val dd = distance(w, c)
                    if (dd <= maxD && (dd < bd || (dd == bd && n > bf))) { meilleur = c; bd = dd; bf = n }
                }
                if (meilleur != null) {
                    Journal.ajouter("[correction] " + w + " -> " + meilleur)
                    mot = meilleur
                }
            }
            sortie.add(mot)
        }
        return sortie.joinToString(" ")
    }

    /** Choisit la meilleure proposition de Vosk, puis corrige ses mots inconnus. */
    fun choisir(ctx: Context, liste: List<String>): String {
        if (liste.isEmpty()) return ""
        charger(ctx)
        if (freq.size < 200) return liste[0]
        var best = liste[0]
        var bs = score(best)
        for (i in 1 until liste.size) {
            val sc = score(liste[i])
            if (sc > bs + 0.5) { best = liste[i]; bs = sc }
        }
        if (best != liste[0]) Journal.ajouter("[correction] proposition choisie : " + best)
        return corriger(best)
    }
}
