// ASTRA-DIRECT
package com.xillyam.astra

import android.content.Context
import java.io.File
import java.math.BigDecimal
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Regles directes hors ligne : « appelle Maman », « prends un selfie », « prends en note ... »,
 * « combien font douze fois quatre ». Retourne la phrase a dire, ou null si ce n'est pas pour moi.
 * A appeler hors du thread principal.
 */
object Direct {
    @Volatile private var attenteAppel = 0L
    @Volatile private var attenteEffacer = 0L

    private val UNITES = mapOf(
        "zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5,
        "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
        "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20, "vingts" to 20,
        "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60
    )
    private val MOTS_NOMBRE = UNITES.keys + setOf("cent", "cents", "mille", "million", "millions", "plus", "et")

    private val NOTE = Regex(
        "^\\s*(?:(?:hey |ok |dis )?astra[\\s,.:!-]*)?(?:prends?[ -]en note|ajoute une note|fais une note|cr[ée]e une note|[ée]cris une note|nouvelle note|mets en note|note)(?:\\s+que|\\s+ceci|\\s+ca|\\s+ça)?\\s*[:,]?\\s+(.+?)\\s*$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val NOTES_LIRE = Regex("^(?:(?:lis|lit|donne|montre|dis)(?: moi)? )?(?:mes |les )?(?:dernieres )?notes$|^quelles sont mes notes$")
    private val NOTES_EFFACER = Regex("^(?:efface|supprime|vide|enleve) (?:toutes )?(?:mes|les) notes$")
    private val APPEL = Regex("^(?:(?:peux tu|tu peux|je veux|j aimerais|je voudrais|il faut que tu) )?(?:appelle|appeler|telephone a|telephoner a|passe un (?:coup de fil|appel|coup de telephone) a|donne un (?:coup de fil|coup de telephone) a|fais un appel a|lance un appel a) (?:le |la |l |les )?(.+)$")
    private val APPEL_NON = Regex("\\b(?:whatsapp|messenger|video|visio|signal|telegram|instagram)\\b")
    private val INTRO_CALCUL = Regex("^(?:dis moi )?(?:combien (?:font|fait|vaut|ca fait|est ce que ca fait)|calcule|calcul|quel est le (?:resultat|total|produit) de|quelle est la (?:somme|difference) de)\\s*")

    private fun sans(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace("œ", "oe")

    private fun mots(texte: String): List<String> {
        var s = texte.replace("+", " plus ").replace("×", " fois ").replace("*", " fois ")
            .replace("÷", " divise par ").replace(" - ", " moins ").replace("/", " divise par ")
        s = sans(s)
        s = Regex("(\\d)[,.](\\d)").replace(s) { m -> m.groupValues[1] + "_" + m.groupValues[2] }
        s = s.replace(Regex("[^a-z0-9_]+"), " ").trim()
        val l = s.split(" ").filter { it.isNotEmpty() }.toMutableList()
        if (l.size >= 2 && l[0] in setOf("hey", "ok", "salut") && l[1] == "astra") { l.removeAt(0); l.removeAt(0) }
        else if (l.isNotEmpty() && l[0] == "astra") l.removeAt(0)
        return l
    }

    // ---------- nombres dits en francais ----------

    private fun nombreA(t: List<String>, d: Int): Pair<Double, Int>? {
        if (d >= t.size) return null
        val tk = t[d]
        if (tk[0].isDigit()) {
            val v = tk.replace('_', '.').toDoubleOrNull() ?: return null
            return Pair(v, d + 1)
        }
        var total = 0L
        var cur = 0L
        var i = d
        var lu = false
        while (i < t.size) {
            val w = t[i]
            if (w == "quatre" && i + 1 < t.size && (t[i + 1] == "vingt" || t[i + 1] == "vingts")) {
                cur += 80; i += 2; lu = true; continue
            }
            val v = UNITES[w]
            if (v != null) { cur += v; i++; lu = true; continue }
            if (w == "cent" || w == "cents") { cur = (if (cur == 0L) 1L else cur) * 100L; i++; lu = true; continue }
            if (w == "mille") { total += (if (cur == 0L) 1L else cur) * 1000L; cur = 0L; i++; lu = true; continue }
            if (w == "million" || w == "millions") { total += (if (cur == 0L) 1L else cur) * 1000000L; cur = 0L; i++; lu = true; continue }
            if (w == "et" && lu && i + 1 < t.size && UNITES[t[i + 1]] != null) { i++; continue }
            break
        }
        if (!lu) return null
        return Pair((total + cur).toDouble(), i)
    }

    private fun tout(t: List<String>): Double? {
        if (t.isEmpty()) return null
        val r = nombreA(t, 0) ?: return null
        return if (r.second == t.size) r.first else null
    }

    private fun dire(r: Double): String {
        if (r.isNaN() || r.isInfinite()) return "Je n'ai pas pu calculer."
        val arr = Math.round(r * 10000.0) / 10000.0
        val s = BigDecimal.valueOf(arr).stripTrailingZeros().toPlainString().replace('.', ',')
        return "Le résultat est " + s + "."
    }

    private fun calculer(t0: List<String>): String? {
        val s0 = t0.joinToString(" ")
        val intro = INTRO_CALCUL.find(s0)
        val t = if (intro != null) s0.substring(intro.value.length).split(" ").filter { it.isNotEmpty() } else t0
        if (t.isEmpty()) return null

        // pourcentage : « quinze pour cent de deux cents »
        for (i in 0 until t.size - 2) {
            if (t[i] == "pour" && t[i + 1] == "cent" && t[i + 2] == "de") {
                val a = tout(t.subList(0, i)) ?: return null
                val b = tout(t.subList(i + 3, t.size)) ?: return null
                return dire(a * b / 100.0)
            }
        }
        // racine, moitie, double...
        val s = t.joinToString(" ")
        val fo = Regex("^(?:la |le )?(racine carree|moitie|double|triple|quart|tiers) de (.+)$").find(s)
        if (fo != null) {
            val n = tout(fo.groupValues[2].split(" ")) ?: return null
            return when (fo.groupValues[1]) {
                "racine carree" -> if (n < 0) "Pas de racine carrée pour un nombre négatif." else dire(Math.sqrt(n))
                "moitie" -> dire(n / 2.0)
                "double" -> dire(n * 2.0)
                "triple" -> dire(n * 3.0)
                "quart" -> dire(n / 4.0)
                else -> dire(n / 3.0)
            }
        }
        if (t.size >= 3 && t[t.size - 2] == "au" && (t.last() == "carre" || t.last() == "cube")) {
            val n = tout(t.subList(0, t.size - 2)) ?: return null
            return dire(if (t.last() == "carre") n * n else n * n * n)
        }

        // expression : nombres et operateurs
        val nums = ArrayList<Double>()
        val ops = ArrayList<Char>()
        var i = 0
        while (i < t.size) {
            val n = nombreA(t, i) ?: return null
            nums.add(n.first)
            i = n.second
            if (i >= t.size) break
            val op: Char = when (t[i]) {
                "plus" -> '+'
                "moins" -> '-'
                "fois", "x" -> '*'
                "multiplie" -> { if (i + 1 < t.size && t[i + 1] == "par") i++; '*' }
                "divise" -> { if (i + 1 < t.size && t[i + 1] == "par") i++; '/' }
                "sur" -> '/'
                else -> return null
            }
            ops.add(op)
            i++
            if (i >= t.size) return null
        }
        if (ops.isEmpty()) return null
        // sans « combien font / calcule », il faut au moins un chiffre ou un nombre en tete
        val vals = ArrayList<Double>()
        vals.add(nums[0])
        val ops2 = ArrayList<Char>()
        for (k in ops.indices) {
            val b = nums[k + 1]
            when (ops[k]) {
                '*' -> vals[vals.size - 1] = vals[vals.size - 1] * b
                '/' -> {
                    if (b == 0.0) return "On ne peut pas diviser par zéro."
                    vals[vals.size - 1] = vals[vals.size - 1] / b
                }
                else -> { vals.add(b); ops2.add(ops[k]) }
            }
        }
        var r = vals[0]
        for (k in ops2.indices) r = if (ops2[k] == '+') r + vals[k + 1] else r - vals[k + 1]
        return dire(r)
    }

    // ---------- notes ----------

    private fun fichierNotes(ctx: Context) = File(ctx.filesDir, "notes.txt")

    private fun ajouterNote(ctx: Context, texte: String): String {
        val propre = texte.replace('\n', ' ').trim()
        if (propre.isEmpty()) return "Que dois-je noter ?"
        val ligne = SimpleDateFormat("dd/MM HH:mm", Locale.FRENCH).format(Date()) + " | " + propre
        fichierNotes(ctx).appendText(ligne + "\n")
        try { Cartes.poser("Note", propre) } catch (e: Exception) { }
        return "C'est noté."
    }

    private fun lireNotes(ctx: Context): String {
        val f = fichierNotes(ctx)
        if (!f.exists()) return "Tu n'as aucune note."
        val l = f.readLines().filter { it.isNotBlank() }
        if (l.isEmpty()) return "Tu n'as aucune note."
        val dernieres = l.takeLast(3).map { it.substringAfter(" | ") }
        try { Cartes.poser("Notes", dernieres.joinToString("\n")) } catch (e: Exception) { }
        return "Tes dernières notes : " + dernieres.joinToString(" ; ") + "."
    }

    // ---------- photo / video ----------

    private fun photo(ctx: Context, t: List<String>): String? {
        val s = t.joinToString(" ")
        if (Regex("\\b(?:envoie|envoi|partage|montre|affiche|ouvre|supprime|efface|regarde|derniere|dernieres|galerie|album|dans)\\b").containsMatchIn(s)) return null
        val verbe = Regex("^(?:(?:peux tu|tu peux|je veux|j aimerais|je voudrais) )?(?:prends|prend|prendre|fais|fait|faire|filme|filmer|enregistre|enregistrer)\\b").containsMatchIn(s)
        val objet = Regex("\\b(?:photo|selfie|video|image)\\b").containsMatchIn(s) || s.startsWith("filme")
        if (!verbe || !objet) return null
        val video = Regex("\\b(?:video|filme|filmer)\\b").containsMatchIn(s)
        val cote = if (Regex("\\b(?:selfie|avant|face|frontale)\\b").containsMatchIn(s)) "avant"
            else if (Regex("\\b(?:arriere|derriere|dos)\\b").containsMatchIn(s)) "arriere" else ""
        var secondes = 30
        for (i in t.indices) {
            val mult = if (t[i] == "seconde" || t[i] == "secondes") 1 else if (t[i] == "minute" || t[i] == "minutes") 60 else 0
            if (mult == 0 || i == 0) continue
            var j = i - 1
            while (j >= 0 && (t[j] in MOTS_NOMBRE || t[j][0].isDigit())) j--
            val n = nombreA(t, j + 1)
            if (n != null && n.second == i) secondes = (n.first * mult).toInt()
        }
        return AppareilPhoto.prendre(ctx, video, cote, secondes)
    }

    // ---------- appel ----------

    private fun appel(ctx: Context, t: List<String>): String? {
        val s = t.joinToString(" ")
        if (APPEL_NON.containsMatchIn(s)) return null
        val m = APPEL.find(s) ?: return null
        val cible = m.groupValues[1].trim()
        if (cible.isEmpty() || cible.startsWith("moi")) return null
        val ct = cible.split(" ")
        val estNumero = ct.all { it[0].isDigit() || it in MOTS_NOMBRE } && ct.any { it[0].isDigit() || it != "et" }
        val rep = if (estNumero) Appel.demarrer(ctx, "", cible) else Appel.demarrer(ctx, Moi.resolu(ctx, cible), "")
        if (rep.contains("Dis oui pour confirmer")) attenteAppel = System.currentTimeMillis()
        return rep
    }

    fun attendreOui() { attenteAppel = System.currentTimeMillis() }

    private fun estOui(t: List<String>): Boolean {
        val s = t.joinToString(" ")
        return t[0] in setOf("oui", "ouais", "ok", "confirme", "yes", "yep") || s.startsWith("vas y") || s.startsWith("d accord") || s.startsWith("c est bon")
    }

    private fun estNon(t: List<String>): Boolean {
        val s = t.joinToString(" ")
        return t[0] in setOf("non", "nan", "nope", "annule") || s.startsWith("laisse tomber")
    }

    fun traiter(ctx: Context, texte: String): String? {
        val t = mots(texte)
        if (t.isEmpty()) return null
        val s = t.joinToString(" ")
        val now = System.currentTimeMillis()

        // Confirmations en attente (appel, effacement des notes). Toute autre phrase les annule.
        if (attenteAppel != 0L) {
            val encore = now - attenteAppel < 60000L
            attenteAppel = 0L
            if (encore && estOui(t)) return Appel.confirmer(ctx)
            Appel.annuler()
            if (encore && estNon(t)) return "D'accord, j'annule l'appel."
        }
        if (attenteEffacer != 0L) {
            val encore = now - attenteEffacer < 20000L
            attenteEffacer = 0L
            if (encore && estOui(t)) {
                fichierNotes(ctx).delete()
                return "Toutes tes notes sont effacées."
            }
            if (encore && estNon(t)) return "D'accord, je garde tes notes."
        }

        val mn = NOTE.find(texte)
        if (mn != null) return ajouterNote(ctx, mn.groupValues[1])
        if (NOTES_LIRE.matches(s)) return lireNotes(ctx)
        if (NOTES_EFFACER.matches(s)) {
            attenteEffacer = now
            return "Je vais effacer toutes tes notes. Dis oui pour confirmer."
        }
        appel(ctx, t)?.let { return it }
        photo(ctx, t)?.let { return it }
        return calculer(t)
    }
}
