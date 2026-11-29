package com.xillyam.astra

object Epure {
    private val PREFIXE = Regex("^(?:(?:astra|alors|bon|ok|euh|hey|dis|s il te plait|s il vous plait|stp|please|est ce que|est ce qu|tu peux|peux[ -]tu|pourrais[ -]tu|tu pourrais|pourriez[ -]vous|je voudrais|je veux|j aimerais|j ai besoin que tu|il faut que tu|vas[ -]y|va|me dire|me donner|donc)[ ,]+)+")
    private val SUFFIXE = Regex("(?:[ ,]+(?:s il te plait|s il vous plait|stp|please|merci|maintenant|tout de suite|astra))+$")
    private val SYN = listOf(
        Regex("^(?:telephone a|passe un coup de fil a|donne un coup de fil a|contacte) ") to "appelle ",
        Regex("^(?:demarre|execute) ") to "lance "
    )

    fun nettoyer(n: String): String {
        var t = n
        val p = t.replace(PREFIXE, "")
        if (p.length >= 2) t = p
        val s = t.replace(SUFFIXE, "")
        if (s.length >= 2) t = s
        for ((r, b) in SYN) t = t.replace(r, b)
        return t.trim()
    }
}
