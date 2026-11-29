package com.xillyam.astra

import android.content.Context

object Demande {
    private val CMD = Regex("^(?:demande|pose la question|pose une question)(?: a| au)? (chat ?gpt|chat g p t|chat jpt|chat j p t|claude)\\b")
    private val BRUT = Regex("(?i)(?:chat ?gpt|chat g\\.? ?p\\.? ?t|chat j\\.? ?p\\.? ?t|claude)[ ,:]*(?:de |d['’]|que |qu['’]|si )?(.+)$")

    fun repondre(ctx: Context, n: String, brut: String): String? {
        try {
            if (n.length > 300) return null
            val m = CMD.find(n) ?: return null
            var q = BRUT.find(brut)?.groupValues?.get(1)?.trim() ?: n.substring(m.value.length).trim()
            if (q.length < 3) return "Que dois-je demander ?"
            return if (m.groupValues[1] == "claude") ClaudeAppli.demarrer(ctx, q) else ChatGpt.demarrer(ctx, q)
        } catch (e: Exception) { }
        return null
    }
}
