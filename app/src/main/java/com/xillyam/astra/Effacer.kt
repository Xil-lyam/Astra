package com.xillyam.astra

import android.content.Context

// Retient le dernier message envoye par Astra (en memoire seulement) pour pouvoir l'effacer.
object Effacer {
    @Volatile private var appli = ""
    @Volatile private var contact = ""
    @Volatile private var texte = ""
    @Volatile private var quand = 0L

    fun noter(a: String, c: String, m: String) {
        appli = a
        contact = c
        texte = m
        quand = System.currentTimeMillis()
    }

    fun effacer(ctx: Context): String {
        if (appli.isEmpty() || System.currentTimeMillis() - quand > 600000) {
            return "Je n'ai rien envoyé récemment à effacer."
        }
        if (appli == "SMS") return "Je ne peux pas effacer un SMS déjà envoyé."
        val acc = AstraAccess.instance ?: return "L'accessibilité d'Astra n'est pas activée."
        val pkg = if (appli == "WhatsApp") "com.whatsapp" else "com.facebook.orca"
        val r = acc.effacerDernier(pkg, contact, texte)
        if (r.startsWith("Message effacé")) {
            appli = ""
            texte = ""
        }
        return r
    }
}
