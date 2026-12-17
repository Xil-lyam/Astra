package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

// Cerveau d'Astra : essaie les modeles gratuits les uns apres les autres.
// Ordres (outils) : Groq, puis Mistral, puis OpenRouter.
// Textes (explications) : Mistral, puis Groq, puis OpenRouter.
// Un fournisseur sans cle est ignore. Un modele a sa limite est mis en pause, le suivant prend le relais.
// Les cles viennent des parametres de l'appli, sinon de celles integrees a la compilation (BuildConfig).
object Cerveau {
    class Resultat(val code: Int, val rep: String, val modele: String)

    private class Cand(val fournisseur: String, val modele: String, val url: String, val cle: String)

    private const val URL_GROQ = "https://api.groq.com/openai/v1/chat/completions"
    private const val URL_MISTRAL = "https://api.mistral.ai/v1/chat/completions"
    private const val URL_OPENROUTER = "https://openrouter.ai/api/v1/chat/completions"
    private const val URL_GEMINI = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"

    private const val URL_NVIDIA = "https://integrate.api.nvidia.com/v1/chat/completions"
    private val NVIDIA = listOf(
        "moonshotai/kimi-k3.1-pro",
        "z-ai/glm-5.3-flash",
        "nvidia/nemotron-3.5-lightning-30b-a3b",
        "nvidia/nemotron-3.5-super-vl-120b-a12b",
    )

