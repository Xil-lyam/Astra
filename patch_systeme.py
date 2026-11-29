#!/usr/bin/env python3
# patch_systeme.py - Astra : luminosite, volume, Wi-Fi/Bluetooth, scanner camera, traduction en direct
# Usage (depuis la racine du projet) : python patch_systeme.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."
MARQUE = "// ASTRA-SYSTEME"

SYSTEME_KT = MARQUE + '''
package __PKG__

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings

object Systeme {

    private fun nouvelle(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    fun luminosite(ctx: Context, action: String, pourcent: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            try {
                nouvelle(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + ctx.packageName)))
            } catch (e: Exception) { }
            return "Autorise Astra à modifier les réglages, puis redemande."
        }
        val cr = ctx.contentResolver
        try {
            if (action == "auto") {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                return "Luminosité automatique activée."
            }
            val actuel = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255
            val n = when (action) {
                "plus" -> actuel + 20
                "moins" -> actuel - 20
                else -> pourcent
            }.coerceIn(1, 100)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, n * 255 / 100)
            return "Luminosité à " + n + " pour cent."
        } catch (e: Exception) {
            return "Je n'ai pas pu changer la luminosité."
        }
    }

    fun volume(ctx: Context, action: String, flux: String, pourcent: Int): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (flux.lowercase()) {
            "sonnerie" -> AudioManager.STREAM_RING
            "alarme" -> AudioManager.STREAM_ALARM
            "appel" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val nomFlux = when (stream) {
            AudioManager.STREAM_RING -> "de la sonnerie"
            AudioManager.STREAM_ALARM -> "des alarmes"
            AudioManager.STREAM_VOICE_CALL -> "des appels"
            else -> "du son"
        }
        try {
            val mx = am.getStreamMaxVolume(stream)
            val cur = am.getStreamVolume(stream)
            val pas = maxOf(1, mx / 5)
            when (action) {
                "monter" -> am.setStreamVolume(stream, minOf(mx, cur + pas), 0)
                "baisser" -> am.setStreamVolume(stream, maxOf(0, cur - pas), 0)
                "couper" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                "remettre" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
                else -> am.setStreamVolume(stream, (mx * pourcent.coerceIn(0, 100) / 100).coerceIn(0, mx), 0)
            }
            if (action == "couper") return "Volume " + nomFlux + " coupé."
            if (action == "remettre") return "Volume " + nomFlux + " remis."
            val n = am.getStreamVolume(stream) * 100 / maxOf(1, mx)
            return "Volume " + nomFlux + " à " + n + " pour cent."
        } catch (e: Exception) {
            return "Android refuse ce réglage de volume."
        }
    }

    // Android 10 et plus interdit aux applis d'activer le Wi-Fi ou le Bluetooth seules :
    // on ouvre le bon panneau.
    @Suppress("DEPRECATION")
    fun reseau(ctx: Context, quoi: String, allumer: Boolean): String {
        val wifi = quoi.lowercase().contains("wi") || quoi.lowercase().contains("fi")
        var etat: Boolean? = null
        if (wifi) {
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                etat = wm.isWifiEnabled
                if (Build.VERSION.SDK_INT < 29 && etat != allumer) {
                    wm.isWifiEnabled = allumer
                    return if (allumer) "Wi-Fi activé." else "Wi-Fi coupé."
                }
            } catch (e: Exception) { }
        }
        val nom = if (wifi) "Wi-Fi" else "Bluetooth"
        if (etat != null && etat == allumer) {
            return "Le " + nom + " est déjà " + (if (allumer) "activé." else "coupé.")
        }
        val i = if (wifi) {
            if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
        } else Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        return try {
            nouvelle(ctx, i)
            "J'ouvre les réglages " + nom + ", touche l'interrupteur."
        } catch (e: Exception) {
            "Je n'ai pas pu ouvrir les réglages " + nom + "."
        }
    }
}
'''

