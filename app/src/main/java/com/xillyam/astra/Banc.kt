package com.xillyam.astra

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Banc d'essai : rejoue des phrases connues et verifie quel outil le local choisit, sans rien executer.
// Entree : banc.txt (une ligne « outil_attendu | phrase »), meme dossier que phrases_ratees.txt.
// Sortie : banc_resultats.txt (« OK | attendu | obtenu | phrase », OK = bon outil, AUTRE = mauvais outil, RIEN = non compris).
// Regle pour les futures etapes : toute etape qui agit doit passer par Agent.faire ou etre gardee par Banc.actif.
object Banc {
    @Volatile var actif = false
    @Volatile private var outils = ArrayList<String>()
    private val RX = Regex("\\b(banc d essai|banc de test|test des phrases)\\b")

    fun noter(outil: String) { if (actif) outils.add(outil) }

    fun commande(ctx: Context, texte: String): String? {
        if (actif) return null
        if (!RX.containsMatchIn(Texte.base(texte))) return null
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val f = File(dir, "banc.txt")
        if (!f.exists()) return "Je ne trouve pas le fichier banc point t x t dans " + dir.absolutePath
        Thread { lancer(ctx, f, File(dir, "banc_resultats.txt")) }.start()
        return "Banc d'essai lancé."
    }

    private fun lancer(ctx: Context, entree: File, sortie: File) {
        actif = true
        val etape0 = Messagerie.etape
        val lignes = ArrayList<String>()
        var total = 0
        var ok = 0
        var autre = 0
        var rien = 0
        try {
            for (l in entree.readLines()) {
                if (l.isBlank() || l.startsWith("#") || !l.contains(" | ")) continue
                val attendu = l.substringBefore(" | ").trim()
                val phrase = l.substringAfter(" | ").trim()
                if (phrase.isEmpty() || attendu.isEmpty() || attendu == "?") continue
                outils = ArrayList()
                try { Agent.executer(ctx, "", phrase, true) } catch (e: Throwable) { }
                val obtenu = outils.firstOrNull() ?: ""
                val statut = if (obtenu == attendu) "OK" else if (obtenu.isEmpty()) "RIEN" else "AUTRE"
                total++
                if (statut == "OK") ok++ else if (statut == "AUTRE") autre++ else rien++
                lignes.add(statut + " | " + attendu + " | " + (if (obtenu.isEmpty()) "-" else obtenu) + " | " + phrase)
            }
        } finally {
            actif = false
            if (etape0 == 0) { try { Messagerie.annuler() } catch (e: Throwable) { } }
        }
        val h = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRENCH).format(Date())
        val entete = "# banc " + h + " | total=" + total + " ok=" + ok + " autre=" + autre + " rien=" + rien
        try { sortie.writeText(entete + "\n" + lignes.joinToString("\n") + "\n") } catch (e: Exception) { }
        Journal.ajouter("[banc] " + entete.removePrefix("# banc ") + " -> " + sortie.absolutePath)
        AstraService.voix?.invoke("Banc d'essai terminé : " + ok + " sur " + total + ", " + autre + " mauvais outils.")
    }
}
