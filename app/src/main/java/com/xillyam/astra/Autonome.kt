package com.xillyam.astra

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Autonome : Astra se debrouille seule. L'IA voit l'ecran (elements numerotes) et choisit une action a la fois. */
object Autonome {
    private const val SANS = "Active d'abord le service d'accessibilité d'Astra."
    private const val ETAPES = 14
    @Volatile var enCours = false
    @Volatile private var arret = false
    @Volatile private var question: String? = null
    @Volatile private var accord: Boolean? = null
    private var cache: JSONObject? = null

    private val OUI = setOf("oui", "ok", "vas y", "d accord", "go", "yes", "confirme", "continue")
    private val NON = setOf("non", "annule", "pas maintenant", "laisse tomber")
    private val STOP = setOf("stop", "stoppe", "arrete", "arrete toi", "arrete tout", "annule", "laisse tomber", "ca suffit")
    private val RISQUE = Regex("payer|paiement|acheter|achat|commander|supprimer|effacer|desinstaller|reinitialis|formater|envoyer|publier|poster|virement|transferer|deconnect|bloquer|signaler|abonn|souscrire|accepter|autoriser|appeler|vider")

    private val CONSIGNE = """
Tu pilotes un téléphone Android à la place de la personne pour atteindre un but, comme si tu touchais l'écran.
À chaque étape tu reçois l'appli au premier plan, la liste numérotée des éléments sur lesquels on peut agir, et les textes visibles.
Réponds par UN SEUL objet JSON, sans aucun texte autour, parmi :
{"action":"cliquer","n":3}
{"action":"appui_long","n":3}
{"action":"taper","n":2,"texte":"bonjour","valider":false}
{"action":"defiler","sens":"bas"}   (ou "haut")
{"action":"retour"}
{"action":"accueil"}
{"action":"ouvrir","appli":"Paramètres"}
{"action":"attendre"}
{"action":"fini","message":"phrase courte à dire à voix haute","memoriser":false}
{"action":"impossible","message":"pourquoi, en une phrase courte"}
Règles :
- Une seule action par réponse. N'invente jamais un numéro : utilise ceux de la liste actuelle.
- Si le but est une question sur ce qui est affiché, lis les textes visibles puis réponds avec fini et la réponse dans message.
- Si l'appli voulue n'est pas ouverte, utilise ouvrir. Pour un réglage du téléphone, ouvre Paramètres puis cherche.
- Si l'écran n'a pas changé après ton action, essaie autre chose (défiler, retour). Ne répète jamais la même action plus de 2 fois.
- Ne tape jamais de mot de passe, de code ou de numéro de carte, et ne fais aucun paiement : réponds impossible.
- memoriser vaut true seulement si le but était une simple suite d'actions qui marchera à l'identique la prochaine fois (pas une lecture d'information qui change).
- Quand le but est atteint, réponds fini tout de suite.
""".trimIndent()

    private fun pause(ms: Long) { try { Thread.sleep(ms) } catch (e: Exception) { } }

    private fun nettoyer(t: String): String {
        val n = AstraAccess.norm(t.replace("'", " ").replace("’", " "))
        return n.replace(Regex("\\b(astra|astre|hastra)\\b"), " ").replace(Regex("\\s+"), " ").trim()
    }

    // Appele par Agent avant le Pilote : confirmations, « stop », « debrouille-toi : ... ».
    fun reprise(ctx: Context, texte: String): String? {
        val n = nettoyer(texte)
        if (n.isEmpty()) return null
        if (enCours) {
            if (question != null) {
                if (n in OUI) { accord = true; return "D'accord." }
                if (n in NON) { accord = false; return "Je ne le fais pas." }
            }
            if (n in STOP) { arret = true; accord = false; return "D'accord, je m'arrête." }
            return null
        }
        if (Regex("^(oublie|efface) (les )?(recettes|automatismes)( autonomes)?$").matches(n)) {
            val vide = JSONObject()
            cache = vide
            sauver(ctx, vide)
            return "J'ai oublié mes recettes."
        }
        val m = Regex("^(?:astra[ ,]+)?(?:d[ée]brouille[- ]toi|fais[- ]le[- ]toi[- ]m[êe]me|mode autonome|pilote automatique)(?:\\s+(?:pour|et))?\\s*:?\\s*(.+)$", RegexOption.IGNORE_CASE).find(texte.trim())
        if (m != null) return demarrer(ctx, m.groupValues[1])
        return null
    }

