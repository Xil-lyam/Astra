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

    private val REMPLI = setOf(
        "le", "la", "l", "les", "a", "au", "aux", "mon", "ma", "mes", "un", "une", "moi", "me", "s", "il", "te",
        "plait", "stp", "svp", "vite", "pour", "sur", "tout", "suite", "maintenant", "numero",
        "sms", "texto", "textos", "message", "messages", "texte", "whatsapp", "watsap", "whatsap", "ouatsap",
        "messenger", "messager", "facebook", "envoie", "envoyer", "envoi", "ecris", "ecrire", "ecrit",
        "appelle", "appeler"
    )
    private val ALIAS_APPLI = mapOf(
        "watsap" to "WhatsApp", "whatsap" to "WhatsApp", "ouatsap" to "WhatsApp", "whatsapp" to "WhatsApp",
        "youtub" to "YouTube", "youtube" to "YouTube", "tiktok" to "TikTok", "snapchat" to "Snapchat",
        "instagram" to "Instagram", "insta" to "Instagram", "messenger" to "Messenger",
        "messager" to "Messenger", "telegram" to "Telegram", "spotify" to "Spotify",
        "netflix" to "Netflix", "gmail" to "Gmail", "chrome" to "Chrome"
    )

    /** Remplace un surnom (maman, mon chef...) par le vrai nom du contact. */
    fun resolu(ctx: Context, c: String): String {
        val cn = AstraAccess.norm(c)
        for ((k, v) in Memoire.surnoms(ctx)) {
            val kn = AstraAccess.norm(k)
            if (kn == cn || proche(cn, kn)) return v
        }
        return c
    }

    private fun contactDe(l: List<String>): String {
        val coupe = setOf("sur", "dis", "disant", "que", "qu", "en", "avec", "et")
        val r = ArrayList<String>()
        for (w in l) {
            if (w in coupe) break
            if (w in REMPLI) continue
            r.add(w)
        }
        return r.joinToString(" ")
    }

    private fun texteMessage(texte: String): String {
        val m = Regex("(?i)\\b(?:dis[- ]?lui|dis[- ]?leur|en disant|qui dit|disant)\\s*(?:que\\s+|qu['’]\\s*)?(.+)$")
            .find(texte.trim())
        return m?.groupValues?.get(1)?.trim() ?: ""
    }

    /** Duree en secondes : "dix minutes", "une heure et demie", "un quart d'heure". */
    private fun duree(t: List<String>): Int? {
        if (t.contains("quart") && t.contains("heure")) return 900
        if (t.zipWithNext().any { it.first.startsWith("demi") && it.second.startsWith("heure") }) return 1800
        var total = 0
        var cur = 0
        var last = 0
        var vu = false
        var k = 0
        while (k < t.size) {
            val w = t[k]
            val d = w.toIntOrNull()
            val unite = when {
                w.startsWith("heure") -> 3600
                w.startsWith("minute") || w == "min" -> 60
                w.startsWith("seconde") || w == "sec" -> 1
                else -> 0
            }
            if (d != null) cur = d
            else if (w == "quatre" && k + 1 < t.size && t[k + 1].startsWith("vingt")) { cur += 80; k++ }
            else if (NOMBRES[w] != null) cur += NOMBRES[w]!!
            else if (w == "un" || w == "une") cur += 1
            else if (unite > 0) {
                total += (if (cur == 0) 1 else cur) * unite
                cur = 0; last = unite; vu = true
            } else if ((w == "demie" || w == "demi") && last > 0) { total += last / 2; vu = true }
            k++
        }
        return if (vu && total > 0) total else null
    }

    /** Ordres qui contiennent un contact, un numero, une duree, une heure ou un nom d'appli. */
    private fun social(ctx: Context, texte: String, t: List<String>): Pair<String, JSONObject>? {
        if (t.isEmpty()) return null
        fun a(vararg m: String) = t.any { it in m }
        val j = t.joinToString(" ")

        // Appli aux noms approchants
        if (t.size >= 2 && t[0] in setOf("ouvre", "ouvrir", "lance", "lancer")) {
            val nom = t.drop(1).filter { it !in setOf("le", "la", "l", "les", "mon", "ma") }.joinToString("")
            ALIAS_APPLI[nom]?.let { return Pair("ouvrir_appli", JSONObject().put("nom", it)) }
        }

        // Minuteur
        if (a("minuteur", "timer", "chrono") || j.contains("compte a rebours")) {
            val d = duree(t) ?: return null
            return Pair("minuteur", JSONObject().put("secondes", d))
        }

        // Alarme
        if (a("alarme", "reveil", "reveille") && !a("volume", "sonnerie")) {
            var h: Int? = null
            var mi = 0
            val m = Regex("(\\d{1,2})\\s*(?:h|heures?|:)\\s*(\\d{2})?").find(texte.lowercase())
            if (m != null) {
                h = m.groupValues[1].toInt()
                val g = m.groupValues[2]
                mi = if (g.isNotEmpty()) g.toInt() else if (a("demie", "demi")) 30 else if (a("quart")) 15 else 0
            } else if (a("midi")) {
                h = 12
            } else {
                val idx = t.indexOfFirst { it.startsWith("heure") }
                if (idx > 0) {
                    h = nombre(t.subList(maxOf(0, idx - 3), idx))
                    val rest = t.drop(idx + 1)
                    if (rest.contains("moins") && rest.contains("quart")) { h = (h ?: 0) - 1; mi = 45 }
                    else if (rest.contains("demie") || rest.contains("demi")) mi = 30
                    else if (rest.contains("quart")) mi = 15
                    else mi = nombre(rest.take(3)) ?: 0
                }
            }
            if (h == null || h < 0 || h > 23 || mi < 0 || mi > 59) return null
            return Pair("alarme", JSONObject().put("heure", h).put("minute", mi))
        }

        // Appeler un contact ou un numero (l'appel reste a confirmer)
        val coup = a("coup") && a("fil")
        if (t[0] in setOf("appelle", "appeler", "telephone", "contacte") || coup) {
            val rest = if (coup) t.drop(t.indexOfLast { it == "a" || it == "au" } + 1) else t.drop(1)
            val r2 = rest.filter { it !in setOf("le", "la", "numero", "au", "et") }
            val chiffres = r2.isNotEmpty() && r2.all { w -> w.all { c -> c.isDigit() } || NOMBRES.containsKey(w) }
            if (chiffres)
                return Pair("appeler", JSONObject().put("contact", "").put("numero", r2.joinToString(" ")))
            val c = resolu(ctx, contactDe(rest))
            if (c.isEmpty()) return null
            return Pair("appeler", JSONObject().put("contact", c).put("numero", ""))
        }

        // Ecrire a quelqu'un : application obligatoire
        if (a("envoie", "envoyer", "envoi", "ecris", "ecrire", "ecrit") &&
            !a("photo", "photos", "capture", "video", "musique", "position")) {
            val wa = a("whatsapp", "watsap", "whatsap", "ouatsap")
            val mess = a("messenger", "messager", "facebook")
            val sms = a("sms", "texto", "textos") || j.contains("message texte")
            val outil = when {
                wa -> "envoyer_whatsapp"
                mess -> "envoyer_message"
                sms -> "envoyer_sms"
                else -> null
            }
            if (outil != null) {
                val i = t.indexOfFirst { it == "a" || it == "au" || it == "aux" }
                val c = resolu(ctx, contactDe(if (i >= 0) t.drop(i + 1) else t.drop(1)))
                if (c.isNotEmpty())
                    return Pair(outil, JSONObject().put("contact", c).put("message", texteMessage(texte)))
            }
        }

        // Lire les messages
        if (a("lis", "lit", "lire", "lisez") && a("message", "messages", "sms", "texto", "textos") &&
            !a("ecris", "envoie")) {
            val i = t.indexOfFirst { it in setOf("de", "d", "par") }
            val c = if (i >= 0) resolu(ctx, contactDe(t.drop(i + 1))) else ""
            val appli = when {
                a("whatsapp", "watsap", "whatsap", "ouatsap") -> "whatsapp"
                a("messenger", "messager", "facebook") -> "messenger"
                a("sms", "texto", "textos") -> "sms"
                else -> ""
            }
            return Pair("lire_messages", JSONObject()
                .put("contact", c).put("nombre", nombre(t) ?: 2).put("appli", appli))
        }
        return null
    }


    private val PLUS_W = setOf("plus", "monte", "augmente", "encore", "davantage", "haut", "fort")
    private val MOINS_W = setOf("moins", "baisse", "diminue", "reduis", "bas", "doucement", "faible")
    private val OK_W = setOf("un", "peu", "tout", "petit", "legerement", "beaucoup", "tres", "pas", "autant", "le", "ca", "cela", "aussi")

    /** "un peu plus", "baisse un peu", "encore" : agit sur le dernier volume ou la derniere luminosite. */
    private fun ajuster(ctx: Context, t: List<String>): String? {
        val x = dernier ?: return null
        if (System.currentTimeMillis() - dernierT > 300000L) return null
        if (t.size > 6) return null
        if (!t.all { it in PLUS_W || it in MOINS_W || it in OK_W }) return null
        val plus = t.any { it in PLUS_W }
        val moins = t.any { it in MOINS_W }
        if (plus == moins) return null
        val o = JSONObject(x.second.toString())
        val nom = x.first
        if (nom == "volume_reglage") {
            o.put("action", if (plus) "monter" else "baisser")
            if (!o.has("flux")) o.put("flux", "musique")
            o.remove("pourcent")
        } else if (nom == "luminosite") {
            o.put("action", if (plus) "plus" else "moins")
            o.remove("pourcent")
        } else return null
        return Agent.faire(ctx, nom, o)
    }

    @Volatile private var dernierSocial: Pair<String, JSONObject>? = null
    @Volatile private var dernierSocialT = 0L
    private val SOCIAL_CTX = setOf("envoyer_sms", "envoyer_whatsapp", "envoyer_message", "appeler")

    /** "pareil pour Karim", "et pour Karim", "et a Karim" : meme ordre, autre contact (appel : oui requis). */
    private fun pareilPour(ctx: Context, t: List<String>): String? {
        val x = dernierSocial ?: return null
        if (System.currentTimeMillis() - dernierSocialT > 600000L) return null
        if (t[0] !in setOf("pareil", "idem", "meme", "et")) return null
        val i = t.indexOfFirst { it == "pour" || it == "a" || it == "au" }
        if (i < 1 || i > 2 || t.size < i + 2 || t.size > i + 4) return null
        val c = resolu(ctx, contactDe(t.drop(i + 1)))
        val interdits = setOf("quelle", "quel", "quels", "combien", "comment", "pourquoi", "quoi", "qui", "ou", "quand", "cette", "ce", "ca")
        if (c.isEmpty() || c.split(" ").any { it in interdits }) return null
        val o = JSONObject(x.second.toString()).put("contact", c)
        if (x.first == "appeler") o.put("numero", "")
        val rep = Agent.faire(ctx, x.first, o)
        if (x.first == "appeler" && rep.contains("Dis oui pour confirmer")) Direct.attendreOui()
        return rep
    }

    private val ANNULE_W = setOf("annule ca", "annule", "defais ca", "defais", "reviens en arriere",
        "remets comme avant", "remets comme c etait", "inverse", "inverse ca", "fais l inverse", "l inverse")

    fun derniereAction(): String? {
        val d = dernier ?: return null
        if (System.currentTimeMillis() - dernierT > 600000L) return null
        return d.first
    }

    /** "annule ca" : fait l'inverse de la derniere action simple (lampe, volume, luminosite, wifi, musique, fenetres). */
    private fun inverser(ctx: Context): String? {
        val x = dernier ?: return null
        if (System.currentTimeMillis() - dernierT > 300000L) return null
        val o = JSONObject(x.second.toString())
        val act = o.optString("action")
        when (x.first) {
            "lampe", "wifi_bluetooth" -> o.put("allumer", !o.optBoolean("allumer", true))
            "volume_reglage" -> o.put("action", when (act) {
                "monter" -> "baisser"
                "baisser" -> "monter"
                "couper" -> "remettre"
                "remettre" -> "couper"
                else -> return null
            })
            "luminosite" -> o.put("action", when (act) {
                "plus" -> "moins"
                "moins" -> "plus"
                else -> return null
            })
            "fenetres_taille" -> o.put("action", when (act) {
                "reduire" -> "agrandir"
                "agrandir" -> "reduire"
                else -> return null
            })
            "musique_controle" -> o.put("action", when (act) {
                "pause" -> "lecture"
                "lecture" -> "pause"
                "suivant" -> "precedent"
                "precedent" -> "suivant"
                else -> return null
            })
            else -> return null
        }
        return Agent.faire(ctx, x.first, o)
    }

    /** Pose une question : l'action part seulement si la reponse est oui dans les 20 secondes. */
    fun demander(q: String, nom: String, a: JSONObject): String {
        enAttente = Pair(nom, a)
        enAttenteT = System.currentTimeMillis()
        return q
    }

    private val REFAIRE = setOf(
        "refais ca", "refais le", "refais pareil", "recommence", "encore", "encore une fois",
        "pareil", "une autre fois", "remets ca", "fais le encore", "fais encore"
    )
    private val PAS_REFAIRE = setOf(
        "appeler", "confirmer_appel", "annuler_appel", "retenir", "oublier", "eteindre_astra",
        "effacer_dernier_message", "envoyer_sms", "envoyer_whatsapp", "envoyer_message",
        "partager_photo", "mettre_en_pause", "demander_chatgpt", "demander_claude"
    )
    @Volatile private var dernier: Pair<String, JSONObject>? = null
    @Volatile private var dernierT = 0L

    /** Appele par Agent.faire : retient la derniere action pour "refais ca". */
    fun noter(nom: String, a: JSONObject) {
        if (nom in SOCIAL_CTX) { dernierSocial = Pair(nom, JSONObject(a.toString())); dernierSocialT = System.currentTimeMillis() }
        if (nom in PAS_REFAIRE) return
        dernier = Pair(nom, JSONObject(a.toString()))
        dernierT = System.currentTimeMillis()
    }

    private fun refaire(ctx: Context): String? {
        val x = dernier ?: return null
        if (System.currentTimeMillis() - dernierT > 300000L) return null
        return Agent.faire(ctx, x.first, JSONObject(x.second.toString()))
    }


    @Volatile private var enAttente: Pair<String, JSONObject>? = null
    @Volatile private var enAttenteT = 0L

    private fun brutDe(texte: String): List<String> {
        val s = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        return s.split(" ").filter { it.isNotEmpty() }
    }

    /** Niveau moyen : une question courte, l'action part seulement si tu dis oui. */
    private fun moyen(t: List<String>): String? {
        val j = t.joinToString(" ")
        var q: String? = null
        var x: Pair<String, JSONObject>? = null
        val app = ALIAS_APPLI[t.joinToString("")]
        if (t.size <= 2 && app != null) {
            q = "Tu veux que j'ouvre " + app + " ?"
            x = Pair("ouvrir_appli", JSONObject().put("nom", app))
        } else if (j == "plus fort" || j == "encore plus fort") {
            q = "Tu veux que je monte le volume ?"
            x = Pair("volume_reglage", JSONObject().put("action", "monter").put("flux", "musique"))
        } else if (j == "moins fort" || j == "trop fort") {
            q = "Tu veux que je baisse le volume ?"
            x = Pair("volume_reglage", JSONObject().put("action", "baisser").put("flux", "musique"))
        } else if (j == "trop sombre") {
            q = "Tu veux que j'augmente la luminosité ?"
            x = Pair("luminosite", JSONObject().put("action", "plus"))
        } else if (j == "trop lumineux" || j == "trop clair") {
            q = "Tu veux que je baisse la luminosité ?"
            x = Pair("luminosite", JSONObject().put("action", "moins"))
        }
        if (q == null || x == null) return null
        enAttente = x
        enAttenteT = System.currentTimeMillis()
        return q
    }

    /** Retourne la phrase à dire, ou null si ce n'est pas pour moi. */
    fun traiter(ctx: Context, texte: String): String? {
        PhrasesRatees.oublier()
        val b0 = brutDe(texte)
        if (b0.any { it.startsWith("phrase") } && b0.any { it.startsWith("rat") } &&
            b0.any { it in setOf("envoie", "donne", "montre", "copie", "exporte", "liste") })
            return PhrasesRatees.exporter(ctx)
        val att = enAttente
        if (att != null) {
            enAttente = null
            if (System.currentTimeMillis() - enAttenteT < 20000L) {
                val b = brutDe(texte)
                if (b.isNotEmpty() && b[0] in setOf("oui", "ouais", "ok", "yes", "yep", "d", "vas", "go", "confirme"))
                    return Agent.faire(ctx, att.first, att.second)
                if (b.isNotEmpty() && b[0] in setOf("non", "nan", "nope", "annule", "laisse"))
                    return "D'accord, j'annule."
            }
        }
        Raison.suite(ctx, texte)?.let { return it }
        Lexique.enseigner(ctx, texte)?.let { return it }
        val texteA = Lexique.appliquer(ctx, texte)
        Lexique.noterDit(tokens(texte))
        val t = Causerie.reecrire(tokens(texteA))
        if (t.isEmpty() || t.size > 30) return null
        Lexique.composer(ctx, t)?.let { return it }
        Lexique.relatif(ctx, t)?.let { return it }
        if (t.joinToString(" ") in ANNULE_W) inverser(ctx)?.let { return it }
        if (Lexique.estEncore(t) && Causerie.quand() > dernierT) Causerie.encore()?.let { return it }
        ajuster(ctx, t)?.let { return it }
        pareilPour(ctx, t)?.let { return it }
        if (t.joinToString(" ") in REFAIRE) return refaire(ctx)
        val choix = social(ctx, texteA, t) ?: decider(ctx, t) ?: return (moyen(t) ?: Raison.deviner(ctx, t) ?: Causerie.parler(ctx, texte, t) ?: Lexique.dialogue(ctx, texte, t) ?: Raison.calculer(ctx, texte) ?: Raison.completer(ctx, texte, t))
        if (interdit(ctx, Normaliser.nettoyer(texte), choix.first)) return null
        val rep = Agent.faire(ctx, choix.first, choix.second)
        if (choix.first == "appeler" && rep.contains("Dis oui pour confirmer")) Direct.attendreOui()
        return rep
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
