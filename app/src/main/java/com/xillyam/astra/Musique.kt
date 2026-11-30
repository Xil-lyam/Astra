package com.xillyam.astra

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

// Lecteur de musique d'Astra : lit les fichiers audio du telephone, avec une liste de titres.
// Les fenetres flottantes (MusiqueFenetres) affichent le titre en cours et la liste.
object Musique {
    class Piste(val id: Long, val titre: String, artisteBrut: String, val duree: Long, val fichier: String) {
        val artiste: String = if (artisteBrut.startsWith("<")) "" else artisteBrut
        val uri: Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        val cherche: String = AstraAccess.norm(titre + " " + artiste + " " + fichier)
        val mots: List<String> = cherche.split(" ").filter { it.isNotEmpty() }
        val titreNet: String = AstraAccess.norm(titre)
        fun nom(): String = if (artiste.isEmpty()) titre else titre + " de " + artiste
    }

    // Niveau sonore du micro au-dessus duquel Astra considere entendre une voix pendant la musique.
    // Si Astra n'entend pas assez bien pendant la musique, baisse ce nombre ; si elle reagit a la musique, monte-le.
    const val SEUIL = 3500.0

    private const val MIN_SCORE = 0.6
    private val MOTS_VIDES = setOf("de", "du", "des", "la", "le", "les", "un", "une", "et", "the", "ma", "mon", "sa", "son", "feat", "ft")

    val liste = CopyOnWriteArrayList<Piste>()
    @Volatile var version = 0
    @Volatile var courant = -1
    @Volatile private var mp: MediaPlayer? = null
    @Volatile private var lit = false
    @Volatile private var enPause = false
    @Volatile private var fini = false
    @Volatile private var baisse = false
    private var ctxApp: Context? = null
    private var apresFocus = false
    private var focus: AudioFocusRequest? = null
    private var cache: List<Piste> = emptyList()
    private var cacheT = 0L

    fun joue(): Boolean = lit

    // Baisse la musique pendant qu'Astra parle.
    fun dessous(parle: Boolean) {
        if (parle == baisse) return
        baisse = parle
        appliquerVolume()
    }

    private fun appliquerVolume() {
        try {
            val v = if (baisse) 0.15f else 1.0f
            mp?.setVolume(v, v)
        } catch (e: Exception) { }
    }

