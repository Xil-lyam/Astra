package com.xillyam.astra

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File
import org.json.JSONObject
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// Modele de langage local (Qwen 2.5 via MediaPipe) : dernier recours quand les regles
// et les modeles en ligne ne repondent pas. Desactive par defaut, charge a la demande,
// decharge de la memoire apres 3 minutes sans usage. Reponses en texte seulement (pas d'ordres).
// Commandes vocales : « active le modele local », « desactive le modele local »,
// « supprime le modele local », « le modele local est-il pret ».
object LlmLocal {
    private class Modele(
        val nom: String, val fichier: String, val url: String,
        val tailleMin: Long, val ramLibre: Long, val taille: String
    )

    private const val BASE = "https://huggingface.co/litert-community/"

    // Grand : 1,5 milliard de parametres (telephone avec au moins 5 Go de RAM).
    private val GRAND = Modele(
        "Qwen 1,5 milliard", "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        BASE + "Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        1_000_000_000L, 2_300_000_000L, "environ 1,6 Go"
    )
    // Petit : 0,5 milliard, pour les telephones avec peu de memoire.
    private val PETIT = Modele(
        "Qwen 0,5 milliard", "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        BASE + "Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        400_000_000L, 1_300_000_000L, "environ 550 Mo"
    )

    @Volatile private var moteur: LlmInference? = null
    @Volatile private var charge = ""
    @Volatile private var occupe = false
    @Volatile private var telechargement = false
    private val verrou = Any()
    private var fermeture: ScheduledFuture<*>? = null
    private val travail = Executors.newSingleThreadExecutor { r -> Thread(r).also { it.isDaemon = true } }
    private val minuteur = Executors.newSingleThreadScheduledExecutor { r -> Thread(r).also { it.isDaemon = true } }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE)

    fun actif(ctx: Context): Boolean = prefs(ctx).getBoolean("llm_actif", false)

    private fun infoMemoire(ctx: Context): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi
    }

    private fun choisir(ctx: Context): Modele =
        if (infoMemoire(ctx).totalMem >= 5_000_000_000L) GRAND else PETIT

    private fun fichier(ctx: Context, m: Modele) = File(File(ctx.filesDir, "llm"), m.fichier)

    private fun present(ctx: Context, m: Modele): Boolean {
        val f = fichier(ctx, m)
        return f.exists() && f.length() >= m.tailleMin
    }

    // Le modele voulu s'il est telecharge, sinon le petit s'il est la.
    private fun trouver(ctx: Context): Modele? {
        val voulu = choisir(ctx)
        if (present(ctx, voulu)) return voulu
        if (voulu === GRAND && present(ctx, PETIT)) return PETIT
        return null
    }

    private fun surWifi(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    } catch (e: Exception) {
        false
    }

    // Telechargement en arriere-plan, avec reprise si le fichier est deja entame.
    private fun lancerTelechargement(ctx: Context, m: Modele) {
        if (telechargement) return
        telechargement = true
        Thread {
            try {
                val dos = File(ctx.filesDir, "llm")
                dos.mkdirs()
                val f = fichier(ctx, m)
                val part = File(dos, m.fichier + ".part")
                val deja = if (part.exists()) part.length() else 0L
                Journal.ajouter("Modèle local : téléchargement (" + m.taille + ")")
                val c = URL(m.url).openConnection() as HttpURLConnection
                c.connectTimeout = 20000
                c.readTimeout = 60000
                if (deja > 0L) c.setRequestProperty("Range", "bytes=" + deja + "-")
                val code = c.responseCode
                if (code != 200 && code != 206) throw Exception("erreur " + code)
                val reprise = code == 206 && deja > 0L
                val restant = c.contentLengthLong
                val total = if (restant <= 0L) -1L else if (reprise) deja + restant else restant
                var fait = if (reprise) deja else 0L
                var palier = 10
                val tampon = ByteArray(64 * 1024)
                c.inputStream.use { entree ->
                    FileOutputStream(part, reprise).use { sortie ->
                        while (true) {
                            val n = entree.read(tampon)
                            if (n < 0) break
                            sortie.write(tampon, 0, n)
                            fait += n
                            if (total > 0L && fait * 100L / total >= palier) {
                                Journal.ajouter("Modèle local : " + palier + " %")
                                palier += 10
                            }
                        }
                    }
                }
                c.disconnect()
                if (total > 0L && part.length() != total) throw Exception("fichier incomplet, je reprendrai")
                if (part.length() < m.tailleMin) throw Exception("fichier trop petit")
                if (f.exists()) f.delete()
                part.renameTo(f)
                Journal.ajouter("Modèle local prêt")
            } catch (e: Exception) {
                Journal.ajouter("Modèle local : téléchargement interrompu (" + (e.message ?: e.javaClass.simpleName) + ")")
            } finally {
                telechargement = false
            }
        }.start()
    }

    // Commandes vocales. Retourne la reponse a dire, ou null si la phrase ne concerne pas le modele local.
    fun commande(ctx: Context, texte: String): String? {
        val t = Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        if (!Regex("\\b(modele|cerveau|ia) (local|locale)\\b").containsMatchIn(t)) return null
        val m = choisir(ctx)
        if (Regex("\\b(supprime|supprimer|efface|effacer|enleve|enlever)\\b").containsMatchIn(t)) {
            prefs(ctx).edit().putBoolean("llm_actif", false).apply()
            synchronized(verrou) { fermer() }
            File(ctx.filesDir, "llm").deleteRecursively()
            return "C'est fait, j'ai supprimé le modèle local."
        }
        if (Regex("\\b(desactive|desactiver|arrete|coupe|eteins|stop)\\b").containsMatchIn(t)) {
            prefs(ctx).edit().putBoolean("llm_actif", false).apply()
            synchronized(verrou) { fermer() }
            return "D'accord, le modèle local est désactivé."
        }
        if (Regex("\\b(active|activer|allume|allumer|installe|installer|telecharge|telecharger|mets|met)\\b").containsMatchIn(t)) {
            prefs(ctx).edit().putBoolean("llm_actif", true).apply()
            if (trouver(ctx) != null) return "Le modèle local est activé et prêt."
            if (telechargement) return "Je suis déjà en train de le télécharger."
            if (!surWifi(ctx)) return "Connecte-toi en Wi-Fi puis redis-moi la phrase. Je ne télécharge pas " + m.taille + " en données mobiles."
            if (ctx.filesDir.usableSpace < m.tailleMin + 400_000_000L) return "Il n'y a pas assez de place : il me faut " + m.taille + " de libre."
            lancerTelechargement(ctx, m)
            return "Je télécharge le modèle local, " + m.taille + ", en arrière-plan. Tu vois l'avancement dans le journal."
        }
        if (Regex("\\b(etat|pret|prete|marche|fonctionne|disponible)\\b").containsMatchIn(t)) {
            val a = if (actif(ctx)) "activé" else "désactivé"
            val p = if (trouver(ctx) != null) "prêt" else "pas encore téléchargé"
            return "Le modèle local est " + a + " et " + p + "."
        }
        return null
    }

    private fun prompt(texte: String): String {
        val sys = "Tu es Astra, assistant vocal en français sur un téléphone Android. " +
            "Réponds en une ou deux phrases courtes, comme à l'oral, sans liste, sans markdown, sans emoji. " +
            "Si tu ne sais pas, dis-le simplement. N'invente jamais de fait, de nom ou de numéro."
        return "<|im_start|>system\n" + sys + "<|im_end|>\n<|im_start|>user\n" + texte.trim() +
            "<|im_end|>\n<|im_start|>assistant\n"
    }

    private fun nettoyer(brut: String?): String? {
        if (brut == null) return null
        var s: String = brut
        for (fin in listOf("<|im_end|>", "<|endoftext|>", "<|im_start|>")) {
            val i = s.indexOf(fin)
            if (i >= 0) s = s.substring(0, i)
        }
        s = s.replace(Regex("[*#`]+"), "").replace(Regex("\\s+"), " ").trim()
        if (s.length > 320) {
            val coupe = s.substring(0, 320)
            val p = maxOf(coupe.lastIndexOf('.'), coupe.lastIndexOf('!'), coupe.lastIndexOf('?'))
            s = if (p > 60) coupe.substring(0, p + 1) else coupe
        }
        return if (s.isBlank()) null else s
    }

    private fun charger(ctx: Context, m: Modele): LlmInference? {
        val deja = moteur
        if (deja != null && charge == m.fichier) return deja
        fermer()
        Journal.ajouter("Modèle local : chargement (" + m.nom + ")")
        val opts = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(fichier(ctx, m).absolutePath)
            .setMaxTokens(640)
            .build()
        val x = LlmInference.createFromOptions(ctx.applicationContext, opts)
        moteur = x
        charge = m.fichier
        return x
    }

    private fun fermer() {
        try { moteur?.close() } catch (e: Exception) { }
        moteur = null
        charge = ""
    }

    private fun programmerFermeture() {
        fermeture?.cancel(false)
        fermeture = minuteur.schedule(Runnable { synchronized(verrou) { fermer() } }, 3L, TimeUnit.MINUTES)
    }

    private fun generer(ctx: Context, m: Modele, texte: String): String? {
        var sortie: String? = null
        try {
            synchronized(verrou) {
                val x = charger(ctx, m)
                if (x != null) sortie = nettoyer(x.generateResponse(prompt(texte)))
            }
        } finally {
            occupe = false
            programmerFermeture()
        }
        return sortie
    }

    // ---- Ordres par le modele local (hors ligne / mode eco) ----
    // Le modele choisit UN outil dans une liste courte d'outils sans risque. Garde-fous :
    // liste blanche, arguments verifies un a un, un mot de la phrase doit ressembler au declencheur de l'outil.
    // Envois, appels, photos partagees : jamais d'execution par ce chemin.
    private class Outil(val nom: String, val aide: String, val mots: List<String>)

    private val OUTILS = listOf(
        Outil("lampe", "allumer=true|false", listOf("lampe", "torche", "lumiere", "flash")),
        Outil("heure_date", "", listOf("heure", "date", "jour")),
        Outil("batterie", "", listOf("batterie", "charge", "pile")),
        Outil("volume_reglage", "action=monter|baisser|couper|remettre|niveau, flux=musique|sonnerie|alarme|appel, pourcent=0-100 (seulement pour niveau)",
            listOf("volume", "son", "sonnerie", "muet")),
        Outil("luminosite", "action=regler|plus|moins|auto, pourcent=1-100 (seulement pour regler)",
            listOf("luminosite", "ecran", "lumineux", "eclaire")),
        Outil("musique_controle", "action=pause|lecture|suivant|precedent|info",
            listOf("musique", "pause", "suivant", "precedent", "lecture", "chanson", "titre", "morceau", "stop")),
        Outil("musique_jouer", "titres=[\"titre ou artiste\"]",
            listOf("joue", "jouer", "mets", "met", "musique", "chanson", "ecoute", "ecouter")),
        Outil("ouvrir_appli", "nom=nom de l'appli", listOf("ouvre", "ouvrir", "lance", "lancer", "appli", "application")),
        Outil("wifi_bluetooth", "quoi=wifi|bluetooth, allumer=true|false", listOf("wifi", "bluetooth")),
        Outil("capture_ecran", "", listOf("capture", "screenshot"))
    )

    private val EXEMPLES_FIXES = listOf(
        "allume la lampe" to "{\"outil\":\"lampe\",\"args\":{\"allumer\":true}}",
        "baisse le son" to "{\"outil\":\"volume_reglage\",\"args\":{\"action\":\"baisser\",\"flux\":\"musique\"}}",
        "ouvre youtube" to "{\"outil\":\"ouvrir_appli\",\"args\":{\"nom\":\"YouTube\"}}",
        "quelle est la capitale de la france" to "{\"outil\":\"aucun\"}"
    )

    private fun declencheur(o: Outil, mots: Collection<String>): Boolean {
        for (w in mots) for (t in o.mots) {
            if (w == t) return true
            val cw = Phonetique.cle(w)
            if (cw.length >= 2 && cw == Phonetique.cle(t)) return true
            if (Phonetique.proche(w, t)) return true
        }
        return false
    }

    private fun exemplesAppris(ctx: Context, mots: Set<String>): List<Pair<String, String>> {
        val l = ArrayList<Triple<Double, String, String>>()
        try {
            val f = File(ctx.filesDir, "appris.json")
            if (f.exists() && mots.isNotEmpty()) {
                val j = JSONObject(f.readText())
                val ks = j.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val o = j.optJSONObject(k) ?: continue
                    val outil = o.optString("outil")
                    if (OUTILS.none { it.nom == outil }) continue
                    val m = k.split(" ").filter { it.isNotEmpty() }.toSet()
                    val u = m.union(mots).size
                    val s = if (u == 0) 0.0 else m.intersect(mots).size.toDouble() / u
                    if (s < 0.2) continue
                    val ligne = JSONObject().put("outil", outil).put("args", o.optJSONObject("args") ?: JSONObject()).toString()
                    l.add(Triple(s, k, ligne))
                }
            }
        } catch (e: Exception) { }
        return l.sortedByDescending { it.first }.take(4).map { Pair(it.second, it.third) }
    }

    private fun promptOrdre(ctx: Context, texte: String): String {
        val sb = StringBuilder()
        sb.append("Tu es Astra, assistant vocal sur Android. La phrase vient d'une reconnaissance vocale et la personne a un accent malgache : des mots peuvent etre mal entendus. ")
        sb.append("Choisis UN seul outil dans la liste, ou aucun si ce n'est pas un ordre clair. Reponds uniquement par une ligne JSON, rien d'autre.\n")
        sb.append("Outils :\n")
        for (o in OUTILS) sb.append("- ").append(o.nom).append(if (o.aide.isEmpty()) "" else " (" + o.aide + ")").append("\n")
        sb.append("Exemples :\n")
        for ((p, r) in EXEMPLES_FIXES) sb.append(p).append(" => ").append(r).append("\n")
        for ((p, r) in exemplesAppris(ctx, Texte.mots(texte).toSet())) sb.append(p).append(" => ").append(r).append("\n")
        val alt = if (System.currentTimeMillis() - Agent.altT < 30000L && Agent.alt.isNotEmpty())
            "\n(autres ecoutes possibles : " + Agent.alt.joinToString(" / ") + ")" else ""
        return "<|im_start|>system\n" + sb + "<|im_end|>\n<|im_start|>user\n" + texte.trim() + alt +
            "<|im_end|>\n<|im_start|>assistant\n"
    }

    private fun valider(nom: String, a: JSONObject): JSONObject? {
        val r = JSONObject()
        when (nom) {
            "lampe" -> {
                if (!a.has("allumer")) return null
                r.put("allumer", a.optBoolean("allumer", true))
            }
            "heure_date", "batterie", "capture_ecran" -> { }
            "volume_reglage" -> {
                val act = a.optString("action")
                if (act !in setOf("monter", "baisser", "couper", "remettre", "niveau")) return null
                val fl = a.optString("flux")
                r.put("action", act).put("flux", if (fl in setOf("musique", "sonnerie", "alarme", "appel")) fl else "musique")
                if (act == "niveau") {
                    if (!a.has("pourcent")) return null
                    r.put("pourcent", a.optInt("pourcent").coerceIn(0, 100))
                }
            }
            "luminosite" -> {
                val act = a.optString("action")
                if (act !in setOf("regler", "plus", "moins", "auto")) return null
                r.put("action", act)
                if (act == "regler") {
                    if (!a.has("pourcent")) return null
                    r.put("pourcent", a.optInt("pourcent").coerceIn(1, 100))
                }
            }
            "musique_controle" -> {
                val act = a.optString("action")
                if (act !in setOf("pause", "lecture", "suivant", "precedent", "info")) return null
                r.put("action", act)
            }
            "musique_jouer" -> {
                val t = a.optJSONArray("titres") ?: return null
                val out = org.json.JSONArray()
                for (i in 0 until minOf(t.length(), 3)) {
                    val s = t.optString(i).trim()
                    if (s.length in 1..60) out.put(s)
                }
                if (out.length() == 0) return null
                r.put("titres", out)
            }
            "ouvrir_appli" -> {
                val n = a.optString("nom").trim()
                if (n.length !in 2..40) return null
                r.put("nom", n)
            }
            "wifi_bluetooth" -> {
                val q = a.optString("quoi")
                if (q != "wifi" && q != "bluetooth") return null
                if (!a.has("allumer")) return null
                r.put("quoi", q).put("allumer", a.optBoolean("allumer", true))
            }
            else -> return null
        }
        return r
    }

    private fun genererPrompt(ctx: Context, m: Modele, p: String): String? {
        var sortie: String? = null
        try {
            synchronized(verrou) {
                val x = charger(ctx, m)
                if (x != null) sortie = nettoyer(x.generateResponse(p))
            }
        } finally {
            occupe = false
            programmerFermeture()
        }
        return sortie
    }

    // Execute l'ordre compris par le modele local, ou null (desactive, pas d'ordre, outil douteux, trop lent).
    // A appeler hors du thread principal.
    fun agir(ctx: Context, texte: String): String? {
        if (Banc.actif || !actif(ctx)) return null
        val m = trouver(ctx) ?: return null
        if (occupe) return null
        if (moteur == null || charge != m.fichier) {
            if (infoMemoire(ctx).availMem < m.ramLibre) {
                Journal.ajouter("Modèle local : pas assez de mémoire libre")
                return null
            }
        }
        occupe = true
        val p = promptOrdre(ctx, texte)
        val tache = travail.submit(Callable<String?> { genererPrompt(ctx, m, p) })
        val brut: String = (try {
            tache.get(40, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            Journal.ajouter("Modèle local : trop lent pour un ordre, j'abandonne")
            null
        } catch (e: Exception) {
            Journal.erreur("modèle local", e)
            null
        }) ?: return null
        val a = brut.indexOf('{')
        val b = brut.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        val j = try { JSONObject(brut.substring(a, b + 1)) } catch (e: Exception) { return null }
        val nom = j.optString("outil")
        val o = OUTILS.firstOrNull { it.nom == nom } ?: return null
        val args = valider(nom, j.optJSONObject("args") ?: JSONObject()) ?: return null
        val mots = HashSet<String>(Texte.mots(texte))
        if (System.currentTimeMillis() - Agent.altT < 30000L) for (x in Agent.alt) mots.addAll(Texte.mots(x))
        if (!declencheur(o, mots)) {
            Journal.ajouter("[modèle local] " + nom + " refusé : aucun mot de la phrase ne s'y rapporte")
            return null
        }
        Journal.ajouter("[modèle local] ordre : " + nom + " " + args.toString())
        return Agent.faire(ctx, nom, args)
    }

    // Reponse en texte du modele local, ou null (desactive, pas telecharge, pas assez de memoire, trop lent).
    // A appeler hors du thread principal.
    fun repondre(ctx: Context, texte: String): String? {
        if (!actif(ctx)) return null
        val m = trouver(ctx) ?: return null
        if (occupe) return null
        if (moteur == null || charge != m.fichier) {
            if (infoMemoire(ctx).availMem < m.ramLibre) {
                Journal.ajouter("Modèle local : pas assez de mémoire libre")
                return null
            }
        }
        occupe = true
        val tache = travail.submit(Callable<String?> { generer(ctx, m, texte) })
        return try {
            tache.get(60, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            Journal.ajouter("Modèle local : trop lent, j'abandonne")
            null
        } catch (e: Exception) {
            Journal.erreur("modèle local", e)
            null
        }
    }
}
