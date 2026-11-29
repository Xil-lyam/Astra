package com.xillyam.astra

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/** Cerveau local d'Astra : comprend les ordres simples sans internet et apprend du vocabulaire. */
object Moi {
    private val BASE = mapOf(
        "lampe" to setOf("lampe", "torche", "flash", "lanterne"),
        "capture_ecran" to setOf("capture", "screenshot", "screenshoot"),
        "prendre_photo" to setOf("photo", "selfie", "photographie")
    )
    private val STOP = setOf(
        "astra", "pour", "dans", "avec", "tout", "tous", "cette", "mets", "peux", "veux", "allume",
        "eteins", "eteint", "prends", "prend", "fais", "faire", "prendre", "vite", "stp", "plis",
        "plait", "moi", "toi", "que", "qui", "quoi", "sur", "une", "des", "les", "est", "pas"
    )
    private var cache: JSONObject? = null

    private fun tokens(texte: String): List<String> {
        val s = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        val l = s.split(" ").filter { it.isNotEmpty() }.toMutableList()
        while (l.isNotEmpty() && (l[0] == "astra" || l[0] == "hey" || l[0] == "ok")) l.removeAt(0)
        return l
    }

    private fun distance(a: String, b: String): Int {
        var prec = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cout = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prec[j] + 1, cur[j - 1] + 1, prec[j - 1] + cout)
            }
            prec = cur
        }
        return prec[b.length]
    }

    private fun proche(dit: String, connu: String): Boolean {
        if (dit == connu) return true
        return dit.length >= 5 && connu.length >= 5 && Math.abs(dit.length - connu.length) <= 1 && distance(dit, connu) <= 1
    }

    private fun charger(ctx: Context): JSONObject {
        cache?.let { return it }
        val j = try {
            val f = File(ctx.filesDir, "moi.json")
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
        cache = j
        return j
    }

    // Mots de base + mots appris (vus au moins 2 fois avec cet outil).
    private fun motsDe(ctx: Context, outil: String): Set<String> {
        val r = HashSet<String>(BASE[outil] ?: emptySet())
        val o = charger(ctx).optJSONObject(outil)
        if (o != null) for (k in o.keys()) if (o.optInt(k) >= 2) r.add(k)
        return r
    }

    private fun interdit(ctx: Context, cle: String, outil: String): Boolean = try {
        val f = File(ctx.filesDir, "erreurs.json")
        if (!f.exists()) false else {
            val v = JSONObject(f.readText()).optString(cle)
            v.isNotEmpty() && (v == outil || v == "*")
        }
    } catch (e: Exception) { false }

    private fun decider(ctx: Context, t: List<String>): Pair<String, JSONObject>? {
        val rest0 = t.drop(1).filter { it !in setOf("le", "la", "l", "les", "mon", "ma", "mes", "un", "une") }
        // Ouvrir une appli : "ouvre WhatsApp"
        if (t.size >= 2 && t[0] in setOf("ouvre", "ouvrir", "lance", "lancer")) {
            val bloque = setOf("tel", "telephone", "portable", "phone", "mobile", "ecran", "session", "code", "pin",
                "message", "messages", "discussion", "conversation", "musique", "photo", "photos")
            if (rest0.isEmpty() || rest0.any { it in bloque }) return null
            return Pair("ouvrir_appli", JSONObject().put("nom", rest0.joinToString(" ")))
        }
        // Recherche web explicite : "cherche recette crepes"
        if (t.size >= 2 && t[0] in setOf("cherche", "recherche", "google")) {
            if (t.any { it in setOf("musique", "contact", "photo", "photos", "message", "messages") }) return null
            return Pair("recherche_web", JSONObject().put("requete", rest0.joinToString(" ")))
        }
        if (t.size > 6) return null
        for (outil in BASE.keys) {
            val mots = motsDe(ctx, outil)
            if (!t.any { w -> mots.any { proche(w, it) } }) continue
            when (outil) {
                "lampe" -> {
                    val off = t.any { it in setOf("eteins", "eteint", "coupe", "desactive", "arrete") }
                    return Pair("lampe", JSONObject().put("allumer", !off))
                }
                "capture_ecran" -> {
                    if (t.any { it in setOf("envoie", "partage", "montre", "video", "filme") }) continue
                    return Pair("capture_ecran", JSONObject())
                }
                "prendre_photo" -> {
                    if (!t.any { it in setOf("prends", "prend", "prendre", "fais", "faire", "photographie") }) continue
                    if (t.any { it in setOf("galerie", "montre", "envoie", "partage", "derniere", "dernieres", "cette") }) continue
                    val cam = if (t.any { it == "selfie" || it == "avant" }) "avant"
                        else if (t.any { it == "arriere" || it == "derriere" }) "arriere" else ""
                    return Pair("prendre_photo", JSONObject().put("camera", cam))
                }
            }
        }
        return table(ctx, t)
    }


    private val NOMBRES = mapOf(
        "zero" to 0, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6,
        "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
        "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20,
        "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60, "cent" to 100
    )

    /** Nombre en chiffres ou en lettres (0 à 100), null si aucun. */
    private fun nombre(t: List<String>): Int? {
        val l = t.toMutableList()
        val i = l.indexOf("pour")
        if (i >= 0 && i + 1 < l.size && l[i + 1] == "cent") { l.removeAt(i + 1); l.removeAt(i) }
        val chiffres = l.firstOrNull { w -> w.all { c -> c.isDigit() } }
        if (chiffres != null) return chiffres.toIntOrNull()?.coerceIn(0, 100)
        var total = 0
        var trouve = false
        var k = 0
        while (k < l.size) {
            val w = l[k]
            if (w == "quatre" && k + 1 < l.size && l[k + 1].startsWith("vingt")) {
                total += 80; trouve = true; k += 2; continue
            }
            val v = NOMBRES[w]
            if (v != null) { total += v; trouve = true }
            k++
        }
        return if (trouve) total.coerceIn(0, 100) else null
    }

    /** Table d'actions : mots-cles -> outil + parametres. */
    private fun table(ctx: Context, t: List<String>): Pair<String, JSONObject>? {
        fun a(vararg m: String) = t.any { it in m }
        val j = t.joinToString(" ")
        val n = nombre(t)
        val plus = a("monte", "augmente", "plus", "fort", "haut")
        val moins = a("baisse", "diminue", "reduis", "moins", "bas")

        if (a("luminosite")) {
            val o = JSONObject()
            when {
                a("auto", "automatique") -> o.put("action", "auto")
                n != null -> o.put("action", "regler").put("pourcent", n.coerceAtLeast(1))
                plus -> o.put("action", "plus")
                moins -> o.put("action", "moins")
                else -> return null
            }
            return Pair("luminosite", o)
        }
        if (a("volume")) {
            val flux = when {
                a("sonnerie") -> "sonnerie"
                a("alarme") -> "alarme"
                a("appel") -> "appel"
                else -> "musique"
            }
            val o = JSONObject().put("flux", flux)
            when {
                a("coupe", "muet", "silence") -> o.put("action", "couper")
                a("remets", "remet", "retablis", "reactive") -> o.put("action", "remettre")
                n != null -> o.put("action", "niveau").put("pourcent", n)
                plus -> o.put("action", "monter")
                moins -> o.put("action", "baisser")
                else -> return null
            }
            return Pair("volume_reglage", o)
        }
        val wifi = j.contains("wifi") || j.contains("wi fi")
        if ((wifi || a("bluetooth")) &&
            a("active", "allume", "coupe", "eteins", "eteint", "desactive", "arrete")) {
            val off = a("coupe", "eteins", "eteint", "desactive", "arrete")
            return Pair("wifi_bluetooth", JSONObject()
                .put("quoi", if (a("bluetooth")) "bluetooth" else "wifi").put("allumer", !off))
        }
        if (a("doublons", "doublon"))
            return Pair("musique_doublons", JSONObject().put("confirmer", true))
        if (t.size >= 2 && t[0] in setOf("joue", "jouer") && !a("au", "aux", "pause")) {
            val titre = t.drop(1).filter {
                it !in setOf("de", "du", "des", "la", "le", "les", "moi", "musique", "un", "une", "d", "l")
            }.joinToString(" ")
            if (titre.isNotEmpty())
                return Pair("musique_jouer", JSONObject().put("titres", JSONArray().put(titre)))
        }
        val zik = a("musique", "morceau", "chanson", "titre")
        if (zik || (t.size == 1 && a("suivant", "precedent", "prochain"))) {
            val act = when {
                a("suivant", "suivante", "prochain", "prochaine", "passe") -> "suivant"
                a("precedent", "precedente") -> "precedent"
                a("pause", "stop", "arrete", "coupe", "eteins", "eteint") -> "pause"
                a("reprends", "reprend", "lecture", "continue", "remets") -> "lecture"
                else -> null
            }
            if (act != null) return Pair("musique_controle", JSONObject().put("action", act))
        }
        if (a("veille") || (a("pause") && a("toi")))
            return Pair("mettre_en_pause", JSONObject())
        if (a("eteins", "eteint", "arrete") && a("toi") && !a("ecran"))
            return Pair("eteindre_astra", JSONObject())
        if (a("ferme", "fermer") && a("photo", "photos", "galerie"))
            return Pair("fermer_photos", JSONObject())
        if (a("montre", "affiche") && a("photos", "galerie") && !a("envoie", "partage"))
            return Pair("montrer_photos", JSONObject())
        if ((a("filme") || (a("video") && a("prends", "prend", "fais", "enregistre", "lance"))) &&
            !a("galerie", "montre", "envoie", "partage")) {
            val cam = if (a("selfie", "avant")) "avant" else if (a("arriere", "derriere")) "arriere" else ""
            val o = JSONObject().put("camera", cam)
            if (a("seconde", "secondes") && n != null && n > 0) o.put("secondes", n)
            return Pair("prendre_video", o)
        }
        if (a("transparence") && n != null)
            return Pair("transparence_fenetres", JSONObject().put("pourcent", n.coerceIn(20, 100)))
        if (a("fenetres", "fenetre")) {
            if (a("reduis", "retrecis", "diminue", "reduire"))
                return Pair("fenetres_taille", JSONObject().put("action", "reduire"))
            if (a("agrandis", "agrandir", "augmente"))
                return Pair("fenetres_taille", JSONObject().put("action", "agrandir"))
        }
        return null
    }
    /** Retourne la phrase à dire, ou null si ce n'est pas pour moi. */
    fun traiter(ctx: Context, texte: String): String? {
        val t = tokens(texte)
        if (t.isEmpty() || t.size > 14) return null
        val choix = decider(ctx, t) ?: return null
        if (interdit(ctx, Normaliser.nettoyer(texte), choix.first)) return null
        return Agent.faire(ctx, choix.first, choix.second)
    }

    /** Appelé quand l'IA a réussi : le vocabulaire de la phrase est retenu pour cet outil. */
    fun apprendre(ctx: Context, texte: String, outil: String) {
        if (outil !in BASE.keys) return
        val j = charger(ctx)
        val o = j.optJSONObject(outil) ?: JSONObject()
        for (w in tokens(texte)) {
            if (w.length < 4 || w in STOP || w in (BASE[outil] ?: emptySet())) continue
            o.put(w, o.optInt(w) + 1)
        }
        j.put(outil, o)
        try { File(ctx.filesDir, "moi.json").writeText(j.toString()) } catch (e: Exception) { }
    }
}
