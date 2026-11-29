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
        val tout = n0.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ")
        if (Regex("^(?:astra )?(?:repete|redis|repete moi|tu peux repeter|qu est ce que tu as dit)(?: ca)?$").containsMatchIn(tout) &&
            derniereRep.isNotEmpty() && System.currentTimeMillis() - tempsSuite < 300000L) return derniereRep
        val texte = suiteQuestion(tout) ?: n0
        val r = repondreBrut(ctx, texte)
        if (r != null) retenir(texte, r)
        return r
    }

    private fun repondreBrut(ctx: Context, n0: String): String? {
        try {
            val n = n0.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ")
            return decaler(n) ?: joursAvant(n) ?: pourcentage(n) ?: maths(n) ?: tva(n)
                ?: conversion(n) ?: capitale(n) ?: stockage(n) ?: reseau(ctx, n)
                ?: causette(n) ?: enchaine(n) ?: jourDeDate(n) ?: heureVille(n) ?: moisAnnee(n)
                ?: envoiPhoto(ctx, n) ?: effacerMessage(ctx, n)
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

    private val mois = listOf("janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre")
    private val moisFr = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")

    private fun causette(n: String): String? {
        if (n.length > 50) return null
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (Regex("^(?:astra )?(?:bonjour|salut|coucou|hello|bonsoir)(?: astra)?$").containsMatchIn(n))
            return (if (h >= 18 || h < 5) "Bonsoir" else "Bonjour") + ", je t'écoute."
        if (Regex("^(?:astra )?(?:comment )?(?:ca va|tu vas bien|ca roule)(?: astra)?$").containsMatchIn(n))
            return "Ça va très bien, merci. Et toi ?"
        if (Regex("qui es tu|tu es qui|comment tu t appelles|comment t appelles tu|presente toi|c est quoi astra").containsMatchIn(n))
            return "Je suis Astra, ton assistant vocal. Je comprends beaucoup d'ordres directement sur le téléphone, même sans internet."
        if (Regex("^(?:astra )?(?:tu es la|tu m entends|tu m ecoutes)(?: astra)?$").containsMatchIn(n))
            return "Oui, je suis là."
        if (n.contains("bonne nuit")) return "Bonne nuit, repose-toi bien."
        if (Regex("bonne (?:journee|soiree)").containsMatchIn(n)) return "Merci, à toi aussi."
        return null
    }

    private fun enchaine(n: String): String? {
        if (n.length > 120 || !Regex("combien|calcul|resultat|font|egal|ca fait").containsMatchIn(n)) return null
        val e = n.replace("multiplie par", "*").replace("divise par", "/")
            .replace(Regex("\\bfois\\b"), "*").replace(Regex("(?<=\\d) ?x ?(?=\\d)"), "*")
            .replace(Regex("\\bplus\\b"), "+").replace(Regex("\\bmoins\\b"), "-")
        val m = Regex("-?\\d+(?:[.,]\\d+)?(?: ?[-+*/] ?-?\\d+(?:[.,]\\d+)?)+").find(e) ?: return null
        val v = m.value.replace(Regex("(?<=\\d) ?-(?=\\d)"), " - ")
        val toks = Regex("-?\\d+(?:[.,]\\d+)?|[-+*/]").findAll(v).map { it.value }.toList()
        val nums = ArrayList<Double>()
        val ops = ArrayList<Char>()
        for ((k, t) in toks.withIndex()) {
            if (k % 2 == 0) {
                nums.add(t.replace(",", ".").toDoubleOrNull() ?: return null)
            } else {
                if (t.length != 1 || t[0] !in "+-*/") return null
                ops.add(t[0])
            }
        }
        if (ops.isEmpty() || nums.size != ops.size + 1) return null
        var i = 0
        while (i < ops.size) {
            if (ops[i] == '*' || ops[i] == '/') {
                if (ops[i] == '/' && nums[i + 1] == 0.0) return "On ne peut pas diviser par zéro."
                val r = if (ops[i] == '*') nums[i] * nums[i + 1] else nums[i] / nums[i + 1]
                nums[i] = r
                nums.removeAt(i + 1)
                ops.removeAt(i)
            } else {
                i++
            }
        }
        var res = nums[0]
        for (k in ops.indices) res = if (ops[k] == '+') res + nums[k + 1] else res - nums[k + 1]
        return "Ça fait " + fmt(res) + "."
    }

    private fun jourDeDate(n: String): String? {
        if (!n.contains("quel jour")) return null
        val m = Regex("\\b(\\d{1,2}|1er) (janvier|fevrier|mars|avril|mai|juin|juillet|aout|septembre|octobre|novembre|decembre)(?: (\\d{4}))?").find(n) ?: return null
        val jour = m.groupValues[1].replace("er", "").toInt()
        val mi = mois.indexOf(m.groupValues[2])
        var an = if (m.groupValues[3].isNotEmpty()) m.groupValues[3].toInt() else Calendar.getInstance().get(Calendar.YEAR)
        val cal = Calendar.getInstance()
        cal.isLenient = false
        cal.clear()
        cal.set(an, mi, jour)
        try { cal.timeInMillis } catch (e: Exception) { return "Cette date n'existe pas." }
        val auj = Calendar.getInstance()
        zero(auj)
        if (m.groupValues[3].isEmpty() && n.contains("sera") && cal.before(auj)) {
            an += 1
            cal.clear()
            cal.set(an, mi, jour)
            try { cal.timeInMillis } catch (e: Exception) { return "Cette date n'existe pas." }
        }
        val verbe = if (cal.before(auj)) "était" else if (cal.after(auj)) "sera" else "est"
        val nomJour = SimpleDateFormat("EEEE", Locale.FRENCH).format(cal.time)
        return "Le " + jour + (if (jour == 1) "er " else " ") + moisFr[mi] + " " + an + " " + verbe + " un " + nomJour + "."
    }

    private val fuseaux = mapOf(
        "paris" to "Europe/Paris", "france" to "Europe/Paris", "londres" to "Europe/London",
        "berlin" to "Europe/Berlin", "madrid" to "Europe/Madrid", "rome" to "Europe/Rome",
        "bruxelles" to "Europe/Brussels", "moscou" to "Europe/Moscow", "istanbul" to "Europe/Istanbul",
        "turquie" to "Europe/Istanbul", "new york" to "America/New_York", "washington" to "America/New_York",
        "los angeles" to "America/Los_Angeles", "montreal" to "America/Toronto", "canada" to "America/Toronto",
        "mexico" to "America/Mexico_City", "bresil" to "America/Sao_Paulo",
        "tokyo" to "Asia/Tokyo", "japon" to "Asia/Tokyo", "pekin" to "Asia/Shanghai", "chine" to "Asia/Shanghai",
        "dubai" to "Asia/Dubai", "inde" to "Asia/Kolkata", "delhi" to "Asia/Kolkata", "sydney" to "Australia/Sydney",
        "madagascar" to "Indian/Antananarivo", "antananarivo" to "Indian/Antananarivo",
        "maurice" to "Indian/Mauritius", "comores" to "Indian/Comoro", "dakar" to "Africa/Dakar",
        "senegal" to "Africa/Dakar", "abidjan" to "Africa/Abidjan", "le caire" to "Africa/Cairo",
        "caire" to "Africa/Cairo", "egypte" to "Africa/Cairo", "johannesburg" to "Africa/Johannesburg",
        "afrique du sud" to "Africa/Johannesburg", "nairobi" to "Africa/Nairobi", "kenya" to "Africa/Nairobi",
        "kinshasa" to "Africa/Kinshasa", "casablanca" to "Africa/Casablanca", "maroc" to "Africa/Casablanca",
        "alger" to "Africa/Algiers", "algerie" to "Africa/Algiers"
    )

    private fun heureVille(n: String): String? {
        if (n.length > 60 || !n.contains("heure")) return null
        val m = Regex("\\b(a|au|en|aux) (?:la |le |l |les )?(.+)$").find(n) ?: return null
        val ville = m.groupValues[2].trim()
        val tz = fuseaux[ville] ?: return null
        val prep = if (m.groupValues[1] == "a") "à" else m.groupValues[1]
        val c = Calendar.getInstance(java.util.TimeZone.getTimeZone(tz))
        val h = c.get(Calendar.HOUR_OF_DAY)
        val mi = c.get(Calendar.MINUTE)
        return "Il est " + h + " heures" + (if (mi == 0) " pile" else " " + mi) + " " + prep + " " + ville + "."
    }

    private fun moisAnnee(n: String): String? {
        if (n.length > 40 || Regex("\\d").containsMatchIn(n)) return null
        val c = Calendar.getInstance()
        if (Regex("quel mois|quelle annee").containsMatchIn(n))
            return "Nous sommes en " + moisFr[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR) + "."
        if (n.contains("quelle semaine"))
            return "Nous sommes en semaine " + Calendar.getInstance(Locale.FRANCE).get(Calendar.WEEK_OF_YEAR) + "."
        return null
    }

    private var typeSuite = ""
    private var tempsSuite = 0L
    private var valConv = ""
    private var uniteConv = ""
    private var xPct = ""
    private var resCalc = 0.0
    private var derniereRep = ""

    private fun suiteQuestion(n: String): String? {
        if (typeSuite.isEmpty() || n.length > 60 || System.currentTimeMillis() - tempsSuite > 120000L) return null
        when (typeSuite) {
            "heure" -> {
                val m = Regex("^(?:astra )?et (?:a |au |en |aux |pour )?(?:la |le |l |les )?(.+)$").find(n)
                if (m != null && fuseaux.containsKey(m.groupValues[1].trim()))
                    return "quelle heure est il a " + m.groupValues[1].trim()
            }
            "capitale" -> {
                val m = Regex("^(?:astra )?(?:et|puis) (?:pour |celle |la capitale )?(?:de |du |des |d |la |le |l |les )*(.+)$").find(n)
                if (m != null && capitales.containsKey(m.groupValues[1].trim()))
                    return "capitale de " + m.groupValues[1].trim()
            }
            "conv" -> {
                val m = Regex("^(?:astra )?(?:et|puis) (?:en |combien en |dans |vers )?(?:des |les |de |du )?(\\w+)$").find(n)
                if (m != null && unites.containsKey(m.groupValues[1]))
                    return valConv + " " + uniteConv + " en " + m.groupValues[1]
            }
            "pct" -> {
                val m = Regex("^(?:astra )?(?:et|puis) (?:pour )?" + NB + " ?(?:%|pour cent)$").find(n)
                if (m != null) return m.groupValues[1] + " pour cent de " + xPct
            }
            "date" -> {
                val m = Regex("^(?:astra )?(?:et|puis) (.+)$").find(n)
                if (m != null && Regex("\\b(?:dans|il y a) \\d|demain|hier").containsMatchIn(m.groupValues[1]))
                    return "quel jour " + m.groupValues[1]
            }
            "calc" -> {
                val m = Regex("^(?:astra )?(?:et |puis |ensuite )?(plus|moins|fois|multiplie par|divise par|divise|x) " + NB + "$").find(n)
                if (m != null)
                    return "combien font " + fmt(resCalc) + " " + (if (m.groupValues[1] == "divise") "divise par" else m.groupValues[1]) + " " + m.groupValues[2]
            }
        }
        return null
    }

    private fun retenir(texte: String, r: String) {
        var type = ""
        val conv = convRx.find(texte)
        val pct = Regex(NB + " ?(?:%|pour cent) de " + NB).find(texte)
        if (conv != null && r.contains(" font ")) {
            type = "conv"
            valConv = conv.groupValues[1]
            uniteConv = conv.groupValues[2]
        } else if (pct != null) {
            type = "pct"
            xPct = pct.groupValues[2]
        } else if (texte.contains("capitale") && r.startsWith("La capitale")) {
            type = "capitale"
        } else if (r.startsWith("Il est") && texte.contains("heure") && fuseaux.keys.any { texte.endsWith(it) }) {
            type = "heure"
        } else if (r.startsWith("Ce sera") || r.startsWith("C'était")) {
            type = "date"
        } else if (r.startsWith("Ça fait")) {
            val v = r.removePrefix("Ça fait ").removeSuffix(".").replace(",", ".").toDoubleOrNull()
            if (v != null) {
                type = "calc"
                resCalc = v
            }
        }
        derniereRep = r
        tempsSuite = System.currentTimeMillis()
        typeSuite = type
    }

    private fun sa(t: String): String =
        java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    private fun derniereImage(ctx: Context, dossier: String, jours: Int): Long? {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
                   else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (ctx.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val sel = ArrayList<String>()
        val args = ArrayList<String>()
        if (dossier.isNotEmpty()) {
            sel.add(android.provider.MediaStore.Images.Media.BUCKET_DISPLAY_NAME + " = ?")
            args.add(dossier)
        }
        if (jours > 0) {
            sel.add(android.provider.MediaStore.Images.Media.DATE_ADDED + " >= ?")
            args.add((System.currentTimeMillis() / 1000 - jours * 86400L).toString())
        }
        return ctx.contentResolver.query(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(android.provider.MediaStore.Images.Media._ID),
            if (sel.isEmpty()) null else sel.joinToString(" AND "),
            if (args.isEmpty()) null else args.toTypedArray(),
            android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC"
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }

    private fun envoiPhoto(ctx: Context, n: String): String? {
        if (n.length > 120) return null
        if (!Regex("\\b(envoie|envoyer|partage|partager)\\b").containsMatchIn(n)) return null
        if (!Regex("\\b(photos?|images?|captures?|screenshots?)\\b").containsMatchIn(n)) return null
        if (Regex("chat ?gpt|claude|message|sms|statut|video|fichier|document|vocal").containsMatchIn(n)) return null
        if (Regex("cette discussion|cette conversation|dans la discussion|dans la conversation|\\bici\\b").containsMatchIn(n))
            return Photos.dansDiscussion(ctx)
        var appli = ""
        var reste = n
        Regex("\\b(?:sur|par|via|dans) (whatsapp|whats app|watsap|whatsap|ouatsap|messenger|messager)\\b").find(reste)?.let {
            appli = if (it.groupValues[1].startsWith("mess")) "Messenger" else "WhatsApp"
            reste = reste.removeRange(it.range)
        }
        reste = reste.replace(Regex("\\b(?:s il te plait|s il vous plait|stp|svp|maintenant)\\b"), " ").trim()
        val mc = Regex(".*\\b(?:a|au|aux|pour) (.+)$").find(reste) ?: return null
        var contact = mc.groupValues[1].trim()
        if (contact.length < 2 || contact.split(" ").size > 3) return null
        var resolu = false
        try {
            for ((k, v) in Memoire.surnoms(ctx)) {
                if (sa(k).trim() == contact) { contact = v; resolu = true; break }
            }
        } catch (e: Exception) { }
        if (!resolu) contact = contact.split(" ").joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }

        val capt = Regex("capture|screenshot").containsMatchIn(n)
        val dossier = if (capt) "Screenshots" else if (Regex("appareil|camera").containsMatchIn(n)) "Camera" else ""
        val jours = if (n.contains("aujourd hui")) 1 else if (n.contains("hier")) 2 else 0
        val derniere = Regex("derniere|dernier|recente|toute fraiche").containsMatchIn(n)
        val quoi: String
        if (Photos.uriChoisie() != null && !derniere && !capt) {
            quoi = "la photo choisie"
        } else {
            val id = derniereImage(ctx, dossier, jours)
                ?: return "Je ne trouve pas de photo dans la galerie, ou l'accès aux photos n'est pas autorisé."
            try {
                if (Photos.uriChoisie() != Photos.uri(id)) Photos.choisir(id)
            } catch (e: Exception) { }
            if (Photos.uriChoisie() != Photos.uri(id))
                return "Je n'arrive pas à choisir la photo toute seule. " + Photos.montrer(ctx, dossier, jours)
            quoi = if (capt) "la dernière capture d'écran" else "la dernière photo"
        }
        if (appli.isEmpty()) appli = "WhatsApp"
        val args = org.json.JSONObject().put("appli", appli).put("contact", contact)
        try { Appris.confirmer("partager_photo", args) } catch (e: Exception) { }
        return "J'envoie " + quoi + " à " + contact + " sur " + appli + ". Tu confirmes ?"
    }

    private fun effacerMessage(ctx: Context, n: String): String? {
        if (n.length > 80) return null
        if (!Regex("\\b(efface|effacer|supprime|supprimer|annule|annuler|retire|retirer|enleve|enlever)\\b").containsMatchIn(n)) return null
        if (!Regex("\\b(message|sms|texto)\\b").containsMatchIn(n)) return null
        if (Regex("\\b(tous|tout|toutes|messages|conversation|discussion|notification|notifications|recu|recus|appel)\\b").containsMatchIn(n)) return null
        return Effacer.effacer(ctx)
    }
}
