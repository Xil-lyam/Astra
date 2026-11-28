package com.xillyam.astra

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Les notifications arrivent par AstraNotif.kt. Tout reste en memoire, rien n'est ecrit sur le telephone.
object LireMessages {
    class Msg(val appli: String, val qui: String, val texte: String, val quand: Long)

    @Volatile var lu = false
    private val tampon = ArrayList<Msg>()
    private val PAQUETS = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp",
        "com.facebook.orca" to "Messenger",
        "com.facebook.mlite" to "Messenger"
    )

    @Synchronized
    private fun ajouter(m: Msg) {
        val dup = tampon.any {
            it.appli == m.appli && it.qui == m.qui && it.texte == m.texte && Math.abs(it.quand - m.quand) < 2000
        }
        if (dup) return
        tampon.add(m)
        while (tampon.size > 60) tampon.removeAt(0)
    }

    @Synchronized
    private fun copie(): List<Msg> = ArrayList(tampon)

    private fun bruit(m: Msg): Boolean {
        val t = AstraAccess.norm(m.texte)
        val q = AstraAccess.norm(m.qui)
        if (t.isEmpty()) return true
        if (Regex("^\\d+ (new |nouveaux )?messages?").containsMatchIn(t)) return true
        if (t.contains("verification des nouveaux messages") || t.contains("checking for new messages")) return true
        if (q == "whatsapp" || q == "messenger") return true
        return false
    }

    @Suppress("DEPRECATION")
    fun noter(sbn: StatusBarNotification) {
        val appli = PAQUETS[sbn.packageName] ?: return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val ex = n.extras ?: return
        val titre = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val texte = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val liste = ArrayList<Msg>()
        val arr = ex.getParcelableArray("android.messages")
        if (arr != null) {
            for (p in arr) {
                val b = p as? Bundle ?: continue
                val t = b.getCharSequence("text")?.toString()?.trim() ?: continue
                if (t.isEmpty()) continue
                val s = b.getCharSequence("sender")?.toString()?.trim()
                val h = b.getLong("time", 0L)
                liste.add(Msg(appli, if (s.isNullOrEmpty()) titre else s, t, if (h > 0) h else sbn.postTime))
            }
        }
        if (liste.isEmpty()) {
            if (texte.isEmpty() || titre.isEmpty()) return
            liste.add(Msg(appli, titre, texte, sbn.postTime))
        }
        for (m in liste) if (!bruit(m)) ajouter(m)
    }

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

    // Tous les mots du nom demande doivent retrouver un mot du contact (tolerance d'une lettre).
    private fun proche(nom: String, cible: String): Boolean {
        if (nom.isEmpty() || cible.isEmpty()) return false
        val mots = nom.split(" ")
        return cible.split(" ").all { mc ->
            mots.any { mn ->
                mn == mc || (mc.length >= 3 && mn.startsWith(mc)) ||
                    (mn.length >= 4 && mc.length >= 4 && dist(mn, mc) <= 1)
            }
        }
    }

    private fun cleNum(n: String): String {
        val d = n.filter { it.isDigit() }
        return if (d.length > 9) d.takeLast(9) else d
    }

    private fun numeros(ctx: Context, cible: String): List<String>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val r = ArrayList<String>()
        val c = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        ) ?: return r
        c.use {
            while (it.moveToNext()) {
                val nom = AstraAccess.norm(it.getString(0) ?: "")
                if (proche(nom, cible)) {
                    val k = cleNum(it.getString(1) ?: "")
                    if (k.isNotEmpty() && !r.contains(k)) r.add(k)
                }
            }
        }
        return r
    }

    private fun nomDe(ctx: Context, num: String): String {
        if (num.isEmpty()) return "un inconnu"
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return num
        try {
            val u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num))
            ctx.contentResolver.query(u, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) return it.getString(0) ?: num
            }
        } catch (e: Exception) { }
        return num
    }

    private fun lireSms(ctx: Context): ArrayList<Msg> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("sms")
        }
        val r = ArrayList<Msg>()
        val c = ctx.contentResolver.query(
            Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"),
            null, null, "date DESC LIMIT 300"
        ) ?: return r
        c.use {
            while (it.moveToNext()) {
                val corps = (it.getString(1) ?: "").trim()
                if (corps.isNotEmpty()) r.add(Msg("SMS", it.getString(0) ?: "", corps, it.getLong(2)))
            }
        }
        return r
    }

    private fun ecouteActive(ctx: Context): Boolean {
        val s = android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(ctx.packageName)
    }

    private fun quand(t: Long): String {
        val s = (System.currentTimeMillis() - t) / 1000
        return when {
            s < 60 -> "à l'instant"
            s < 3600 -> "il y a " + (s / 60) + (if (s / 60 == 1L) " minute" else " minutes")
            s < 86400 -> "il y a " + (s / 3600) + (if (s / 3600 == 1L) " heure" else " heures")
            else -> "le " + SimpleDateFormat("EEEE d MMMM 'à' HH 'heures' mm", Locale.FRENCH).format(Date(t))
        }
    }

    private fun heure(t: Long): String {
        val jour = SimpleDateFormat("yyyyMMdd", Locale.FRENCH)
        val meme = jour.format(Date(t)) == jour.format(Date())
        return SimpleDateFormat(if (meme) "HH:mm" else "dd/MM HH:mm", Locale.FRENCH).format(Date(t))
    }

    private fun nettoyer(t: String): String =
        t.replace(Regex("https?://\\S+"), "un lien")
            .replace(Regex("[\\p{So}\\p{Cs}\\u200d\\uFE0F]"), "")
            .replace(Regex("\\s+"), " ").trim()

    fun lire(ctx: Context, contact: String, nombre: Int, appli: String): String {
        lu = true
        val n = if (nombre <= 0) 2 else nombre.coerceIn(1, 5)
        val a = AstraAccess.norm(appli)
        val me0 = a.contains("messenger") || a.contains("facebook")
        val wa0 = a.contains("whatsapp")
        val sms0 = a.contains("sms") || a.contains("texto") || (a.contains("message") && !me0)
        val tout = a.isEmpty() || (!me0 && !wa0 && !sms0)
        val sms = tout || sms0
        val wa = tout || wa0
        val me = tout || me0
        val cible = AstraAccess.norm(contact)
        val liste = ArrayList<Msg>()
        var smsRefuse = false
        var contactsRefuses = false

        if (sms) {
            val tous = try { lireSms(ctx) } catch (e: SecurityException) { smsRefuse = true; ArrayList<Msg>() }
            if (cible.isEmpty()) {
                liste.addAll(tous)
            } else if (!smsRefuse) {
                val nums = numeros(ctx, cible)
                if (nums == null) contactsRefuses = true
                else liste.addAll(tous.filter { m -> nums.contains(cleNum(m.qui)) })
            }
        }
        if (wa || me) {
            for (m in copie()) {
                val ok = (m.appli == "WhatsApp" && wa) || (m.appli == "Messenger" && me)
                if (!ok) continue
                if (cible.isNotEmpty()) {
                    val debut = AstraAccess.norm(m.texte.substringBefore(":", ""))
                    if (!proche(AstraAccess.norm(m.qui), cible) && !proche(debut, cible)) continue
                }
                liste.add(m)
            }
        }

        if (liste.isEmpty()) {
            if (smsRefuse && !wa && !me) return "Autorise d'abord les SMS pour Astra dans les réglages de l'application."
            if (contactsRefuses && !wa && !me) return "Autorise d'abord les contacts pour Astra dans les réglages de l'application."
            var m = "Je n'ai trouvé aucun message" + (if (cible.isEmpty()) "" else " de " + contact.trim()) + "."
            if (wa || me) {
                m += if (!ecouteActive(ctx)) " Active l'accès aux notifications pour Astra pour que je lise WhatsApp et Messenger."
                else " Pour WhatsApp et Messenger, je ne vois que les messages arrivés depuis qu'Astra tourne."
            }
            return m
        }

        val choisis = liste.sortedByDescending { it.quand }.take(n)
        val carte = StringBuilder()
        val voix = StringBuilder()
        if (choisis.size > 1) voix.append("Voici tes ").append(choisis.size).append(" derniers messages. ")
        for ((i, m) in choisis.withIndex()) {
            val qui = if (m.appli == "SMS") nomDe(ctx, m.qui) else m.qui
            carte.append(qui).append(" (").append(m.appli).append(", ").append(heure(m.quand)).append(")\n")
                .append(m.texte.take(500))
            if (i < choisis.size - 1) carte.append("\n\n")
            voix.append("Message de ").append(qui)
                .append(if (m.appli == "SMS") " par SMS, " else " sur " + m.appli + ", ")
                .append(quand(m.quand)).append(" : ")
                .append(nettoyer(m.texte).take(350)).append(". ")
        }
        if (smsRefuse) voix.append("Les SMS ne sont pas autorisés pour Astra.")
        Cartes.poser("MESSAGES", carte.toString())
        return voix.toString().trim()
    }
}
