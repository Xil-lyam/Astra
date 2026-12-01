package com.xillyam.astra

import java.util.Locale

// Reconnait « ouvre <appli> » dans beaucoup de formulations, sans IA.
object OuvrirAppli {
    private val appel = Regex("^(astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*[ ,.!?:;]+")
    private val debuts = Regex("^(s'il te pla[iî]t|s'il vous pla[iî]t|stp|svp|peux-tu|peux tu|tu peux|pourrais-tu|pourrais tu|tu pourrais|est-ce que tu peux|est-ce que tu pourrais|j'aimerais que tu|je voudrais que tu|je veux que tu|je veux|je voudrais|j'aimerais|maintenant|donc|alors|ok|d'accord|allez|bon|et|aussi|encore|vite|please|dis-moi|dis)[ ,.!?-]+")
    private val fins = Regex("[ ,.!?-]+(s'il te pla[iî]t|s'il vous pla[iî]t|stp|svp|please|merci|maintenant|tout de suite|vite|là|pour moi|rapidement|d'accord|ok)$")
    private val verbe = Regex("^(?:m'|me )?(ouvre|ouvres|ouvrir|rouvre|rouvrir|lance|lances|lancer|relance|relancer|démarre|demarre|démarrer|demarrer|va sur|vas sur|aller sur|passe sur|passer sur|retourne sur|retourner sur|va dans|vas dans|aller dans|fais marcher|fait marcher)(?:-moi|-nous)?[ ,]+")
    private val article = Regex("^(?:(?:l'application|l'appli|l'app|application|appli|app)\\s+|(?:de la|du|des|de|un|une|mon|ma|mes|ton|ta|cette|ce|le|la|les)\\s+|(?:l'|d')\\s*)")
    private val forme = Regex("^[\\p{L}\\p{N}+'-]+( [\\p{L}\\p{N}+'-]+){0,2}$")

    // Prononciations frequentes mal comprises -> nom de l'appli
    private val alias = mapOf(
        "ouate sappe" to "whatsapp", "ouatsap" to "whatsapp", "watsap" to "whatsapp", "whatsap" to "whatsapp",
        "what's app" to "whatsapp", "whats app" to "whatsapp", "watt sap" to "whatsapp", "ouatsappe" to "whatsapp",
        "you tube" to "youtube", "youtubes" to "youtube", "yutube" to "youtube",
        "insta" to "instagram", "instagramme" to "instagram",
        "tik tok" to "tiktok", "tic toc" to "tiktok", "tic tac" to "tiktok", "ticotoc" to "tiktok",
        "snap" to "snapchat", "face book" to "facebook", "facebouc" to "facebook",
        "g mail" to "gmail", "gé mail" to "gmail", "jimail" to "gmail", "j mail" to "gmail",
        "télégram" to "telegram", "telegramme" to "telegram", "crome" to "chrome", "krome" to "chrome",
        "spotifaï" to "spotify", "spotifaille" to "spotify", "netflixe" to "netflix"
    )

    // Retourne le nom de l'appli a ouvrir, ou null si la phrase n'est pas un ordre « ouvre ... ».
    fun extraire(texte: String): String? {
        var t = texte.lowercase(Locale.FRENCH).replace('’', '\'').replace('‘', '\'').trim()
        t = t.trimEnd('.', '!', '?', ',', ' ', ';', ':')
        t = appel.replace(t, "")
        var i = 0
        while (i < 6) {
            val n = debuts.replace(t, "")
            if (n == t) break
            t = n
            i++
        }
        i = 0
        while (i < 4) {
            val n = fins.replace(t, "").trimEnd('.', '!', '?', ',', ' ')
            if (n == t) break
            t = n
            i++
        }
        val v = verbe.find(t) ?: return null
        var nom = t.substring(v.range.last + 1).trim()
        i = 0
        while (i < 5) {
            val n = article.replace(nom, "").trim()
            if (n == nom) break
            nom = n
            i++
        }
        nom = nom.trimEnd('.', '!', '?', ',', ' ')
        if (Regex("^(fen[eê]tres?|champ|zone)\\b").containsMatchIn(nom)) return null
        if (nom.length < 3 || nom.length > 30 || nom.contains('.')) return null
        if (!forme.matches(nom)) return null
        return alias[nom] ?: nom
    }
}
