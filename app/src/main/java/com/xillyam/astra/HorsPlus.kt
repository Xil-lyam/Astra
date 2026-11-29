package com.xillyam.astra

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Réponses locales en plus : dates relatives, pourcentages, maths, TVA, conversions, capitales, stockage, réseau. */
object HorsPlus {
    private const val NB = "(-?\\d+(?:[.,]\\d+)?)"

    private fun num(s: String): Double = s.replace(",", ".").toDouble()

    private fun fmt(r: Double): String {
        if (r == Math.floor(r) && Math.abs(r) < 1e15) return r.toLong().toString()
        var s = String.format(Locale.FRENCH, if (Math.abs(r) < 1) "%.4f" else "%.2f", r)
        s = s.trimEnd('0').trimEnd(',')
        return s
    }

    private fun dateFr(c: Calendar): String =
        SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRENCH).format(c.time)

    private fun zero(c: Calendar) {
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
    }

    fun repondre(ctx: Context, n0: String): String? {
        try {
            val n = n0.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ")
            return decaler(n) ?: joursAvant(n) ?: pourcentage(n) ?: maths(n) ?: tva(n)
                ?: conversion(n) ?: capitale(n) ?: stockage(n) ?: reseau(ctx, n)
                ?: photos(ctx, n) ?: fenetresPlus(ctx, n) ?: fenetres(ctx, n) ?: camera(ctx, n) ?: musiqueSaut(ctx, n) ?: recherche(ctx, n)
        } catch (e: Exception) { }
        return null
    }

    private fun decaler(n: String): String? {
        if (!Regex("quel jour|quelle date|on sera|on etait|ce sera|c etait").containsMatchIn(n)) return null
        var k = 0
        var champ = Calendar.DAY_OF_YEAR
        val m = Regex("\\b(dans|il y a) (\\d{1,4}) (jours?|semaines?|mois|ans?|annees?)\\b").find(n)
        if (m != null) {
            k = m.groupValues[2].toInt()
            val u = m.groupValues[3]
            champ = when {
                u.startsWith("jour") -> Calendar.DAY_OF_YEAR
                u.startsWith("semaine") -> Calendar.WEEK_OF_YEAR
                u == "mois" -> Calendar.MONTH
                else -> Calendar.YEAR
            }
            if (m.groupValues[1] == "il y a") k = -k
        } else {
            k = when {
                n.contains("apres demain") -> 2
                n.contains("demain") -> 1
                n.contains("avant hier") -> -2
                n.contains("hier") -> -1
                else -> return null
            }
        }
        val c = Calendar.getInstance()
        c.add(champ, k)
        return (if (k >= 0) "Ce sera le " else "C'était le ") + dateFr(c) + "."
    }

    private fun joursAvant(n: String): String? {
        if (!n.contains("jours") || !(n.contains("avant") || n.contains("jusqu"))) return null
        val now = Calendar.getInstance()
        val cible = Calendar.getInstance()
        val nom: String
        if (n.contains("noel")) {
            nom = "Noël"
            cible.set(now.get(Calendar.YEAR), Calendar.DECEMBER, 25)
        } else if (n.contains("nouvel an") || n.contains("jour de l an")) {
            nom = "le nouvel an"
            cible.set(now.get(Calendar.YEAR) + 1, Calendar.JANUARY, 1)
        } else {
            return null
        }
        zero(now)
        zero(cible)
        if (cible.before(now)) cible.add(Calendar.YEAR, 1)
        val j = Math.round((cible.timeInMillis - now.timeInMillis) / 86400000.0).toInt()
        if (j == 0) return "C'est aujourd'hui !"
        return "Il reste " + j + (if (j > 1) " jours" else " jour") + " avant " + nom + "."
    }

    private fun pourcentage(n: String): String? {
        val m = Regex(NB + " ?(?:%|pour cent) de " + NB).find(n) ?: return null
        val p = num(m.groupValues[1])
        val x = num(m.groupValues[2])
        return fmt(p) + " pour cent de " + fmt(x) + " font " + fmt(x * p / 100) + "."
    }

    private fun maths(n: String): String? {
        Regex("racine(?: carree)? (?:de |d )?" + NB).find(n)?.let {
            val a = num(it.groupValues[1])
            if (a < 0) return "Il n'y a pas de racine réelle pour un nombre négatif."
            return "La racine carrée de " + fmt(a) + " fait " + fmt(Math.sqrt(a)) + "."
        }
        Regex(NB + " au (carre|cube)").find(n)?.let {
            val a = num(it.groupValues[1])
            val r = if (it.groupValues[2] == "carre") a * a else a * a * a
            return fmt(a) + " au " + it.groupValues[2].replace("carre", "carré") + " fait " + fmt(r) + "."
        }
        Regex(NB + " (?:a la )?puissance " + NB).find(n)?.let {
            val a = num(it.groupValues[1])
            val b = num(it.groupValues[2])
            val r = Math.pow(a, b)
            if (r.isNaN() || r.isInfinite()) return null
            return fmt(a) + " puissance " + fmt(b) + " fait " + fmt(r) + "."
        }
        return null
    }

    private fun tva(n: String): String? {
        val m = Regex(NB + " ?(ht|ttc)\\b").find(n) ?: return null
        val t = Regex("tva (?:a |de |au )?(\\d{1,2}(?:[.,]\\d+)?)").find(n)?.let { num(it.groupValues[1]) } ?: 20.0
        val a = num(m.groupValues[1])
        val k = 1 + t / 100
        if (m.groupValues[2] == "ht") {
            return fmt(a) + " hors taxe font " + fmt(a * k) + " toutes taxes comprises, avec " + fmt(t) + " pour cent de TVA."
        } else {
            return fmt(a) + " toutes taxes comprises font " + fmt(a / k) + " hors taxe, avec " + fmt(t) + " pour cent de TVA."
        }
    }

    private val unites = mapOf(
        "kilometres" to "km", "kilometre" to "km", "km" to "km",
        "centimetres" to "cm", "centimetre" to "cm", "cm" to "cm",
        "metres" to "m", "metre" to "m", "m" to "m",
        "miles" to "mi", "mile" to "mi",
        "pieds" to "ft", "pied" to "ft",
        "pouces" to "in", "pouce" to "in",
        "kilogrammes" to "kg", "kilogramme" to "kg", "kilos" to "kg", "kilo" to "kg", "kg" to "kg",
        "grammes" to "g", "gramme" to "g", "g" to "g",
        "livres" to "lb", "livre" to "lb", "lb" to "lb",
        "litres" to "L", "litre" to "L", "l" to "L",
        "millilitres" to "ml", "millilitre" to "ml", "ml" to "ml",
        "gallons" to "gal", "gallon" to "gal",
        "celsius" to "C", "fahrenheit" to "F"
    )
    private val facteur = mapOf(
        "m" to 1.0, "km" to 1000.0, "cm" to 0.01, "mi" to 1609.344, "ft" to 0.3048, "in" to 0.0254,
        "kg" to 1.0, "g" to 0.001, "lb" to 0.45359237,
        "L" to 1.0, "ml" to 0.001, "gal" to 3.785411784
    )
    private val famille = mapOf(
        "m" to 1, "km" to 1, "cm" to 1, "mi" to 1, "ft" to 1, "in" to 1,
        "kg" to 2, "g" to 2, "lb" to 2,
        "L" to 3, "ml" to 3, "gal" to 3,
        "C" to 4, "F" to 4
    )
    private val noms = mapOf(
        "km" to "kilomètres", "m" to "mètres", "cm" to "centimètres", "mi" to "miles",
        "ft" to "pieds", "in" to "pouces", "kg" to "kilos", "g" to "grammes", "lb" to "livres",
        "L" to "litres", "ml" to "millilitres", "gal" to "gallons",
        "C" to "degrés Celsius", "F" to "degrés Fahrenheit"
    )
    private val alt = unites.keys.sortedByDescending { it.length }.joinToString("|")
    private val convRx = Regex(NB + " ?(?:degres )?(" + alt + ")\\b (?:en|vers|a|dans) (?:des |les |de |du )?(" + alt + ")\\b")

    private fun conversion(n: String): String? {
        val m = convRx.find(n) ?: return null
        val a = num(m.groupValues[1])
        val de = unites[m.groupValues[2]] ?: return null
        val vers = unites[m.groupValues[3]] ?: return null
        if (de == vers) return null
        val r: Double
        if (famille[de] == 4 && famille[vers] == 4) {
            r = if (de == "C") a * 9 / 5 + 32 else (a - 32) * 5 / 9
        } else {
            if (famille[de] != famille[vers]) return null
            r = a * (facteur[de] ?: return null) / (facteur[vers] ?: return null)
        }
        return fmt(a) + " " + (noms[de] ?: de) + " font " + fmt(r) + " " + (noms[vers] ?: vers) + "."
    }

    private val capitales = mapOf(
        "france" to "Paris", "madagascar" to "Antananarivo", "allemagne" to "Berlin",
        "espagne" to "Madrid", "italie" to "Rome", "portugal" to "Lisbonne",
        "royaume uni" to "Londres", "angleterre" to "Londres", "belgique" to "Bruxelles",
        "suisse" to "Berne", "pays bas" to "Amsterdam", "suede" to "Stockholm",
        "norvege" to "Oslo", "pologne" to "Varsovie", "grece" to "Athènes",
        "ukraine" to "Kyiv", "russie" to "Moscou", "turquie" to "Ankara",
        "etats unis" to "Washington", "usa" to "Washington", "canada" to "Ottawa",
        "mexique" to "Mexico", "bresil" to "Brasilia", "argentine" to "Buenos Aires",
        "chine" to "Pékin", "japon" to "Tokyo", "inde" to "New Delhi",
        "coree du sud" to "Séoul", "indonesie" to "Jakarta", "thailande" to "Bangkok",
        "vietnam" to "Hanoï", "arabie saoudite" to "Riyad", "australie" to "Canberra",
        "egypte" to "Le Caire", "maroc" to "Rabat", "algerie" to "Alger", "tunisie" to "Tunis",
        "senegal" to "Dakar", "cote d ivoire" to "Yamoussoukro", "cameroun" to "Yaoundé",
        "kenya" to "Nairobi", "nigeria" to "Abuja", "afrique du sud" to "Pretoria",
        "ethiopie" to "Addis-Abeba", "maurice" to "Port-Louis", "comores" to "Moroni",
        "mozambique" to "Maputo", "tanzanie" to "Dodoma", "rdc" to "Kinshasa",
        "congo" to "Brazzaville", "gabon" to "Libreville", "mali" to "Bamako",
        "niger" to "Niamey", "burkina faso" to "Ouagadougou", "guinee" to "Conakry"
    )

    private fun capitale(n: String): String? {
        val m = Regex("capitale (?:de la |de l |de |du |des |d )(.+)$").find(n) ?: return null
        val pays = m.groupValues[1].trim().trimEnd('.').trim()
            .removePrefix("la ").removePrefix("le ").removePrefix("l ").removePrefix("les ")
        val c = capitales[pays] ?: return null
        return "La capitale est " + c + "."
    }

    private fun stockage(n: String): String? {
        if (!Regex("stockage|espace").containsMatchIn(n)) return null
        if (!Regex("libre|reste|disponible|combien").containsMatchIn(n)) return null
        val st = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val libre = st.availableBytes / 1e9
        val total = st.totalBytes / 1e9
        return "Il te reste " + fmt(Math.round(libre * 10) / 10.0) + " gigaoctets libres sur " +
            fmt(Math.round(total * 10) / 10.0) + "."
    }

    private fun reseau(ctx: Context, n: String): String? {
        if (n.length > 50) return null
        if (!Regex("\\b(j ai|ai je|suis je|y a t il)\\b").containsMatchIn(n)) return null
        if (!Regex("\\b(internet|connexion|reseau|connecte)\\b").containsMatchIn(n)) return null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val net = cm.activeNetwork ?: return "Non, tu n'as aucune connexion pour le moment."
        val cap = cm.getNetworkCapabilities(net) ?: return "Non, tu n'as aucune connexion pour le moment."
        val wifi = cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        val mob = cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
        val ok = cap.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val via = if (wifi) "en Wi-Fi" else if (mob) "en données mobiles" else ""
        if (!ok) return "Tu es connecté " + via + " mais sans accès à internet."
        return "Oui, tu es connecté " + via + "."
    }

    private fun photos(ctx: Context, n: String): String? {
        if (n.length > 60 || n.contains("ferme")) return null
        if (!Regex("\\b(montre|affiche|fais voir|voir)\\b").containsMatchIn(n)) return null
        if (!Regex("\\b(photos?|images?|captures?|galerie)\\b").containsMatchIn(n)) return null
        val dossier = when {
            n.contains("capture") || n.contains("screenshot") -> "Screenshots"
            n.contains("whatsapp") -> "WhatsApp Images"
            n.contains("appareil") || n.contains("camera") -> "Camera"
            else -> ""
        }
        var jours = 0
        if (n.contains("aujourd hui")) jours = 1
        else if (n.contains("hier")) jours = 2
        else if (n.contains("semaine")) jours = 7
        else Regex("(\\d{1,3}) derniers? jours").find(n)?.let { jours = it.groupValues[1].toInt() }
        return Photos.montrer(ctx, dossier, jours)
    }

    private fun fenetres(ctx: Context, n: String): String? {
        if (n.length > 50 || !n.contains("fenetres")) return null
        if (Regex("\\b(retrecis|reduis|diminue|plus petites?)\\b").containsMatchIn(n))
            return Fenetres.taille(ctx, "reduire", 20)
        return null
    }

    private fun musiqueSaut(ctx: Context, n: String): String? {
        if (n.length > 60) return null
        val m = Regex("\\b(avance|avancer|recule|reculer)\\b.*?(\\d{1,3}) ?(secondes?|sec|minutes?|min)\\b").find(n) ?: return null
        var sec = m.groupValues[2].toInt()
        if (m.groupValues[3].startsWith("min")) sec *= 60
        val action = if (m.groupValues[1].startsWith("avanc")) "avancer" else "reculer"
        val a = org.json.JSONObject().put("action", action).put("secondes", sec)
        return Musique.controleJson(ctx, a)
    }

    private fun recherche(ctx: Context, n: String): String? {
        if (Regex("musique|morceau|chanson|titre|contact|photo|message|appel").containsMatchIn(n)) return null
        val m = Regex("^(?:astra )?(?:cherche|recherche|google|googlise)(?: moi)? (.+)$").find(n) ?: return null
        var q = m.groupValues[1].trim()
        for (p in listOf("sur internet ", "sur google ", "sur le web ", "pour ")) q = q.removePrefix(p)
        for (p in listOf(" sur internet", " sur google", " sur le web")) q = q.removeSuffix(p)
        q = q.trim()
        if (q.length < 2) return null
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://www.google.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8")))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "Je cherche " + q + "."
    }

    private fun fenetresPlus(ctx: Context, n: String): String? {
        if (n.length > 60 || !n.contains("fenetres")) return null
        val pc = Regex("(\\d{1,3}) ?(?:%|pour cent)").find(n)?.groupValues?.get(1)?.toInt() ?: 20
        if (Regex("\\b(agrandis|agrandir|zoome|zoomer|plus grandes?)\\b").containsMatchIn(n))
            return Fenetres.taille(ctx, "agrandir", pc)
        if (pc != 20 && Regex("\\b(retrecis|reduis|diminue|plus petites?)\\b").containsMatchIn(n))
            return Fenetres.taille(ctx, "reduire", pc)
        return null
    }

    private val langues = mapOf(
        "anglais" to "anglais", "espagnol" to "espagnol", "allemand" to "allemand",
        "italien" to "italien", "portugais" to "portugais", "arabe" to "arabe",
        "chinois" to "chinois", "japonais" to "japonais", "malgache" to "malgache",
        "francais" to "français", "russe" to "russe", "turc" to "turc"
    )

    private fun camera(ctx: Context, n: String): String? {
        if (n.length > 80) return null
        if (Regex("direct|live|conversation|interprete").containsMatchIn(n)) return null
        val action = when {
            Regex("\\b(traduis|traduire)\\b.*\\b(ce|cette|ca|le|la)\\b.*\\b(texte|panneau|document|page|ecrit|affiche|menu)\\b").containsMatchIn(n) -> "traduire"
            Regex("\\b(traduis|traduire)\\b.*\\b(ce que tu vois|l ecran)\\b").containsMatchIn(n) -> "traduire"
            Regex("\\b(lis|lire)\\b.*\\b(texte|ecrit|panneau|document|page|affiche|menu)\\b").containsMatchIn(n) -> "lire"
            Regex("\\b(decris|decrire)\\b").containsMatchIn(n) -> "decrire"
            Regex("qu est ce que tu vois|que vois tu|tu vois quoi|qu est ce qu il y a devant").containsMatchIn(n) -> "decrire"
            else -> return null
        }
        if (Regex("message|sms|mail|notification").containsMatchIn(n)) return null
        var langue = "français"
        if (action == "traduire") {
            Regex("\\ben (?:le |la )?(\\w+)$").find(n)?.let { m ->
                langues[m.groupValues[1]]?.let { langue = it }
            }
        }
        val source = when {
            n.contains("ecran") -> "ecran"
            n.contains("galerie") || n.contains("derniere photo") -> "galerie"
            else -> "camera"
        }
        val cam = if (n.contains("camera avant") || n.contains("selfie") || n.contains("de face")) "avant" else "arriere"
        return Vision.scanner(ctx, action, langue, source, cam)
    }
}