    private fun permission(c: Context): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    private fun attributs(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

    private val ecouteFocus = AudioManager.OnAudioFocusChangeListener { ch ->
        if (ch == AudioManager.AUDIOFOCUS_LOSS) {
            apresFocus = false
            mettrePause()
        } else if (ch == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (lit) {
                apresFocus = true
                mettrePause()
            }
        } else if (ch == AudioManager.AUDIOFOCUS_GAIN) {
            if (apresFocus) {
                apresFocus = false
                reprendre()
            }
        }
    }

    private fun demanderFocus(c: Context) {
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            var f = focus
            if (f == null) {
                f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attributs())
                    .setOnAudioFocusChangeListener(ecouteFocus)
                    .build()
                focus = f
            }
            f?.let { am.requestAudioFocus(it) }
        } catch (e: Exception) { }
    }

    // ---------- recherche des titres dans les fichiers du telephone ----------

    private fun index(c: Context, force: Boolean): List<Piste> {
        val now = System.currentTimeMillis()
        if (!force && cache.isNotEmpty() && now - cacheT < 600000L) return cache
        if (force && cache.isNotEmpty() && now - cacheT < 30000L) return cache
        val l = ArrayList<Piste>()
        try {
            val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DISPLAY_NAME
            )
            c.contentResolver.query(m, proj, MediaStore.Audio.Media.DURATION + " >= 30000", null, null)?.use { cur ->
                while (cur.moveToNext() && l.size < 8000) {
                    l.add(Piste(cur.getLong(0), cur.getString(1) ?: "", cur.getString(2) ?: "", cur.getLong(3), cur.getString(4) ?: ""))
                }
            }
        } catch (e: Exception) {
            Journal.ajouter("[musique] index " + e.javaClass.simpleName)
        }
        cache = l
        cacheT = now
        return l
    }

    private fun distance(a: String, b: String): Int {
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

    // Un mot demande est « trouve » s'il est dans le titre, l'artiste ou le nom du fichier, a une faute pres.
    private fun motTrouve(m: String, p: Piste): Boolean {
        if (p.cherche.contains(m)) return true
        if (m.length < 5) return false
        val tol = if (m.length >= 8) 2 else 1
        for (w in p.mots) {
            if (Math.abs(w.length - m.length) <= tol && distance(m, w) <= tol) return true
        }
        for (w in p.mots) {
            if (w.length >= 4 && Phonetique.proche(m, w)) return true
        }
        return false
    }

    private fun score(req: List<String>, reqNorm: String, p: Piste): Double {
        var ok = 0
        for (m in req) {
            if (motTrouve(m, p)) ok++
        }
        var s = ok.toDouble() / req.size
        if (p.titreNet == reqNorm) s += 0.5
        else if (reqNorm.length >= 4 && p.titreNet.startsWith(reqNorm)) s += 0.1
        return s - p.mots.size * 0.001
    }

    private fun meilleur(pistes: List<Piste>, requete: String): Piste? {
        val reqNorm = AstraAccess.norm(requete)
        val mots = reqNorm.split(" ").filter { it.length >= 2 && it !in MOTS_VIDES }
        if (mots.isEmpty()) return null
        var best: Piste? = null
        var bs = 0.0
        for (p in pistes) {
            val s = score(mots, reqNorm, p)
            if (s > bs) {
                bs = s
                best = p
            }
        }
        return if (bs >= MIN_SCORE) best else null
    }

    private fun trouver(c: Context, requete: String): Piste? =
        meilleur(index(c, false), requete) ?: meilleur(index(c, true), requete)

    private fun dansListe(requete: String): Int {
        val p = meilleur(liste.toList(), requete) ?: return -1
        return liste.indexOf(p)
    }

    // ---------- lecture ----------

    @Synchronized
    private fun jouerIndex(i: Int): Boolean {
        val c = ctxApp ?: return false
        val p = liste.getOrNull(i) ?: return false
        try {
            val ancien = mp
            if (ancien != null) {
                try {
                    ancien.setOnCompletionListener(null)
                    ancien.release()
                } catch (e: Exception) { }
            }
            mp = null
            val m = MediaPlayer()
            m.setAudioAttributes(attributs())
            m.setDataSource(c, p.uri)
            m.setOnCompletionListener { finPiste() }
            m.setOnErrorListener { _, _, _ ->
                Journal.ajouter("[musique] erreur de lecture")
                finPiste()
                true
            }
            m.prepare()
            demanderFocus(c)
            m.start()
            mp = m
            courant = i
            lit = true
            enPause = false
            fini = false
            appliquerVolume()
            version++
            Journal.ajouter("[musique] lecture : " + p.nom())
            return true
        } catch (e: Exception) {
            Journal.ajouter("[musique] " + e.javaClass.simpleName)
            lit = false
            return false
        }
    }

    private fun finPiste() {
        synchronized(this) {
            if (courant + 1 < liste.size) {
                jouerIndex(courant + 1)
            } else {
                lit = false
                fini = true
                version++
            }
        }
    }

    @Synchronized
    fun mettrePause(): String {
        val m = mp ?: return "Aucune musique en cours."
        if (!lit) return "La musique est déjà en pause."
        try {
            m.pause()
        } catch (e: Exception) {
            return "Je n'ai pas pu mettre en pause."
        }
        lit = false
        enPause = true
        version++
        return "Pause."
    }

    @Synchronized
    fun reprendre(): String {
        val m = mp
        if (m == null || fini) {
            if (liste.isEmpty()) return "La liste est vide, dis-moi quelle musique."
            return if (jouerIndex(if (fini) 0 else maxOf(courant, 0))) "C'est parti." else "Je n'ai pas pu lancer la musique."
        }
        if (lit) return "La musique joue déjà."
        try {
            ctxApp?.let { demanderFocus(it) }
            m.start()
        } catch (e: Exception) {
            return "Je n'ai pas pu relancer la musique."
        }
        lit = true
        enPause = false
        version++
        return "C'est reparti."
    }

    fun basculer(): String = if (lit) mettrePause() else reprendre()

    @Synchronized
    fun suivant(): String {
        if (liste.isEmpty()) return "La liste est vide."
        if (courant + 1 >= liste.size) return "C'est le dernier titre de la liste."
        return if (jouerIndex(courant + 1)) "Suivant : " + liste[courant].nom() + "." else "Je n'ai pas pu lancer le titre suivant."
    }

    @Synchronized
    fun precedent(): String {
        if (liste.isEmpty()) return "La liste est vide."
        val pos = positionMs()
        if (pos > 3000 || courant <= 0) {
            try {
                mp?.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
            } catch (e: Exception) { }
            return "Je reprends le titre au début."
        }
        return if (jouerIndex(courant - 1)) "Précédent : " + liste[courant].nom() + "." else "Je n'ai pas pu lancer le titre précédent."
    }

    fun positionMs(): Int = try { mp?.currentPosition ?: 0 } catch (e: Exception) { 0 }

    fun dureeMs(): Int {
        val d = try { mp?.duration ?: 0 } catch (e: Exception) { 0 }
        return if (d > 0) d else (liste.getOrNull(courant)?.duree ?: 0L).toInt()
    }

    fun titreCourant(): String = liste.getOrNull(courant)?.titre ?: ""

    fun artisteCourant(): String = liste.getOrNull(courant)?.artiste ?: ""

    private fun voix(sec: Int): String {
        if (sec < 60) return sec.toString() + (if (sec > 1) " secondes" else " seconde")
        val m = sec / 60
        val s = sec % 60
        return m.toString() + (if (m > 1) " minutes" else " minute") + (if (s > 0) " " + s else "")
    }

    @Synchronized
    private fun aller(secondes: Int): String {
        val m = mp ?: return "Aucune musique en cours."
        val dur = dureeMs() / 1000
        if (dur > 0 && secondes >= dur) return "Ce titre dure " + voix(dur) + "."
        val cible = maxOf(0, secondes)
        try {
            m.seekTo(cible * 1000L, MediaPlayer.SEEK_CLOSEST)
        } catch (e: Exception) {
            return "Je n'ai pas pu avancer dans le titre."
        }
        return "À " + voix(cible) + "."
    }

    @Synchronized
    private fun deplacer(delta: Int): String {
        if (mp == null) return "Aucune musique en cours."
        val dur = dureeMs() / 1000
        var cible = positionMs() / 1000 + delta
        if (cible < 0) cible = 0
        if (dur > 0 && cible >= dur) return "Il ne reste pas assez de temps dans ce titre."
        return aller(cible)
    }

    fun allerFraction(f: Float) {
        val dur = dureeMs()
        if (dur <= 0) return
        aller((dur * f / 1000f).toInt())
    }

    @Synchronized
    fun jouerNumero(n: Int): String {
        if (n < 1 || n > liste.size) return "Je ne trouve pas ce numéro."
        return if (jouerIndex(n - 1)) "Je lance " + liste[n - 1].nom() + "." else "Je n'ai pas pu lancer ce titre."
    }

    // ---------- liste ----------

    @Synchronized
    fun retirerNumero(n: Int): String {
        if (n < 1 || n > liste.size) return "Je ne trouve pas ce numéro."
        return retirerIndex(n - 1)
    }

    private fun retirerIndex(i: Int): String {
        val p = liste[i]
        val etaitCourant = i == courant
        liste.removeAt(i)
        if (i < courant) courant--
        if (etaitCourant) {
            if (i < liste.size) {
                jouerIndex(i)
            } else {
                try {
                    mp?.setOnCompletionListener(null)
                    mp?.release()
                } catch (e: Exception) { }
                mp = null
                lit = false
                enPause = false
                courant = liste.size - 1
            }
        }
        version++
        if (liste.isEmpty()) {
            courant = -1
            MusiqueFenetres.masquer()
        }
        return "J'ai retiré " + p.nom() + "."
    }

    fun ajouterJson(ctx: Context, a: JSONObject): String {
        ctxApp = ctx.applicationContext
        val c = ctxApp ?: return "Je n'ai pas pu lancer la musique."
        if (!permission(c)) return "Autorise l'accès à la musique pour Astra dans les réglages du téléphone."
        val demandes = ArrayList<String>()
        val arr = a.optJSONArray("titres")
        if (arr != null) {
            for (i in 0 until arr.length()) demandes.add(arr.optString(i))
        } else {
            for (x in a.optString("titres", "").split(",", ";", " et ")) demandes.add(x)
        }
        val propres = demandes.map { it.trim() }.filter { it.isNotEmpty() }
        if (propres.isEmpty()) return "Quelle musique veux-tu ?"
        synchronized(this) {
            val ajoutes = ArrayList<String>()
            val rates = ArrayList<String>()
            val premier = liste.size
            val lancer = !lit && !enPause
            val ambigus = ArrayList<Pair<String, List<Piste>>>()
            for (d in propres) {
                val cands = candidats(c, d)
                if (cands.isEmpty()) {
                    rates.add(d)
                } else if (cands.size == 1 || !Settings.canDrawOverlays(c)) {
                    liste.add(cands[0])
                    ajoutes.add(cands[0].nom())
                } else {
                    ambigus.add(Pair(d, cands))
                }
            }
            version++
            val sb = StringBuilder()
            if (ajoutes.isNotEmpty()) {
                if (lancer) {
                    if (jouerIndex(premier)) {
                        sb.append("Je lance " + ajoutes[0])
                        if (ajoutes.size > 1) sb.append(", puis " + ajoutes.drop(1).joinToString(", "))
                        sb.append(". ")
                    } else {
                        sb.append("Je n'ai pas pu lancer la musique. ")
                    }
                } else {
                    sb.append("Ajouté à la liste : " + ajoutes.joinToString(", ") + ". ")
                }
                if (Settings.canDrawOverlays(c)) {
                    MusiqueFenetres.afficher(c)
                } else {
                    sb.append("Autorise l'affichage par-dessus les autres applis pour voir les fenêtres. ")
                }
            }
            if (rates.isNotEmpty()) sb.append("Je n'ai pas trouvé " + rates.joinToString(", ") + ". ")
            if (ambigus.isNotEmpty()) {
                synchronized(enAttente) {
                    enAttente.clear()
                    enAttente.addAll(ambigus)
                }
                montrerSuivant(c)
                sb.append("J'ai trouvé plusieurs morceaux pour " + ambigus[0].first + ", choisis dans la fenêtre. ")
            }
            return sb.toString().trim()
        }
    }

    // ---------- choix quand plusieurs morceaux correspondent ----------

    private val enAttente = ArrayList<Pair<String, List<Piste>>>()
    @Volatile private var choixCourant: List<Piste> = emptyList()

    private fun trouverTous(pistes: List<Piste>, requete: String): List<Piste> {
        val reqNorm = AstraAccess.norm(requete)
        val mots = reqNorm.split(" ").filter { it.length >= 2 && it !in MOTS_VIDES }
        if (mots.isEmpty()) return emptyList()
        val notes = ArrayList<Pair<Piste, Double>>()
        for (p in pistes) {
            val s = score(mots, reqNorm, p)
            if (s >= MIN_SCORE) notes.add(Pair(p, s))
        }
        notes.sortByDescending { it.second }
        val vus = HashSet<String>()
        val r = ArrayList<Piste>()
        for (n in notes) {
            val p = n.first
            val cle = p.titreNet + "|" + AstraAccess.norm(p.artiste) + "|" + (p.duree / 2000)
            if (vus.add(cle)) r.add(p)
            if (r.size >= 12) break
        }
        return r
    }

    // Tous les morceaux qui correspondent a la demande, les meilleurs d'abord, sans doublons exacts.
    fun candidats(c: Context, requete: String): List<Piste> {
        val a = trouverTous(index(c, false), requete)
        return if (a.isNotEmpty()) a else trouverTous(index(c, true), requete)
    }

    fun montrerSuivant(c: Context) {
        val x = synchronized(enAttente) { if (enAttente.isEmpty()) null else enAttente.removeAt(0) }
        if (x == null) {
            choixCourant = emptyList()
            MusiqueChoix.masquer()
            return
        }
        choixCourant = x.second
        MusiqueChoix.afficher(c, x.first, x.second)
    }

    fun annulerChoix() {
        synchronized(enAttente) { enAttente.clear() }
        choixCourant = emptyList()
        MusiqueChoix.masquer()
    }

    fun choisir(ctx: Context, p: Piste): String {
        val c = ctx.applicationContext
        ctxApp = c
        val rep = synchronized(this) {
            val lancer = !lit && !enPause
            liste.add(p)
            version++
            if (lancer) {
                if (jouerIndex(liste.size - 1)) "Je lance " + p.nom() + "." else "Je n'ai pas pu lancer la musique."
            } else {
                "Ajouté à la liste : " + p.nom() + "."
            }
        }
        if (Settings.canDrawOverlays(c)) MusiqueFenetres.afficher(c)
        montrerSuivant(c)
        return rep
    }

    fun choisirNumero(ctx: Context, n: Int): String {
        val l = choixCourant
        if (l.isEmpty()) return "Il n'y a pas de choix en cours."
        if (n < 1 || n > l.size) return "Je ne trouve pas ce numéro dans la fenêtre."
        return choisir(ctx, l[n - 1])
    }

    fun retirerJson(ctx: Context, a: JSONObject): String {
        ctxApp = ctx.applicationContext
        synchronized(this) {
            if (liste.isEmpty()) return "La liste est vide."
            val num = a.optInt("numero", 0)
            val titre = a.optString("titre", "").trim()
            val i = if (num in 1..liste.size) num - 1 else if (titre.isNotEmpty()) dansListe(titre) else courant
            if (titre.isEmpty() && num !in 1..liste.size && courant < 0) return "Aucun titre en cours : dis-moi le numéro ou le nom du titre à retirer."
            if (i < 0 || i >= liste.size) return "Je ne trouve pas " + (if (titre.isEmpty()) "ce titre" else titre) + " dans la liste."
            return retirerIndex(i)
        }
    }

    // Garde un seul exemplaire de chaque titre (meme titre + meme artiste). Le titre en cours est toujours garde.
    @Synchronized
    fun retirerDoublons(): String {
        if (liste.size < 2) return "Il n'y a pas de doublons dans la liste."
        val l = liste.toList()
        val garde = HashMap<String, Int>()
        for (i in l.indices) {
            val p = l[i]
            val k = (if (p.titreNet.isEmpty()) p.id.toString() else p.titreNet) + "|" + AstraAccess.norm(p.artiste)
            val deja = garde[k]
            if (deja == null || i == courant) garde[k] = i
        }
        val aGarder = garde.values.toHashSet()
        val retires = ArrayList<String>()
        var nouveauCourant = -1
        var pos = 0
        for (i in l.indices) {
            if (i in aGarder) {
                if (i == courant) nouveauCourant = pos
                pos++
            } else {
                retires.add(l[i].nom())
            }
        }
        if (retires.isEmpty()) return "Il n'y a pas de doublons dans la liste."
        for (i in l.indices.reversed()) {
            if (i !in aGarder) liste.removeAt(i)
        }
        courant = if (courant >= 0) nouveauCourant else -1
        version++
        val n = retires.size
        val noms = retires.distinct()
        return "J'ai retiré " + n + (if (n > 1) " doublons" else " doublon") + " : " +
            noms.take(3).joinToString(", ") + (if (noms.size > 3) "..." else "") +
            ". Il reste " + liste.size + (if (liste.size > 1) " titres." else " titre.")
    }

    fun controleJson(ctx: Context, a: JSONObject): String {
        ctxApp = ctx.applicationContext
        val act = AstraAccess.norm(a.optString("action", "").replace('_', ' '))
        val s = a.optInt("secondes", -1)
        if (act.startsWith("doubl")) return retirerDoublons()
        if (act.startsWith("pause")) return mettrePause()
        if (act.startsWith("lecture") || act.startsWith("play") || act.startsWith("reprend")) return reprendre()
        if (act.startsWith("suiv")) return suivant()
        if (act.startsWith("prec")) return precedent()
        if (act.startsWith("aller")) return if (s < 0) "À quelle seconde ?" else aller(s)
        if (act.startsWith("avanc")) return if (s < 0) "De combien de secondes ?" else deplacer(s)
        if (act.startsWith("recul")) return if (s < 0) "De combien de secondes ?" else deplacer(-s)
        if (act.startsWith("info")) {
            val p = liste.getOrNull(courant) ?: return "Aucune musique en cours."
            return "C'est " + p.nom() + "."
        }
        if (act.startsWith("liste")) {
            if (liste.isEmpty()) return "La liste est vide."
            val l = liste.toList()
            return "Dans la liste : " + l.mapIndexed { i, p -> (i + 1).toString() + ", " + p.titre }.joinToString(". ") + "."
        }
        if (act.startsWith("arret") || act.startsWith("stop") || act.startsWith("vide")) {
            liberer()
            return "J'ai arrêté la musique."
        }
        if (act.startsWith("affich")) {
            if (liste.isEmpty()) return "Il n'y a pas de musique pour l'instant."
            val c = ctxApp ?: return "Je n'ai pas pu afficher les fenêtres."
            if (!Settings.canDrawOverlays(c)) return "Autorise l'affichage par-dessus les autres applis pour voir les fenêtres."
            MusiqueFenetres.afficher(c)
            return "Voilà."
        }
        if (act.startsWith("cach") || act.startsWith("masq") || act.startsWith("ferm")) {
            MusiqueFenetres.masquer()
            return "J'ai caché les fenêtres, la musique continue."
        }
        return "Je n'ai pas compris l'ordre pour la musique."
    }

    // Arrete tout : lecteur, liste, fenetres.
    @Synchronized
    fun bibliotheque(ctx: Context, filtre: String = ""): String {
        val c = ctx.applicationContext
        if (!permission(c)) return "Autorise l'accès à la musique pour Astra dans les réglages du téléphone."
        val toutes = index(c, true)
        if (toutes.isEmpty()) return "Je ne vois aucune musique sur le téléphone."
        val f = AstraAccess.norm(filtre)
        val sel = if (f.isEmpty()) toutes else toutes.filter { AstraAccess.norm(it.nom()).contains(f) }
        if (sel.isEmpty()) return "Aucune musique ne correspond à " + filtre + ". J'ai " + toutes.size + " titres au total."
        val noms = sel.take(40).joinToString("; ") { it.nom() }
        val reste = if (sel.size > 40) " Et " + (sel.size - 40) + " autres." else ""
        val tete = if (f.isEmpty()) "J'ai " + toutes.size + " titres. " else "J'ai " + sel.size + " titres qui correspondent sur " + toutes.size + ". "
        return tete + noms + "." + reste
    }

    // Acces pour la fenetre flottante
    fun titresListe(): List<String> = synchronized(this) { liste.map { it.nom() } }
    fun courantIndex(): Int = courant
    fun lireIndex(i: Int): Boolean = jouerIndex(i)

    fun liberer() {
        try {
            mp?.setOnCompletionListener(null)
            mp?.release()
        } catch (e: Exception) { }
        mp = null
        lit = false
        enPause = false
        fini = false
        courant = -1
        liste.clear()
        version++
        try {
            val c = ctxApp
            val f = focus
            if (c != null && f != null) {
                (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(f)
            }
        } catch (e: Exception) { }
        MusiqueFenetres.masquer()
    }

    fun fermer() {
        liberer()
    }
}

