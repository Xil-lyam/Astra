// ASTRA-SYSTEME
package com.xillyam.astra

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object VisionHttp {
    fun post(cle: String, corps: JSONObject): Pair<Int, String> {
        return try {
            val c = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 60000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + cle)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(corps.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val flux = if (code in 200..299) c.inputStream else c.errorStream
            val rep = flux?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            Pair(code, rep)
        } catch (e: Exception) {
            Pair(-1, "")
        }
    }

    fun texte(rep: String): String {
        return try {
            val m = JSONObject(rep).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            var t = if (m.isNull("content")) "" else m.getString("content")
            t = Regex("(?s)<think>.*?</think>").replace(t, "")
            t.replace("*", "").replace("#", "").trim()
        } catch (e: Exception) {
            ""
        }
    }
}

object Vision {
    // Modeles essayes dans l'ordre. Pour en forcer un : prefs "astra", cle "modele_vision".
    private val MODELES = listOf("qwen/qwen3.8-27b", "qwen/qwen3.6-27b")

    private fun derniereImage(ctx: Context, depuisSec: Long): Uri? {
        return try {
            val col = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val c = ctx.contentResolver.query(
                col,
                arrayOf(MediaStore.Images.Media._ID),
                MediaStore.Images.Media.DATE_ADDED + " >= ?",
                arrayOf(depuisSec.toString()),
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )
            var r: Uri? = null
            c?.use { if (it.moveToFirst()) r = ContentUris.withAppendedId(col, it.getLong(0)) }
            r
        } catch (e: Exception) {
            null
        }
    }

    private fun encoder(ctx: Context, uri: Uri): String? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / s > 1600) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
                ?: return null
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, 80, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    fun scanner(ctx: Context, action: String, langue: String, source: String, camera: String): String {
        val prefs = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE)
        val cle = (prefs.getString("cle", "") ?: "").trim().ifEmpty { BuildConfig.GROQ_KEY }
        if (cle.isBlank()) return "Ma clé Groq est absente."

        var depuis = System.currentTimeMillis() / 1000 - 1
        when (source) {
            "galerie" -> depuis = 0
            "ecran" -> {
                val r = AstraAccess.instance?.capture() ?: return "L'accessibilité d'Astra n'est pas activée."
                Journal.ajouter("Vision : " + r)
            }
            else -> {
                val r = AppareilPhoto.prendre(ctx, false, camera, 0)
                val b = r.lowercase()
                if (b.contains("pas pu") || b.contains("impossible") || b.contains("erreur")) return r
            }
        }

        var uri: Uri? = derniereImage(ctx, depuis)
        var essais = 0
        while (uri == null && essais < 20) {
            Thread.sleep(600)
            uri = derniereImage(ctx, depuis)
            essais++
        }
        val u = uri ?: return "Je n'ai pas trouvé l'image."
        val b64 = encoder(ctx, u) ?: return "Je n'ai pas pu lire l'image."

        val consigne = when (action) {
            "traduire" -> "Lis tout le texte visible sur cette image, puis traduis-le en " + langue +
                ". Réponds uniquement avec la traduction, sans markdown ni emoji."
            "decrire" -> "Décris en français ce que montre cette image, en trois phrases courtes maximum, sans markdown ni emoji."
            else -> "Recopie fidèlement le texte visible sur cette image. S'il n'y a pas de texte, décris l'image en deux phrases courtes. Réponds en français, sans markdown ni emoji."
        }
        val contenu = JSONArray()
            .put(JSONObject().put("type", "text").put("text", consigne))
            .put(JSONObject().put("type", "image_url")
                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + b64)))
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", contenu))

        val modeles = ArrayList<String>()
        val force = prefs.getString("modele_vision", "") ?: ""
        if (force.isNotBlank()) modeles.add(force)
        modeles.addAll(MODELES)

        var dernier = -1
        for (m in modeles) {
            val corps = JSONObject().put("model", m).put("messages", msgs)
                .put("temperature", 0.2).put("max_tokens", 700)
            val (code, rep) = VisionHttp.post(cle, corps)
            if (code == 200) {
                val t = VisionHttp.texte(rep)
                if (t.isNotBlank()) return t
            }
            dernier = code
            Journal.ajouter("Vision : " + m + " code " + code + " " + rep.take(120))
        }
        return "Je n'ai pas pu analyser l'image (erreur " + dernier + ")."
    }
}

object Interprete {
    @Volatile var langue: String? = null
    @Volatile var parleCible = false

    fun locale(): Locale {
        val l = (langue ?: "").lowercase(Locale.FRENCH)
        return when {
            l.startsWith("angl") -> Locale.ENGLISH
            l.startsWith("espag") -> Locale("es")
            l.startsWith("arabe") -> Locale("ar")
            l.startsWith("allem") -> Locale.GERMAN
            l.startsWith("ital") -> Locale.ITALIAN
            l.startsWith("portu") -> Locale("pt")
            l.startsWith("chin") -> Locale.CHINESE
            l.startsWith("japon") -> Locale.JAPANESE
            l.startsWith("cor") -> Locale.KOREAN
            l.startsWith("russe") -> Locale("ru")
            l.startsWith("turc") -> Locale("tr")
            l.startsWith("néerl") || l.startsWith("neerl") -> Locale("nl")
            else -> Locale.ENGLISH
        }
    }

    fun regler(l: String, arreter: Boolean): String {
        parleCible = false
        if (arreter) {
            langue = null
            return "Traduction arrêtée."
        }
        langue = if (l.isBlank()) "anglais" else l
        return "Mode traduction en " + langue + " activé. Dis arrête la traduction pour finir."
    }

    // Appelé au début de Agent.executer : renvoie la traduction, ou null si le mode est inactif.
    fun traiter(cle: String, texte: String): String? {
        val l = langue ?: return null
        val t = texte.trim().replace(Regex("^(astra|astre)[ ,.!]*", RegexOption.IGNORE_CASE), "")
        if (t.isBlank()) return null
        val bas = t.lowercase(Locale.FRENCH)
        if (bas.contains("arrête la traduction") || bas.contains("arrete la traduction") ||
            bas.contains("fin de la traduction") || bas.contains("arrête l'interprète")) {
            langue = null
            parleCible = false
            return "Traduction arrêtée."
        }
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "Tu es un interprète entre le français et " + l + ". " +
                "Si le texte est en français, traduis-le en " + l + " et commence ta réponse par CIBLE: . " +
                "Sinon, traduis-le en français et commence ta réponse par FR: . " +
                "Après ce préfixe, écris uniquement la traduction, sans commentaire, sans markdown ni emoji."))
            .put(JSONObject().put("role", "user").put("content", t))
        val corps = JSONObject().put("model", "openai/gpt-oss-20b").put("messages", msgs)
            .put("temperature", 0.2).put("reasoning_effort", "low")
        val (code, rep) = VisionHttp.post(cle, corps)
        parleCible = false
        if (code != 200) return "Je n'ai pas pu traduire."
        var r = VisionHttp.texte(rep)
        if (r.isBlank()) return "Je n'ai pas pu traduire."
        if (r.startsWith("CIBLE:", ignoreCase = true)) {
            parleCible = true
            r = r.substring(6).trim()
        } else if (r.startsWith("FR:", ignoreCase = true)) {
            r = r.substring(3).trim()
        }
        return if (r.isBlank()) "Je n'ai pas pu traduire." else r
    }
}
