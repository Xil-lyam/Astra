package com.xillyam.astra

import android.content.Context

object Envoi {
    private val APPLI = Regex("(?: (?:par|sur|en|via))? (sms|texto|messenger)\\b")
    private val CMD = Regex("^(?:envoie|envoyer|ecris|ecrire)(?: un| une)?(?: message)? (?:a |au )(.+?)(?: (?:que|qu|disant|pour dire) (.+))?$")

    fun repondre(ctx: Context, n: String): String? {
        try {
            if (n.length > 200 || n.contains("whatsapp") || n.contains("photo")) return null
            val a = APPLI.find(n) ?: return null
            val sms = a.groupValues[1] != "messenger"
            val sans = n.replaceFirst(a.value, "")
            val m = CMD.find(sans) ?: return null
            val contact = m.groupValues[1].trim()
            if (contact.isEmpty() || contact.split(" ").size > 3) return null
            return Messagerie.demarrer(ctx, Souvenir.contact(ctx, contact), m.groupValues[2].trim(), sms)
        } catch (e: Exception) { }
        return null
    }
}
