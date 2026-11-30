package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.File

// Correction des mots mal prononces (accent malgache), AVANT l'IA.
//  1. chercher()    : compare ce que Vosk a entendu (phrase + alternatives) aux phrases de Appris, mot a mot et par sons.
//  2. substituer()  : « non, j'ai dit ... » ou « oui » a un « Tu veux dire ? » -> memorise (entendu -> voulu) dans accent.json.
//  3. decision      : tres proche + outil sans risque = execute ; moyennement proche = « Tu veux dire ... ? » + « oui » ;
//                     sinon rien (l'IA recoit les phrases proches en indice, voir indice()).
//  4. Envois / appels / partages : jamais d'execution directe. Apres « oui », ils repassent par Appris (relecture + confirmation).
// Banc d'essai : en mode Banc.actif, rien n'est demande ni retenu ; une execution passe par Agent.faire (donc notee par le banc).
object Accent {
    // A calibrer avec le banc d'essai.
    const val TRES = 0.90        // ressemblance mot a mot minimale pour executer sans demander
    const val MOYEN = 0.74       // ressemblance minimale pour demander « Tu veux dire ... ? »
    const val INDICE = 0.50      // ressemblance minimale pour glisser la phrase dans l'indice donne a l'IA
    private const val PENALITE_ALT = 0.95   // une alternative Vosk vaut un peu moins que la 1re hypothese
    private const val SON_PENALITE = 0.08   // la comparaison par sons ne suffit jamais a executer, seulement a demander

    private val SANS_RISQUE = setOf(
        "lampe", "heure_date", "batterie", "volume", "volume_reglage", "luminosite",
        "musique_controle", "musique_jouer", "ouvrir_appli"
    )
    private val ENVOIS = setOf("envoyer_whatsapp", "envoyer_message", "envoyer_sms", "partager_photo")
    private val OUI = setOf("oui", "ok", "vas y", "confirme", "d accord", "go", "yes")
    private val NON = setOf("non", "annule", "laisse tomber", "pas maintenant")
    private val DIT = Regex("^(?:non |mais non |pas ca )?(?:j ai dit|je disais|je voulais dire|j ai voulu dire)\\s+(.+)$")

    private class Ex(val cle: String, val outil: String, val args: JSONObject)
    private class Match(val cle: String, val outil: String, val args: JSONObject, val score: Double, val mot: Double)

    private var exemples: List<Ex> = emptyList()
    private var marque = -1L
    private var corrCache: JSONObject? = null

    // derniere phrase entendue (nettoyee), pour « non, j'ai dit ... »
    @Volatile private var entendu: String? = null
    @Volatile private var entenduT = 0L
    // question « Tu veux dire ... ? » en attente d'un « oui »
    @Volatile private var attCle: String? = null
    @Volatile private var attEntendu: String? = null
    @Volatile private var attT = 0L
    // phrase refusee par « non » : on ne la repropose pas pendant 2 minutes
    private val refus = HashMap<String, Long>()
    // phrases proches de la derniere phrase entendue (indice pour l'IA, apprentissage apres succes de l'IA)
    @Volatile private var indices: List<Match> = emptyList()
    @Volatile private var indicesCle = ""
    @Volatile private var indicesT = 0L

    // ---------- fichiers ----------

    private fun lireJson(f: File): JSONObject = try {
        if (f.exists()) JSONObject(f.readText()) else JSONObject()
    } catch (e: Exception) { JSONObject() }

    private fun corrections(ctx: Context): JSONObject {
        corrCache?.let { return it }
        val j = lireJson(File(ctx.filesDir, "accent.json"))
        corrCache = j
        return j
    }

    private fun memoriser(ctx: Context, entendu: String, voulu: String) {
        if (Banc.actif) return
        if (entendu == voulu || entendu.length < 3 || voulu.length < 4 || voulu.length > 120) return
        val j = corrections(ctx)
        if (!j.has(entendu) && j.length() >= 300) return
        if (j.optString(entendu) == voulu) return
        j.put(entendu, voulu)
        try { File(ctx.filesDir, "accent.json").writeText(j.toString()) } catch (e: Exception) { }
        Journal.ajouter("[accent] retenu : " + entendu + " -> " + voulu)
    }

