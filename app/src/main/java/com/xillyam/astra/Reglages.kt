// ASTRA-REGLAGES
package com.xillyam.astra

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * Reglages par la voix, en root : Wi-Fi, Bluetooth, mode avion, donnees mobiles, localisation.
 * Retourne la phrase a dire, ou null si la phrase ne concerne pas ces reglages.
 * A appeler hors du thread principal (comme RootControl).
 */
object Reglages {
    private val VERBES_ON = setOf(
        "allume", "allumer", "active", "activer", "mets", "met", "remets", "remet", "remettre", "lance"
    )
    private val VERBES_OFF = setOf(
        "eteins", "eteindre", "coupe", "couper", "desactive", "desactiver", "arrete", "arreter",
        "enleve", "enlever", "retire", "ferme", "sors", "sortir", "quitte", "quitter"
    )

    private val WIFI = Regex("\\bwi ?fi\\b|\\bwifi\\b|\\bwi fi\\b")
    private val BLUETOOTH = Regex("\\bbluetooth\\b|\\bblue tooth\\b|\\bbleutooth\\b")
    private val AVION = Regex("\\bmode (?:avion|vol)\\b|\\bavion\\b")
    private val DONNEES = Regex("\\bdonnees(?: mobiles?| cellulaires?)?\\b|\\binternet mobile\\b|\\bdata\\b|\\b4g\\b|\\b5g\\b")
    private val LOCALISATION = Regex("\\blocalisation\\b|\\bgps\\b|\\bposition\\b|\\bgeolocalisation\\b")

    private fun su(cmd: String): Boolean = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        if (p.waitFor(8, TimeUnit.SECONDS)) {
            p.exitValue() == 0
        } else {
            p.destroy()
            false
        }
    } catch (e: Exception) {
        false
    }

    private fun appliquer(nom: String, allumer: Boolean, cmdOn: String, cmdOff: String, motOff: String = "coupé"): String {
        val ok = su(if (allumer) cmdOn else cmdOff)
        if (!ok) {
            Journal.ajouter("[reglages] echec " + nom + " (root refuse ou commande inconnue)")
            return "Je n'ai pas pu changer : " + nom + ". Vérifie que le root est accordé à Astra."
        }
        return nom + (if (allumer) " activé." else " " + motOff + ".")
    }

    fun traiter(ctx: Context, texte: String): String? {
        val t = Normaliser.nettoyer(texte)
        if (t.isEmpty()) return null
        val mots = t.split(" ").filter { it.isNotEmpty() }
        val off = mots.any { it in VERBES_OFF }
        val on = mots.any { it in VERBES_ON }
        if (!off && !on) return null
        // « desactive » : off l'emporte (ex. « mets en veille » n'est pas concerne, pas de regle).
        val allumer = !off

        // Le mode avion d'abord : « coupe le wifi en mode avion » est rare, on suit le mot avion.
        if (AVION.containsMatchIn(t)) {
            return appliquer(
                "Mode avion", allumer,
                "cmd connectivity airplane-mode enable || (settings put global airplane_mode_on 1 && am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true)",
                "cmd connectivity airplane-mode disable || (settings put global airplane_mode_on 0 && am broadcast -a android.intent.action.AIRPLANE_MODE --ez state false)",
                "désactivé"
            )
        }
        if (WIFI.containsMatchIn(t)) {
            return appliquer("Wi-Fi", allumer, "svc wifi enable", "svc wifi disable")
        }
        if (BLUETOOTH.containsMatchIn(t)) {
            return appliquer(
                "Bluetooth", allumer,
                "svc bluetooth enable || cmd bluetooth_manager enable",
                "svc bluetooth disable || cmd bluetooth_manager disable"
            )
        }
        if (DONNEES.containsMatchIn(t)) {
            return appliquer("Données mobiles", allumer, "svc data enable", "svc data disable")
        }
        if (LOCALISATION.containsMatchIn(t)) {
            return appliquer(
                "Localisation", allumer,
                "cmd location set-location-enabled true || settings put secure location_mode 3",
                "cmd location set-location-enabled false || settings put secure location_mode 0"
            )
        }
        return null
    }
}
