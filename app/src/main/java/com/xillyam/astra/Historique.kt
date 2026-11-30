package com.xillyam.astra

import android.content.Context
import java.io.File

/** BIGRAMMES : corrige les phrases mal entendues avec les mots, les paires de mots et la phonétique du corpus. */
object Historique {
    private var freq = HashMap<String, Int>()
    private var paires = HashMap<String, Int>()
    private var index = HashMap<String, ArrayList<String>>()
    private var taille = -1L
    private var proteges = HashSet<String>()
    private var protT = 0L

    private fun mots(t: String): List<String> =
        t.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.isNotEmpty() }

    private fun cle(w: String): String = try { Phonetique.cle(w) } catch (e: Exception) { w }

    @Synchronized
    private fun charger(ctx: Context) {
        try {
            val f = File(File(ctx.filesDir, "entrainement"), "corpus.tsv")
            if (f.exists() && f.length() != taille) {
                taille = f.length()
                val m = HashMap<String, Int>()
                val pr = HashMap<String, Int>()
                f.forEachLine { l ->
                    val p = l.split("\t", limit = 5)
                    if (p.size == 5) {
                        val ws = mots(p[4])
                        for (i in ws.indices) {
                            m[ws[i]] = (m[ws[i]] ?: 0) + 1
                            if (i > 0) { val k = ws[i - 1] + " " + ws[i]; pr[k] = (pr[k] ?: 0) + 1 }
                        }
                    }
                }
                val idx = HashMap<String, ArrayList<String>>()
                for ((w, n) in m) if (n >= 2 && w.length >= 3) idx.getOrPut(cle(w)) { ArrayList() }.add(w)
                freq = m
                paires = pr
                index = idx
            }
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

    // Score d'une phrase : mots connus, plus paires de mots déjà vues.
    private fun score(t: String): Double {
        val ws = mots(t)
        if (ws.isEmpty()) return -1.0e9
        var s = 0.0
        for (i in ws.indices) {
            val c = freq[ws[i]] ?: 0
            s += if (c > 0) 1.0 + minOf(3.0, Math.log(c.toDouble())) else -1.0
            if (i > 0 && (paires[ws[i - 1] + " " + ws[i]] ?: 0) > 0) s += 1.5
        }
        return s / ws.size
    }

    private fun meilleurCandidat(w: String, prev: String?): String? {
        val maxD = if (w.length >= 7) 2 else 1
        val cw = cle(w)
        val cands = HashSet<String>()
        index[cw]?.let { cands.addAll(it) }
        for ((c, n) in freq) {
            if (n >= 3 && Math.abs(c.length - w.length) <= maxD && c[0] == w[0] && distance(w, c) <= maxD) cands.add(c)
        }
        var best: String? = null
        var bs = -1.0e9
        for (c in cands) {
            if (c == w) continue
            val n = freq[c] ?: 0
            if (n < 3) continue
            val memeSon = cle(c) == cw || (try { Phonetique.proche(w, c) } catch (e: Exception) { false })
            val dd = distance(w, c)
            val bi = prev != null && (paires[prev + " " + c] ?: 0) > 0
            if (!memeSon && dd > maxD) continue
            if (!memeSon && !bi && dd > 1) continue
            val sc = Math.log(n.toDouble()) + (if (bi) 3.0 else 0.0) + (if (memeSon) 2.0 else 0.0) - dd * 1.5
            if (sc > bs) { bs = sc; best = c }
        }
        return best
    }

    private fun corriger(t: String): String {
        if (Banc.reconnu(t)) return t
        val sortie = ArrayList<String>()
        for (w in mots(t)) {
            var mot = w
            if (w.length >= 4 && (freq[w] ?: 0) <= 1 && w !in proteges && w.none { it.isDigit() }) {
                val c = meilleurCandidat(w, sortie.lastOrNull())
                if (c != null) {
                    Journal.ajouter("[correction] " + w + " -> " + c)
                    mot = c
                }
            }
            sortie.add(mot)
        }
        return sortie.joinToString(" ")
    }

    /** Choisit la meilleure proposition de Vosk, puis corrige ses mots douteux. */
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
