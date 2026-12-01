package com.xillyam.astra

import android.content.Context

/** Pilote 2 : actions systeme, gestes, position, edition de texte, liste des boutons. Appele par Pilote. */
object PiloteGestes {
    private const val SANS = "Active d'abord le service d'accessibilité d'Astra."
    private val PLACES = setOf("haut", "bas", "centre", "milieu", "gauche", "droite")
    private val LIENS = setOf("a", "au", "en", "de", "l", "ecran", "la", "le", "sur")

    fun traiter(ctx: Context, n: String): String? {
        // Actions systeme
        val sys: String? = when {
            Regex("^(prends |fais |fait )?(une |un )?(capture|screenshot|copie) d ecran$|^(capture|screenshot)$").matches(n) -> "capture"
            Regex("^(verrouille|bloque)( le| l)?( telephone| ecran| portable)?$|^(eteins|eteint) l ecran$").matches(n) -> "verrouiller"
            Regex("^(ouvre |affiche )?(le )?menu (d )?(alimentation|extinction)$|^(eteins|eteint) le telephone$").matches(n) -> "alimentation"
            Regex("^(active |lance |ouvre )?(l )?ecran (partage|divise)$|^(partage|divise) l ecran$").matches(n) -> "partage"
            else -> null
        }
        if (sys != null) {
            val acc = AstraAccess.instance ?: return SANS
            return if (!acc.actionSysteme(sys)) "Je n'ai pas pu le faire sur ce téléphone." else when (sys) {
                "capture" -> "Capture d'écran faite."
                "verrouiller" -> "Écran verrouillé."
                "alimentation" -> "Voici le menu d'alimentation."
                else -> "Écran partagé."
            }
        }

        // Balayer, page suivante, rafraichir
        val rb = Regex("^(balaie|glisse|swipe)( vers| a)?( la| le)? (gauche|droite|haut|bas)$").find(n)
        var dir: String? = rb?.groupValues?.get(4)
        if (dir == null && Regex("^(photo|image|diapo|slide|story|video|page) suivante?$").matches(n)) dir = "gauche"
        if (dir == null && Regex("^(photo|image|diapo|slide|story|video) precedente?$").matches(n)) dir = "droite"
        if (dir == null && Regex("^(rafraichis|actualise|recharge)( la page| l ecran| le fil| la liste)?$").matches(n)) dir = "rafraichir"
        if (dir != null) {
            val acc = AstraAccess.instance ?: return SANS
            if (!acc.balayer(dir)) return "Je n'ai pas pu balayer."
            return if (dir == "rafraichir") "J'actualise." else "C'est fait."
        }

        // Zoom
        val zp = Regex("^(zoome|zoom|agrandis)( avant| ici| dessus| l image| la photo| la page| l ecran)?$").matches(n)
        val zm = Regex("^(dezoome|dezoom|zoom arriere|reduis)( l image| la photo| la page| l ecran)?$").matches(n)
        if (zp || zm) {
            val acc = AstraAccess.instance ?: return SANS
            return if (acc.pincer(zp)) (if (zp) "Je zoome." else "Je dézoome.") else "Je n'ai pas pu zoomer."
        }

        // Tout en haut / tout en bas
        val rf = Regex("^(va |retourne |reviens |descends |defile |remonte |monte )?(tout )?(en )?(bas|haut)( de la page| de la liste| de l ecran| du fil)?$").find(n)
        if (rf != null && (n.contains("tout") || Regex("\\ben\\b").containsMatchIn(n))) {
            val acc = AstraAccess.instance ?: return SANS
            val bas = rf.groupValues[4] == "bas"
            acc.defilerFin(bas)
            return if (bas) "Je vais tout en bas." else "Je remonte tout en haut."
        }

        // Appuyer a une position : « clique en haut a droite », « appuie au centre »
        val rp = Regex("^(clique|appuie|touche) (?:en|au|a) (.+)$").find(n)
        if (rp != null) {
            val mots = rp.groupValues[2].split(" ").filter { it.isNotEmpty() && it !in LIENS }
            if (mots.isNotEmpty() && mots.all { it in PLACES }) {
                val v = if ("haut" in mots) "haut" else if ("bas" in mots) "bas" else "centre"
                val hz = if ("gauche" in mots) "gauche" else if ("droite" in mots) "droite" else "centre"
                val acc = AstraAccess.instance ?: return SANS
                return if (acc.toucherZone(v, hz)) "J'appuie." else "Je n'ai pas pu appuyer."
            }
        }

        // Edition du texte dans le champ
        val ed: String? = when {
            Regex("^(selectionne|selectionner) tout( le texte| le champ)?$|^tout selectionner$").matches(n) -> "tout"
            Regex("^(copie|copier)( le texte| tout| le champ| la selection)?$").matches(n) -> "copier"
            Regex("^(coupe|couper)( le texte| tout| la selection)?$").matches(n) -> "couper"
            Regex("^(colle|coller)( le texte| ici| le presse papier| le presse papiers)?$").matches(n) -> "coller"
            Regex("^(efface|supprime|enleve) le dernier mot$").matches(n) -> "dernier_mot"
            Regex("^(nouvelle ligne|a la ligne|retour a la ligne|saut de ligne)$").matches(n) -> "ligne"
            else -> null
        }
        if (ed != null) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.editer(ed)
        }

        // Quels boutons ?
        if (Regex("^(quels sont |quelles sont |liste |donne )?(les )?(boutons|options|actions)( disponibles| a l ecran| ici)?$|^sur quoi (je peux |puis je )(cliquer|appuyer)$").matches(n)) {
            val acc = AstraAccess.instance ?: return SANS
            return acc.listerBoutons()
        }
        return null
    }
}