    // Les noms changent avec le temps : un nom inconnu est simplement ignore (on passe au suivant).
    private val GROQ = listOf(
        "openai/gpt-oss-120b",
        "openai/gpt-oss-20b",
        "qwen/qwen3.8-27b"
    )
    private val MISTRAL = listOf(
        "mistral-small-latest",
        "open-mistral-nemo",
        "ministral-8b-latest"
    )
    // Gemini (secours, dernier de la chaine) : les noms changent, un nom inconnu est ignore.
    private val GEMINI = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-2.5-flash-lite"
    )
    // Liste de secours si la liste en ligne d'OpenRouter est injoignable.
    private val OPENROUTER_SECOURS = listOf(
        "openai/gpt-oss-20b:free",
        "openai/gpt-oss-120b:free",
        "meta-llama/llama-3.3-70b-instruct:free",
        "mistralai/mistral-small-3.2-24b-instruct:free",
        "openrouter/free"
    )

    private const val MAX_ESSAIS = 14

    // Cle : « fournisseur|modele » ou « fournisseur|*|cle ». Valeur : fin de pause (ms).
    private val pause = ConcurrentHashMap<String, Long>()
    private var dernierCodeVu = 429
    @Volatile var bloque = false
    fun enPause(): Int {
        val now = System.currentTimeMillis()
        return pause.values.count { it > now }
    }

    private var orListe: List<String> = emptyList()
    private var orDate = 0L

    // Tous les modeles OpenRouter gratuits qui savent appeler des outils (liste mise a jour toutes les 6 h).
    private fun modelesOpenRouter(): List<String> {
        val now = System.currentTimeMillis()
        if (orListe.isNotEmpty() && now - orDate < 6 * 3600 * 1000L) return orListe
        var liste: List<String> = OPENROUTER_SECOURS
        var ok = false
        try {
            val c = URL("https://openrouter.ai/api/v1/models").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 12000
            if (c.responseCode == 200) {
                val texte = c.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(texte).getJSONArray("data")
                val trouves = ArrayList<Pair<String, Int>>()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    val id = m.optString("id")
                    if (!id.endsWith(":free")) continue
                    val sp = m.optJSONArray("supported_parameters") ?: continue
                    var outils = false
                    for (j in 0 until sp.length()) {
                        if (sp.optString(j) == "tools") outils = true
                    }
                    if (outils) trouves.add(Pair(id, m.optInt("context_length", 0)))
                }
                c.disconnect()
                if (trouves.isNotEmpty()) {
                    val ids = trouves.map { it.first }
                    val connus = OPENROUTER_SECOURS.filter { it in ids }
                    val autres = trouves.filter { it.first !in connus }
                        .sortedByDescending { it.second }.map { it.first }
                    liste = (connus + autres).take(8)
                    ok = true
                }
            } else {
                c.disconnect()
            }
        } catch (e: Exception) { Journal.erreur("modèles openrouter", e) }
        orListe = liste
        // Si la liste en ligne a echoue, on reessaie dans 10 minutes.
        orDate = if (ok) now else now - (6 * 3600 * 1000L - 600000L)
        return liste
    }

    // Cle saisie dans les parametres ; sinon celle integree a l'APK.
    private fun lire(ctx: Context, nom: String): String {
        val s = (ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString(nom, "") ?: "").trim()
        if (s.isNotEmpty()) return s
        return when (nom) {
            "cle" -> BuildConfig.GROQ_KEY
            "cle_mistral" -> BuildConfig.MISTRAL_KEY
            "cle_openrouter" -> BuildConfig.OPENROUTER_KEY
            "cle_gemini" -> BuildConfig.GEMINI_KEY
            "cle_nvidia" -> BuildConfig.NVIDIA_KEY
            else -> ""
        }.trim()
    }

    private fun candidats(ctx: Context, texte: Boolean): List<Cand> {
        val gr = ArrayList<Cand>()
        val mi = ArrayList<Cand>()
        val orr = ArrayList<Cand>()
        val ge = ArrayList<Cand>()
        val g = lire(ctx, "cle")
        val m = lire(ctx, "cle_mistral")
        val o = lire(ctx, "cle_openrouter")
        val gk = lire(ctx, "cle_gemini")
        if (g.isNotEmpty()) for (x in GROQ) gr.add(Cand("Groq", x, URL_GROQ, g))
        if (m.isNotEmpty()) for (x in MISTRAL) mi.add(Cand("Mistral", x, URL_MISTRAL, m))
        if (o.isNotEmpty()) for (x in modelesOpenRouter()) orr.add(Cand("OpenRouter", x, URL_OPENROUTER, o))
        if (gk.isNotEmpty()) for (x in GEMINI) ge.add(Cand("Gemini", x, URL_GEMINI, gk))
        val nv = ArrayList<Cand>()
        val n = lire(ctx, "cle_nvidia")
        if (n.isNotEmpty()) for (x in NVIDIA) nv.add(Cand("Nvidia", x, URL_NVIDIA, n))
        return nv + (if (texte) mi + gr + orr + ge else gr + mi + orr + ge)
    }

    private class Reponse(val code: Int, val rep: String, val attente: Long)

    private fun envoyer(c: Cand, corps: JSONObject, connexion: Int, lecture: Int): Reponse {
        val b = JSONObject(corps.toString())
        b.put("model", c.modele)
        // reasoning_effort n'existe que pour les modeles gpt-oss de Groq.
        if (!(c.fournisseur == "Groq" && c.modele.startsWith("openai/gpt-oss"))) b.remove("reasoning_effort")
        return try {
            val h = URL(c.url).openConnection() as HttpURLConnection
            h.requestMethod = "POST"
            h.connectTimeout = minOf(connexion, 8000)
            h.readTimeout = if (c.fournisseur == "Nvidia") minOf(lecture, 12000) else lecture
            h.doOutput = true
            h.setRequestProperty("Authorization", "Bearer " + c.cle)
            h.setRequestProperty("Content-Type", "application/json")
            h.outputStream.use { it.write(b.toString().toByteArray(Charsets.UTF_8)) }
            val code = h.responseCode
            val flux = if (code in 200..299) h.inputStream else h.errorStream
            val rep = flux?.bufferedReader()?.use { it.readText() } ?: ""
            val ra = h.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: -1L
            Reponse(code, rep, ra)
        } catch (e: Exception) {
            Reponse(-1, e.javaClass.simpleName, -1L)
        }
    }

    // Une reponse 200 n'est bonne que si elle contient du texte ou un appel d'outil.
    private fun reponseUtile(rep: String): Boolean {
        return try {
            val o = JSONObject(rep)
            if (o.has("error")) return false
            val ch = o.getJSONArray("choices")
            if (ch.length() == 0) return false
            val m = ch.getJSONObject(0).getJSONObject("message")
            val calls = m.optJSONArray("tool_calls")
            val texte = if (m.isNull("content")) "" else m.optString("content", "")
            (calls != null && calls.length() > 0) || texte.isNotBlank()
        } catch (e: Exception) {
            false
        }
    }

    // corps : messages, et si besoin tools, tool_choice, temperature. Le modele est choisi ici.
    // texte = true pour une simple reponse en texte (Mistral d'abord), false pour des ordres (Groq d'abord).
    fun appeler(ctx: Context, corps: JSONObject, connexion: Int, lecture: Int, texte: Boolean = false): Resultat {
        val r = essayer(ctx, corps, connexion, lecture, texte)
        if (r.code != 429) return r
        // Tout est a sa limite : si un modele se libere dans moins de 20 s, on attend puis on reessaie une fois.
        val now = System.currentTimeMillis()
        val prochain = pause.values.filter { it > now }.minOrNull() ?: return r
        val attente = prochain - now
        if (attente > 20000L) return r
        Journal.ajouter("Cerveau : j'attends " + (attente / 1000 + 1) + " s")
        try { Thread.sleep(attente + 300L) } catch (e: InterruptedException) { return r }
        return essayer(ctx, corps, connexion, lecture, texte)
    }

    private fun essayer(ctx: Context, corps: JSONObject, connexion: Int, lecture: Int, texte: Boolean): Resultat {
        // Choix fait avec le bouton des parametres : Auto ou un seul fournisseur.
        val choix = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString("choix_api", "Auto") ?: "Auto"
        val tous = candidats(ctx, texte).filter { choix == "Auto" || it.fournisseur == choix }
        if (tous.isEmpty()) return Resultat(401, "", "")
        var essais = 0
        var dernierCode = -1
        var derniereRep = ""
        var echecs = 0
        for (c in tous) {
            if (essais >= MAX_ESSAIS) break
            val now = System.currentTimeMillis()
            val cleModele = c.fournisseur + "|" + c.modele
            val cleFournisseur = c.fournisseur + "|*|" + c.cle
            if (now < (pause[cleModele] ?: 0L) || now < (pause[cleFournisseur] ?: 0L)) continue
            essais++
            val r = envoyer(c, corps, connexion, lecture)
            if (r.code == 200 && reponseUtile(r.rep)) {
                if (echecs > 0) Journal.ajouter("Cerveau : " + c.fournisseur + " " + c.modele)
                bloque = false; return Resultat(200, r.rep, c.fournisseur + " " + c.modele)
            }
            echecs++
            dernierCode = if (r.code == 200) 502 else r.code
            derniereRep = r.rep
            val fin: Long
            if (r.code == -1 && r.rep == "SocketTimeoutException") {
                // Trop lent : seul ce modele est mis en pause 5 minutes.
                pause[cleModele] = System.currentTimeMillis() + 300000L
                Journal.ajouter("Cerveau : " + c.modele + " trop lent")
                continue
            } else if (r.code == -1) {
                // Reseau : on met tout le fournisseur en pause une minute.
                pause[cleFournisseur] = System.currentTimeMillis() + 60000L
                Journal.ajouter("Cerveau : " + c.fournisseur + " injoignable")
                continue
            } else if (r.code == 401 || r.code == 403) {
                pause[cleFournisseur] = System.currentTimeMillis() + 600000L
                Journal.ajouter("Cerveau : cle " + c.fournisseur + " refusee")
                continue
            } else if (r.code == 429) {
                val t = r.rep.lowercase()
                val parJour = t.contains("per day") || t.contains("per-day") || t.contains("daily") || t.contains("par jour")
                val s = if (r.attente > 0) minOf(r.attente, 3600L) else if (parJour) 1800L else 60L
                fin = s * 1000L
                Journal.ajouter("Cerveau : " + c.modele + " a sa limite")
            } else if (r.code == 404 || r.code == 402) {
                fin = 3600000L
            } else if (r.code == 400 || r.code == 200) {
                fin = 20000L
            } else {
                fin = 120000L
            }
            pause[cleModele] = System.currentTimeMillis() + fin
        }
        if (dernierCode == -1) {
            // Tout etait en pause : on redonne le dernier code connu.
            bloque = true; return Resultat(dernierCodeVu, "", "")
        }
        dernierCodeVu = dernierCode
        bloque = (dernierCode == 429); return Resultat(dernierCode, derniereRep, "")
    }
}
// patch_vitesse applique
