package com.xillyam.astra

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Journal des phrases qu'aucune regle n'a comprises. Reste sur le telephone, rien n'est envoye.
object PhrasesRatees {
    private var annonce = false

    fun noter(ctx: android.content.Context, texte: String, raison: String) {
        try {
            val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
            val f = File(dir, "phrases_ratees.txt")
            if (f.exists() && f.length() > 200000L) f.writeText("")
            val h = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRENCH).format(Date())
            f.appendText(h + " | " + raison + " | " + texte.replace('\n', ' ') + "\n")
            if (!annonce) {
                annonce = true
                Journal.ajouter("Phrases ratées : " + f.absolutePath)
            }
        } catch (e: Exception) { }
    }
}
