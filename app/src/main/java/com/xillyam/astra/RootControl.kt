package com.xillyam.astra

import java.util.concurrent.TimeUnit

/**
 * Contrôle du téléphone en root (Magisk / KernelSU).
 * À appeler hors du thread principal (Dispatchers.IO).
 */
object RootControl {

    private var attenteConfirmation: String? = null

    private fun su(cmd: String): Boolean = try {
        val p = ProcessBuilder("su", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0
    } catch (e: Exception) {
        false
    }

    fun hasRoot(): Boolean = su("id")

    fun eteindre(): Boolean = su("reboot -p")
    fun redemarrer(): Boolean = su("reboot")
    fun allumerEcran(): Boolean = su("input keyevent KEYCODE_WAKEUP")

    fun deverrouiller(largeur: Int, hauteur: Int, pin: String? = null): Boolean {
        if (!allumerEcran()) return false
        Thread.sleep(500)
        su("input swipe ${largeur / 2} ${hauteur * 3 / 4} ${largeur / 2} ${hauteur / 4} 300")
        if (pin != null && pin.all { it.isDigit() }) {
            Thread.sleep(400)
            su("input text $pin")
            su("input keyevent 66")
        }
        return true
    }

    /**
     * Traite une phrase de l'utilisateur.
     * Retourne la réponse à dire, ou null si la phrase ne concerne pas le root.
     */
    fun traiter(texte: String, largeur: Int, hauteur: Int): String? {
        val t = texte.lowercase().trim()

        // Réponse à une demande de confirmation
        attenteConfirmation?.let { action ->
            val oui = listOf("oui", "confirme", "vas-y", "ok").any { it in t }
            val non = listOf("non", "annule", "stop").any { it in t }
            if (oui || non) {
                attenteConfirmation = null
                if (non) return "D'accord, j'annule."
                return when (action) {
                    "eteindre" -> if (eteindre()) "J'éteins le téléphone." else "Échec : accès root refusé."
                    "redemarrer" -> if (redemarrer()) "Je redémarre." else "Échec : accès root refusé."
                    else -> null
                }
            }
        }

        return when {
            "éteins" in t || "eteins" in t || "éteint" in t -> {
                attenteConfirmation = "eteindre"
                "Tu veux vraiment éteindre le téléphone ? Dis oui pour confirmer."
            }
            "redémarre" in t || "redemarre" in t -> {
                attenteConfirmation = "redemarrer"
                "Tu veux vraiment redémarrer ? Dis oui pour confirmer."
            }
            "allume" in t && ("écran" in t || "ecran" in t) ->
                if (allumerEcran()) "Écran allumé." else "Échec : accès root refusé."
            "déverrouille" in t || "deverrouille" in t ->
                if (deverrouiller(largeur, hauteur)) "Déverrouillé." else "Échec : accès root refusé."
            else -> null
        }
    }
}
