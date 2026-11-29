package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

// Reconnaissance vocale locale (Vosk) : gratuite, hors-ligne, ne consomme aucun quota Groq.
object Local {
    private const val URL_MODELE = "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip"
    private const val NOM = "vosk-model-small-fr-0.22"

    @Volatile private var modele: Model? = null
    @Volatile private var enCours = false

    fun pret(): Boolean = modele != null

    fun charger(ctx: Context) {
        if (modele != null || enCours) return
        enCours = true
        Thread {
            try {
                val racine = File(ctx.filesDir, "vosk")
                val dossier = File(racine, NOM)
                if (!File(dossier, "am/final.mdl").exists()) {
                    Journal.ajouter("Téléchargement du modèle local (une fois, environ 40 Mo)...")
                    telecharger(racine)
                }
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                modele = Model(dossier.absolutePath)
                Journal.ajouter("Écoute locale prête")
            } catch (e: Throwable) {
                Journal.ajouter("Écoute locale indisponible : " + e.message)
            } finally {
                enCours = false
            }
        }.start()
    }

    private fun telecharger(racine: File) {
        racine.mkdirs()
        val tmp = File(racine, "modele.zip.tmp")
        val c = URL(URL_MODELE).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 60000
        if (c.responseCode != 200) throw Exception("téléchargement erreur " + c.responseCode)
        c.inputStream.use { entree -> FileOutputStream(tmp).use { sortie -> entree.copyTo(sortie) } }
        val canon = racine.canonicalPath + File.separator
        ZipInputStream(tmp.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val cible = File(racine, e.name)
                if (!cible.canonicalPath.startsWith(canon)) continue
                if (e.isDirectory) {
                    cible.mkdirs()
                } else {
                    cible.parentFile?.mkdirs()
                    FileOutputStream(cible).use { zip.copyTo(it) }
                }
            }
        }
        tmp.delete()
    }

    // Texte reconnu dans de l'audio PCM 16 kHz 16 bits mono, ou null si Vosk n'est pas pret.
    fun texte(pcm: ByteArray): String? {
        val m = modele ?: return null
        val sb = StringBuilder()
        val r = Recognizer(m, 16000.0f)
        try {
            var i = 0
            while (i < pcm.size) {
                val n = minOf(4000, pcm.size - i)
                if (r.acceptWaveForm(pcm.copyOfRange(i, i + n), n)) {
                    sb.append(JSONObject(r.result).optString("text")).append(' ')
                }
                i += n
            }
            sb.append(JSONObject(r.finalResult).optString("text"))
        } finally {
            r.close()
        }
        return sb.toString().trim()
    }
}
