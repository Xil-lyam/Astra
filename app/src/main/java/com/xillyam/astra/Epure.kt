package com.xillyam.astra

object Epure {
    private val PREFIXE = Regex("^(?:(?:astra|alors|bon|ok|euh|hey|dis|s il te plait|s il vous plait|stp|please|est ce que|est ce qu|tu peux|peux[ -]tu|pourrais[ -]tu|tu pourrais|pourriez[ -]vous|je voudrais|je veux|j aimerais|j ai besoin que tu|il faut que tu|vas[ -]y|va|me dire|me donner|donc)[ ,]+)+")
    private val SUFFIXE = Regex("(?:[ ,]+(?:s il te plait|s il vous plait|stp|please|merci|maintenant|tout de suite|astra))+$")
    private val CHATGPT = Regex("\\b(?:t?chatt?e?|shat) ?(?:g ?p ?t|j ?p ?t)\\b")
    private val GPT = Regex("\\b(?:gpt|jpt)\\b")
    private val WHATS = Regex("\\b(?:whats? ?ap+|wh?atsap+|ouatsap+|ouates ?app|wazap)\\b")
    private val SYN = listOf(
        Regex("^(?:telephone a|passe un coup de fil a|donne un coup de fil a|contacte|joins|joindre|sonne|passe un appel a|fais un appel a|fait un appel a) ") to "appelle ",
        Regex("^(?:demarre|execute) ") to "lance "
    )
    private val VERBES = listOf("envoie", "ecris", "appelle", "ouvre", "lance", "demande", "retiens", "oublie",
        "cherche", "interroge", "questionne", "allume", "eteins", "baisse", "monte", "memorise", "passe")
    private val DEMANDE = setOf("demande", "interroge", "questionne", "pose")
    private val PREP = setOf("a", "au", "sur", "dans", "avec")
    private val PREP2 = setOf("sur", "par", "via", "en", "dans")
    private val ALIAS = mapOf("cloud" to "claude", "clod" to "claude", "clode" to "claude", "claud" to "claude", "cloude" to "claude")

    private fun lev(a: String, b: String): Int {
        var p = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val c = IntArray(b.length + 1)
            c[0] = i
            for (j in 1..b.length) {
                c[j] = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            p = c
        }
        return p[b.length]
    }

    private fun corriger(t: String): String {
        val w = t.split(" ").toMutableList()
        if (w.isEmpty()) return t
        if (w[0].length >= 5) {
            for (v in VERBES) {
                if (w[0] != v && lev(w[0], v) == 1) { w[0] = v; break }
            }
        }
        val demande = w[0] in DEMANDE
        for (i in 1 until w.size) {
            val x = w[i]
            val prev = w[i - 1]
            if (demande && prev in PREP) {
                val al = ALIAS[x]
                if (al != null) { w[i] = al; continue }
                if (x.length >= 5) {
                    for (c in listOf("chatgpt", "claude")) {
                        if (x != c && lev(x, c) <= 1) { w[i] = c; break }
                    }
                }
            } else if (prev in PREP2 && x.length >= 7) {
                for (c in listOf("whatsapp", "messenger")) {
                    if (x != c && lev(x, c) <= 2) { w[i] = c; break }
                }
            }
        }
        return w.joinToString(" ")
    }

    fun nettoyer(n: String): String {
        var t = n
        val p = t.replace(PREFIXE, "")
        if (p.length >= 2) t = p
        val s = t.replace(SUFFIXE, "")
        if (s.length >= 2) t = s
        t = t.replace(CHATGPT, "chatgpt").replace(GPT, "chatgpt").replace(WHATS, "whatsapp")
        for ((r, b) in SYN) t = t.replace(r, b)
        return corriger(t.trim()).trim()
    }
}
