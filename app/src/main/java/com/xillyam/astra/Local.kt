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
        appCtx = ctx.applicationContext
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

    @Volatile private var appCtx: Context? = null
    private var gram: String? = null
    private var gramT = 0L

    // Mots des ordres d'Astra (completes par ton corpus et tes contacts).
    private const val MOTS_FIXES = "ouvre ouvrir ferme fermer appelle appeler envoie envoyer écris écrire message messages " +
        "whatsapp messenger sms photo photos vidéo musique lampe torche allume allumer éteins éteindre volume luminosité " +
        "minuteur alarme heure date batterie wifi bluetooth capture écran prends prendre mets mettre joue jouer pause " +
        "suivant précédent arrête stop astra claude chatgpt banc essai essais lance lancer prépare garde copie " +
        "quelle quel est il la le les un une de du des au et sur dans pour avec ma mon mes ton ta tes " +
        "secondes minutes minute seconde heures demain aujourd hui plus moins fort bas haut " +
        "zéro un deux trois quatre cinq six sept huit neuf dix vingt trente quarante cinquante soixante cent mille"

    private fun grammaire(): String? {
        val now = System.currentTimeMillis()
        gram?.let { if (now - gramT < 600000L) return it }
        val ctx = appCtx ?: return null
        val mots = LinkedHashSet<String>()
        for (w in MOTS_FIXES.split(" ")) if (w.isNotEmpty()) mots.add(w)
        try {
            val f = File(File(ctx.filesDir, "entrainement"), "corpus.tsv")
            if (f.exists()) {
                val cpt = HashMap<String, Int>()
                f.forEachLine { l ->
                    val p = l.split("\t", limit = 5)
                    if (p.size == 5) for (w in p[4].lowercase().split(Regex("[^\\p{L}]+"))) {
                        if (w.length >= 2) cpt[w] = (cpt[w] ?: 0) + 1
                    }
                }
                cpt.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.take(400).forEach { mots.add(it.key) }
            }
        } catch (e: Exception) { }
        try {
            for (n in Noms.liste(ctx)) for (w in n.toString().lowercase().split(Regex("[^\\p{L}]+"))) {
                if (w.length >= 2) mots.add(w)
            }
        } catch (e: Exception) { }
        val arr = org.json.JSONArray()
        for (w in mots.take(700)) arr.put(w)
        arr.put("[unk]")
        gram = arr.toString()
        gramT = now
        return gram
    }

    private fun nrm(t: String): String =
        java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("[^a-z]"), "")

    private fun lev(a: String, b: String): Int {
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

    // 2e ecoute limitee aux mots connus. Gardee seulement si elle ressemble a la 1re (sinon : pas d'ordre invente).
    private fun grammaireTexte(m: Model, pcm: ByteArray, principal: String): String? {
        try {
            val gr = grammaire() ?: return null
            val r = Recognizer(m, 16000.0f, gr)
            val sb = StringBuilder()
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
            val t = sb.toString().trim()
            if (t.isEmpty() || t.contains("[unk]")) return null
            val a = nrm(principal)
            val b = nrm(t)
            if (a.isEmpty() || b.isEmpty()) return null
            val l = maxOf(a.length, b.length)
            return if (lev(a, b) > l * 0.55) null else t
        } catch (e: Throwable) {
            return null
        }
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
            if (ecart < SEUIL_ECART || minMot < SEUIL_MOT) {
                val g = grammaireTexte(m, pcm, textes[0])
                if (g != null && !textes.contains(g)) textes.add(0, g)
            }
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
// patch_voix_local applique
