// CHALEUR_50
// ASTRA-ENTRAINEMENT
package com.xillyam.astra

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/** Sauvegarde atomique du modele : fichier temporaire, puis renommage ; une generation de secours. */
object Checkpoint {
    private fun dossier(ctx: Context): File = File(ctx.filesDir, "entrainement").apply { mkdirs() }

    @Synchronized
    fun ecrire(ctx: Context, m: Transformer) {
        val d = dossier(ctx)
        val tmp = File(d, "modele.tmp")
        val cur = File(d, "modele.bin")
        val prev = File(d, "modele.prev")
        val fos = FileOutputStream(tmp)
        DataOutputStream(BufferedOutputStream(fos)).use {
            m.ecrire(it)
            it.flush()
            fos.fd.sync()
        }
        if (cur.exists()) {
            prev.delete()
            cur.renameTo(prev)
        }
        tmp.renameTo(cur)
    }

    private fun lireFichier(f: File): Transformer? {
        if (!f.exists()) return null
        return try {
            val m = Transformer()
            DataInputStream(BufferedInputStream(FileInputStream(f))).use { if (m.lire(it)) m else null }
        } catch (e: Exception) {
            null
        }
    }

    /** Dernier checkpoint valide (le principal, sinon la copie de secours). Null s'il n'y en a pas. */
    @Synchronized
    fun charger(ctx: Context): Transformer? {
        val d = dossier(ctx)
        return lireFichier(File(d, "modele.bin")) ?: lireFichier(File(d, "modele.prev"))
    }

    @Synchronized
    fun supprimer(ctx: Context) {
        val d = dossier(ctx)
        for (n in listOf("modele.bin", "modele.prev", "modele.tmp")) File(d, n).delete()
    }
}

/** Sessions, courbe de perte et etat, conserves sur le telephone. */
object EntrainementStats {
    class Session(val debut: Long, val duree: Int, val pas: Int, val perte: Float, val textes: Int, val raison: String)

    var pasTotal = 0L
    var sessionsTotal = 0
    var echantillon = ""
    var enCours = false
    val sessions = ArrayList<Session>()
    val courbe = ArrayList<Float>()
    private var charge = false

    private fun fichier(ctx: Context) = File(File(ctx.filesDir, "entrainement").apply { mkdirs() }, "stats.json")

    @Synchronized
    fun charger(ctx: Context) {
        if (charge) return
        charge = true
        try {
            val f = fichier(ctx)
            if (!f.exists()) return
            val j = JSONObject(f.readText())
            pasTotal = j.optLong("pas", 0L)
            sessionsTotal = j.optInt("sessionsTotal", 0)
            echantillon = j.optString("echantillon", "")
            val ss = j.optJSONArray("sessions") ?: JSONArray()
            for (i in 0 until ss.length()) {
                val s = ss.getJSONObject(i)
                sessions.add(Session(s.optLong("debut"), s.optInt("duree"), s.optInt("pas"),
                    s.optDouble("perte", 0.0).toFloat(), s.optInt("textes"), s.optString("raison")))
            }
            val cs = j.optJSONArray("courbe") ?: JSONArray()
            for (i in 0 until cs.length()) courbe.add(cs.optDouble(i, 0.0).toFloat())
            // Le processus a ete coupe pendant une session : on le note, la reprise se fait au checkpoint
            if (j.optBoolean("enCours", false)) {
                sessions.add(Session(j.optLong("debutSession", System.currentTimeMillis()), 0, 0, 0f, 0, "interrompue (coupure)"))
                enCours = false
                sauverInterne(ctx)
            }
        } catch (e: Exception) {
            android.util.Log.e("Astra", "stats : lecture", e)
        }
    }

    private fun sauverInterne(ctx: Context, debutSession: Long = 0L) {
        try {
            val j = JSONObject()
            j.put("pas", pasTotal)
            j.put("sessionsTotal", sessionsTotal)
            j.put("echantillon", echantillon)
            j.put("enCours", enCours)
            j.put("debutSession", debutSession)
            val ss = JSONArray()
            for (s in sessions.takeLast(30)) {
                ss.put(JSONObject().put("debut", s.debut).put("duree", s.duree).put("pas", s.pas)
                    .put("perte", s.perte.toDouble()).put("textes", s.textes).put("raison", s.raison))
            }
            j.put("sessions", ss)
            val cs = JSONArray()
            for (c in courbe.takeLast(80)) cs.put(c.toDouble())
            j.put("courbe", cs)
            val f = fichier(ctx)
            val tmp = File(f.parentFile, "stats.tmp")
            tmp.writeText(j.toString())
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        } catch (e: Exception) {
            android.util.Log.e("Astra", "stats : ecriture", e)
        }
    }

