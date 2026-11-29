package com.xillyam.astra

import android.content.Context

object Demande {
    private const val APP = "(?:chat ?g\\.? ?p\\.? ?t|chat ?j\\.? ?p\\.? ?t|tchat ?g\\.? ?p\\.? ?t|gpt|jpt|claude|cloud)"
    private const val VERBES = "demande|demander|interroge|interroger|questionne|pose la question|pose une question|pose cette question|pose ca|pose|va demander|dis|ecris|ecrire|envoie ca|envoie"
    private val CMD = Regex("^(?:(?:a|au|sur) (chatgpt|gpt|claude)\\b|(?:" + VERBES + ")(?: a| au| sur| dans| avec)? (chatgpt|gpt|claude)\\b)")
    private val APPRX = Regex("(?i)" + APP)
    private val QAPP = Regex("(?i)" + APP + "[ ,:]*(?:de |d['’]|que |qu['’]|si )?(.+)$")
    private val SUITE = Regex("(?i)^(.+?)[ ,]+(?:puis|et ensuite|ensuite|et puis|et aussi|et)[ ,]+(?:(?:à|a|au|sur|dans)[ ]+)?(" + APP + ")[ ,:]*(?:de |d['’]|que |qu['’]|si )?(.+)$")
    private val ETAT = Regex("\\bclaude\\b.*\\b(?:a fini|a termine|a repondu|ou en est)\\b|\\b(?:ou en est|etat de|reponse de) claude\\b")

    private fun appli(s: String): String =
        if (Regex("(?i)claude|cloud").containsMatchIn(s)) "claude" else "chatgpt"

    private fun lancer(ctx: Context, app: String, q: String): String =
        if (q.length < 3) "Que dois-je demander ?"
        else if (app == "claude") ClaudeAppli.demarrer(ctx, q) else ChatGpt.demarrer(ctx, q)

    fun repondre(ctx: Context, n: String, brut: String): String? {
        try {
            if (n.length > 300) return null
            if (n.length < 60 && ETAT.containsMatchIn(n) && !CMD.containsMatchIn(n)) return ClaudeAppli.etat(ctx)
            val m = CMD.find(n) ?: return null
            val s = SUITE.find(brut)
            if (s != null && APPRX.containsMatchIn(s.groupValues[1]) && appli(s.groupValues[1]) != appli(s.groupValues[2])) {
                val q1 = QAPP.find(s.groupValues[1])?.groupValues?.get(1)?.trim() ?: ""
                val q2 = s.groupValues[3].trim()
                val r1 = lancer(ctx, appli(s.groupValues[1]), q1)
                val r2 = lancer(ctx, appli(s.groupValues[2]), q2)
                return r1 + " " + r2
            }
            val app = appli(m.groupValues[1].ifEmpty { m.groupValues[2] })
            val q = QAPP.find(brut)?.groupValues?.get(1)?.trim() ?: n.substring(m.value.length).trim()
            return lancer(ctx, app, q)
        } catch (e: Exception) { }
        return null
    }
}
