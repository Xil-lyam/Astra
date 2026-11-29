package com.xillyam.astra

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * Contrôle du téléphone en root (Magisk / KernelSU).
 * À appeler hors du thread principal (Dispatchers.IO).
 */
object RootControl {

    private var attenteConfirmation: String? = null
    private var attenteDepuis: Long = 0L

    private val motsTel = setOf("téléphone", "telephone", "tel", "portable", "mobile")

    private fun dever(t: String): Boolean =
        listOf("déverrou", "deverrou", "déverou", "deverou").any { it in t }

    private fun parleDuTel(t: String): Boolean =
        t.split(Regex("[^\\p{L}]+")).any { it in motsTel }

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
    fun verrouillerEcran(): Boolean = su("input keyevent KEYCODE_SLEEP")

    fun deverrouiller(largeur: Int, hauteur: Int, pin: String? = null): Boolean {
        if (!allumerEcran()) return false
        Thread.sleep(500)
        su("input swipe ${largeur / 2} ${hauteur * 3 / 4} ${largeur / 2} ${hauteur / 4} 300")
        if (pin != null && pin.isNotEmpty() && pin.all { it.isDigit() }) {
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
    fun traiter(ctx: Context, texte: String, largeur: Int, hauteur: Int): String? {
        val t = texte.lowercase().trim()

        // Réponse à une demande de confirmation
        if (attenteConfirmation != null && System.currentTimeMillis() - attenteDepuis > 15000) {
            attenteConfirmation = null
        }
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
            // Enregistrer le code : "retiens mon code 1234"
            ("code" in t) && listOf("retiens", "enregistre", "mémorise", "memorise").any { it in t } -> {
                val chiffres = t.filter { it.isDigit() }
                if (chiffres.length in 4..8) {
                    CodeStore.save(ctx, chiffres)
                    "Code enregistré. Pense à vider le journal."
                } else {
                    "Je n'ai pas compris le code. Redis-le en chiffres, entre 4 et 8."
                }
            }
            "oublie" in t && "code" in t -> {
                CodeStore.clear(ctx)
                "Code effacé."
            }
            (("verrou" in t || "verou" in t) && !dever(t)) ||
                (("éteins" in t || "eteins" in t) && ("écran" in t || "ecran" in t)) ->
                if (verrouillerEcran()) "Écran verrouillé." else "Échec : accès root refusé."
            ("éteins" in t || "eteins" in t || "éteint" in t) && parleDuTel(t) -> {
                attenteConfirmation = "eteindre"
                attenteDepuis = System.currentTimeMillis()
                "Tu veux vraiment éteindre le téléphone ? Dis oui pour confirmer."
            }
            ("redémarre" in t || "redemarre" in t) && parleDuTel(t) -> {
                attenteConfirmation = "redemarrer"
                attenteDepuis = System.currentTimeMillis()
                "Tu veux vraiment redémarrer ? Dis oui pour confirmer."
            }
            "allume" in t && ("écran" in t || "ecran" in t) ->
                if (allumerEcran()) "Écran allumé." else "Échec : accès root refusé."
            dever(t) ->
                if (deverrouiller(largeur, hauteur, CodeStore.get(ctx))) "Déverrouillé." else "Échec : accès root refusé."
            else -> null
        }
    }
}