VISION_KT = MARQUE + '''
package __PKG__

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
        val cle = prefs.getString("cle", "") ?: ""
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
    var langue: String? = null

    fun regler(l: String, arreter: Boolean): String {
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
            bas.contains("stop traduction") || bas.contains("fin de la traduction") ||
            bas.contains("arrête l'interprète")) {
            langue = null
            return "Traduction arrêtée."
        }
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "Tu es un interprète. Si le texte est en français, traduis-le en " + l +
                ". Sinon, traduis-le en français. Réponds uniquement avec la traduction, sans commentaire, sans markdown ni emoji."))
            .put(JSONObject().put("role", "user").put("content", t))
        val corps = JSONObject().put("model", "openai/gpt-oss-20b").put("messages", msgs)
            .put("temperature", 0.2).put("reasoning_effort", "low")
        val (code, rep) = VisionHttp.post(cle, corps)
        if (code != 200) return "Je n'ai pas pu traduire."
        val r = VisionHttp.texte(rep)
        return if (r.isBlank()) "Je n'ai pas pu traduire." else r
    }
}
'''

OUTILS = '''
        .put(outil("luminosite", "Règle la luminosité de l'écran : regler (avec pourcent), plus, moins, ou auto pour la luminosité automatique.",
            JSONObject().put("action", p("string", "regler, plus, moins ou auto")).put("pourcent", p("integer", "De 1 à 100, seulement pour regler")),
            listOf("action")))
        .put(outil("volume_reglage", "Monte, baisse, coupe ou remet le volume, ou le règle à un niveau. Musique par défaut, ou sonnerie, alarme, appel.",
            JSONObject().put("action", p("string", "monter, baisser, couper, remettre ou niveau")).put("flux", p("string", "musique, sonnerie, alarme ou appel, musique si non précisé")).put("pourcent", p("integer", "De 0 à 100, seulement pour niveau")),
            listOf("action")))
        .put(outil("wifi_bluetooth", "Active ou coupe le Wi-Fi ou le Bluetooth (ouvre le panneau de réglages).",
            JSONObject().put("quoi", p("string", "wifi ou bluetooth")).put("allumer", p("boolean", "true pour activer, false pour couper")),
            listOf("quoi", "allumer")))
        .put(outil("scanner_camera", "Prend une photo avec la caméra (ou utilise l'écran ou la dernière photo de la galerie) puis lit le texte, le traduit ou décrit ce qu'on voit, et le dit à voix haute.",
            JSONObject().put("action", p("string", "lire, traduire ou decrire")).put("langue", p("string", "Langue de traduction, seulement pour traduire")).put("source", p("string", "camera par défaut, ecran pour ce qui est affiché, galerie pour la dernière photo")).put("camera", p("string", "arriere par défaut, avant pour de face")),
            listOf("action")))
        .put(outil("traduction_live", "Active ou arrête le mode interprète : chaque phrase suivante est traduite à voix haute entre le français et la langue donnée.",
            JSONObject().put("langue", p("string", "Langue cible : anglais, espagnol, arabe...")).put("arreter", p("boolean", "true pour arrêter la traduction")),
            emptyList()))
'''

CASES = '''            "luminosite" -> return Systeme.luminosite(ctx, a.optString("action", "regler"), a.optInt("pourcent", 50))
            "volume_reglage" -> return Systeme.volume(ctx, a.optString("action", "niveau"), a.optString("flux", "musique"), a.optInt("pourcent", 50))
            "wifi_bluetooth" -> return Systeme.reseau(ctx, a.optString("quoi", "wifi"), a.optBoolean("allumer", true))
            "scanner_camera" -> return Vision.scanner(ctx, a.optString("action", "lire"), a.optString("langue", "français"), a.optString("source", "camera"), a.optString("camera", "arriere"))
            "traduction_live" -> return Interprete.regler(a.optString("langue", "anglais"), a.optBoolean("arreter", false))
'''

CONSIGNE = ('        "Pour régler la luminosité de l\'écran, appelle luminosite. Pour monter, baisser, couper ou remettre le volume (musique, sonnerie, alarme), appelle volume_reglage. '
            'Pour activer ou couper le Wi-Fi ou le Bluetooth, appelle wifi_bluetooth. Pour lire un texte, traduire un texte ou décrire ce que voit la caméra, appelle scanner_camera. '
            'Pour traduire en direct une conversation, appelle traduction_live avec la langue (arreter vaut true pour finir). " +\n')

