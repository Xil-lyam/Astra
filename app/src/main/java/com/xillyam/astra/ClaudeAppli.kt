package com.xillyam.astra

import android.content.Context
import android.content.Intent

object ClaudeAppli {
    private const val PAQUET = "com.anthropic.claude"
    @Volatile var enCours = false
    @Volatile var debutTache = 0L
    @Volatile var question = ""

    private fun versAstra(ctx: Context) {
        val b = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        ctx.startActivity(b)
    }

    fun demarrer(ctx: Context, demande: String): String {
        if (demande.isBlank()) return "Que dois-je écrire dans Claude ?"
        if (ChatGpt.occupe) return "Je suis déjà en train d'écrire dans une appli."
        if (enCours && System.currentTimeMillis() - debutTache < 90000) return "Claude travaille déjà sur une tâche."
        val acc = AstraAccess.instance
            ?: return "Il faut activer l'accessibilité d'Astra dans les paramètres."
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUET)
            ?: return "L'appli Claude n'est pas installée."
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        ChatGpt.occupe = true
        val q = demande.trim()
        question = q
        Thread {
            var rep = "C'est envoyé à Claude. Je te préviens quand il a fini."
            debutTache = System.currentTimeMillis()
            try {
                acc.envoyerClaude(q)
                enCours = true
            } catch (e: IllegalStateException) {
                rep = e.message ?: "Je n'ai pas pu écrire dans Claude."
            } catch (e: Exception) {
                Journal.ajouter("[claude] " + e.javaClass.simpleName)
                rep = "Je n'ai pas pu écrire dans Claude."
            }
            try { versAstra(ctx) } catch (e: Exception) { }
            ChatGpt.occupe = false
            AstraService.voix?.invoke(rep)
        }.start()
        return "J'écris dans Claude."
    }

    private fun court(t: String): String {
        if (t.length <= 350) return t
        val c = t.take(350)
        val p = c.lastIndexOf('.')
        return if (p > 100) c.substring(0, p + 1) else c
    }

    fun retour(ctx: Context): String {
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUET) ?: return ""
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        val acc = AstraAccess.instance ?: return ""
        val fini = try { acc.claudeTermine() } catch (e: Exception) { null }
        return when (fini) {
            true -> { enCours = false; val r = try { acc.lireClaude(question) } catch (e: Exception) { "" }; if (r.isBlank()) "Claude a fini." else "Réponse de Claude : " + court(r) }
            false -> "Claude travaille encore, je te préviens."
            null -> ""
        }
    }

    fun etat(ctx: Context): String {
        if (!enCours) return "Je n'ai aucune tâche en cours dans Claude."
        if (ChatGpt.occupe) return "Je suis occupée, redemande dans un instant."
        if (AstraAccess.instance == null) return "Il faut activer l'accessibilité d'Astra dans les paramètres."
        ChatGpt.occupe = true
        Thread {
            var rep = "Je n'arrive pas à voir Claude."
            try {
                val s = retour(ctx)
                if (s.isNotEmpty()) rep = s
            } catch (e: Exception) { Journal.erreur("retour claude", e) }
            ChatGpt.occupe = false
            AstraService.voix?.invoke(rep)
        }.start()
        return "Je regarde Claude."
    }
}