    // Lance l'agent en arriere-plan : la reponse finale est dite a voix haute quand il a fini.
    fun demarrer(ctx: Context, but: String): String {
        val b = but.trim()
        if (b.isEmpty()) return "Que dois-je faire ?"
        if (enCours) return "Je suis déjà en train d'agir. Dis stop pour m'arrêter."
        if (Mode.eco(ctx)) return "Je suis en mode local : je n'envoie pas ton écran à l'IA."
        AstraAccess.instance ?: return SANS
        enCours = true
        arret = false
        val app = ctx.applicationContext
        Thread {
            var rep: String
            try {
                rep = boucle(app, b)
            } catch (e: Exception) {
                Journal.erreur("autonome", e)
                rep = "Je me suis arrêtée sur une erreur."
            }
            enCours = false
            question = null
            AstraService.voix?.invoke(rep)
        }.start()
        return "D'accord, je m'en occupe. Dis stop pour m'arrêter."
    }

    private fun boucle(ctx: Context, but: String): String {
        val rec = charger(ctx).optJSONObject(Normaliser.nettoyer(but))
        if (rec != null) {
            val r = rejouer(ctx, rec.optJSONArray("pas") ?: JSONArray(), rec.optString("msg", "C'est fait."))
            if (r != null) return r
            if (arret) return "D'accord, je m'arrête."
            Journal.ajouter("[autonome] la recette ne marche plus, je regarde l'écran")
        }
        val histo = ArrayList<String>()
        val pas = JSONArray()
        var derniere = ""
        var repete = 0
        for (etape in 1..ETAPES) {
            if (arret) return "D'accord, je m'arrête."
            val acc = AstraAccess.instance ?: return SANS
            val ecran = acc.decrireEcran() ?: return "Je m'arrête : l'écran contient un mot de passe ou une information sensible."
            val rep = demander(ctx, but, ecran, histo) ?: return "Je n'arrive pas à joindre l'IA, réessaie dans un instant."
            val act = analyser(rep)
            if (act == null) {
                histo.add("(réponse illisible)")
                pause(800L)
                continue
            }
            val type = act.optString("action")
            if (type == "fini") {
                val msg = act.optString("message", "C'est fait.")
                if (act.optBoolean("memoriser", false)) retenir(ctx, but, pas, msg)
                return msg
            }
            if (type == "impossible") return act.optString("message", "Je n'ai pas réussi.")
            val signature = act.toString()
            if (signature == derniere) repete++ else { repete = 0; derniere = signature }
            if (repete >= 2) return "Je tourne en rond, je m'arrête ici."
            val res = executer(ctx, acc, act, pas)
            histo.add(type + " → " + res)
            Journal.ajouter("[autonome] " + etape + " " + type + " → " + res)
            pause(1400L)
        }
        return "Je n'ai pas fini en " + ETAPES + " étapes. Redis-moi de continuer si tu veux."
    }

    private fun demander(ctx: Context, but: String, ecran: String, histo: List<String>): String? {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", CONSIGNE))
        val u = "But : " + but + "\n" +
            (if (histo.isEmpty()) "" else "Déjà fait :\n" + histo.takeLast(6).joinToString("\n") + "\n") +
            "Écran actuel :\n" + ecran
        msgs.put(JSONObject().put("role", "user").put("content", u))
        val corps = JSONObject().put("messages", msgs).put("temperature", 0.1).put("reasoning_effort", "low")
        val res = Cerveau.appeler(ctx, corps, 6000, 20000)
        if (res.code != 200) return null
        return try {
            val m = JSONObject(res.rep).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            if (m.isNull("content")) "" else m.getString("content")
        } catch (e: Exception) {
            null
        }
    }

    private fun analyser(t: String): JSONObject? {
        val a = t.indexOf('{')
        val b = t.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try { JSONObject(t.substring(a, b + 1)) } catch (e: Exception) { null }
    }

    // Action risquee : on demande « oui » a voix haute avant d'appuyer.
    private fun autorise(label: String): Boolean {
        if (!RISQUE.containsMatchIn(AstraAccess.norm(label))) return true
        val ok = confirmer("Je vais appuyer sur « " + label + " ». Je continue ? Dis oui ou non.")
        if (!ok) arret = true
        return ok
    }

