package com.xillyam.astra

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File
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
