package com.xillyam.astra

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.telephony.SmsManager

object Sms {
    private class Res(val num: String? = null, val nom: String = "", val erreur: String? = null)

    private fun autorise(ctx: Context, p: String): Boolean =
        ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun trouver(ctx: Context, saisi: String): Res {
        val s = saisi.trim()
        if (s.any { it.isDigit() } && s.none { it.isLetter() } && s.count { it.isDigit() } >= 8) {
            return Res(s.filter { it.isDigit() || it == '+' }, s)
        }
        if (!autorise(ctx, Manifest.permission.READ_CONTACTS)) {
            return Res(erreur = "Il faut autoriser les contacts pour Astra dans les réglages.")
        }
        val cible = AstraAccess.norm(s)
        if (cible.isEmpty()) return Res(erreur = "Je n'ai pas compris le nom.")
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible
        val exacts = LinkedHashMap<String, String>()
        val proches = LinkedHashMap<String, String>()
        val tous = LinkedHashMap<String, String>()
        val c = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ), null, null, null
        )
        c?.use {
            while (it.moveToNext()) {
                val nom = it.getString(0) ?: continue
                val num = it.getString(1) ?: continue
                val nn = AstraAccess.norm(nom)
                if (!tous.containsKey(nom)) tous[nom] = num
                if (nn == cible) {
                    if (!exacts.containsKey(nom)) exacts[nom] = num
                } else if (nn.contains(cible) || nn.split(" ").any { w -> w.startsWith(mot) }) {
                    if (!proches.containsKey(nom)) proches[nom] = num
                }
            }
        }
        var liste = if (exacts.isNotEmpty()) exacts else proches
        if (liste.isEmpty() && mot.length >= 3) {
            val seuil = if (mot.length >= 6) 2 else 1
            var mini = 99
            val flous = LinkedHashMap<String, String>()
            for ((nom, num) in tous) {
                val d = AstraAccess.norm(nom).split(" ").minOfOrNull { w -> distance(w, mot) } ?: 99
                if (d > seuil) continue
                if (d < mini) { mini = d; flous.clear() }
                if (d == mini) flous[nom] = num
            }
            liste = flous
        }
        if (liste.isEmpty()) return Res(erreur = "Je ne trouve pas " + s + " dans tes contacts.")
        if (liste.size > 1) {
            return Res(erreur = "J'ai plusieurs contacts : " + liste.keys.take(3).joinToString(", ") + ". Précise le nom.")
        }
        val e = liste.entries.first()
        return Res(e.value.filter { it.isDigit() || it == '+' }, e.key)
    }

    private fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val k = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + k)
            }
        }
        return d[a.length][b.length]
    }

    fun envoyer(ctx: Context, contact: String, message: String): String {
        if (!autorise(ctx, Manifest.permission.SEND_SMS)) {
            return "Il faut autoriser l'envoi de SMS pour Astra dans les réglages."
        }
        val r = trouver(ctx, contact)
        if (r.erreur != null) {
            Journal.ajouter("[sms] " + r.erreur)
            return r.erreur
        }
        val num = r.num ?: return "Je n'ai pas de numéro."
        val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        }
        val parts = sm.divideMessage(message)
        sm.sendMultipartTextMessage(num, null, parts, null, null)
        return "SMS envoyé à " + r.nom + "."
    }
}
