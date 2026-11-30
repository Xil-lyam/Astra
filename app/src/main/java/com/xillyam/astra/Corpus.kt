// ASTRA-ENTRAINEMENT
package com.xillyam.astra

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Corpus d'entrainement local et persistant : chaque phrase envoyee a Astra y est enregistree une fois
 * (les doublons sont ecartes). Chaque entree compte ses passages d'apprentissage : tant qu'elle n'a pas
 * atteint PASSES_CIBLE, elle est dans la file d'attente.
 */
object Corpus {
    class Entree(val id: Long, val hash: String, val texte: String, var passes: Int, val ts: Long)

    class Compte(val total: Int, val aApprendre: Int, val appris: Int, val doublons: Int)

    const val PASSES_CIBLE = 4
    private const val MAX_ENTREES = 20000

    private val entrees = ArrayList<Entree>()
    private val empreintes = HashSet<String>()
    private var charge = false
    private var sale = false
    private var doublons = 0
    private var prochainId = 1L
    private val hasard = java.util.Random()

    private val SECRET = Regex(
        "(mot de passe|password|code pin|\\bpin\\b|\\bcode\\b.*\\d|\\biban\\b|carte bancaire|\\bcvv\\b|cryptogramme|\\bpuk\\b)",
        RegexOption.IGNORE_CASE
    )

    private fun dossier(ctx: Context): File = File(ctx.filesDir, "entrainement").apply { mkdirs() }
    private fun fichier(ctx: Context) = File(dossier(ctx), "corpus.tsv")
    private fun fichierDoublons(ctx: Context) = File(dossier(ctx), "doublons.txt")

    private fun ligne(e: Entree): String = e.id.toString() + "\t" + e.hash + "\t" + e.passes + "\t" + e.ts + "\t" + e.texte + "\n"

    @Synchronized
    private fun charger(ctx: Context) {
        if (charge) return
        charge = true
        try {
            val f = fichier(ctx)
            if (f.exists()) {
                f.forEachLine { l ->
                    val p = l.split("\t", limit = 5)
                    if (p.size == 5) {
                        val id = p[0].toLongOrNull()
                        val ps = p[2].toIntOrNull()
                        val ts = p[3].toLongOrNull()
                        if (id != null && ps != null && ts != null && empreintes.add(p[1])) {
                            entrees.add(Entree(id, p[1], p[4], ps, ts))
                            if (id >= prochainId) prochainId = id + 1
                        }
                    }
                }
            }
            val fd = fichierDoublons(ctx)
            if (fd.exists()) doublons = fd.readText().trim().toIntOrNull() ?: 0
        } catch (e: Exception) {
            android.util.Log.e("Astra", "corpus : lecture", e)
        }
    }

    private fun nettoyerTexte(brut: String): String? {
        val t = brut.replace(Regex("\\s+"), " ").trim()
        if (t.length < 8 || t.length > 500) return null
        if (t.split(" ").size < 2) return null
        if (SECRET.containsMatchIn(t)) return null
        if (Regex("\\d{6,}").containsMatchIn(t)) return null
        if (t.contains("@")) return null
        return t
    }

    private fun empreinte(t: String): String? {
        val n = Normaliser.nettoyer(t)
        if (n.length < 4) return null
        val h = MessageDigest.getInstance("SHA-256").digest(n.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (i in 0 until 8) sb.append(String.format("%02x", h[i]))
        return sb.toString()
    }

    /** Enregistre une phrase. Vrai si c'est une nouvelle donnee (pas un doublon, pas ecartee). */
    fun noter(ctx: Context, brut: String): Boolean {
        val nouveau = ajouter(ctx.applicationContext, brut)
        if (nouveau) Entrainement.nouvelleDonnee(ctx.applicationContext)
        return nouveau
    }

    @Synchronized
    private fun ajouter(ctx: Context, brut: String): Boolean {
        val t = nettoyerTexte(brut) ?: return false
        val h = empreinte(t) ?: return false
        charger(ctx)
        if (empreintes.contains(h)) {
            doublons++
            try { fichierDoublons(ctx).writeText(doublons.toString()) } catch (e: Exception) { }
            return false
        }
        val e = Entree(prochainId++, h, t, 0, System.currentTimeMillis())
        entrees.add(e)
        empreintes.add(h)
        try { fichier(ctx).appendText(ligne(e)) } catch (x: Exception) { android.util.Log.e("Astra", "corpus : ecriture", x) }
        if (entrees.size > MAX_ENTREES) elaguer(ctx)
        return true
    }

    // Garde les plus recentes ; supprime d'abord les anciennes deja apprises
    private fun elaguer(ctx: Context) {
        val trop = entrees.size - MAX_ENTREES
        val vieux = entrees.filter { it.passes >= PASSES_CIBLE }.sortedBy { it.id }.take(trop)
        for (v in vieux) {
            entrees.remove(v)
            empreintes.remove(v.hash)
        }
        sale = true
        sauver(ctx)
    }

    @Synchronized
    fun compter(ctx: Context): Compte {
        charger(ctx)
        var ap = 0
        for (e in entrees) if (e.passes >= PASSES_CIBLE) ap++
        return Compte(entrees.size, entrees.size - ap, ap, doublons)
    }

    /**
     * Prochain mini-batch : d'abord ce qui n'est pas encore appris (le moins vu en premier),
     * complete par quelques textes deja appris (rejeu) pour ne pas les oublier.
     */
    @Synchronized
    fun prochainLot(ctx: Context, taille: Int): List<Entree> {
        charger(ctx)
        val neuves = entrees.filter { it.passes < PASSES_CIBLE }.sortedWith(compareBy({ it.passes }, { it.id })).take(taille)
        if (neuves.isEmpty()) return emptyList()
        val lot = ArrayList<Entree>(neuves)
        val rejeux = minOf(taille - lot.size, maxOf(1, taille / 4))
        if (rejeux > 0) {
            val appris = entrees.filter { it.passes >= PASSES_CIBLE }
            var essais = 0
            var pris = 0
            while (pris < rejeux && appris.isNotEmpty() && essais < 20) {
                essais++
                val e = appris[hasard.nextInt(appris.size)]
                if (!lot.contains(e)) {
                    lot.add(e)
                    pris++
                }
            }
        }
        return lot
    }

    @Synchronized
    fun marquer(lot: List<Entree>) {
        for (e in lot) if (e.passes < 99) e.passes++
        sale = true
    }

    /** Ecriture atomique : fichier temporaire puis renommage. */
    @Synchronized
    fun sauver(ctx: Context) {
        if (!sale) return
        try {
            val f = fichier(ctx)
            val tmp = File(f.parentFile, "corpus.tmp")
            tmp.bufferedWriter().use { w -> for (e in entrees) w.write(ligne(e)) }
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
            sale = false
        } catch (e: Exception) {
            android.util.Log.e("Astra", "corpus : sauvegarde", e)
        }
    }

    /** Remet tous les passages a zero (apres une reinitialisation du modele) : tout redevient a apprendre. */
    @Synchronized
    fun toutReapprendre(ctx: Context) {
        charger(ctx)
        for (e in entrees) e.passes = 0
        sale = true
        sauver(ctx)
    }
}
