package com.xillyam.astra

import android.content.Context
import android.content.Intent

object WhatsApp {
    @Volatile private var occupe = false

    private fun ouvrir(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage("com.whatsapp") ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        return true
    }

    private fun retour(ctx: Context) {
        try {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            ctx.startActivity(i)
        } catch (e: Exception) { }
    }

    private fun lancer(ctx: Context, travail: (AstraAccess) -> String): String {
        if (occupe) return "Une seconde, je n'ai pas fini."
        val acc = AstraAccess.instance ?: return "L'accessibilité n'est pas activée."
        occupe = true
        try {
            if (!ouvrir(ctx)) return "WhatsApp n'est pas installé."
            val r = try {
                travail(acc)
            } catch (e: Exception) {
                Journal.ajouter("[whatsapp] " + e.javaClass.simpleName)
                "Je n'ai pas réussi dans WhatsApp."
            }
            retour(ctx)
            return r
        } finally {
            occupe = false
        }
    }

    fun envoyer(ctx: Context, contact: String, message: String): String =
        lancer(ctx) { it.envoyerWhatsApp(Noms.exact(ctx, contact), message) }

    fun statut(ctx: Context): String =
        lancer(ctx) { it.vuesStatut() }
}