    private fun confirmer(q: String): Boolean {
        accord = null
        question = q
        AstraService.voix?.invoke(q)
        val fin = System.currentTimeMillis() + 30000L
        while (System.currentTimeMillis() < fin && accord == null && !arret) pause(300L)
        val r = accord == true
        question = null
        accord = null
        return r
    }

    private fun executer(ctx: Context, acc: AstraAccess, act: JSONObject, pas: JSONArray): String {
        val n = act.optInt("n", 0)
        return when (act.optString("action")) {
            "cliquer", "appui_long" -> {
                val long = act.optString("action") == "appui_long"
                val l = acc.libelleIndex(n)
                if (l.isEmpty()) return "numéro invalide"
                if (!autorise(l)) return "refusé"
                if (acc.cliquerIndex(n, long)) {
                    pas.put(JSONObject().put("a", "cliquer").put("l", l).put("long", long))
                    "ok sur « " + l + " »"
                } else "échec sur « " + l + " »"
            }
            "taper" -> {
                val t = act.optString("texte")
                if (t.isEmpty()) return "texte vide"
                val v = act.optBoolean("valider", false)
                val r = acc.taperIndex(n, t, v)
                if (r == "écrit") pas.put(JSONObject().put("a", "taper").put("t", t).put("v", v))
                r
            }
            "defiler" -> {
                val bas = act.optString("sens", "bas") != "haut"
                if (acc.defilerEcran(bas)) {
                    pas.put(JSONObject().put("a", "defiler").put("s", if (bas) "bas" else "haut"))
                    "défilé"
                } else "défilement impossible"
            }
            "retour", "accueil" -> {
                val a = act.optString("action")
                if (acc.nav(a)) {
                    pas.put(JSONObject().put("a", "nav").put("t", a))
                    "ok"
                } else "échec"
            }
            "ouvrir" -> {
                val nom = act.optString("appli")
                val r = AppLauncher.ouvrir(ctx, nom)
                if (r.startsWith("J'ouvre")) pas.put(JSONObject().put("a", "ouvrir").put("t", nom))
                r.take(60)
            }
            "attendre" -> {
                pause(1500L)
                "attendu"
            }
            else -> "action inconnue"
        }
    }

    // ---------- recettes : suites d'actions reussies, rejouees sans IA ----------

    private fun fichier(ctx: Context) = File(ctx.filesDir, "recettes.json")

    private fun charger(ctx: Context): JSONObject {
        cache?.let { return it }
        val j = try {
            val f = fichier(ctx)
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
        cache = j
        return j
    }

    private fun sauver(ctx: Context, j: JSONObject) {
        try { fichier(ctx).writeText(j.toString()) } catch (e: Exception) { }
    }

    private fun retenir(ctx: Context, but: String, pas: JSONArray, msg: String) {
        val cle = Normaliser.nettoyer(but)
        if (cle.length !in 4..120 || pas.length() !in 1..10) return
        val j = charger(ctx)
        if (j.length() >= 100) return
        j.put(cle, JSONObject().put("pas", pas).put("msg", msg))
        sauver(ctx, j)
        Journal.ajouter("[autonome] recette retenue : " + cle)
    }

    // Retourne le message final si tout a marche, null si une etape echoue (l'IA reprend alors la main).
    private fun rejouer(ctx: Context, pas: JSONArray, msg: String): String? {
        for (i in 0 until pas.length()) {
            if (arret) return "D'accord, je m'arrête."
            val acc = AstraAccess.instance ?: return SANS
            val p = pas.getJSONObject(i)
            val ok: Boolean = when (p.optString("a")) {
                "cliquer" -> {
                    val l = p.optString("l")
                    if (!autorise(l)) return "D'accord, je m'arrête."
                    val r = acc.cliquerLibelle(l, p.optBoolean("long", false))
                    r.startsWith("J'appuie") || r.startsWith("Appui long")
                }
                "taper" -> {
                    val r = acc.taper(p.optString("t"), true)
                    if (r.startsWith("C'est écrit") && p.optBoolean("v", false)) {
                        pause(400L)
                        acc.validerChamp()
                    }
                    r.startsWith("C'est écrit")
                }
                "defiler" -> acc.defilerEcran(p.optString("s") == "bas")
                "nav" -> acc.nav(p.optString("t"))
                "ouvrir" -> AppLauncher.ouvrir(ctx, p.optString("t")).startsWith("J'ouvre")
                else -> false
            }
            if (!ok) return null
            pause(1300L)
        }
        return msg
    }
}