PERMS = ["WRITE_SETTINGS", "ACCESS_WIFI_STATE", "CAMERA", "READ_MEDIA_IMAGES", "READ_EXTERNAL_STORAGE"]


def lire(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def ecrire(p, t):
    with open(p, "w", encoding="utf-8") as f:
        f.write(t)


def trouver(nom):
    for d, dirs, files in os.walk(RACINE):
        dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
        if nom in files:
            return os.path.join(d, nom)
    return None


agent = trouver("Agent.kt")
if not agent:
    sys.exit("ERREUR : Agent.kt introuvable. Lance le script depuis la racine du projet.")
dossier = os.path.dirname(agent)
src = lire(agent)
pkg = re.search(r"^package\s+([\w.]+)", src, re.M).group(1)

# collision de noms avec du code existant
for d, dirs, files in os.walk(RACINE):
    dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
    for f in files:
        if f.endswith(".kt") and f not in ("SystemeAstra.kt", "VisionAstra.kt"):
            t = lire(os.path.join(d, f))
            for nom in ("Systeme", "Vision", "Interprete", "VisionHttp"):
                if re.search(r"\bobject\s+" + nom + r"\b", t):
                    sys.exit("ERREUR : 'object %s' existe deja dans %s. Previens-moi." % (nom, f))

ecrire(os.path.join(dossier, "SystemeAstra.kt"), SYSTEME_KT.replace("__PKG__", pkg))
ecrire(os.path.join(dossier, "VisionAstra.kt"), VISION_KT.replace("__PKG__", pkg))
print("Crees : SystemeAstra.kt, VisionAstra.kt")

# Manifest
manifest = trouver("AndroidManifest.xml")
if manifest:
    m = lire(manifest)
    ajout = ""
    for p in PERMS:
        if "android.permission." + p + '"' not in m:
            ajout += '    <uses-permission android:name="android.permission.%s" />\n' % p
    if ajout:
        shutil.copy(manifest, manifest + ".bak_systeme")
        m2 = re.sub(r"(<manifest[^>]*>)", lambda x: x.group(1) + "\n" + ajout, m, count=1)
        ecrire(manifest, m2)
        print("Manifest : permissions ajoutees :\n" + ajout)
    else:
        print("Manifest : rien a ajouter.")

# Agent.kt
if '"scanner_camera"' in src:
    print("Agent.kt : deja patche.")
    sys.exit(0)

shutil.copy(agent, agent + ".bak_systeme")
erreurs = []


def rempl(s, ancre, nouveau, nom):
    if s.count(ancre) != 1:
        erreurs.append(nom)
        return s
    return s.replace(ancre, nouveau, 1)


src = rempl(src, "\n\n    private fun ressembleEchec(",
            OUTILS + "\n    private fun ressembleEchec(", "liste des outils")
src = rempl(src, "        when (nom) {\n            \"retenir\" ->",
            "        when (nom) {\n" + CASES + "            \"retenir\" ->", "faire()")
src = rempl(src, '        "Applis installées : "',
            CONSIGNE + '        "Applis installées : "', "consigne systeme")
src = rempl(src, "    fun executer(ctx: Context, cle: String, texte: String): String {\n        LireMessages.lu = false\n",
            "    fun executer(ctx: Context, cle: String, texte: String): String {\n        LireMessages.lu = false\n        Interprete.traiter(cle, texte)?.let { return it }\n",
            "executer()")

ecrire(agent, src)
if erreurs:
    print("ATTENTION : ancres introuvables :", ", ".join(erreurs))
    print("Agent.kt a ete modifie partiellement : restaure Agent.kt.bak_systeme et envoie-moi Agent.kt.")
else:
    print("Agent.kt : 5 outils ajoutes (luminosite, volume_reglage, wifi_bluetooth, scanner_camera, traduction_live).")
print("\nTermine. Pousse sur GitHub pour compiler.")
print("En cas d'erreur, envoie les lignes qui commencent par 'e:'.")
