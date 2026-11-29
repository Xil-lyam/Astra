package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.text.Normalizer
import java.util.Calendar

/** Reflexion par regles : questions de precision, deductions, calculs. Tout reste sur le telephone. */
object Raison {
    // ------------------------------------------------------------------
    // Outils
    // ------------------------------------------------------------------
    private val MOIS_N = listOf("janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout",
        "septembre", "octobre", "novembre", "decembre")
    private val MOIS_F = arrayOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
        "septembre", "octobre", "novembre", "décembre")
    private val JOURS_F = arrayOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")

    private val UNITES = mapOf("zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4,
        "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
        "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20, "vingts" to 20,
        "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60)

    private fun mots(texte: String): List<String> {
        var s = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        s = Regex("(\\d)[,.](\\d)").replace(s, "\$1_\$2")
        s = s.replace("%", " pourcent ").replace("pour cent", "pourcent")
        s = s.replace(Regex("[^a-z0-9_]+"), " ").trim()
        val l = s.split(" ").filter { it.isNotEmpty() }.toMutableList()
        while (l.isNotEmpty() && (l[0] == "astra" || l[0] == "hey" || l[0] == "ok")) l.removeAt(0)
        return l
    }

    private fun num(m: List<String>, d: Int): Pair<Double, Int>? {
        if (d >= m.size) return null
        val w0 = m[d]
        if (w0[0].isDigit()) {
            val v = w0.replace('_', '.').toDoubleOrNull() ?: return null
            return Pair(v, d + 1)
        }
        var total = 0L
        var cur = 0L
        var i = d
        var lu = false
        while (i < m.size) {
            val w = m[i]
            val u = UNITES[w]
            if (w == "quatre" && i + 1 < m.size && m[i + 1].startsWith("vingt")) {
                cur += 80; i += 2; lu = true; continue
            }
            if (u != null) { cur += u; lu = true }
            else if (w == "cent" || w == "cents") { cur = (if (cur == 0L) 1L else cur) * 100; lu = true }
            else if (w == "mille") { total += (if (cur == 0L) 1L else cur) * 1000; cur = 0; lu = true }
            else if (w == "et" && lu && i + 1 < m.size && UNITES.containsKey(m[i + 1])) { }
            else break
            i++
        }
        return if (lu) Pair((total + cur).toDouble(), i) else null
    }

    private class Seg(val v: Double, val a: Int, val b: Int)

    private fun segments(m: List<String>): List<Seg> {
        val r = ArrayList<Seg>()
        var i = 0
        while (i < m.size) {
            val w = m[i]
            if (w == "un" || w == "une" || w == "et") { i++; continue }
            val p = num(m, i)
            if (p != null && p.second > i) { r.add(Seg(p.first, i, p.second)); i = p.second } else i++
        }
        return r
    }

    private fun fmt(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return "?"
        val bd = java.math.BigDecimal(d).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
        return bd.toPlainString().replace('.', ',')
    }

    private fun now() = System.currentTimeMillis()

    // ------------------------------------------------------------------
    // 1. Questions de precision (l'ordre est incomplet, Astra demande ce qui manque)
    // ------------------------------------------------------------------
    @Volatile private var etat = ""
    @Volatile private var etatT = 0L
    @Volatile private var canal = ""
    @Volatile private var qui = ""
    @Volatile private var texteMsg = ""

    private val STOP_CONTACT = setOf("que", "qu", "dis", "en", "avec", "sur", "pour", "et", "disant", "par")
    private val DETS = setOf("le", "la", "les", "mon", "ma", "mes", "un", "une", "moi", "lui", "leur")
    private val NEGATION = setOf("annule", "supprime", "desactive", "efface", "arrete", "coupe", "eteins", "stop", "retire", "enleve")
    private val DEBUTS = setOf("allume", "eteins", "monte", "baisse", "ouvre", "lance", "joue", "mets", "prends",
        "fais", "filme", "appelle", "envoie", "coupe", "active", "cherche")

    private fun contactApres(t: List<String>): String {
        val i = t.indexOfFirst { it == "a" || it == "au" || it == "aux" }
        if (i < 0) return ""
        val r = ArrayList<String>()
        for (w in t.drop(i + 1)) {
            if (w in STOP_CONTACT) break
            if (w in DETS) continue
            r.add(w)
        }
        return r.joinToString(" ")
    }

    private fun texteDe(texte: String): String {
        val m = Regex("(?i)\\b(?:dis[- ]?lui|dis[- ]?leur|en disant|qui dit|disant)\\s*(?:que\\s+|qu['’]\\s*)?(.+)$").find(texte.trim())
        return m?.groupValues?.get(1)?.trim() ?: ""
    }

    private fun etapeMessage(ctx: Context): String {
        if (qui.isEmpty()) { etat = "msg_qui"; etatT = now(); return "À qui veux-tu l'envoyer ?" }
        if (canal.isEmpty()) { etat = "msg_canal"; etatT = now(); return "Par SMS, WhatsApp ou Messenger ?" }
        if (texteMsg.isEmpty()) { etat = "msg_texte"; etatT = now(); return "Que veux-tu lui dire ?" }
        etat = ""
        val phrase = "envoie un " + canal + " a " + qui + " dis lui que " + texteMsg
        return Moi.traiter(ctx, phrase) ?: "Je n'ai pas réussi à l'envoyer."
    }

    /** Appele au debut de Moi : si Astra attend une reponse, la traite. */
    fun suite(ctx: Context, texte: String): String? {
        if (etat.isEmpty()) return null
        if (now() - etatT > 60000L) { etat = ""; return null }
        val b = mots(texte)
        if (b.isEmpty()) return null
        if (b[0] in setOf("annule", "laisse", "stop", "rien", "non", "nan", "oublie", "tant")) {
            etat = ""
            return "D'accord, j'annule."
        }
        if (b.size > 8 || b[0] in DEBUTS) { etat = ""; return null }
        val rep = texte.trim()
        val courant = etat
        when (courant) {
            "alarme" -> {
                etat = ""
                var h = rep
                if (Regex("^\\d{1,2}$").matches(h) || (b.size == 1 && UNITES.containsKey(b[0]))) h = h + " heures"
                return Moi.traiter(ctx, "alarme a " + h) ?: "Je n'ai pas compris l'heure."
            }
            "minuteur" -> {
                etat = ""
                var d = rep
                if (b.none { it.startsWith("heure") || it.startsWith("minute") || it.startsWith("seconde") || it == "min" || it == "sec" || it == "quart" || it.startsWith("demi") })
                    d = d + " minutes"
                return Moi.traiter(ctx, "minuteur " + d) ?: "Je n'ai pas compris la durée."
            }
            "appel" -> {
                etat = ""
                return Moi.traiter(ctx, "appelle " + rep) ?: "Je n'ai pas trouvé qui appeler."
            }
            "musique" -> {
                etat = ""
                return Moi.traiter(ctx, "joue " + rep) ?: "Je n'ai pas trouvé ce titre."
            }
            "msg_qui" -> {
                qui = contactApres(listOf("a") + b).ifEmpty { b.joinToString(" ") }
                return etapeMessage(ctx)
            }
            "msg_canal" -> {
                val c = when {
                    b.any { it in setOf("whatsapp", "watsap", "whatsap", "ouatsap") } -> "whatsapp"
                    b.any { it in setOf("messenger", "messager", "facebook") } -> "messenger"
                    b.any { it in setOf("sms", "texto", "textos", "message", "classique") } -> "sms"
                    else -> ""
                }
                if (c.isEmpty()) { etatT = now(); return "SMS, WhatsApp ou Messenger ?" }
                canal = c
                return etapeMessage(ctx)
            }
            "msg_texte" -> {
                texteMsg = rep
                return etapeMessage(ctx)
            }
        }
        etat = ""
        return null
    }

    /** Dernier recours : l'ordre est reconnu mais incomplet, on pose la question qui manque. */
    fun completer(ctx: Context, texte: String, t: List<String>): String? {
        if (t.isEmpty() || t.size > 9) return null
        fun a(vararg m: String): Boolean = t.any { it in m }
        if (a(*NEGATION.toTypedArray())) return null
        val chiffre = t.any { w -> w.any { c -> c.isDigit() } } || t.any { UNITES.containsKey(it) } || a("midi", "minuit")

        if (a("alarme", "reveil", "reveille") && !a("volume", "sonnerie") && !chiffre) {
            etat = "alarme"; etatT = now()
            return "Pour quelle heure ?"
        }
        if (a("minuteur", "chrono", "timer") && !chiffre && !a("quart", "demi", "demie")) {
            etat = "minuteur"; etatT = now()
            return "Pendant combien de temps ?"
        }
        val vide = t.filter { it !in setOf("appelle", "appeler", "telephone", "contacte", "passer", "passe", "un", "une",
            "appel", "coup", "de", "fil", "quelqu", "je", "veux", "voudrais", "le", "la") }
        if (t[0] in setOf("appelle", "appeler", "telephone", "contacte", "passe", "passer") && vide.isEmpty()) {
            etat = "appel"; etatT = now()
            return "Qui veux-tu appeler ?"
        }
        if (a("envoie", "envoyer", "ecris", "ecrire") &&
            a("sms", "texto", "textos", "message", "messages", "whatsapp", "watsap", "whatsap", "ouatsap", "messenger", "messager", "facebook") &&
            !a("photo", "photos", "capture", "video", "musique", "position", "lien", "fichier")) {
            canal = when {
                a("whatsapp", "watsap", "whatsap", "ouatsap") -> "whatsapp"
                a("messenger", "messager", "facebook") -> "messenger"
                a("sms", "texto", "textos") -> "sms"
                else -> ""
            }
            qui = contactApres(t)
            texteMsg = texteDe(texte)
            if (qui.isNotEmpty() && canal.isNotEmpty()) return null
            return etapeMessage(ctx)
        }
        return null
    }

    // ------------------------------------------------------------------
    // 2. Deductions : une situation devient une proposition
    // ------------------------------------------------------------------
    private fun niveauBatterie(ctx: Context): Int = try {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
        bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
    } catch (e: Exception) { -1 }

    fun deviner(ctx: Context, t: List<String>): String? {
        if (t.isEmpty() || t.size > 12) return null
        val s = t.joinToString(" ")
        fun a(motif: String): Boolean = Regex(motif).containsMatchIn(s)

        if (a("\\b(?:je vais (?:me coucher|dormir|au lit)|je me couche|je vais faire dodo)\\b")) {
            etat = "alarme"; etatT = now()
            return "Bonne nuit ! Tu veux un réveil ? Donne-moi l'heure, ou dis non."
        }
        if (a("\\b(?:plus de batterie|presque plus de batterie|batterie (?:faible|critique|presque vide|basse)|va s eteindre|va bientot s eteindre)\\b")) {
            val p = niveauBatterie(ctx)
            val deb = if (p >= 0) "Il te reste " + p + " pour cent. " else ""
            return Moi.demander(deb + "Je coupe le Bluetooth pour économiser ?", "wifi_bluetooth",
                JSONObject().put("quoi", "bluetooth").put("allumer", false))
        }
        if (a("\\b(?:il y a du bruit|c est bruyant|je n entends pas la musique|j entends pas la musique)\\b"))
            return Moi.demander("Je monte le volume ?", "volume_reglage",
                JSONObject().put("action", "monter").put("flux", "musique"))
        if (a("\\bje veux (?:voir|regarder) (?:mes )?photos\\b|\\bmontre moi mes photos\\b"))
            return Moi.demander("Je te montre tes photos ?", "montrer_photos", JSONObject())
        if (t.size <= 6 && a("\\b(?:de la musique|envie de musique)\\b") && !a("\\b(?:joue|mets) .*(?:de|du) [a-z]{3,} [a-z]{3,}")) {
            etat = "musique"; etatT = now()
            return "Quel titre ou quel artiste ?"
        }
        if (t.size <= 5 && a("^(?:ca (?:marche|fonctionne) pas|ca bug|ca plante|rien ne marche|ca ne marche pas)$"))
            return "Désolée. Dis-moi ce qui ne marche pas, ou dis : envoie mes phrases ratées, ça m'aide à progresser."
        return null
    }

    // ------------------------------------------------------------------
    // 3. Calculs et raisonnement : dates, pourcentages, conversions, logique
    // ------------------------------------------------------------------
    private fun debutJour(): Calendar {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c
    }

    private fun uniteTemps(u: String): Boolean =
        u.startsWith("jour") || u.startsWith("semaine") || u.startsWith("mois") || u.startsWith("an")

    private fun ajouter(c: Calendar, n: Int, u: String) {
        when {
            u.startsWith("jour") -> c.add(Calendar.DAY_OF_MONTH, n)
            u.startsWith("semaine") -> c.add(Calendar.DAY_OF_MONTH, 7 * n)
            u.startsWith("mois") -> c.add(Calendar.MONTH, n)
            u.startsWith("an") -> c.add(Calendar.YEAR, n)
        }
    }

    private fun jourTxt(c: Calendar): String =
        JOURS_F[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH) + " " +
            MOIS_F[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR)

    private fun cibleDate(s: String, m: List<String>): Pair<Int, Int>? {
        if (m.contains("noel")) return Pair(25, 12)
        if (s.contains("nouvel an") || s.contains("jour de l an")) return Pair(1, 1)
        if (m.contains("halloween")) return Pair(31, 10)
        if (s.contains("saint valentin")) return Pair(14, 2)
        for (i in m.indices) {
            val mi = MOIS_N.indexOf(m[i])
            if (mi >= 0 && i >= 1) {
                val j = if (m[i - 1] == "premier" || m[i - 1] == "1er") 1 else m[i - 1].toIntOrNull()
                if (j != null && j in 1..31) return Pair(j, mi + 1)
            }
        }
        return null
    }

    private fun dates(s: String, m: List<String>): String? {
        val demande = s.contains("quel jour") || s.contains("quelle date") || s.contains("on sera") ||
            s.contains("on est") || s.contains("serons nous") || s.contains("sera ce") || s.contains("c etait")

        // dans trois jours, quel jour on est ?
        val iDans = m.indexOf("dans")
        if (demande && iDans >= 0 && !s.contains("quelle heure")) {
            val p = num(m, iDans + 1)
            if (p != null && p.second < m.size && uniteTemps(m[p.second])) {
                val c = Calendar.getInstance()
                ajouter(c, p.first.toInt(), m[p.second])
                return "Ce sera le " + jourTxt(c) + "."
            }
        }
        // il y a deux semaines, c'etait quel jour ?
        for (i in 0 until m.size - 3) {
            if (m[i] == "il" && m[i + 1] == "y" && m[i + 2] == "a" && demande) {
                val p = num(m, i + 3)
                if (p != null && p.second < m.size && uniteTemps(m[p.second])) {
                    val c = Calendar.getInstance()
                    ajouter(c, -p.first.toInt(), m[p.second])
                    return "C'était le " + jourTxt(c) + "."
                }
            }
        }
        // demain, hier
        if (demande || s.contains("c est quoi")) {
            val off = when {
                s.contains("apres demain") -> 2
                s.contains("avant hier") -> -2
                m.contains("demain") -> 1
                m.contains("hier") -> -1
                else -> 0
            }
            if (off != 0) {
                val c = Calendar.getInstance()
                c.add(Calendar.DAY_OF_MONTH, off)
                return (if (off > 0) "Ce sera le " else "C'était le ") + jourTxt(c) + "."
            }
        }
        // combien de jours avant Noel, le 14 juillet...
        if (s.contains("combien") && (m.contains("avant") || s.contains("jusqu") || s.contains("d ici") || s.contains("il reste"))) {
            val cb = cibleDate(s, m)
            if (cb != null) {
                val auj = debutJour()
                val c = debutJour()
                c.set(auj.get(Calendar.YEAR), cb.second - 1, cb.first, 0, 0, 0)
                c.set(Calendar.MILLISECOND, 0)
                if (c.before(auj)) c.add(Calendar.YEAR, 1)
                val jours = Math.round((c.timeInMillis - auj.timeInMillis) / 86400000.0).toInt()
                return when (jours) {
                    0 -> "C'est aujourd'hui !"
                    1 -> "C'est demain !"
                    else -> "Il reste " + jours + " jours."
                }
            }
        }
        // quel jour etait le 14 juillet 1789 ?
        if (s.contains("quel jour")) {
            for (i in 1 until m.size - 1) {
                val mi = MOIS_N.indexOf(m[i])
                val an = m[i + 1].toIntOrNull()
                val j = m[i - 1].toIntOrNull()
                if (mi >= 0 && an != null && an in 1000..3000 && j != null && j in 1..31) {
                    val c = java.util.GregorianCalendar(an, mi, j)
                    if (c.get(Calendar.DAY_OF_MONTH) != j) return null
                    return "Ce jour-là, c'était un " + JOURS_F[c.get(Calendar.DAY_OF_WEEK) - 1] + "."
                }
            }
        }
        // quelle heure sera-t-il dans deux heures ?
        if (s.contains("quelle heure") && iDans >= 0 && (s.contains("sera") || s.contains("serait"))) {
            val p = num(m, iDans + 1)
            if (p != null && p.second < m.size) {
                val u = m[p.second]
                val c = Calendar.getInstance()
                if (u.startsWith("heure")) c.add(Calendar.MINUTE, 60 * p.first.toInt())
                else if (u.startsWith("minute") || u == "min") c.add(Calendar.MINUTE, p.first.toInt())
                else return null
                val mi = c.get(Calendar.MINUTE)
                return "Il sera " + c.get(Calendar.HOUR_OF_DAY) + " heures " + (if (mi < 10) "0" + mi else "" + mi) + "."
            }
        }
        // age et annees bissextiles
        for (i in 0 until m.size - 2) {
            if (m[i] == "ne" && m[i + 1] == "en" && s.contains("age")) {
                val an = m[i + 2].toIntOrNull()
                if (an != null && an in 1900..2100) {
                    val age = Calendar.getInstance().get(Calendar.YEAR) - an
                    return "Tu as environ " + age + " ans."
                }
            }
        }
        if (s.contains("bissextile")) {
            val an = m.firstNotNullOfOrNull { it.toIntOrNull() }
            if (an != null && an in 1..9999) {
                val b = (an % 4 == 0 && an % 100 != 0) || an % 400 == 0
                return if (b) an.toString() + " est une année bissextile." else an.toString() + " n'est pas une année bissextile."
            }
        }
        return null
    }

    private class U(val nom: String, val type: String, val f: Double)
    private val UNITS = HashMap<String, U>()

    init {
        fun add(u: U, vararg cles: String) { for (c in cles) UNITS[c] = u }
        add(U("kilomètres", "long", 1000.0), "km", "kilometre", "kilometres")
        add(U("mètres", "long", 1.0), "m", "metre", "metres")
        add(U("centimètres", "long", 0.01), "cm", "centimetre", "centimetres")
        add(U("miles", "long", 1609.344), "mile", "miles")
        add(U("pieds", "long", 0.3048), "pied", "pieds", "ft")
        add(U("pouces", "long", 0.0254), "pouce", "pouces", "inch")
        add(U("kilos", "masse", 1.0), "kg", "kilo", "kilos", "kilogramme", "kilogrammes")
        add(U("grammes", "masse", 0.001), "g", "gramme", "grammes")
        add(U("livres", "masse", 0.45359237), "livre", "livres", "lb", "lbs")
        add(U("onces", "masse", 0.0283495), "once", "onces", "oz")
        add(U("litres", "vol", 1.0), "l", "litre", "litres")
        add(U("millilitres", "vol", 0.001), "ml", "millilitre", "millilitres")
        add(U("gallons", "vol", 3.78541), "gallon", "gallons")
        add(U("degrés Celsius", "tempC", 1.0), "celsius")
        add(U("degrés Fahrenheit", "tempF", 1.0), "fahrenheit")
    }

    private fun premier(n: Long): Long {
        if (n < 2) return n
        var d = 2L
        while (d * d <= n) {
            if (n % d == 0L) return d
            d++
        }
        return n
    }

    private fun maths(s: String, m: List<String>): String? {
        val segs = segments(m)
        if (segs.isEmpty()) return null

        // pourcentages
        val ip = m.indexOf("pourcent")
        if (ip >= 1) {
            val p = segs.firstOrNull { it.b == ip }
            val base = segs.firstOrNull { it.a == ip + 2 }
            if (p != null && base != null && ip + 1 < m.size && (m[ip + 1] == "de" || m[ip + 1] == "sur")) {
                val pv = p.v
                val bv = base.v
                return when {
                    s.contains("remise") || s.contains("solde") || s.contains("reduction") || s.contains("promo") || s.contains("rabais") ->
                        "Après " + fmt(pv) + " pour cent de remise, ça fait " + fmt(bv * (1 - pv / 100)) + "."
                    s.contains("pourboire") || s.contains("tip") ->
                        "Le pourboire est de " + fmt(bv * pv / 100) + ", soit " + fmt(bv * (1 + pv / 100)) + " au total."
                    s.contains("augmentation") || s.contains("augmente") || s.contains("tva") || s.contains("taxe") ->
                        "Avec " + fmt(pv) + " pour cent en plus, ça fait " + fmt(bv * (1 + pv / 100)) + "."
                    else -> fmt(pv) + " pour cent de " + fmt(bv) + " font " + fmt(bv * pv / 100) + "."
                }
            }
        }
        if (segs.size >= 2 && (s.contains("quel pourcentage") || s.contains("quelle proportion")) && segs[1].v != 0.0)
            return fmt(segs[0].v / segs[1].v * 100) + " pour cent."

        // moitie, double, triple, quart, tiers
        if (!s.contains("heure") && !s.contains("alarme") && !s.contains("minuteur")) {
            val k = m.indexOfFirst { it == "moitie" || it == "double" || it == "triple" || it == "quart" || it == "tiers" }
            if (k >= 0) {
                val sg = segs.firstOrNull { it.a > k }
                if (sg != null) {
                    val v = sg.v
                    return when (m[k]) {
                        "moitie" -> "La moitié de " + fmt(v) + ", c'est " + fmt(v / 2) + "."
                        "double" -> "Le double de " + fmt(v) + ", c'est " + fmt(v * 2) + "."
                        "triple" -> "Le triple de " + fmt(v) + ", c'est " + fmt(v * 3) + "."
                        "quart" -> "Le quart de " + fmt(v) + ", c'est " + fmt(v / 4) + "."
                        else -> "Le tiers de " + fmt(v) + ", c'est " + fmt(v / 3) + "."
                    }
                }
            }
        }

        // racine, carre, cube, puissance, factorielle
        if (m.contains("racine")) {
            val v = segs[0].v
            if (v >= 0) return "La racine carrée de " + fmt(v) + " est " + fmt(Math.sqrt(v)) + "."
        }
        if (m.contains("carre") && !m.contains("racine") && !m.contains("metre") && !m.contains("metres")) {
            val v = segs[0].v
            return "Le carré de " + fmt(v) + " est " + fmt(v * v) + "."
        }
        if (m.contains("cube")) {
            val v = segs[0].v
            return "Le cube de " + fmt(v) + " est " + fmt(v * v * v) + "."
        }
        if (m.contains("puissance") && segs.size >= 2) {
            val r = Math.pow(segs[0].v, segs[1].v)
            if (!r.isNaN() && !r.isInfinite() && Math.abs(r) < 1e15)
                return fmt(segs[0].v) + " puissance " + fmt(segs[1].v) + " fait " + fmt(r) + "."
        }
        if (m.contains("factorielle")) {
            val n = segs[0].v.toInt()
            if (n in 0..20) {
                var f = 1L
                for (i in 2..n) f *= i
                return "Factorielle de " + n + " : " + f + "."
            }
        }

        // nombre premier, pair, impair
        val v0 = segs[0].v
        if (v0 >= 0 && v0 < 1e12 && v0 == Math.floor(v0)) {
            val n = v0.toLong()
            if (s.contains("premier") && !s.contains("premier mai")) {
                val d = premier(n)
                return if (n >= 2 && d == n) n.toString() + " est un nombre premier."
                else if (n < 2) n.toString() + " n'est pas un nombre premier."
                else n.toString() + " n'est pas premier, il est divisible par " + d + "."
            }
            if (m.contains("impair")) return if (n % 2L == 1L) n.toString() + " est impair." else n.toString() + " n'est pas impair, il est pair."
            if (m.contains("pair")) return if (n % 2L == 0L) n.toString() + " est pair." else n.toString() + " n'est pas pair, il est impair."
        }

        // comparaisons et statistiques
        if (segs.size >= 2) {
            val vals = segs.map { it.v }
            if (s.contains("plus grand") || s.contains("maximum") || m.contains("max"))
                return "Le plus grand est " + fmt(vals.max()) + "."
            if (s.contains("plus petit") || s.contains("minimum") || m.contains("min"))
                return "Le plus petit est " + fmt(vals.min()) + "."
            if (m.contains("moyenne")) return "La moyenne est " + fmt(vals.sum() / vals.size) + "."
            if (m.contains("croissant")) return vals.sorted().joinToString(", ") { fmt(it) } + "."
            if (m.contains("decroissant")) return vals.sortedDescending().joinToString(", ") { fmt(it) } + "."
            if ((m.contains("partage") || m.contains("repartis") || m.contains("reparti")) && vals[1] != 0.0)
                return "Chacun aura " + fmt(vals[0] / vals[1]) + "."
        }

        // conversions d'unites
        for (sg in segs) {
            var i = sg.b
            if (i < m.size && (m[i] == "degres" || m[i] == "degre")) i++
            if (i + 2 < m.size && (m[i + 1] == "en" || m[i + 1] == "vers" || m[i + 1] == "au")) {
                val u1 = UNITS[m[i]]
                val u2 = UNITS[m[i + 2]]
                if (u1 != null && u2 != null) {
                    if (u1.type == "tempC" && u2.type == "tempF")
                        return fmt(sg.v) + " " + u1.nom + " font " + fmt(sg.v * 9 / 5 + 32) + " " + u2.nom + "."
                    if (u1.type == "tempF" && u2.type == "tempC")
                        return fmt(sg.v) + " " + u1.nom + " font " + fmt((sg.v - 32) * 5 / 9) + " " + u2.nom + "."
                    if (u1.type == u2.type && !u1.type.startsWith("temp"))
                        return fmt(sg.v) + " " + u1.nom + " font environ " + fmt(sg.v * u1.f / u2.f) + " " + u2.nom + "."
                }
            }
        }
        return null
    }

    /** Dates, pourcentages, conversions, logique. Retourne null si la phrase n'est pas un calcul. */
    fun calculer(ctx: Context, texte: String): String? {
        val m = mots(texte)
        if (m.isEmpty() || m.size > 20) return null
        val s = m.joinToString(" ")
        return try { dates(s, m) ?: maths(s, m) } catch (e: Exception) { null }
    }
}
