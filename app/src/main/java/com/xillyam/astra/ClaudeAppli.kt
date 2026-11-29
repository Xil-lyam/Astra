package com.xillyam.astra

import android.content.Context
import android.content.Intent

object ClaudeAppli {
    private const val PAQUET = "com.anthropic.claude"
    @Volatile var enCours = false
    @Volatile var debutTache = 0L
    @Volatile var question = ""
    @Volatile var attente = ""
    @Volatile var lireAuto = false

    private fun versAstra(ctx: Context) {
        val b = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        ctx.startActivity(b)
    }

    fun demarrer(ctx: Context, demande: String): String {
        if (demande.isBlank()) return "Que dois-je écrire dans Claude ?"
        if (ChatGpt.occupe) { attente = demande.trim(); return "D'accord, je l'écris dans Claude dès que ChatGPT a fini." }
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
                enCours = true; if (lireAuto) { lireAuto = false; rep = attendreEtLire(ctx) }
            } catch (e: IllegalStateException) {
                rep = e.message ?: "Je n'ai pas pu écrire dans Claude."
            } catch (e: Exception) {
                Journal.ajouter("[claude] " + e.javaClass.simpleName)
                rep = "Je n'ai pas pu écrire dans Claude."
            }
            try { versAstra(ctx) } catch (e: Exception) { }; val qg = ChatGpt.attente; if (qg.isNotEmpty()) { ChatGpt.attente = ""; ChatGpt.occupe = false; AstraService.voix?.invoke(rep); ChatGpt.demarrer(ctx, qg); return@Thread }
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

    private fun attendreEtLire(ctx: Context): String {
        for (k in 0 until 30) {
            Thread.sleep(5000)
            val s = try { retour(ctx) } catch (e: Exception) { "" }
            if (s.startsWith("Réponse de Claude") || s == "Claude a fini.") return s
        }
        return "Claude travaille encore, demande-moi où il en est."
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
