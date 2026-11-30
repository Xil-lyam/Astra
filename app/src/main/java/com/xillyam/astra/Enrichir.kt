package com.xillyam.astra

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// « Astra, enrichis ton cerveau » : l'IA en ligne genere des phrases d'exemple pour le reseau de neurones.
// Prompt fixe, aucune donnee personnelle. Les phrases vont dans enrichi.json (pas dans appris.json).
object Enrichir {
    private val RX = Regex("\\b(enrichis|enrichir|enrichi|entraine|entrainer|ameliore|ameliorer)\\b.*\\b(cerveau|neurone|neurones|reseau)\\b")
    @Volatile private var enCours = false

    private val SUJETS = listOf(
        Pair("lampe|true", "allumer la lampe torche (le flash) du téléphone"),
        Pair("lampe|false", "éteindre la lampe torche (le flash) du téléphone"),
        Pair("batterie", "demander le niveau de batterie restant du téléphone"),
        Pair("heure_date", "demander l'heure ou la date du jour"),
        Pair("capture_ecran", "faire une capture d'écran (screenshot)")
    )

    fun commande(ctx: Context, texte: String): String? {
        if (Banc.actif) return null
        if (!RX.containsMatchIn(Texte.base(texte))) return null
        if (enCours) return "Je suis déjà en train d'apprendre."
        enCours = true
        val app = ctx.applicationContext
        Thread {
            val msg = try { lancer(app) } catch (e: Throwable) { "L'enrichissement a échoué." }
            enCours = false
            Journal.ajouter("[enrichi] " + msg)
        }.start()
        return "D'accord, j'enrichis mon cerveau. Regarde le journal dans une minute."
    }

    private fun lancer(ctx: Context): String {
        val f = File(ctx.filesDir, "enrichi.json")
        val j = try { if (f.exists()) JSONObject(f.readText()) else JSONObject() } catch (e: Exception) { JSONObject() }
        var ajoutes = 0
        var echecs = 0
        for ((cle, desc) in SUJETS) {
            val phrases = demander(ctx, desc)
            if (phrases == null) { echecs++; continue }
            val existant = j.optJSONArray(cle) ?: JSONArray()
            val deja = HashSet<String>()
            for (i in 0 until existant.length()) deja.add(Texte.base(existant.optString(i)))
            for (p in phrases) {
                val b = Texte.base(p)
                if (b.isEmpty() || b in deja) continue
                if (existant.length() >= 200) break
                deja.add(b)
                existant.put(p)
                ajoutes++
            }
            j.put(cle, existant)
        }
        if (ajoutes > 0) f.writeText(j.toString())
        if (ajoutes == 0) return "Rien ajouté (IA en ligne indisponible ? " + echecs + " échecs)."
        return ajoutes.toString() + " phrases ajoutées, " + echecs + " échecs. Il s'entraînera à la prochaine phrase."
    }

    private fun demander(ctx: Context, desc: String): List<String>? {
        return try {
            val msgs = JSONArray()
            msgs.put(JSONObject().put("role", "user").put("content",
                "Donne 30 façons différentes, courtes et familières, de demander en français à un assistant vocal de : " + desc +
                ". Inclus quelques phrases comme une reconnaissance vocale pourrait les mal transcrire. " +
                "Pas de chiffres, pas de noms de personnes. Réponds uniquement par un tableau JSON de chaînes, sans aucun texte autour."))
            val corps = JSONObject().put("model", "openai/gpt-oss-120b").put("messages", msgs).put("temperature", 0.7)
            val res = Cerveau.appeler(ctx, corps, 8000, 20000, true)
            if (res.code != 200) return null
            val c = JSONObject(res.rep).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            val a = c.indexOf('[')
            val z = c.lastIndexOf(']')
            if (a < 0 || z <= a) return null
            val arr = JSONArray(c.substring(a, z + 1))
            val l = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val p = arr.optString(i).trim()
                val n = Texte.mots(p).size
                if (n in 2..10 && p.length <= 80 && !Regex("\\d").containsMatchIn(p)) l.add(p)
            }
            l
        } catch (e: Exception) { null }
    }
}
