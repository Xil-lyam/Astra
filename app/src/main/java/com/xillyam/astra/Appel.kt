package com.xillyam.astra

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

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
        return 9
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
        val num = chiffres(numero)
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