    private fun charger(ctx: Context) {
        val f = File(ctx.filesDir, "appris.json")
        val m = if (f.exists()) f.lastModified() + f.length() else 0L
        if (m == marque) return
        val l = ArrayList<Ex>()
        try {
            if (f.exists()) {
                val j = JSONObject(f.readText())
                val ks = j.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val o = j.optJSONObject(k) ?: continue
                    val outil = o.optString("outil")
                    if (outil.isEmpty() || k.length < 4) continue
                    l.add(Ex(k, outil, JSONObject(o.optJSONObject("args")?.toString() ?: "{}")))
                }
            }
        } catch (e: Exception) { }
        exemples = l
        marque = m
    }

    // ---------- ressemblance ----------

    // Rapproche les sons qu'un locuteur malgache confond souvent : nasales, b/p, d/t, g/k, v/f, ou/o/u...
    private fun plier(c: String): String {
        val sb = StringBuilder()
        for (ch in c) {
            sb.append(
                when (ch) {
                    '1', '2', '3' -> 'N'
                    'b' -> 'p'
                    'd' -> 't'
                    'g' -> 'k'
                    'v' -> 'f'
                    'z' -> 's'
                    'j' -> '5'
                    'u', 'w' -> 'o'
                    'y' -> 'i'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + (if (a[i - 1] == b[j - 1]) 0 else 1))
                prev = tmp
            }
        }
        return d[b.length]
    }

    // Cout de remplacement d'un mot par un autre : 0 = identique, 1 = sans rapport.
    private fun coutMot(a: String, b: String): Double {
        if (a == b) return 0.0
        val ca = Phonetique.cle(a)
        val cb = Phonetique.cle(b)
        if (ca.isNotEmpty() && ca == cb) return 0.1
        val fa = plier(ca)
        val fb = plier(cb)
        if (fa.isNotEmpty() && fa == fb) return 0.25
        val mx = maxOf(fa.length, fb.length)
        if (mx <= 2) return 1.0
        return minOf(1.0, lev(fa, fb).toDouble() / mx)
    }

    // Retourne (ressemblance mot a mot, ressemblance par sons sur la phrase entiere).
    private fun similitude(a: String, b: String): Pair<Double, Double> {
        if (a == b) return Pair(1.0, 1.0)
        val x = a.split(" ").filter { it.isNotEmpty() }
        val y = b.split(" ").filter { it.isNotEmpty() }
        if (x.isEmpty() || y.isEmpty()) return Pair(0.0, 0.0)
        val n = x.size
        val m = y.size
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 0..n) d[i][0] = i.toDouble()
        for (j in 0..m) d[0][j] = j.toDouble()
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = minOf(d[i - 1][j] + 1.0, d[i][j - 1] + 1.0, d[i - 1][j - 1] + coutMot(x[i - 1], y[j - 1]))
        }
        val mot = 1.0 - d[n][m] / maxOf(n, m)
        val sa = x.joinToString("") { plier(Phonetique.cle(it)) }
        val sb = y.joinToString("") { plier(Phonetique.cle(it)) }
        val mx = maxOf(sa.length, sb.length)
        val son = if (mx == 0) 0.0 else 1.0 - lev(sa, sb).toDouble() / mx
        return Pair(mot, son)
    }

    private fun memesArgs(a: JSONObject, b: JSONObject): Boolean {
        if (a.length() != b.length()) return false
        val ks = a.keys()
        while (ks.hasNext()) {
            val k = ks.next()
            if (!b.has(k) || a.opt(k).toString() != b.opt(k).toString()) return false
        }
        return true
    }

    // ---------- appels depuis Agent.executer ----------

    // Juste apres Texte.propre : applique une correction deja retenue, ou retient « non, j'ai dit ... ».
    fun substituer(ctx: Context, texte: String): String {
        val cle = Normaliser.nettoyer(texte)
        if (cle.isEmpty()) return texte
        val now = System.currentTimeMillis()
        val dit = DIT.find(cle)
        if (dit != null) {
            val voulu = dit.groupValues[1].trim()
            val ent = entendu
            if (ent != null && now - entenduT < 120000L && voulu.length in 4..120 && voulu != ent) {
                memoriser(ctx, ent, voulu)
                charger(ctx)
                // phrase deja connue : on l'execute tout de suite, sans passer par l'IA
                if (exemples.any { it.cle == voulu }) return voulu
            }
            return texte
        }
        if (cle in OUI || cle in NON) return texte
        entendu = cle
        entenduT = now
        val v = corrections(ctx).optString(cle)
        if (v.isNotEmpty() && v != cle) {
            Journal.ajouter("[accent] " + cle + " -> " + v)
            return v
        }
        return texte
    }

    // Reponse a une question « Tu veux dire ... ? » posee a la phrase precedente.
    fun attente(ctx: Context, texte: String): String? {
        val k = attCle ?: return null
        val ent = attEntendu ?: ""
        val frais = System.currentTimeMillis() - attT < 20000L
        attCle = null
        attEntendu = null
        if (!frais) return null
        val cle = Normaliser.nettoyer(texte)
        if (cle in OUI) {
            memoriser(ctx, ent, k)
            return lancer(ctx, k)
        }
        if (cle in NON) {
            if (ent.isNotEmpty()) refus[ent] = System.currentTimeMillis()
            return "D'accord. Si tu voulais autre chose, dis « j'ai dit » puis la phrase, et je la retiendrai."
        }
        return null
    }

    // Apres l'echec de Appris (phrase pas exactement connue), avant Moi / Classifieur / IA.
    fun chercher(ctx: Context, texte: String): String? {
        indices = emptyList()
        val cle = Normaliser.nettoyer(texte)
        if (cle.length < 4 || cle.split(" ").size > 12) return null
        val now = System.currentTimeMillis()
        if (now - (refus[cle] ?: 0L) < 120000L) return null
        charger(ctx)
        if (exemples.isEmpty()) return null
        // la phrase entendue + les 2 autres alternatives de Vosk (inutiles pendant le banc : elles seraient perimees)
        val cands = ArrayList<Pair<String, Double>>()
        cands.add(Pair(cle, 1.0))
        if (!Banc.actif && now - Agent.altT < 30000L) {
            for (a in Agent.alt) {
                val c = Normaliser.nettoyer(a)
                if (c.length >= 4 && cands.none { it.first == c }) cands.add(Pair(c, PENALITE_ALT))
            }
        }
        val tops = ArrayList<Match>()
        for (e in exemples) {
            var best = 0.0
            var bestMot = 0.0
            for ((c, f) in cands) {
                val (mot, son) = similitude(c, e.cle)
                val s = maxOf(mot, son - SON_PENALITE) * f
                if (s > best) { best = s; bestMot = mot * f }
            }
            if (best >= INDICE) tops.add(Match(e.cle, e.outil, e.args, best, bestMot))
        }
        tops.sortByDescending { it.score }
        val garde = tops.take(3)
        indices = garde
        indicesCle = cle
        indicesT = now
        val m = garde.firstOrNull() ?: return null
        if (m.mot >= TRES && m.outil in SANS_RISQUE) {
            Journal.ajouter("[accent] " + cle + " ~ " + m.cle + " -> " + m.outil + " (" + (Math.round(m.score * 100) / 100.0) + ")")
            return Agent.faire(ctx, m.outil, JSONObject(m.args.toString()))
        }
        if (m.score >= MOYEN) {
            if (Banc.actif) return null
            attCle = m.cle
            attEntendu = cle
            attT = now
            return "Tu veux dire « " + m.cle + " » ? Dis oui pour confirmer."
        }
        return null
    }

    // Execute la phrase confirmee. Les envois repassent par Appris : relecture a voix haute + nouveau « oui ».
    private fun lancer(ctx: Context, cle: String): String {
        charger(ctx)
        val e = exemples.firstOrNull { it.cle == cle } ?: return "Je ne retrouve plus cette phrase."
        if (e.outil in ENVOIS || e.outil !in SANS_RISQUE) {
            val r = Appris.chercher(ctx, cle)
            if (r != null) return r
            if (e.outil in ENVOIS) return "Je n'ai pas pu préparer cet envoi."
        }
        return Agent.faire(ctx, e.outil, JSONObject(e.args.toString()))
    }

    // Texte ajoute au message de l'IA : les phrases apprises proches de ce que Vosk a entendu.
    fun indice(): String {
        val l = indices
        if (l.isEmpty() || System.currentTimeMillis() - indicesT > 30000L) return ""
        return " (L'utilisateur a un accent malgache : des mots peuvent etre mal entendus. Phrases apprises proches : " +
            l.joinToString(" ; ") { "« " + it.cle + " » -> " + it.outil } +
            ". Si c'est l'une d'elles, utilise le meme outil.)"
    }

    // Apres une action reussie de l'IA : si elle a fait la meme chose qu'une phrase apprise proche, on retient la correction.
    fun apres(ctx: Context, texte: String, outil: String, args: JSONObject) {
        if (Banc.actif) return
        val cle = Normaliser.nettoyer(texte)
        if (cle != indicesCle || System.currentTimeMillis() - indicesT > 60000L) return
        for (m in indices) {
            if (m.cle != cle && m.outil == outil && memesArgs(m.args, args)) {
                memoriser(ctx, cle, m.cle)
                return
            }
        }
    }
}
