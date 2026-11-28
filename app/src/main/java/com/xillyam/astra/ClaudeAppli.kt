package com.xillyam.astra

import android.content.Context
import android.content.Intent

object ClaudeAppli {
    private const val PAQUET = "com.anthropic.claude"

    fun demarrer(ctx: Context, demande: String): String {
        if (demande.isBlank()) return "Que dois-je écrire dans Claude ?"
        if (ChatGpt.occupe) return "Je suis déjà en train d'écrire dans une appli."
        val acc = AstraAccess.instance
            ?: return "Il faut activer l'accessibilité d'Astra dans les paramètres."
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUET)
            ?: return "L'appli Claude n'est pas installée."
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        ChatGpt.occupe = true
        val q = demande.trim()
        Thread {
            var rep = "C'est fini. Va voir Claude."
            var erreur = false
            try {
                acc.ecrireClaude(q)
            } catch (e: IllegalStateException) {
                rep = e.message ?: "Je n'ai pas pu écrire dans Claude."
                erreur = true
            } catch (e: Exception) {
                Journal.ajouter("[claude] " + e.javaClass.simpleName)
                rep = "Je n'ai pas pu écrire dans Claude."
                erreur = true
            }
            if (erreur) {
                try {
                    val b = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                    if (b != null) {
                        b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        ctx.startActivity(b)
                    }
                } catch (e: Exception) { }
            }
            ChatGpt.occupe = false
            AstraService.voix?.invoke(rep)
        }.start()
        return "J'écris dans Claude."
    }
}