    @Synchronized
    fun sauver(ctx: Context, debutSession: Long = 0L) = sauverInterne(ctx, debutSession)

    @Synchronized
    fun point(perte: Float) {
        courbe.add(perte)
        while (courbe.size > 80) courbe.removeAt(0)
    }

    @Synchronized
    fun session(s: Session) {
        sessions.add(s)
        sessionsTotal++
        while (sessions.size > 30) sessions.removeAt(0)
    }

    @Synchronized
    fun instantane(): Triple<List<Session>, List<Float>, String> =
        Triple(sessions.toList(), courbe.toList(), echantillon)

    @Synchronized
    fun remettreAZero(ctx: Context) {
        pasTotal = 0L
        sessionsTotal = 0
        echantillon = ""
        enCours = false
        sessions.clear()
        courbe.clear()
        sauverInterne(ctx)
    }
}

/** Moteur d'auto-entrainement : sessions par mini-batches, ressources surveillees, reprise automatique. */
object Entrainement {
    private const val TAILLE_LOT = 8
    private const val PAS_CHECKPOINT = 25
    private const val MAX_MORCEAUX = 4

    private val verrou = AtomicBoolean(false)
    private var modele: Transformer? = null

    @Volatile var etat = "Inactif"
        private set
    @Volatile var pasSession = 0
        private set
    @Volatile var perteCourante = 0f
        private set
    @Volatile private var derniereActivite = 0L
    @Volatile private var dernierPlan = 0L

    val enCours: Boolean get() = verrou.get()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("astra", Context.MODE_PRIVATE)
    fun enPause(ctx: Context): Boolean = prefs(ctx).getBoolean("ent_pause", false)
    fun mettreEnPause(ctx: Context, oui: Boolean) {
        prefs(ctx).edit().putBoolean("ent_pause", oui).apply()
    }

    // ---------- ressources : batterie, chaleur, memoire, economie d'energie ----------

    private class Batterie(val pct: Int, val branche: Boolean, val tempDixiemes: Int)

    private fun batterie(ctx: Context): Batterie {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val niveau = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val echelle = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (niveau >= 0 && echelle > 0) niveau * 100 / echelle else 100
        val branche = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        return Batterie(pct, branche, temp)
    }

    /** Charge du processeur (/proc/loadavg) : au-dessus de 1,5 fois le nombre de coeurs, on laisse la place au reste. */
    private fun processeurSature(): Boolean {
        return try {
            val l1 = File("/proc/loadavg").readText().trim().split(" ")[0].toFloat()
            l1 > Runtime.getRuntime().availableProcessors() * 1.5f
        } catch (e: Exception) { false }
    }

