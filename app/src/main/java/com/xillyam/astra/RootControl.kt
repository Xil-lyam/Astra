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
    fun allumerEcran(): Boolean = AstraAccess.instance?.allumer() ?: false
    fun verrouillerEcran(): Boolean = AstraAccess.instance?.verrouiller() ?: false

    // Tolère les erreurs de la reconnaissance vocale : "de verrouille", "de ferouille", "dévérouille"...
    private fun deverFlou(t: String): Boolean {
        val n = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z]"), "")
        val m = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val deverAutres = Regex("""\b(ouvre|ouvres|ouvrir|libere|liberer|reveille)( moi)?( le| mon| ce| l| la)? ?(tel|telephone|portable|phone|mobile|smartphone|ecran|session)\b""")
        val debloque = Regex("""\b(debloqu\w*|unlock|sesame ouvre)\b""")
        val code = Regex("""\b(tape|entre|rentre|mets|met|saisis|saisi|enleve|retire) (le|mon|ce) (code|pin|mot de passe)\b""")
        return Regex("de[vf]e?rr?ou").containsMatchIn(n) ||
            deverAutres.containsMatchIn(m) || debloque.containsMatchIn(m) || code.containsMatchIn(m)
    }

    fun deverrouiller(largeur: Int, hauteur: Int, pin: String? = null): Boolean {
        if (!allumerEcran()) return false
        Thread.sleep(500)
        AstraAccess.instance?.glisserHaut(largeur, hauteur)
        if (pin != null && pin.isNotEmpty() && pin.all { it.isDigit() }) {
            Thread.sleep(400)
            AstraAccess.instance?.taperPin(pin, largeur, hauteur)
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
                    "eteindre" -> if (eteindre()) "J'éteins le téléphone." else "Échec : active le service d'accessibilité d'Astra."
                    "redemarrer" -> if (redemarrer()) "Je redémarre." else "Échec : active le service d'accessibilité d'Astra."
                    else -> null
                }
            }
        }

        return when {
            // Enregistrer le code : "retiens mon code 1234"
            ("code" in t) && listOf("retiens", "enregistre", "mémorise", "memorise").any { it in t } -> {
                val chiffres = t.filter { it.isDigit() }
                "Pour ta sécurité, je ne retiens pas ton code à la voix. Tape-le dans les paramètres, au champ code PIN de l'écran."
            }
            "oublie" in t && "code" in t -> {
                CodeStore.clear(ctx)
                "Code effacé."
            }
            deverFlou(t) ->
                if (deverrouiller(largeur, hauteur, CodeStore.get(ctx))) "Déverrouillé." else "Échec : active le service d'accessibilité d'Astra."
            (("verrou" in t || "verou" in t) && !dever(t)) ||
                (("éteins" in t || "eteins" in t) && ("écran" in t || "ecran" in t)) ->
                if (verrouillerEcran()) "Écran verrouillé." else "Échec : active le service d'accessibilité d'Astra."
            ("éteins" in t || "eteins" in t || "éteint" in t) && parleDuTel(t) ->
                "Je ne peux pas éteindre le téléphone sans root."
            ("redémarre" in t || "redemarre" in t) && parleDuTel(t) ->
                "Je ne peux pas redémarrer le téléphone sans root."
            "allume" in t && ("écran" in t || "ecran" in t) ->
                if (allumerEcran()) "Écran allumé." else "Échec : active le service d'accessibilité d'Astra."
            dever(t) ->
                if (deverrouiller(largeur, hauteur, CodeStore.get(ctx))) "Déverrouillé." else "Échec : active le service d'accessibilité d'Astra."
            else -> null
        }
    }
}
