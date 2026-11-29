package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.util.Locale

object Envoi {
    private val APPLI = Regex("(?: (?:par|sur|en|via))? (sms|texto|messenger|whatsapp)\\b")
    private val CMD = Regex("^(?:envoie|envoyer|ecris|ecrire)(?: un| une)?(?: message)? (?:a |au )(.+?)(?: (?:que|qu|disant|pour dire) (.+))?$")
    private val QUE = Regex("(?i)\\b(?:que|qu['’ ]|disant|pour dire)\\s*(.+)$")

    private fun habituelle(ctx: Context, contact: String): String? {
        try {
            val s = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString("memoire", null) ?: return null
            val e = JSONObject(s).optJSONObject("usage")
                ?.optJSONObject(contact.trim().take(60).lowercase(Locale.FRENCH)) ?: return null
            var total = 0
            var nb = 0
            var best = ""
            val ks = e.keys()
            while (ks.hasNext()) {
                val a = ks.next()
                val v = e.optInt(a, 0)
                total += v
                if (v > nb) { nb = v; best = a }
            }
            if (total >= 3 && nb * 10 >= total * 7) return best
        } catch (e: Exception) { }
        return null
    }

    fun repondre(ctx: Context, n: String, brut: String): String? {
        try {
            if (n.length > 200 || n.contains("photo") || n.contains("chatgpt") || n.contains("claude")) return null
            var appli = ""
            var sans = n
            val a = APPLI.find(n)
            if (a != null) {
                appli = when (a.groupValues[1]) {
                    "messenger" -> "Messenger"
                    "whatsapp" -> "WhatsApp"
                    else -> "SMS"
                }
                sans = n.replaceFirst(a.value, "")
            }
            val m = CMD.find(sans) ?: return null
            val nom = m.groupValues[1].trim()
            if (nom.isEmpty() || nom.split(" ").size > 3) return null
            val contact = Souvenir.contact(ctx, nom)
            var msg = m.groupValues[2].trim()
            if (msg.isNotEmpty()) {
                val q = QUE.find(brut)
                if (q != null && q.groupValues[1].isNotBlank()) msg = q.groupValues[1].trim()
            }
            if (appli.isEmpty()) {
                appli = habituelle(ctx, contact)
                    ?: return "Précise l'appli, par exemple : envoie à " + nom + " par WhatsApp que j'arrive."
            }
            if (appli == "SMS") return Messagerie.demarrer(ctx, contact, msg, true)
            if (appli == "Messenger") return Messagerie.demarrer(ctx, contact, msg, false)
            if (appli == "WhatsApp") {
                if (msg.isEmpty()) return "Dis le message avec : écris à " + nom + " sur WhatsApp que ..."
                val r = WhatsApp.envoyer(ctx, contact, msg)
                try {
                    val t = r.lowercase(Locale.FRENCH)
                    if (t.contains("envoyé") && !t.contains(" pas ")) {
                        Memoire.compter(ctx, contact, "WhatsApp")
                        Effacer.noter("WhatsApp", contact, msg)
                    }
                } catch (e: Exception) { }
                return r
            }
        } catch (e: Exception) { }
        return null
    }
}
