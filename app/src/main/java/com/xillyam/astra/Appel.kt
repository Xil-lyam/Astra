package com.xillyam.astra

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import java.text.Normalizer

object Appel {
    private class Cible(val nom: String, val numero: String, val mobile: Boolean)

    @Volatile private var attente: Cible? = null
    @Volatile private var depuis = 0L

    private val URGENCES = setOf("15", "17", "18", "112", "114", "115", "911", "999", "000")

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + (if (a[i - 1] == b[j - 1]) 0 else 1))
                prev = tmp
            }
        }
        return d[b.length]
    }

    private fun score(n: String, cible: String): Int {
        if (n == cible) return 0
        if (cible.length >= 3 && (n.contains(cible) || (n.length >= 3 && cible.contains(n)))) return 1
        val mc = cible.split(" ")[0]
        val tol = if (mc.length <= 4) 1 else 2
        for (m in n.split(" ")) {
            if (m.length >= 2 && lev(m, mc) <= tol) return 2
        }
        for (m in n.split(" ")) {
            if (m.length >= 2 && Phonetique.proche(m, mc)) return 3
        }
        return 9
    }

    private val UN = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9)
    private val DIX = mapOf("dix" to 10, "onze" to 11, "douze" to 12, "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16)
    private val DIZ = mapOf("vingt" to 20, "vingts" to 20, "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60)
    private val SUITE = setOf("sept", "huit", "neuf")

    private fun vingt(t: String?): Boolean = t == "vingt" || t == "vingts"

    // Lit un numero dit en francais : chaque nombre dit est ecrit tel quel, puis tout est colle.
    // « zero dix-neuf quatre cent trente quatre-vingt-dix » -> 01943090
    private fun parserNumero(s: String): String {
        val brut = s.trim()
        val sans = Normalizer.normalize(brut.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        val connus = UN.keys + DIX.keys + DIZ.keys + setOf("zero", "cent", "plus")
        val w = ArrayList<String>()
        for (t in sans.split(Regex("[^a-z0-9]+"))) {
            if (t.isEmpty() || t == "et") continue
            w.add(if (t !in connus && t.endsWith("s") && t.dropLast(1) in connus) t.dropLast(1) else t)
        }
        val plus = brut.startsWith("+") || w.firstOrNull() == "plus"
        val sb = StringBuilder()
        var i = 0
        while (i < w.size) {
            val t = w[i]
            if (t.all { it.isDigit() }) { sb.append(t); i++; continue }
            if (t == "zero") { sb.append("0"); i++; continue }
            var v = -1
            var j = i
            val u0 = UN[t] ?: 0
            if (u0 >= 2 && w.getOrNull(j + 1) == "cent") { v = u0 * 100; j += 2 }
            else if (t == "cent") { v = 100; j += 1 }
            val x = w.getOrNull(j)
            val y = w.getOrNull(j + 1)
            val z = w.getOrNull(j + 2)
            var tail = -1
            var n = 0
            if (x == "quatre" && vingt(y)) {
                tail = 80; n = 2
                if (z != null && z in DIX) {
                    tail += DIX[z]!!; n = 3
                    val b = w.getOrNull(j + 3)
                    if (z == "dix" && b != null && b in SUITE) { tail += UN[b]!!; n = 4 }
                } else if (z != null && z in UN) { tail += UN[z]!!; n = 3 }
            } else if (x != null && x in DIZ) {
                tail = DIZ[x]!!; n = 1
                if (x == "soixante" && y != null && y in DIX) {
                    tail += DIX[y]!!; n = 2
                    if (y == "dix" && z != null && z in SUITE) { tail += UN[z]!!; n = 3 }
                } else if (y != null && y in UN && !(y == "quatre" && vingt(z))) { tail += UN[y]!!; n = 2 }
            } else if (x != null && x in DIX) {
                tail = DIX[x]!!; n = 1
                if (x == "dix" && y != null && y in SUITE) { tail += UN[y]!!; n = 2 }
            } else if (x != null && x in UN) { tail = UN[x]!!; n = 1 }
            if (v >= 0 || tail >= 0) {
                sb.append((if (v >= 0) v else 0) + (if (tail >= 0) tail else 0))
                i = j + n
            } else {
                i++
            }
        }
        return (if (plus && sb.isNotEmpty()) "+" else "") + sb.toString()
    }

    private fun chiffres(s: String): String {
        val plus = s.trim().startsWith("+")
        val d = s.filter { it.isDigit() }
        return if (plus && d.isNotEmpty()) "+" + d else d
    }

    private fun lireNumero(n: String): String {
        val d = n.removePrefix("+")
        val g = d.chunked(2).joinToString(" ")
        return if (n.startsWith("+")) "plus " + g else g
    }

    private fun contacts(ctx: Context): List<Cible> {
        val l = ArrayList<Cible>()
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return l
        val c = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE
            ), null, null, null
        ) ?: return l
        c.use {
            while (it.moveToNext()) {
                val nom = it.getString(0) ?: continue
                val num = chiffres(it.getString(1) ?: "")
                if (num.isEmpty()) continue
                l.add(Cible(nom, num, it.getInt(2) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE))
            }
        }
        return l
    }

    fun demarrer(ctx: Context, contact: String, numero: String): String {
        attente = null
        val cible: Cible
        val num = chiffres(parserNumero(numero))
        if (num.isNotEmpty()) {
            val nu = num.removePrefix("+")
            if (nu.length < 8 || nu.length > 15) return "Ce numéro n'a pas l'air complet, peux-tu le répéter ?"
            cible = Cible(lireNumero(num), num, true)
        } else {
            if (contact.isBlank()) return "Qui dois-je appeler ?"
            if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
                return "Je n'ai pas accès à tes contacts."
            val cn = AstraAccess.norm(contact)
            val sc = contacts(ctx).map { Pair(it, score(AstraAccess.norm(it.nom), cn)) }.filter { it.second < 9 }
            if (sc.isEmpty()) return "Je ne trouve pas " + contact + " dans tes contacts."
            val best = sc.minOf { it.second }
            val ex = sc.filter { it.second == best }.map { it.first }
            val noms = ex.map { it.nom }.distinct()
            if (noms.size > 1) return "Lequel : " + noms.take(3).joinToString(", ") + " ?"
            cible = ex.firstOrNull { it.mobile } ?: ex[0]
        }
        if (cible.numero.removePrefix("+") in URGENCES)
            return "Je n'appelle pas les numéros d'urgence."
        attente = cible
        depuis = System.currentTimeMillis()
        return "J'appelle " + cible.nom + ". Dis oui pour confirmer."
    }

    fun confirmer(ctx: Context): String {
        val c = attente
        if (c == null || System.currentTimeMillis() - depuis > 60000) {
            attente = null
            return "Je n'ai aucun appel en attente."
        }
        attente = null
        val uri = Uri.parse("tel:" + Uri.encode(c.numero))
        return try {
            if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                ctx.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "J'appelle " + c.nom + "."
            } else {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Je n'ai pas l'autorisation d'appeler, j'ouvre le clavier."
            }
        } catch (e: Exception) {
            Journal.ajouter("[appel] " + e.javaClass.simpleName)
            "Je n'ai pas pu lancer l'appel."
        }
    }

    fun annuler(): String {
        attente = null
        return "D'accord, j'annule l'appel."
    }
}
