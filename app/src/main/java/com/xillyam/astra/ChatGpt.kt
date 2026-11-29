package com.xillyam.astra

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ChatGpt {
    private const val PAQUET = "com.openai.chatgpt"
    @Volatile var occupe = false
    @Volatile var attente = ""

    fun demarrer(ctx: Context, question: String): String {
        if (question.isBlank()) return "Que dois-je demander à ChatGPT ?"
        if (occupe) { attente = question.trim(); return "D'accord, je le demande à ChatGPT dès que j'ai fini." }
        val acc = AstraAccess.instance
            ?: return "Il faut activer l'accessibilité d'Astra dans les paramètres."
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUET)
            ?: return "ChatGPT n'est pas installé."
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        occupe = true
        val q = question.trim() + " Réponds en 2 phrases maximum."
        Thread {
            var rep = "Je n'ai pas pu interroger ChatGPT."
            try {
                val brut = acc.interroger(q)
                rep = "Réponse de ChatGPT : " + reformuler(ctx, brut)
            } catch (e: IllegalStateException) {
                rep = e.message ?: rep
            } catch (e: Exception) {
                Journal.ajouter("[chatgpt] " + e.javaClass.simpleName)
            }
            var suite = ""
            try {
                if (ClaudeAppli.enCours) {
                    suite = ClaudeAppli.retour(ctx)
                } else {
                    revenir(ctx)
                }
            } catch (e: Exception) { }
            occupe = false
            AstraService.voix?.invoke((rep + " " + suite).trim())
            val q2 = ClaudeAppli.attente
            if (q2.isNotEmpty()) { ClaudeAppli.attente = ""; ClaudeAppli.lireAuto = true; ClaudeAppli.demarrer(ctx, q2) }
        }.start()
        return "Je demande à ChatGPT."
    }

    private fun revenir(ctx: Context) {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        ctx.startActivity(i)
    }

    private fun reformuler(ctx: Context, brut: String): String {
        val cle = (ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString("cle", "")?.trim() ?: "").ifEmpty { BuildConfig.GROQ_KEY }
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "Tu reformules une réponse pour qu'elle soit dite à voix haute, en français : 2 phrases courtes maximum, sans markdown, sans emoji, sans liste. Garde le sens exact."))
            .put(JSONObject().put("role", "user").put("content", brut))
        val corps = JSONObject().put("model", "openai/gpt-oss-20b").put("messages", msgs).put("temperature", 0.3)
        try {
            val c = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + cle)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(corps.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val flux = if (code in 200..299) c.inputStream else c.errorStream
            val rep = flux?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            if (code == 200) {
                val t = JSONObject(rep).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").optString("content", "").trim()
                if (t.isNotEmpty()) return t
            }
        } catch (e: Exception) {
            Journal.ajouter("[chatgpt] reformulation : " + e.javaClass.simpleName)
        }
        return brut.take(300)
    }
}
