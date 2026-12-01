package com.xillyam.astra

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.sqrt

class AstraService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val RATE = 16000
        @Volatile var voix: ((String) -> Unit)? = null
        @Volatile var ordreAgent = ""
        @Volatile var coupeur: (() -> Unit)? = null
        fun couper() { coupeur?.invoke() }
        const val SYSTEME = "Tu t'appelles Astra, assistant vocal en français sur un téléphone Android. " +
            "Réponds en 1 ou 2 phrases courtes, sans markdown ni emoji."
        val APPEL = Regex("\\b(astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*")
        val ARRET = Regex("stop|[ée]teins?[- ]?toi|[ée]teint[- ]?toi|[ée]treinte?[- ]?toi|[ée]tends[- ]?toi")
    }

    @Volatile private var actif = false
    @Volatile private var parle = false
    @Volatile private var debutParle = 0L
    @Volatile private var finParle = 0L
    @Volatile private var dernier = 0L
    @Volatile private var pause = false
    private val dites = ArrayList<Pair<Long, String>>()

    // Vrai si le texte entendu est surtout la voix d'Astra elle-meme (echo du haut-parleur).
    private fun echoDeMoi(texte: String): Boolean {
        val m = Texte.base(texte).split(" ").filter { it.length >= 2 }
        val mini = if (Messagerie.etape != 0) 4 else 3
        if (m.size < mini) return false
        val maintenant = System.currentTimeMillis()
        synchronized(dites) {
            for ((t, p) in dites) {
                if (maintenant - t > 25000L) continue
                val a = Texte.base(p).split(" ").toSet()
                if (m.count { it in a } * 100 >= m.size * 75) return true
            }
        }
        return false
    }
    // Vrai si ce court texte est dit par Astra elle-meme (mot d'arret entendu dans sa propre voix).
    private fun motDansMaVoix(texte: String): Boolean {
        val m = Texte.base(texte).split(" ").filter { it.length >= 2 }
        if (m.isEmpty()) return false
        val maintenant = System.currentTimeMillis()
        synchronized(dites) {
            for ((t, p) in dites) {
                if (maintenant - t > 25000L) continue
                val a = Texte.base(p).split(" ").toSet()
                if (m.all { it in a }) return true
            }
        }
        return false
    }
    private var tts: TextToSpeech? = null
    private var ttsPret = false
    private var wake: PowerManager.WakeLock? = null
    private val historique = JSONArray()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("astra", "Astra", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, "astra")
            .setContentTitle("Astra écoute")
            .setContentText("Dis « Astra » pour me parler")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notif)
        }
        if (!actif) {
            actif = true
            Journal.actif = true
            Journal.ajouter("Démarrage...")
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "astra:ecoute")
            wake?.acquire()
            Local.charger(applicationContext)
            tts = TextToSpeech(this, this)
            Thread { boucle() }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Etat.parle = false
        Etat.reflechit = false
        voix = null
        coupeur = null
        actif = false
        Journal.actif = false
        tts?.shutdown()
        if (wake?.isHeld == true) wake?.release()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Journal.ajouter("Voix indisponible")
            return
        }
        tts?.setLanguage(Locale.FRENCH)
        tts?.setSpeechRate(1.25f)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { Etat.parle = true }
            override fun onDone(utteranceId: String?) { finirParole() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { finirParole() }
        })
        ttsPret = true
        coupeur = {
            if (parle) {
                tts?.stop()
                finirParole()
                dernier = System.currentTimeMillis()
                Journal.ajouter("(parole interrompue)")
            }
        }
        voix = { t ->
            dernier = System.currentTimeMillis()
            Journal.ajouter("Astra : " + t)
            parler(t)
        }
        parler("Astra prête")
    }

    private fun finirParole() {
        Etat.parle = false
        finParle = System.currentTimeMillis()
        parle = false
    }

    private fun parler(t: String) {
        if (!ttsPret || t.isBlank()) return
        debutParle = System.currentTimeMillis()
        parle = true
        synchronized(dites) { dites.add(Pair(debutParle, t)); while (dites.size > 4) dites.removeAt(0) }
        tts?.setLanguage(if (Interprete.parleCible) Interprete.locale() else Locale.FRENCH)
        Interprete.parleCible = false
        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "astra")
    }

    private fun versOctets(b: ShortArray, n: Int): ByteArray {
        val o = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = b[i].toInt()
            o[i * 2] = (v and 0xFF).toByte()
            o[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return o
    }

    private fun boucle() {
        val tailleMin = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(tailleMin, 16000) * 2
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Journal.ajouter("Micro indisponible")
            rec.release()
            stopSelf()
            return
        }
        rec.startRecording()
        Journal.ajouter("À l'écoute")
        val buf = ShortArray(1600)
        val pcm = ByteArrayOutputStream()
        var precedent: ByteArray? = null
        var bruit = 300.0
        var enParole = false
        var silence = 0
        var duree = 0
        val coupe = ByteArrayOutputStream()
        var coupeSilence = 0
        var dernierCoupe = 0L
        var prec2: ByteArray? = null
        var echo = 0.0
        var debutVu = 0L
        try {
            while (actif) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                val maintenant = System.currentTimeMillis()
                if (parle && maintenant - debutParle > 30000) parle = false
                if (parle) {
                    // interruption : on ecoute un ordre court pendant qu'Astra parle
                    var s2 = 0.0
                    for (i in 0 until n) s2 += buf[i].toDouble() * buf[i].toDouble()
                    val r2 = sqrt(s2 / n)
                    val o2 = versOctets(buf, n)
                    // Seuil adaptatif : on mesure d'abord le volume de la voix d'Astra (1,5 s), puis on
                    // detecte une voix nettement plus forte (la tienne, pres du micro).
                    if (debutParle != debutVu) { debutVu = debutParle; echo = 0.0 }
                    val chaud = maintenant - debutParle < 1500
                    val seuilCoupe = if (chaud) 1.0e9 else maxOf(1800.0, echo * 2.2)
                    if (chaud) {
                        echo = if (echo == 0.0) r2 else echo * 0.75 + r2 * 0.25
                    } else if (r2 <= seuilCoupe) {
                        echo = echo * 0.98 + r2 * 0.02
                    }
                    if (r2 > seuilCoupe) {
                        if (coupe.size() == 0) prec2?.let { coupe.write(it) }
                        coupe.write(o2)
                        coupeSilence = 0
                    } else if (coupe.size() > 0) {
                        coupe.write(o2)
                        coupeSilence++
                    }
                    prec2 = o2
                    if (coupe.size() > 0 && (coupeSilence >= 3 || coupe.size() > 100000)) {
                        val d = coupe.toByteArray()
                        coupe.reset()
                        coupeSilence = 0
                        if (d.size > 12000 && maintenant - dernierCoupe > 1500) {
                            dernierCoupe = maintenant
                            try {
                                val t = (Local.texte(d) ?: transcrire(d)).lowercase(Locale.FRENCH)
                                val nbMots = t.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                                if (Regex("arr[eê]te|tais-toi|tais toi|silence|chut|stop|ça suffit|ca suffit").containsMatchIn(t) && (APPEL.containsMatchIn(t) || nbMots <= 5) && !motDansMaVoix(t)) {
                                    tts?.stop()
                                    finirParole()
                                    dernier = System.currentTimeMillis()
                                    Journal.ajouter("Toi : " + t.trim())
                                    Journal.ajouter("(parole interrompue)")
                                }
                            } catch (e: Exception) {
                                Journal.ajouter("Erreur : " + e.message)
                            }
                        }
                    }
                } else if (coupe.size() > 0) {
                    coupe.reset()
                    coupeSilence = 0
                }
                if (parle || maintenant - finParle < 2200) {
                    pcm.reset()
                    enParole = false
                    silence = 0
                    duree = 0
                    precedent = null
                    continue
                }
                var somme = 0.0
                for (i in 0 until n) somme += buf[i].toDouble() * buf[i].toDouble()
                val rms = sqrt(somme / n)
                val ecouteMurmure = !(parle || Etat.parle || System.currentTimeMillis() - finParle < 2500L) // ECOUTE_MURMURE
                val seuil = maxOf(if (ecouteMurmure) 250.0 else 700.0, bruit * 3)
                if (ecouteMurmure && rms > seuil * 0.7 && rms < 2500.0) {
                    val g = minOf(8.0, 2500.0 / rms)
                    for (i in 0 until n) buf[i] = (buf[i] * g).toInt().coerceIn(-32768, 32767).toShort()
                }
                val octets = versOctets(buf, n)
                if (rms > seuil) {
                    if (!enParole) {
                        enParole = true
                        precedent?.let { pcm.write(it) }
                    }
                    silence = 0
                } else if (enParole) {
                    silence++
                } else {
                    bruit = bruit * 0.95 + rms * 0.05
                }
                if (enParole) {
                    pcm.write(octets)
                    duree++
                    if (silence >= 6 || duree >= 150) {
                        val donnees = pcm.toByteArray()
                        pcm.reset()
                        enParole = false
                        silence = 0
                        duree = 0
                        if (donnees.size > 16000) {
                            try {
                                if (veilleLocale(donnees)) {
                                    // ignore localement, rien envoye a Groq
                                } else {
                                    traiter(donnees)
                                }
                            } catch (e: Exception) {
                                Log.e("Astra", "erreur", e)
                                Journal.ajouter("Erreur : " + e.message)
                            }
                        }
                    }
                }
                precedent = octets
            }
        } finally {
            try { rec.stop() } catch (e: Exception) { }
            rec.release()
        }
    }

    // Vrai si la phrase est a ignorer : on n'est pas en conversation et « Astra » n'a pas ete dit.
    // Verification faite sur le telephone avec Vosk, sans appeler Groq.
    private fun veilleLocale(d: ByteArray): Boolean {
        val besoinAppel = pause || (Messagerie.etape == 0 && System.currentTimeMillis() - dernier >= 90000)
        if (!besoinAppel) return false
        val t = Local.texte(d) ?: return false
        val bas = t.lowercase(Locale.FRENCH)
        val appelLocal = Regex("\\b(h?astr|ostra|aster|estra|asra|ahstra)\\w*|\\bas[- ]tra|\\ba[- ]stra|\\bà[- ]?stra")
        if (APPEL.containsMatchIn(bas) || appelLocal.containsMatchIn(bas)) return false
        if (t.isNotBlank()) Journal.ajouter("(ignoré) " + t)
        return true
    }

    private fun cle(): String {
        val s = getSharedPreferences("astra", Context.MODE_PRIVATE).getString("cle", "")?.trim() ?: ""
        return if (s.isNotEmpty()) s else BuildConfig.GROQ_KEY
    }

    private fun traiter(pcm: ByteArray, forcerWhisper: Boolean = false) {
        val an = if (forcerWhisper) null else try { Local.analyser(pcm) } catch (e: Exception) { null }
        val loc = if (forcerWhisper) "" else (an?.textes?.firstOrNull { Banc.reconnu(it) } ?: Historique.choisir(this, an?.textes ?: emptyList()))
        if (Local.DEBUG && an != null && loc.isNotBlank()) {
            Journal.ajouter("[vosk] score=" + an.score.toInt() + " ecart=" + (if (an.ecart > 1.0e8) "-" else an.ecart.toInt().toString()) +
                " mot=" + (Math.round(an.minMot * 100) / 100.0) + (if (an.douteux) " DOUTE" else "") +
                (if (an.textes.size > 1) " | alt: " + an.textes.drop(1).joinToString(" / ") else ""))
        }
        if (loc.isNotBlank() && Messagerie.etape == 0) {
            val nl = Ordres.norm(loc)
            val courte = nl.split(" ").size <= 6
            val appeleL = APPEL.containsMatchIn(nl)
            if (courte && (appeleL || (!pause && System.currentTimeMillis() - dernier < 90000))) {
                if (Ordres.arret(nl)) {
                    Journal.ajouter("Toi : " + loc)
                    Journal.ajouter("Arrêt")
                    actif = false
                    stopSelf()
                    return
                }
                if (Ordres.pause(nl)) {
                    if (pause) return
                    pause = true
                    dernier = 0L
                    Journal.ajouter("Toi : " + loc)
                    val m = "D'accord, je me mets en pause. Dis Astra pour reprendre."
                    Journal.ajouter("Astra : " + m)
                    parler(m)
                    return
                }
            }
        }
        val localSeul = loc.isNotBlank() && Messagerie.etape == 0 && Interprete.langue == null &&
            (Banc.reconnu(loc) || Mode.eco(this) || (loc.trim().split(Regex("\\s+")).size <= 5 && an?.douteux != true))
        val brut = if (localSeul) loc else if (Mode.eco(this)) loc else try { transcrire(pcm) } catch (e: Exception) { "" }
        val secours = if (brut.isBlank() && !localSeul) (try { Local.texte(pcm) ?: "" } catch (e: Exception) { "" }) else ""
        if (secours.isNotBlank()) Journal.ajouter("(Whisper indisponible, écoute locale)")
        val texte = (if (secours.isNotBlank()) secours else brut).trim()
        if (texte.length < 2) return
        val bas = texte.lowercase(Locale.FRENCH)
        if (echoDeMoi(texte)) {
            Journal.ajouter("(écho ignoré) " + texte)
            return
        }
        if (bas.contains("sous-titr") || bas.contains("merci d'avoir") || bas.contains("amara.org") ||
            (bas.contains("abonn") && (bas.contains("chaîne") || bas.contains("chaine"))) ||
            bas.contains("pour ne manquer aucune")) return
        if (Messagerie.etape != 0 && !Ordres.arret(bas)) {
            if (System.currentTimeMillis() - Messagerie.t > 60000) {
                Messagerie.annuler()
            } else {
                val nbMots = bas.trim().split(Regex("\\s+")).size
                val veutAnnuler = Regex("annul|laisse tomber|laisse tombé|abandonn|oublie|tant pis").containsMatchIn(bas) ||
                    (nbMots <= 3 && Regex("\\b(n+o+n+|no|now|nan|nope|aux)\\b").containsMatchIn(bas)) ||
                    (nbMots <= 6 && Regex("\\brien\\b").containsMatchIn(bas))
                if (veutAnnuler) {
                    Messagerie.annuler()
                    Journal.ajouter("Toi : " + texte)
                    Journal.ajouter("Astra : D'accord, j'annule.")
                    dernier = System.currentTimeMillis()
                    parler("D'accord, j'annule.")
                    return
                }
                Journal.ajouter("Toi : " + texte)
                val m = Messagerie.suite(this, texte) { r ->
                    Journal.ajouter("Astra : " + r)
                    parler(r)
                }
                dernier = System.currentTimeMillis()
                Journal.ajouter("Astra : " + m)
                parler(m)
                return
            }
        }
        val veutPause = Ordres.pause(bas)
        if (pause) {
            if (!APPEL.containsMatchIn(bas)) {
                Journal.ajouter("(pause) " + texte)
                return
            }
            if (Ordres.arret(bas)) {
                pause = false
            } else if (veutPause) {
                return
            } else {
                pause = false
                dernier = System.currentTimeMillis()
                if (bas.trim().split(Regex("\\s+")).size <= 3) {
                    Journal.ajouter("Toi : " + texte)
                    Journal.ajouter("Astra : Je t'écoute.")
                    parler("Je t'écoute.")
                    return
                }
            }
        }
        if (veutPause && (APPEL.containsMatchIn(bas) || System.currentTimeMillis() - dernier < 90000)) {
            pause = true
            dernier = 0L
            Journal.ajouter("Toi : " + texte)
            val m = "D'accord, je me mets en pause. Dis Astra pour reprendre."
            Journal.ajouter("Astra : " + m)
            parler(m)
            return
        }
        val enConversation = System.currentTimeMillis() - dernier < 90000
        val appele = APPEL.containsMatchIn(bas)
        if (!appele && !enConversation) {
            Journal.ajouter("(ignoré) " + texte)
            return
        }
        Journal.ajouter("Toi : " + texte)
        Photos.parole = { t -> dernier = System.currentTimeMillis(); Thread { parler(t) }.start() }
        if (Regex("""(laisse|garde|épingle|epingle)[- a-z]{0,6}(ça|ca|cela|ceci)($|[ ,.!])""").containsMatchIn(bas)) {
            val m = if (Cartes.epingler()) "D'accord, je la laisse là." else "Il n'y a rien à garder."
            dernier = System.currentTimeMillis()
            Journal.ajouter("Astra : " + m)
            parler(m)
            return
        }
        if (Regex("""(ferme|enlève|enleve|efface|supprime)[- a-zéèê']{0,14}(carte|cartes|fenêtre|fenêtres|fenetre|fenetres)""").containsMatchIn(bas)) {
            Cartes.vider()
            Photos.vider()
            dernier = System.currentTimeMillis()
            Journal.ajouter("Astra : C'est fermé.")
            parler("C'est fermé.")
            return
        }
        if (Ordres.arret(bas)) {
            Journal.ajouter("Arrêt")
            actif = false
            stopSelf()
            return
        }
        Etat.reflechit = true
        ordreAgent = ""
        val reponse = try { Agent.executer(this, cle(), texte, localSeul) } finally { Etat.reflechit = false }
        if (reponse == Agent.PAS_LOCAL && Mode.eco(this)) {
            val m = "Je suis en mode économie, je ne peux pas faire ça sans internet. Dis mode plein puissance."
            Journal.ajouter("Toi : " + texte)
            Journal.ajouter("Astra : " + m)
            dernier = System.currentTimeMillis()
            parler(m)
            return
        }
        if (reponse == Agent.PAS_LOCAL) {
            traiter(pcm, true)
            return
        }
        val ordre = ordreAgent
        ordreAgent = ""
        if (ordre == "eteindre") {
            Journal.ajouter("Astra : " + reponse)
            Journal.ajouter("Arrêt")
            actif = false
            stopSelf()
            return
        }
        if (ordre == "pause") {
            pause = true
            dernier = 0L
            val mp = "D'accord, je me mets en pause. Dis Astra pour reprendre."
            Journal.ajouter("Astra : " + mp)
            parler(mp)
            return
        }
        dernier = System.currentTimeMillis()
        Journal.ajouter("Astra : " + reponse)
        parler(reponse)
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        fun i32(v: Int) {
            o.write(v and 255); o.write((v shr 8) and 255)
            o.write((v shr 16) and 255); o.write((v shr 24) and 255)
        }
        fun i16(v: Int) {
            o.write(v and 255); o.write((v shr 8) and 255)
        }
        o.write("RIFF".toByteArray()); i32(36 + pcm.size); o.write("WAVE".toByteArray())
        o.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(RATE); i32(RATE * 2); i16(2); i16(16)
        o.write("data".toByteArray()); i32(pcm.size); o.write(pcm)
        return o.toByteArray()
    }

    private fun transcrire(pcm: ByteArray): String {
        val limite = "----astra" + System.currentTimeMillis()
        val corps = ByteArrayOutputStream()
        fun champ(nom: String, valeur: String) {
            corps.write(("--" + limite + "\r\nContent-Disposition: form-data; name=\"" + nom + "\"\r\n\r\n" + valeur + "\r\n").toByteArray())
        }
        champ("model", "whisper-large-v3")
        if (Interprete.langue == null) champ("language", "fr")
        champ("temperature", "0")
        champ("response_format", "verbose_json")
        if (Interprete.langue == null) champ("prompt", Vocab.prompt(this))
        corps.write(("--" + limite + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n").toByteArray())
        corps.write(wav(pcm))
        corps.write(("\r\n--" + limite + "--\r\n").toByteArray())
        val data = corps.toByteArray()

        val c = URL("https://api.groq.com/openai/v1/audio/transcriptions").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("Authorization", "Bearer " + cle())
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + limite)
        c.setFixedLengthStreamingMode(data.size)
        c.outputStream.use { it.write(data) }
        val code = c.responseCode
        if (code != 200) {
            Journal.ajouter("Whisper : erreur " + code)
            if (code == 401) parler("Ma clé Groq est refusée")
            return ""
        }
        val rep = c.inputStream.bufferedReader().readText()
        val segs = JSONObject(rep).optJSONArray("segments") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until segs.length()) {
            val s = segs.getJSONObject(i)
            if (s.optDouble("no_speech_prob", 0.0) < 0.5 && s.optDouble("avg_logprob", 0.0) > -1.4) {
                sb.append(s.optString("text")).append(' ')
            }
        }
        return sb.toString().trim()
    }

    private fun chat(texte: String): String {
        historique.put(JSONObject().put("role", "user").put("content", texte))
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", SYSTEME))
        val debut = maxOf(0, historique.length() - 12)
        for (i in debut until historique.length()) msgs.put(historique.get(i))
        val corps = JSONObject().put("model", "openai/gpt-oss-20b").put("messages", msgs)

        val c = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 40000
        c.setRequestProperty("Authorization", "Bearer " + cle())
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(corps.toString().toByteArray()) }
        val code = c.responseCode
        if (code != 200) {
            historique.remove(historique.length() - 1)
            Journal.ajouter("Groq : erreur " + code)
            return "Il y a une erreur"
        }
        val rep = JSONObject(c.inputStream.bufferedReader().readText())
        val contenu = rep.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").optString("content", "").trim()
        historique.put(JSONObject().put("role", "assistant").put("content", contenu))
        return contenu
    }
}
// patch_vitesse applique
// patch_voix applique
