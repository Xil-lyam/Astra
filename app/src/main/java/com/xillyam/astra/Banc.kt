package com.xillyam.astra

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Banc d'essai : rejoue des phrases connues et verifie quel outil le local choisit, sans rien executer.
// Tout se fait par la voix, dans le dossier prive de l'appli (aucun root, aucun transfert de fichier) :
//   banc.txt           « outil_attendu | phrase »   (cree par « prepare le banc d'essai »)
//   banc_resultats.txt « OK|AUTRE|RIEN | attendu | obtenu | phrase »
//   banc_base.txt      la reference (« garde le banc d'essai comme reference »)
// OK = bon outil, AUTRE = mauvais outil, RIEN = non compris.
// Regle pour les futures etapes : toute etape qui agit doit passer par Agent.faire ou etre gardee par Banc.actif.
object Banc {
    @Volatile var actif = false
    @Volatile private var outils = ArrayList<String>()
    private val RX = Regex("\\b(banc|banque|bank) (d|de) essais?\\b|\\btest des phrases\\b|\\bbanc de test\\b|\\b((lance|lances|lancent|lanse|pense|prepare|prends?|prendre|garde|copie) )?(le |la )?(bon|bonne|banc) (deces|dechets?|dessais?|des essais?)\\b|\\bcopie (les )?resultats (du|de) (bon\\w*|bts|banc)\\b")
    private val PREP = Regex("\\b(prepare|preparer|cree|creer|construis|fabrique|genere)\\b")
    private val REF = Regex("\\b(reference|garde|gardes)\\b")
    private val COPIE = Regex("\\b(copie|copier|exporte|exporter)\\b")

    fun noter(outil: String) { if (actif) outils.add(outil) }

    fun reconnu(t: String): Boolean = !actif && RX.containsMatchIn(Texte.base(t))

