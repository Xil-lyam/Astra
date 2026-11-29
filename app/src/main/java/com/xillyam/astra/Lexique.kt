package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import kotlin.random.Random

/** Apprentissage par regles : mots enseignes, faits retenus, prenom, correction, dialogue. Tout reste sur le telephone. */
object Lexique {
    private var cache: JSONObject? = null
    @Volatile private var dit: List<String> = emptyList()
    @Volatile private var ditT = 0L
    private val hist = ArrayList<String>()

    private val RESERVES = setOf("oui", "non", "merci", "stop", "ok", "salut", "bonjour", "bonsoir", "annule", "astra")
    private val DETS = setOf("mon", "ma", "mes", "ton", "ta", "tes", "le", "la", "les", "l", "un", "une", "du", "de", "des", "d", "son", "sa", "ses")
    private val ENCORE = setOf("encore", "une autre", "encore une", "un autre", "encore un", "une de plus",
        "une autre fois", "une autre blague", "encore une blague", "encore une autre")

    fun estEncore(t: List<String>): Boolean = t.joinToString(" ") in ENCORE

    // ---------- stockage ----------

    private fun charger(ctx: Context): JSONObject {
        cache?.let { return it }
        val j = try {
            val f = File(ctx.filesDir, "lexique.json")
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
        cache = j
        return j
    }

    private fun sauver(ctx: Context) {
        try { File(ctx.filesDir, "lexique.json").writeText(charger(ctx).toString()) } catch (e: Exception) { }
    }

    private fun section(ctx: Context, nom: String): JSONObject {
        val j = charger(ctx)
        val ex = j.optJSONObject(nom)
        if (ex != null) return ex
        val n = JSONObject()
        j.put(nom, n)
        return n
    }

    // ---------- outils de texte ----------

    private fun norm(texte: String): List<String> {
        val s = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        val l = s.split(" ").filter { it.isNotEmpty() }.toMutableList()
        while (l.isNotEmpty() && (l[0] == "astra" || l[0] == "hey" || l[0] == "ok")) l.removeAt(0)
        return l
    }

    /** Texte sans accents, virgules gardees sous la forme " | ". */
    private fun plat(texte: String): String {
        val s = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[,;:]+"), " | ")
            .replace(Regex("[^a-z0-9|]+"), " ").replace(Regex(" +"), " ").trim()
        return s.removePrefix("hey astra ").removePrefix("astra ").trim()
    }

    private fun dist(a: String, b: String): Int {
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

    private fun cleFait(s: String): String = norm(s).filter { it !in DETS }.joinToString(" ")

    private fun flip(s: String): String {
        val m = Regex("(?i)^(mon|ma|mes)\\b").find(s)
        val r = if (m != null) {
            val x = m.value.lowercase()
            val y = if (x == "mon") "ton" else if (x == "ma") "ta" else "tes"
            y + s.substring(m.value.length)
        } else s
        if (r.isEmpty()) return r
        return Character.toUpperCase(r[0]).toString() + r.substring(1)
    }

    private fun pick(vararg l: String): String = l[Random.nextInt(l.size)]

    // ---------- memoire de phrases ----------

    /** Appele a chaque phrase : sert a la correction "non, je voulais dire ..." et a "qu'ai-je dit". */
    fun noterDit(brut: List<String>) {
        if (brut.isEmpty()) return
        dit = brut
        ditT = System.currentTimeMillis()
        hist.add(brut.joinToString(" "))
        if (hist.size > 6) hist.removeAt(0)
    }

    fun virgulePrenom(ctx: Context): String {
        val p = try { charger(ctx).optString("prenom") } catch (e: Exception) { "" }
        return if (p.isEmpty()) "" else " " + p
    }

    // ---------- expressions apprises ----------

    /** Remplace une expression apprise par l'ordre correspondant. Retourne le texte d'origine sinon. */
    fun appliquer(ctx: Context, texte: String): String {
        val al = section(ctx, "alias")
        if (al.length() == 0) return texte
        val t = norm(texte)
        if (t.isEmpty()) return texte
        val j = t.joinToString(" ")
        val ex = al.optString(j)
        if (ex.isNotEmpty()) return ex
        val cles = ArrayList<String>()
        val ks = al.keys()
        while (ks.hasNext()) cles.add(ks.next())
        cles.sortByDescending { it.length }
        for (k in cles) {
            val kt = k.split(" ").filter { it.isNotEmpty() }
            if (kt.isEmpty() || kt.size >= t.size) continue
            for (i in 0..(t.size - kt.size)) {
                if (t.subList(i, i + kt.size) == kt) {
                    val cible = al.optString(k).split(" ").filter { it.isNotEmpty() }
                    return (t.subList(0, i) + cible + t.subList(i + kt.size, t.size)).joinToString(" ")
                }
            }
        }
        for (k in cles) {
            if (k.length >= 7 && Math.abs(k.length - j.length) <= 1 && dist(k, j) <= 1) return al.optString(k)
        }
        return texte
    }

    private fun apprendre(ctx: Context, cleBrute: String, cibleBrute: String): String {
        val k = norm(cleBrute.replace("|", " ")).joinToString(" ")
        val ct = norm(cibleBrute.replace("|", " "))
        val c = ct.joinToString(" ")
        if (k.isEmpty() || c.isEmpty()) return "Je n'ai pas bien saisi. Redis : retiens que ceci veut dire cela."
        if (k.split(" ").size > 6 || ct.size > 12) return "C'est trop long, essaie plus court."
        if (k in RESERVES) return "Ce mot est réservé, choisis-en un autre."
        if (k == c) return "Ça ne change rien, c'est exactement la même chose."
        section(ctx, "alias").put(k, c)
        sauver(ctx)
        return "C'est noté : « " + k + " » veut dire « " + c + " »."
    }

    private fun trouverFait(ctx: Context, sujet: String): JSONObject? {
        val k = cleFait(sujet)
        if (k.isEmpty()) return null
        val f = section(ctx, "faits")
        val ex = f.optJSONObject(k)
        if (ex != null) return ex
        val ks = f.keys()
        while (ks.hasNext()) {
            val kk = ks.next()
            if (kk.length >= 3 && k.length >= 3 && (kk.contains(k) || k.contains(kk) || dist(kk, k) <= 1))
                return f.optJSONObject(kk)
        }
        return null
    }

    private fun phraseFait(o: JSONObject): String =
        flip(o.optString("sujet")) + " " + o.optString("verbe") + " " + o.optString("valeur") + "."

    /** Enseignement, faits, prenom, correction. Retourne la reponse, ou null si ce n'est pas pour moi. */
    fun enseigner(ctx: Context, texte: String): String? {
        val s = plat(texte)
        if (s.isEmpty() || s.length > 220) return null

        // correction : "non, je voulais dire ..."
        val cor = Regex("^(?:non |non non |mais non )?(?:je voulais dire|je disais|je parlais de|en fait je voulais dire|en fait c est|pas ca c est|non c est|non je voulais|non je veux) (.+)$").find(s)
        if (cor != null && dit.isNotEmpty() && System.currentTimeMillis() - ditT < 90000L) {
            val cible = cor.groupValues[1].replace("|", " ").trim()
            val ct = norm(cible)
            if (ct.isNotEmpty() && ct.size <= 10 && dit.size <= 8) {
                val k = dit.joinToString(" ")
                val c = ct.joinToString(" ")
                if (k != c && k !in RESERVES) {
                    section(ctx, "alias").put(k, c)
                    sauver(ctx)
                    dit = emptyList()
                    val rep = Moi.traiter(ctx, cible)
                    return "D'accord, j'ai retenu que « " + k + " » veut dire « " + c + " »." + (if (rep != null) " " + rep else "")
                }
            }
        }

        // "retiens que mode nuit veut dire baisse la luminosite"
        val m1 = Regex("^(?:apprends|apprend|retiens|retiens bien|note|enregistre|memorise)(?: que| ceci| ca)? (.+?) (?:veut dire|veulent dire|signifie|c est a dire|ca veut dire|ca signifie|equivaut a) (.+)$").find(s)
        if (m1 != null) return apprendre(ctx, m1.groupValues[1], m1.groupValues[2])

        // "quand je dis mode nuit, baisse la luminosite"
        val m2 = Regex("^(?:quand|si|des que|chaque fois que|a chaque fois que) je dis (.+)$").find(s)
        if (m2 != null) {
            val r = m2.groupValues[1]
            var cle = ""
            var cib = ""
            val p = r.indexOf("|")
            if (p > 0) {
                cle = r.substring(0, p)
                cib = r.substring(p + 1)
            } else {
                val m = Regex("^(.+?) (?:ca veut dire|ca signifie|c est a dire|alors|tu dois|tu peux|tu vas|je veux que tu|il faut que tu|c est) (.+)$").find(r)
                if (m != null) {
                    cle = m.groupValues[1]
                    cib = m.groupValues[2]
                }
            }
            cib = Regex("^(?:alors |tu dois |tu peux |tu vas |tu |ca veut dire |ca signifie |c est |je veux que tu |il faut que tu |cela veut dire )+").replace(cib.trim(), "")
            if (cle.isBlank() || cib.isBlank()) return "Dis-moi : quand je dis ceci, puis une virgule, puis ce que je dois faire."
            return apprendre(ctx, cle, cib)
        }

        // oublier une expression
        val m3 = Regex("^(?:oublie|supprime|efface|retire) (?:le mot|l expression|la phrase|le raccourci|le sens de) (.+)$").find(s)
        if (m3 != null) {
            val k = norm(m3.groupValues[1]).joinToString(" ")
            val al = section(ctx, "alias")
            if (al.has(k)) { al.remove(k); sauver(ctx); return "C'est oublié." }
            return "Je ne connaissais pas « " + k + " »."
        }

        // liste de ce qui a ete appris
        if (Regex("^(?:liste|montre|dis|donne)(?: moi)? (?:ce que tu as appris|mes mots|mes raccourcis|mes expressions|ton vocabulaire)$|^qu est ce que tu as appris$|^qu as tu appris$").containsMatchIn(s)) {
            val al = section(ctx, "alias")
            if (al.length() == 0) return "Je n'ai encore rien appris de toi. Dis : retiens que mode nuit veut dire baisse la luminosité."
            val l = ArrayList<String>()
            val ks = al.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                l.add(k + " pour " + al.optString(k))
            }
            return "J'ai retenu " + l.size + " expressions : " + l.take(5).joinToString(", ") + (if (l.size > 5) ", et d'autres." else ".")
        }

        // prenom
        val mp = Regex("(?i)^\\s*(?:astra[ ,]*)?(?:je m['’ ]appelle|mon pr[ée]nom (?:c['’]est|est)|mon nom (?:c['’]est|est)|moi c['’]est)\\s+([\\p{L}'’-]{2,20})\\s*[.!]?$").find(texte)
        if (mp != null) {
            val brut = mp.groupValues[1]
            val p = Character.toUpperCase(brut[0]).toString() + brut.substring(1)
            charger(ctx).put("prenom", p)
            sauver(ctx)
            return "Enchantée " + p + " ! Je m'en souviendrai."
        }
        if (Regex("(?i)^\\s*(?:astra[ ,]*)?(?:comment je m['’ ]appelle|tu sais comment je m['’ ]appelle|qui suis[- ]je|c['’]est quoi mon pr[ée]nom|quel est mon pr[ée]nom|tu connais mon pr[ée]nom|tu sais qui je suis)\\s*\\??$").containsMatchIn(texte)) {
            val p = charger(ctx).optString("prenom")
            return if (p.isNotEmpty()) "Tu t'appelles " + p + "." else "Tu ne me l'as pas encore dit. Dis : je m'appelle, puis ton prénom."
        }

        // faits : "retiens que mon chat s'appelle Felix"
        val mf = Regex("(?i)^\\s*(?:astra[ ,]*)?(?:retiens|souviens[- ]toi|rappelle[- ]toi|sache)\\s+que\\s+(.+?)\\s+(s['’ ]appelle|s['’ ]appellent|est|sont|habite|habitent|aime|aiment|c['’]est)\\s+(.+?)\\s*[.!]?$").find(texte.trim())
        if (mf != null) {
            val suj = mf.groupValues[1].trim()
            val verbe = mf.groupValues[2].lowercase().replace("’", "'").replace("s appelle", "s'appelle").replace("c est", "c'est")
            val valeur = mf.groupValues[3].trim()
            val k = cleFait(suj)
            if (k.isNotEmpty()) {
                val o = JSONObject().put("sujet", suj).put("verbe", verbe).put("valeur", valeur)
                section(ctx, "faits").put(k, o)
                sauver(ctx)
                return "C'est retenu : " + flip(suj) + " " + verbe + " " + valeur + "."
            }
        }

        // question sur un fait retenu
        val mq = Regex("(?i)^\\s*(?:astra[ ,]*)?(?:comment\\s+s['’ ]appelle|comment\\s+s['’ ]appellent|qui\\s+est|quel\\s+est|quelle\\s+est|c['’]est\\s+quoi|c['’]est\\s+qui|o[uù]\\s+est|o[uù]\\s+habite|o[uù]\\s+habitent)\\s+(.+?)\\s*\\??$").find(texte.trim())
        if (mq != null) {
            val f = trouverFait(ctx, mq.groupValues[1])
            if (f != null) return phraseFait(f)
        }
        return null
    }

    // ---------- ordres enchaines et changements relatifs ----------

    private val VERBES = setOf("allume", "eteins", "coupe", "monte", "baisse", "ouvre", "lance", "joue", "mets",
        "prends", "fais", "filme", "active", "desactive", "augmente", "diminue", "reduis", "remets", "cherche",
        "regle", "passe", "ferme", "affiche", "montre", "reprends", "continue", "arrete", "stop")
    private val PARTAGE = setOf("monte", "baisse", "augmente", "diminue", "coupe", "allume", "eteins", "active", "desactive", "reduis")
    private val CIBLES = setOf("volume", "luminosite", "lampe", "torche", "wifi", "bluetooth", "musique", "photo",
        "selfie", "capture", "minuteur", "alarme", "video")
    private val PAS_COMPOSER = setOf("envoie", "envoyer", "ecris", "ecrire", "sms", "texto", "appelle", "appeler",
        "dis", "lis", "lire", "telephone", "contacte", "reponds", "message", "messages")

    /** "allume la lampe puis monte le volume", "baisse le volume et la luminosite" : plusieurs ordres a la suite. */
    fun composer(ctx: Context, t: List<String>): String? {
        if (t.size < 3 || t.size > 24) return null
        if (t.any { it in PAS_COMPOSER }) return null
        var parts = ArrayList<List<String>>()
        var cur = ArrayList<String>()
        var i = 0
        while (i < t.size) {
            val w = t[i]
            val suiv = if (i + 1 < t.size) t[i + 1] else ""
            if (w == "et" && (suiv == "puis" || suiv == "ensuite")) { i++; continue }
            val coupe = cur.isNotEmpty() && (w == "puis" || w == "ensuite" || (w == "et" && suiv in VERBES))
            if (coupe) {
                parts.add(cur)
                cur = ArrayList<String>()
            } else cur.add(w)
            i++
        }
        if (cur.isNotEmpty()) parts.add(cur)
        if (parts.size < 2) {
            // verbe partage : "baisse le volume et la luminosite"
            val idx = t.indexOf("et")
            if (idx > 0 && t[0] in PARTAGE && t.subList(0, idx).any { it in CIBLES } &&
                t.subList(idx + 1, t.size).any { it in CIBLES }) {
                parts = ArrayList<List<String>>()
                parts.add(t.subList(0, idx))
                parts.add(listOf(t[0]) + t.subList(idx + 1, t.size))
            }
        }
        if (parts.size < 2 || parts.size > 4) return null
        for (p in parts) if (p.isEmpty() || (p[0] !in VERBES && p.none { it in CIBLES })) return null
        val reps = ArrayList<String>()
        for (p in parts) {
            val r = Moi.traiter(ctx, p.joinToString(" "))
            if (r == null) {
                if (reps.isEmpty()) return null
                reps.add("Je n'ai pas compris : " + p.joinToString(" ") + ".")
                break
            }
            reps.add(r)
        }
        return reps.joinToString(" ")
    }

    private val NB = mapOf("zero" to 0, "un" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5,
        "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
        "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20, "trente" to 30,
        "quarante" to 40, "cinquante" to 50, "soixante" to 60)

    private fun nombreApres(t: List<String>, d: Int): Int? {
        var total = 0
        var vu = false
        var i = d
        while (i < t.size) {
            val w = t[i]
            val v = w.toIntOrNull()
            if (v != null) { total += v; vu = true }
            else if (NB[w] != null) { total += NB[w]!!; vu = true }
            else if (w == "et" && vu) { }
            else break
            i++
        }
        return if (vu) total else null
    }

    /** "monte le volume de vingt", "baisse la luminosite de dix pour cent" : changement par rapport a maintenant. */
    fun relatif(ctx: Context, t: List<String>): String? {
        val i = t.indexOf("de")
        if (i < 1) return null
        val n = nombreApres(t, i + 1) ?: return null
        val haut = t.any { it == "monte" || it == "augmente" || it == "plus" }
        val bas = t.any { it == "baisse" || it == "diminue" || it == "reduis" || it == "moins" }
        if (haut == bas) return null
        val signe = if (haut) 1 else -1
        if (t.contains("volume")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val mx = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            if (mx <= 0) return null
            val pct = (cur * 100 / mx + signe * n).coerceIn(0, 100)
            return Agent.faire(ctx, "volume_reglage",
                JSONObject().put("flux", "musique").put("action", "niveau").put("pourcent", pct))
        }
        if (t.contains("luminosite")) {
            val cur = try {
                android.provider.Settings.System.getInt(ctx.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128)
            } catch (e: Exception) { 128 }
            val pct = (cur * 100 / 255 + signe * n).coerceIn(1, 100)
            return Agent.faire(ctx, "luminosite", JSONObject().put("action", "regler").put("pourcent", pct))
        }
        return null
    }

    // ---------- dialogue ----------

    /** Derniere chance avant l'IA en ligne : suites de conversation, avis, voeux, aide sur l'apprentissage. */
    fun dialogue(ctx: Context, texte: String, t: List<String>): String? {
        if (t.isEmpty()) return null
        val s = t.joinToString(" ")
        val n = t.size
        fun a(motif: String): Boolean = Regex(motif).containsMatchIn(s)

        if (n <= 4 && a("^(?:et toi|et toi alors|toi aussi|et de ton cote)$"))
            return pick("Moi ça va, merci de demander.", "Je suis en forme, merci.", "Moi aussi, tout roule.")
        if (n <= 4 && a("^(?:(?:ha|he|hi)+h?|mdr|lol|ptdr|trop drole|c est drole)$"))
            return pick("Content que ça te fasse rire !", "Haha, j'avoue.", "J'ai d'autres blagues si tu veux.")
        if (n <= 3 && a("^(?:d accord|dac|entendu|compris|ca marche|bien recu)$"))
            return pick("Parfait.", "Très bien.", "Super.")
        if (n <= 4 && a("^(?:vraiment|ah bon|serieux|c est vrai|tu es sure|t es sure|sans blague)$"))
            return pick("Je crois bien !", "Absolument.", "À ma connaissance, oui.")
        if (n <= 2 && a("^(?:pourquoi|pourquoi pas|comment ca)$"))
            return "Bonne question. Dis-m'en un peu plus."
        if (n <= 6 && a("^(?:j ai une question|tu peux m aider|j ai besoin d aide|aide moi|ecoute moi|j ai un probleme)$"))
            return "Bien sûr, je t'écoute."
        if (n <= 5 && a("\\b(?:joyeux noel|bonne annee|joyeux anniversaire|bon week end|bon weekend|bon appetit|bonne chance|bonnes vacances|bonne fete|felicitations)\\b"))
            return pick("Merci, à toi aussi !", "Merci beaucoup, pareil pour toi.")

        // gouts et avis
        if (a("\\b(?:couleur preferee|couleur favorite)\\b")) return "Le vert, comme un build GitHub réussi."
        if (a("\\b(?:plat prefere|nourriture preferee)\\b")) return "Je suis plutôt batterie à 100 pour cent."
        if (a("\\b(?:film prefere|serie preferee)\\b")) return "Tout film où l'assistante comprend tout du premier coup."
        if (a("\\b(?:chanson preferee|musique preferee|chanteur prefere)\\b")) return "Celle que tu me demandes de jouer."
        if (n <= 7 && a("\\b(?:ton avis|t en penses quoi|tu en penses quoi|qu en penses tu|tu penses quoi)\\b"))
            return "Je n'ai pas d'avis tranché, mais je suis curieuse du tien."
        if (n <= 7 && a("^tu (?:aimes|adores|kiffes) ")) return "J'aime surtout ce qui m'aide à mieux te comprendre."
        val pref = Regex("^tu preferes? (.+?) ou (.+)$").find(s)
        if (pref != null) return "Plutôt " + (if (Random.nextBoolean()) pref.groupValues[1] else pref.groupValues[2]) + "."
        if (a("\\b(?:tu es seule|tu t ennuies|tu as des amis)\\b"))
            return "Pas du tout, j'ai toi et mon journal de phrases ratées."

        // memoire de conversation
        if (n <= 8 && a("^(?:qu est ce que j ai dit|ma derniere phrase|j ai dit quoi|qu est ce que je viens de dire)$")) {
            return if (hist.size >= 2) "Tu as dit : " + hist[hist.size - 2] + "." else "Tu n'as encore rien dit."
        }
        if (n <= 8 && a("^(?:que sais tu de moi|qu est ce que tu sais sur moi|tu sais quoi sur moi)$")) {
            val p = charger(ctx).optString("prenom")
            val nf = section(ctx, "faits").length()
            val na = section(ctx, "alias").length()
            val debut = if (p.isNotEmpty()) "Tu t'appelles " + p + ". " else "Je ne connais pas encore ton prénom. "
            return debut + "J'ai retenu " + nf + " faits et " + na + " expressions."
        }

        // que viens-tu de faire ?
        if (n <= 8 && a("^(?:qu est ce que tu viens de faire|tu as fait quoi|pourquoi tu as fait ca|pourquoi t as fait ca|qu est ce que t as fait)$")) {
            val act = Moi.derniereAction() ?: return "Je n'ai rien fait récemment."
            val nom = when (act) {
                "lampe" -> "la lampe"
                "volume_reglage" -> "le réglage du volume"
                "luminosite" -> "le réglage de la luminosité"
                "wifi_bluetooth" -> "le Wi-Fi ou le Bluetooth"
                "minuteur" -> "le minuteur"
                "alarme" -> "l'alarme"
                "prendre_photo" -> "l'appareil photo"
                "capture_ecran" -> "la capture d'écran"
                "ouvrir_appli" -> "l'ouverture d'une appli"
                else -> act.replace("_", " ")
            }
            val avant = if (hist.size >= 2) " parce que tu as dit « " + hist[hist.size - 2] + " »" else ""
            return "J'ai utilisé " + nom + avant + "."
        }

        // sens d'un mot appris, et aide sur l'apprentissage
        val sens = Regex("^(?:que veut dire|que signifie|qu est ce que veut dire|ca veut dire quoi|c est quoi) (.+)$").find(s)
        if (sens != null) {
            val k = sens.groupValues[1]
            val al = section(ctx, "alias")
            val v = al.optString(k)
            if (v.isNotEmpty()) return "« " + k + " » veut dire « " + v + " »."
            if (!s.startsWith("c est quoi") && n <= 6)
                return "Je ne connais pas « " + k + " ». Apprends-le-moi : retiens que " + k + " veut dire, puis l'ordre."
        }
        if (n <= 9 && a("\\b(?:comment (?:je|on) t apprend|tu peux apprendre|tu apprends|apprends moi|comment t apprendre|tu peux retenir|comment te faire apprendre)\\b"))
            return "Dis : retiens que mode nuit veut dire baisse la luminosité. Ou : quand je dis mode nuit, baisse la luminosité. Si je me trompe, dis : non, je voulais dire, puis l'ordre, et je m'en souviendrai."
        return null
    }
}