    /** Raison de la pause, ou null si on peut s'entrainer. */
    private fun raisonPause(ctx: Context, enSession: Boolean, forcer: Boolean): String? {
        if (enPause(ctx)) return "pause manuelle"
        val b = batterie(ctx)
        if (b.tempDixiemes > 500) return "téléphone trop chaud"
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (Build.VERSION.SDK_INT >= 29 && pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                return "téléphone trop chaud"
            }
            if (!forcer && !b.branche && pm.isPowerSaveMode) return "mode économie d'énergie"
        } catch (e: Exception) { }
        if (!b.branche) {
            val seuil = if (forcer) 10 else if (enSession) 20 else 30
            if (b.pct < seuil) return "batterie faible (" + b.pct + " %)"
        }
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.lowMemory || mi.availMem < 200L * 1024L * 1024L) return "mémoire faible"
        } catch (e: Exception) { }
        if (!forcer && processeurSature()) return "processeur très sollicité"
        if (!forcer && System.currentTimeMillis() - derniereActivite < 15000L) return "Astra est utilisé"
        return null
    }

    // ---------- donnees, planification ----------

    /** Appele a chaque phrase envoyee a Astra : l'entrainement fait une pause pendant qu'on lui parle. */
    fun activite() {
        derniereActivite = System.currentTimeMillis()
    }

    fun nouvelleDonnee(ctx: Context) {
        if (verrou.get()) return
        val now = System.currentTimeMillis()
        if (now - dernierPlan < 30000L) return
        dernierPlan = now
        planifier(ctx, 5L)
    }

    /**
     * Planifie une session avec WorkManager : elle marche hors ligne et en arriere-plan quand Android
     * l'autorise, et un travail periodique la relance toute seule si elle a ete coupee.
     */
    fun planifier(ctx: Context, delaiSecondes: Long) {
        try {
            val wm = WorkManager.getInstance(ctx.applicationContext)
            val contraintes = Constraints.Builder().setRequiresBatteryNotLow(true).build()
            val unique = OneTimeWorkRequest.Builder(EntrainementWorker::class.java)
                .setConstraints(contraintes)
                .setInitialDelay(delaiSecondes, TimeUnit.SECONDS)
                .build()
            wm.enqueueUniqueWork("astra_entrainement", ExistingWorkPolicy.APPEND_OR_REPLACE, unique)
            val periodique = PeriodicWorkRequest.Builder(EntrainementWorker::class.java, 15, TimeUnit.MINUTES)
                .setConstraints(contraintes)
                .build()
            wm.enqueueUniquePeriodicWork("astra_entrainement_periodique", ExistingPeriodicWorkPolicy.KEEP, periodique)
        } catch (e: Exception) {
            android.util.Log.e("Astra", "entrainement : planification", e)
        }
    }

    /** Appele par le travail de fond : une session, puis on enchaine tant qu'il reste des donnees. */
    fun travail(ctx: Context, arret: () -> Boolean) {
        EntrainementStats.charger(ctx)
        if (Corpus.compter(ctx).aApprendre == 0) {
            if (!verrou.get()) etat = "Inactif"
            return
        }
        val r = session(ctx, 4 * 60_000L, false, arret)
        if (r == "temps" && !arret() && Corpus.compter(ctx).aApprendre > 0) planifier(ctx, 20L)
    }

    fun lancerMaintenant(ctx: Context): String {
        val app = ctx.applicationContext
        if (verrou.get()) return "L'entraînement est déjà en cours."
        if (Corpus.compter(app).aApprendre == 0) return "Il n'y a rien de nouveau à apprendre pour le moment."
        mettreEnPause(app, false)
        Thread {
            session(app, 10 * 60_000L, true) { false }
        }.start()
        return "Je lance l'entraînement."
    }

    fun reinitialiser(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            // On attend la fin d'une session eventuelle
            var essais = 0
            while (verrou.get() && essais < 100) {
                try { Thread.sleep(100) } catch (e: Exception) { }
                essais++
            }
            if (verrou.compareAndSet(false, true)) {
                try {
                    modele = null
                    Checkpoint.supprimer(app)
                    EntrainementStats.charger(app)
                    EntrainementStats.remettreAZero(app)
                    Corpus.toutReapprendre(app)
                    etat = "Modèle réinitialisé"
                } finally {
                    verrou.set(false)
                }
            }
        }.start()
    }

    // ---------- une session ----------

    /** Texte long : decoupe en morceaux de T-1 octets (MAX_MORCEAUX au plus) au lieu de perdre la fin. */
    private fun sequences(texte: String, m: Transformer): List<TfSequence> {
        val octets = texte.toByteArray(Charsets.UTF_8)
        val taille = m.T - 1
        if (octets.size <= taille) return listOf(sequence(texte, m))
        val res = ArrayList<TfSequence>()
        var i = 0
        while (i < octets.size && res.size < MAX_MORCEAUX) {
            val n = minOf(taille, octets.size - i)
            val tout = IntArray(n + 2)
            tout[0] = m.BOS
            for (k in 0 until n) tout[k + 1] = octets[i + k].toInt() and 0xFF
            tout[n + 1] = if (i + n < octets.size) (octets[i + n].toInt() and 0xFF) else m.BOS
            res.add(TfSequence(tout.copyOfRange(0, n + 1), tout.copyOfRange(1, n + 2)))
            i += n
        }
        return res
    }

    private fun sequence(texte: String, m: Transformer): TfSequence {
        val octets = texte.toByteArray(Charsets.UTF_8)
        val n = minOf(octets.size, m.T - 1)
        val tout = IntArray(n + 2)
        tout[0] = m.BOS
        for (i in 0 until n) tout[i + 1] = octets[i].toInt() and 0xFF
        tout[n + 1] = m.BOS
        return TfSequence(tout.copyOfRange(0, n + 1), tout.copyOfRange(1, n + 2))
    }

    /** Renvoie : "temps", "fini", "pause", "stop", "erreur" ou "deja". */
    private fun session(ctx: Context, maxMs: Long, forcer: Boolean, arret: () -> Boolean): String {
        if (!verrou.compareAndSet(false, true)) return "deja"
        val debut = System.currentTimeMillis()
        var pas = 0
        var somme = 0f
        var textes = 0
        var raison = "terminée"
        var code = "fini"
        var m: Transformer? = null
        try {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (e: Exception) { }
            EntrainementStats.charger(ctx)
            val a = modele ?: Checkpoint.charger(ctx) ?: Transformer()
            m = a
            modele = a
            EntrainementStats.enCours = true
            EntrainementStats.sauver(ctx, debut)
            pasSession = 0
            etat = "En cours"
            while (true) {
                if (arret()) { raison = "interrompue par Android"; code = "stop"; break }
                if (System.currentTimeMillis() - debut > maxMs) { raison = "durée maximale atteinte"; code = "temps"; break }
                val pause = raisonPause(ctx, true, forcer)
                if (pause != null) { raison = "pause : " + pause; code = "pause"; etat = "En pause : " + pause; break }
                val lot = Corpus.prochainLot(ctx, TAILLE_LOT)
                if (lot.isEmpty()) { raison = "tout est appris"; code = "fini"; break }
                val seqs = lot.flatMap { sequences(it.texte, a) }
                val t1 = System.nanoTime()
                val perte = a.pas(seqs)
                if (perte.isNaN() || perte.isInfinite()) {
                    // Calcul instable : on repart du dernier checkpoint sain
                    raison = "instabilité, retour au dernier checkpoint"
                    code = "erreur"
                    modele = null
                    m = null
                    break
                }
                Corpus.marquer(lot)
                pas++
                somme += perte
                textes += lot.size
                pasSession = pas
                perteCourante = perte
                if (pas % PAS_CHECKPOINT == 0) {
                    Checkpoint.ecrire(ctx, a)
                    Corpus.sauver(ctx)
                    EntrainementStats.point(somme / pas)
                    EntrainementStats.pasTotal = a.pasTotal
                    EntrainementStats.sauver(ctx, debut)
                }
                // Repos entre deux pas : le telephone ne chauffe pas et reste fluide
                val dt = (System.nanoTime() - t1) / 1_000_000L
                val repos = if (batterie(ctx).branche) dt * 15 / 100 else dt * 40 / 100
                Thread.sleep(repos.coerceIn(10L, 2000L))
            }
            val a2 = m
            if (a2 != null && pas > 0) {
                Checkpoint.ecrire(ctx, a2)
                Corpus.sauver(ctx)
                EntrainementStats.point(somme / pas)
                EntrainementStats.pasTotal = a2.pasTotal
                if (pas >= 5) {
                    try { EntrainementStats.echantillon = a2.generer("", 80, 0.8f) } catch (e: Exception) { }
                }
            }
        } catch (e: Throwable) {
            android.util.Log.e("Astra", "entrainement : session", e)
            raison = "erreur : " + e.javaClass.simpleName
            code = "erreur"
            modele = null
        } finally {
            try {
                if (pas > 0 || code == "erreur") {
                    EntrainementStats.session(EntrainementStats.Session(debut, ((System.currentTimeMillis() - debut) / 1000L).toInt(),
                        pas, if (pas > 0) somme / pas else 0f, textes, raison))
                }
                EntrainementStats.enCours = false
                EntrainementStats.sauver(ctx)
                Corpus.sauver(ctx)
            } catch (e: Throwable) { }
            if (code != "pause") etat = if (code == "erreur") "Erreur : " + raison else "Inactif"
            verrou.set(false)
        }
        return code
    }

    // ---------- etat parle et commandes vocales ----------

    fun resume(ctx: Context): String {
        val c = Corpus.compter(ctx)
        val pct = if (c.total > 0) c.appris * 100 / c.total else 0
        val e = if (verrou.get()) "L'entraînement est en cours." else if (enPause(ctx)) "L'entraînement est en pause."
        else if (c.aApprendre > 0) "Des textes attendent d'être appris." else "Tout est à jour."
        return "J'ai " + c.total + " textes, " + pct + " pour cent appris. " + e
    }

    /** Commandes vocales hors ligne : ouvrir la section, lancer, mettre en pause, reprendre, donner l'etat. */
    fun commande(ctx: Context, texte: String): String? {
        val t = Normaliser.nettoyer(texte)
        if (t.isEmpty() || t.split(" ").size > 9) return null
        val app = ctx.applicationContext
        if (Regex("^entraine toi").containsMatchIn(t)) return lancerMaintenant(app)
        if (!t.contains("entrainement")) return null
        return when {
            Regex("\\b(ou en est|etat|progression|avancement|comment va|ca en est ou)\\b").containsMatchIn(t) -> resume(app)
            Regex("\\b(arrete|arreter|stoppe|stopper|stop|pause|suspends|suspendre)\\b").containsMatchIn(t) -> {
                mettreEnPause(app, true)
                "L'entraînement est en pause."
            }
            Regex("\\b(reprends|reprendre|relance|relancer|reactive|reactiver)\\b").containsMatchIn(t) -> {
                mettreEnPause(app, false)
                planifier(app, 2L)
                "Je reprends l'entraînement."
            }
            Regex("\\b(lance|lancer|demarre|demarrer|commence|commencer)\\b").containsMatchIn(t) -> lancerMaintenant(app)
            else -> {
                if (EntrainementFenetre.ouvrir(app)) "J'ouvre l'entraînement IA."
                else "Autorise d'abord l'affichage par-dessus les autres applications, puis redis-le."
            }
        }
    }
}
