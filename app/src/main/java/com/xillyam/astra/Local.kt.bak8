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

    // Reglages de confiance (a calibrer avec les lignes « [vosk] » du journal).
    const val DEBUG = true
    const val SEUIL_ECART = 5.0   // ecart minimal entre la 1re et la 2e hypothese
    const val SEUIL_MOT = 0.6     // confiance minimale d'un mot (si Vosk la donne)

    class Analyse(val textes: List<String>, val ecart: Double, val minMot: Double, val score: Double) {
        // Vrai si Vosk hesite : deux hypotheses proches, ou un mot peu sur.
        val douteux: Boolean get() = ecart < SEUIL_ECART || minMot < SEUIL_MOT
    }

    // Comme texte(), mais avec jusqu'a 3 alternatives, la confiance par mot et un indicateur de doute.
    // textes[0] est l'hypothese principale (la meme que texte()). Null si Vosk n'est pas pret.
    fun analyser(pcm: ByteArray): Analyse? {
        val m = modele ?: return null
        val r = Recognizer(m, 16000.0f)
        try {
            r.setMaxAlternatives(3)
            r.setWords(true)
            val segs = ArrayList<List<String>>()
            var ecart = Double.MAX_VALUE
            var minMot = 1.0
            var score = 0.0
            var nSeg = 0
            fun lireSegment(json: String) {
                val o = JSONObject(json)
                val alts = o.optJSONArray("alternatives")
                val liste = ArrayList<String>()
                if (alts != null && alts.length() > 0) {
                    for (k in 0 until alts.length()) {
                        val a = alts.getJSONObject(k)
                        liste.add(a.optString("text").trim())
                    }
                    val c0 = alts.getJSONObject(0).optDouble("confidence", 0.0)
                    score += c0
                    nSeg++
                    if (alts.length() > 1) {
                        ecart = minOf(ecart, c0 - alts.getJSONObject(1).optDouble("confidence", 0.0))
                    }
                    val mots = alts.getJSONObject(0).optJSONArray("result")
                    if (mots != null) for (j in 0 until mots.length()) {
                        minMot = minOf(minMot, mots.getJSONObject(j).optDouble("conf", 1.0))
                    }
                } else {
                    liste.add(o.optString("text").trim())
                    val mots = o.optJSONArray("result")
                    if (mots != null) for (j in 0 until mots.length()) {
                        minMot = minOf(minMot, mots.getJSONObject(j).optDouble("conf", 1.0))
                    }
                }
                if (liste.any { it.isNotEmpty() }) segs.add(liste)
            }
            var i = 0
            while (i < pcm.size) {
                val n = minOf(4000, pcm.size - i)
                if (r.acceptWaveForm(pcm.copyOfRange(i, i + n), n)) lireSegment(r.result)
                i += n
            }
            lireSegment(r.finalResult)
            if (segs.isEmpty()) return Analyse(listOf(""), Double.MAX_VALUE, minMot, 0.0)
            // Candidat k = alternative k de chaque segment (a defaut, la principale).
            val nb = segs.maxOf { it.size }
            val textes = ArrayList<String>()
            for (k in 0 until nb) {
                val t = segs.joinToString(" ") { s -> (if (k < s.size) s[k] else s[0]) }.trim()
                if (t.isNotEmpty() && !textes.contains(t)) textes.add(t)
            }
            if (textes.isEmpty()) textes.add("")
            Agent.alt = textes.drop(1); Agent.altT = System.currentTimeMillis()
            return Analyse(textes, ecart, minMot, if (nSeg > 0) score / nSeg else 0.0)
        } finally {
            r.close()
        }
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
