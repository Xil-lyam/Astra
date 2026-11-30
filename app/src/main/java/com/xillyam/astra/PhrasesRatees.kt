package com.xillyam.astra

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Journal des phrases qu'aucune regle n'a comprises. Reste sur le telephone, rien n'est envoye.
object PhrasesRatees {
    private var annonce = false

    @Volatile private var derniere = ""
    @Volatile private var derniereT = 0L

    /** Appele au debut de Moi : une phrase comprise ne doit pas etre rattachee a un echec. */
    fun oublier() { derniere = "" }

    /** Appele par Agent.faire : si l'IA agit juste apres une phrase ratee, on note laquelle. */
    fun suite(ctx: android.content.Context, outil: String) {
        if (derniere.isEmpty() || System.currentTimeMillis() - derniereT > 45000L) { derniere = ""; return }
        val t = derniere
        derniere = ""
        noter(ctx, t, "ia->" + outil)
    }

    private class Fiche(var texte: String, var n: Int, var outil: String)

    /** Phrases ratees regroupees : "3x | outil ou ? | phrase", les plus frequentes d'abord. */
    fun resume(ctx: android.content.Context): String {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val f = File(dir, "phrases_ratees.txt")
        if (!f.exists()) return ""
        val m = LinkedHashMap<String, Fiche>()
        for (l in f.readLines()) {
            if (!l.contains(" | ")) continue
            val texte = l.substringAfterLast(" | ").trim()
            val raison = l.substringAfter(" | ").substringBeforeLast(" | ").trim()
            val cle = java.text.Normalizer.normalize(texte.lowercase(Locale.FRENCH), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
            if (cle.isEmpty()) continue
            val x = m.getOrPut(cle) { Fiche(texte, 0, "") }
            if (raison.startsWith("ia->")) x.outil = raison.removePrefix("ia->") else x.n++
        }
        return m.values.sortedByDescending { it.n }.take(40)
            .joinToString("\n") { it.n.toString() + "x | " + (if (it.outil.isEmpty()) "?" else it.outil) + " | " + it.texte }
    }

    /** Copie la liste dans le presse-papiers pour la coller dans une conversation. */
    fun exporter(ctx: android.content.Context): String {
        val r = try { resume(ctx) } catch (e: Exception) { "" }
        if (r.isEmpty()) return "Je n'ai aucune phrase ratée pour l'instant."
        try {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("phrases", r))
        } catch (e: Exception) { return "Je n'ai pas pu copier la liste." }
        return "J'ai copié " + r.lines().size + " phrases ratées. Colle-les dans ta conversation avec Claude."
    }

    fun noter(ctx: android.content.Context, texte: String, raison: String) {
        if (Banc.actif) return
        if (raison == "ia") { derniere = texte; derniereT = System.currentTimeMillis() }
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