    private fun dossier(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    private fun lignesBanc(f: File): List<Pair<String, String>> {
        val r = ArrayList<Pair<String, String>>()
        if (!f.exists()) return r
        for (l in f.readLines()) {
            if (l.isBlank() || l.startsWith("#") || !l.contains(" | ")) continue
            val o = l.substringBefore(" | ").trim()
            val t = l.substringAfter(" | ").trim()
            if (o.isEmpty() || o == "?" || t.isEmpty()) continue
            r.add(Pair(o, t))
        }
        return r
    }

    // cle -> statut, pour comparer deux resultats
    private fun lireResultats(f: File): Map<String, String> {
        val m = HashMap<String, String>()
        if (!f.exists()) return m
        for (l in f.readLines()) {
            if (l.startsWith("#")) continue
            val p = l.split(" | ", limit = 4)
            if (p.size == 4) m[Texte.base(p[3])] = p[0].trim()
        }
        return m
    }

    fun commande(ctx: Context, texte: String): String? {
        if (actif) return null
        val n = Texte.base(texte)
        if (!RX.containsMatchIn(n)) return null
        val dir = dossier(ctx)
        if (PREP.containsMatchIn(n)) return preparer(dir)
        if (COPIE.containsMatchIn(n)) return exporter(ctx, dir)
        if (REF.containsMatchIn(n)) return reference(dir)
        val f = File(dir, "banc.txt")
        if (lignesBanc(f).isEmpty()) {
            val r = preparer(dir)
            if (lignesBanc(f).isEmpty()) return r
        }
        Thread { lancer(ctx, dir) }.start()
        return "Banc d'essai lancé."
    }

    // Cree/complete banc.txt avec les phrases dont l'IA a fini par choisir un outil (raison « ia->outil »).
    // Les lignes deja presentes (etiquetees a la main) ne sont jamais ecrasees.
    private fun preparer(dir: File): String {
        val src = File(dir, "phrases_ratees.txt")
        if (!src.exists()) return "Je n'ai pas encore de phrases ratées. Utilise-moi quelques jours."
        val banc = File(dir, "banc.txt")
        val m = LinkedHashMap<String, Pair<String, String>>()
        for ((o, t) in lignesBanc(banc)) m[Texte.base(t)] = Pair(o, t)
        val avant = m.size
        for (l in src.readLines()) {
            val p = l.split(" | ", limit = 3)
            if (p.size < 3 || !p[1].trim().startsWith("ia->")) continue
            val outil = p[1].trim().removePrefix("ia->").trim()
            val texte = p[2].trim()
            val k = Texte.base(texte)
            if (outil.isEmpty() || k.isEmpty() || m.containsKey(k)) continue
            m[k] = Pair(outil, texte)
        }
        if (m.isEmpty()) return "Aucune phrase avec un outil connu pour l'instant."
        try {
            val corps = m.values.sortedWith(compareBy<Pair<String, String>>({ it.first }, { it.second }))
                .joinToString("\n") { it.first + " | " + it.second }
            banc.writeText("# outil_attendu | phrase\n" + corps + "\n")
        } catch (e: Exception) { return "Je n'ai pas pu écrire le fichier du banc." }
        Journal.ajouter("[banc] banc.txt : " + m.size + " phrases -> " + banc.absolutePath)
        return "Banc préparé : " + m.size + " phrases, dont " + (m.size - avant) + " nouvelles."
    }

    private fun reference(dir: File): String {
        val r = File(dir, "banc_resultats.txt")
        if (!r.exists()) return "Lance d'abord le banc d'essai."
        return try {
            r.copyTo(File(dir, "banc_base.txt"), true)
            "C'est noté, ce résultat est maintenant la référence."
        } catch (e: Exception) { "Je n'ai pas pu garder la référence." }
    }

    // Copie le resume dans le presse-papiers (les ratees d'abord) pour le coller dans une conversation.
    private fun exporter(ctx: Context, dir: File): String {
        val r = File(dir, "banc_resultats.txt")
        if (!r.exists()) return "Lance d'abord le banc d'essai."
        val toutes = r.readLines()
        val tete = toutes.filter { it.startsWith("#") }
        val ko = toutes.filter { !it.startsWith("#") && !it.startsWith("OK | ") && it.isNotBlank() }
        val texte = (tete + ko).take(60).joinToString("\n")
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("banc", texte))
        } catch (e: Exception) { return "Je n'ai pas pu copier les résultats." }
        return "J'ai copié " + (tete.size + ko.size).coerceAtMost(60) + " lignes. Colle-les dans ta conversation avec Claude."
    }

    private fun lancer(ctx: Context, dir: File) {
        actif = true
        val etape0 = Messagerie.etape
        val lignes = ArrayList<String>()
        val regress = ArrayList<String>()
        val gains = ArrayList<String>()
        var total = 0
        var ok = 0
        var autre = 0
        var rien = 0
        val base = File(dir, "banc_base.txt")
        val ancien = lireResultats(base)
        try {
            for ((attendu, phrase) in lignesBanc(File(dir, "banc.txt"))) {
                outils = ArrayList()
                try { Agent.executer(ctx, "", phrase, true) } catch (e: Throwable) { }
                val obtenu = outils.firstOrNull() ?: ""
                val statut = if (obtenu == attendu) "OK" else if (obtenu.isEmpty()) "RIEN" else "AUTRE"
                total++
                if (statut == "OK") ok++ else if (statut == "AUTRE") autre++ else rien++
                val o = if (obtenu.isEmpty()) "-" else obtenu
                lignes.add(statut + " | " + attendu + " | " + o + " | " + phrase)
                val avant = ancien[Texte.base(phrase)]
                if (avant == "OK" && statut != "OK") regress.add("# REGRESSION | " + attendu + " | " + o + " | " + phrase)
                else if (avant != null && avant != "OK" && statut == "OK") gains.add("# GAIN | " + attendu + " | " + o + " | " + phrase)
            }
        } finally {
            actif = false
            if (etape0 == 0) { try { Messagerie.annuler() } catch (e: Throwable) { } }
        }
        val h = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRENCH).format(Date())
        val cmp = if (ancien.isEmpty()) "" else " regressions=" + regress.size + " gains=" + gains.size
        val entete = "# banc " + h + " | total=" + total + " ok=" + ok + " autre=" + autre + " rien=" + rien + cmp
        val sortie = File(dir, "banc_resultats.txt")
        try {
            sortie.writeText((listOf(entete) + regress + gains + lignes).joinToString("\n") + "\n")
        } catch (e: Exception) { }
        Journal.ajouter("[banc] " + entete.removePrefix("# banc "))
        val voix = "Banc d'essai terminé : " + ok + " sur " + total + ", " + autre + " mauvais outils" +
            (if (ancien.isEmpty()) "." else ", " + regress.size + " régressions, " + gains.size + " gains.")
        AstraService.voix?.invoke(voix)
    }
}
