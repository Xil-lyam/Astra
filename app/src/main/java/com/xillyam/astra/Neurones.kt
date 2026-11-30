package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Random

// Petit reseau de neurones local (MLP : entree hachee -> 24 neurones -> outils).
// Entraine sur appris.json, poids gardes dans neurones.bin : il continue d'apprendre au fil des mois.
// N'agit que pour des outils sans risque, avec une forte probabilite et une phrase apprise proche.
object Neurones {
    const val SEUIL = 0.85
    const val SIM_MIN = 0.5
    private const val MIN_EXEMPLES = 8
    private const val D = 2048
    private const val H = 24
    private const val LR = 0.05f
    private val SUR = setOf("lampe", "batterie", "heure_date", "capture_ecran")

    private fun s(o: String, a: String, vararg ph: String): List<Triple<String, String, String>> = ph.map { Triple(o, a, it) }

    // Exemples integres : il demarre avec de la matiere, puis apprend de appris.json.
    private val SEED: List<Triple<String, String, String>> =
        s("lampe", "{\"allumer\":true}", "allume la lampe", "allume la torche", "allume la lampe torche",
            "mets la lampe", "active la torche", "allume la lumiere", "allume le flash", "allume la lampe de poche",
            "mets la lumiere", "allume ma lampe", "allume moi la torche", "peux tu allumer la lampe",
            "active la lampe torche", "allumer la torche", "mets la torche") +
        s("lampe", "{\"allumer\":false}", "eteins la lampe", "eteins la torche", "coupe la lampe", "coupe la torche",
            "eteins la lumiere", "desactive la lampe", "arrete la lampe", "eteins le flash", "eteins ma lampe",
            "stop la lampe", "peux tu eteindre la lampe", "eteins la lampe torche", "eteindre la torche",
            "desactive la torche", "ferme la torche") +
        s("batterie", "{}", "quel est le niveau de la batterie", "combien il reste de batterie",
            "il me reste combien de batterie", "niveau de batterie", "batterie restante",
            "quel pourcentage de batterie", "ma batterie est a combien", "etat de la batterie",
            "la batterie est a combien", "combien de batterie", "dis moi la batterie", "donne moi la batterie",
            "ou en est ma batterie", "combien de pourcent de batterie", "quelle est ma batterie") +
        s("autre", "{}", "joue de la musique", "allume la musique", "mets de la musique", "mets la musique",
            "passe a la chanson suivante", "monte le volume", "baisse le volume", "mets le volume a fond",
            "coupe le son", "appelle maman", "appelle mon frere", "envoie un message a paul", "ecris un message",
            "ouvre whatsapp", "ouvre youtube", "ouvre la galerie", "prends une photo", "prends un selfie",
            "lance une video", "filme moi", "mets un minuteur de cinq minutes", "reveille moi demain matin",
            "regle une alarme", "allume le wifi", "eteins le wifi", "active le bluetooth", "desactive le bluetooth",
            "mets le mode avion", "augmente la luminosite", "baisse la luminosite", "cherche sur internet",
            "raconte moi une blague", "quel temps fait il demain", "calcule deux plus deux",
            "traduis bonjour en anglais", "ouvre la camera", "lis mes messages", "reduis la fenetre",
            "agrandis la fenetre", "allume l ecran",
            "mets une alarme pour sept heures", "reveille moi a sept heures", "mets un minuteur pour dix minutes") +
        s("heure_date", "{}", "quelle heure est il", "il est quelle heure", "donne moi l heure", "dis moi l heure",
            "quelle heure il est", "quel jour sommes nous", "on est quel jour", "quelle est la date",
            "quelle est la date d aujourd hui", "c est quel jour aujourd hui", "dis moi la date",
            "donne moi la date", "quelle date on est", "l heure s il te plait") +
        s("capture_ecran", "{}", "fais une capture d ecran", "prends une capture d ecran", "capture l ecran",
            "fais un screenshot", "prends un screenshot", "capture d ecran", "fais moi une capture d ecran",
            "prends une capture", "screenshot de l ecran", "peux tu faire une capture d ecran")

    private val KW = mapOf(
        "lampe" to listOf("lampe", "torche", "lumiere", "flash", "lanterne", "eclaire"),
        "batterie" to listOf("batterie", "pile", "pourcentage", "pourcent", "autonomie", "charge"),
        "heure_date" to listOf("heure", "date", "jour"),
        "capture_ecran" to listOf("capture", "screenshot")
    )
    private val ON = setOf("allume", "allumer", "allumes", "allumez", "mets", "met", "mettre", "active", "activer")
    private val OFF = setOf("eteins", "eteindre", "eteint", "eteignez", "coupe", "couper", "desactive",
        "desactiver", "arrete", "arreter", "ferme", "fermer", "stop")

    private fun motCle(outil: String, t: List<String>): Boolean {
        val kws = KW[outil] ?: return false
        return t.any { w -> kws.any { k -> w == k || (Phonetique.cle(k).length >= 4 && Phonetique.cle(w) == Phonetique.cle(k)) } }
    }

    private fun lampeArgs(t: List<String>): JSONObject? {
        val on = t.any { it in ON }
        val off = t.any { it in OFF }
        if (on == off) return null
        return JSONObject().put("allumer", on)
    }

    private class Ex(val outil: String, val args: JSONObject, val mots: Set<String>, val traits: IntArray)

    private var classes = ArrayList<String>()
    private var w1 = FloatArray(D * H)
    private var b1 = FloatArray(H)
    private var w2 = FloatArray(0)
    private var b2 = FloatArray(0)
    private var nbVus = 0
    private var marque = -1L
    private var charge = false
    private var exemples: List<Ex> = emptyList()
    private var vocab: Set<String> = emptySet()
    private val rnd = Random(42)

    private fun initPoids() {
        classes = ArrayList()
        w1 = FloatArray(D * H) { (rnd.nextFloat() - 0.5f) * 0.2f }
        b1 = FloatArray(H) { 0.1f }
        w2 = FloatArray(0)
        b2 = FloatArray(0)
        nbVus = 0
    }

    private fun fichierPoids(ctx: Context) = File(ctx.filesDir, "neurones.bin")

    private fun lire(ctx: Context) {
        try {
            val f = fichierPoids(ctx)
            if (!f.exists()) return
            DataInputStream(f.inputStream().buffered()).use { fl ->
                if (fl.readInt() != 1 || fl.readInt() != D || fl.readInt() != H) return
                val vus = fl.readInt()
                val c = fl.readInt()
                val cl = ArrayList<String>()
                for (i in 0 until c) cl.add(fl.readUTF())
                val a = FloatArray(D * H) { fl.readFloat() }
                val b = FloatArray(H) { fl.readFloat() }
                val x = FloatArray(c * H) { fl.readFloat() }
                val y = FloatArray(c) { fl.readFloat() }
                classes = cl; w1 = a; b1 = b; w2 = x; b2 = y; nbVus = vus
            }
        } catch (e: Exception) { initPoids() }
    }

    private fun sauver(ctx: Context) {
        try {
            DataOutputStream(fichierPoids(ctx).outputStream().buffered()).use { o ->
                o.writeInt(1); o.writeInt(D); o.writeInt(H)
                o.writeInt(nbVus); o.writeInt(classes.size)
                for (c in classes) o.writeUTF(c)
                for (x in w1) o.writeFloat(x)
                for (x in b1) o.writeFloat(x)
                for (x in w2) o.writeFloat(x)
                for (x in b2) o.writeFloat(x)
            }
        } catch (e: Exception) { }
    }

    private fun traits(t: List<String>): IntArray {
        val s = HashSet<Int>()
        fun h(x: String) { s.add((x.hashCode() and 0x7fffffff) % D) }
        for (i in t.indices) {
            h("w:" + t[i])
            h("p:" + Phonetique.cle(t[i]))
            if (i + 1 < t.size) h("b:" + t[i] + "_" + t[i + 1])
            val w = "^" + t[i] + "\$"
            for (k in 0..(w.length - 3)) h("c:" + w.substring(k, k + 3))
        }
        return s.toIntArray()
    }

    private fun classe(nom: String): Int {
        val i = classes.indexOf(nom)
        if (i >= 0) return i
        classes.add(nom)
        val c = classes.size
        val nw = w2.copyOf(c * H)
        for (k in (c - 1) * H until c * H) nw[k] = (rnd.nextFloat() - 0.5f) * 0.2f
        w2 = nw
        b2 = b2.copyOf(c)
        return c - 1
    }

    private fun avant(f: IntArray, hid: FloatArray, p: FloatArray) {
        for (j in 0 until H) hid[j] = b1[j]
        for (i in f) {
            val o = i * H
            for (j in 0 until H) hid[j] += w1[o + j]
        }
        for (j in 0 until H) if (hid[j] < 0f) hid[j] = 0f
        val c = classes.size
        var mx = -1.0e9f
        for (k in 0 until c) {
            var z = b2[k]
            val o = k * H
            for (j in 0 until H) z += w2[o + j] * hid[j]
            p[k] = z
            if (z > mx) mx = z
        }
        var somme = 0f
        for (k in 0 until c) {
            p[k] = Math.exp((p[k] - mx).toDouble()).toFloat()
            somme += p[k]
        }
        for (k in 0 until c) p[k] /= somme
    }

    private fun pas(f: IntArray, cible: Int) {
        val c = classes.size
        val hid = FloatArray(H)
        val p = FloatArray(c)
        avant(f, hid, p)
        val dh = FloatArray(H)
        for (k in 0 until c) {
            val dz = p[k] - (if (k == cible) 1f else 0f)
            val o = k * H
            for (j in 0 until H) {
                dh[j] += dz * w2[o + j]
                w2[o + j] -= LR * dz * hid[j]
            }
            b2[k] -= LR * dz
        }
        for (j in 0 until H) if (hid[j] <= 0f) dh[j] = 0f
        for (i in f) {
            val o = i * H
            for (j in 0 until H) w1[o + j] -= LR * dh[j]
        }
        for (j in 0 until H) b1[j] -= LR * dh[j]
    }

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        val u = a.union(b).size
        return if (u == 0) 0.0 else a.intersect(b).size.toDouble() / u
    }

    private fun preparer(ctx: Context) {
        val f = File(ctx.filesDir, "appris.json")
        val fe = File(ctx.filesDir, "enrichi.json")
        val m = (if (f.exists()) f.lastModified() + f.length() else 0L) + (if (fe.exists()) fe.lastModified() + fe.length() else 0L)
        if (charge && m == marque) return
        if (!charge) { initPoids(); lire(ctx); charge = true }
        marque = m
        val l = ArrayList<Ex>()
        try {
            if (f.exists()) {
                val j = JSONObject(f.readText())
                val ks = j.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val o = j.optJSONObject(k) ?: continue
                    val outil = o.optString("outil")
                    if (outil.isEmpty()) continue
                    val mots = Texte.mots(k)
                    if (mots.isEmpty()) continue
                    val args = JSONObject(o.optJSONObject("args")?.toString() ?: "{}")
                    l.add(Ex(outil, args, mots.toSet(), traits(mots)))
                }
            }
        } catch (e: Exception) { }
        for ((o, a, ph) in SEED) {
            val mots = Texte.mots(ph)
            if (mots.isNotEmpty() && l.none { it.outil == o && it.mots == mots.toSet() })
                l.add(Ex(o, JSONObject(a), mots.toSet(), traits(mots)))
        }
        try {
            if (fe.exists()) {
                val je = JSONObject(fe.readText())
                val ke = je.keys()
                while (ke.hasNext()) {
                    val k = ke.next()
                    val outil = k.substringBefore("|")
                    val arr = je.optJSONArray(k) ?: continue
                    val attendu: Boolean? = if (outil == "lampe") k.substringAfter("|") == "true" else null
                    for (i in 0 until arr.length()) {
                        val mots = Texte.mots(arr.optString(i))
                        if (mots.isEmpty() || !motCle(outil, mots)) continue
                        val args: JSONObject
                        if (attendu != null) {
                            val a = lampeArgs(mots) ?: continue
                            if (a.optBoolean("allumer") != attendu) continue
                            args = a
                        } else {
                            args = JSONObject()
                        }
                        if (l.none { it.outil == outil && it.mots == mots.toSet() })
                            l.add(Ex(outil, args, mots.toSet(), traits(mots)))
                    }
                }
            }
        } catch (e: Exception) { }
        exemples = l
        val v = HashSet<String>()
        for (e in l) v.addAll(e.mots)
        vocab = v
        // Apprentissage efface (« oublie tout ») : on repart de zero.
        if (l.size < nbVus) initPoids()
        if (l.size < MIN_EXEMPLES) return
        for (e in l) classe(e.outil)
        val tours = Math.max(3, Math.min(40, 4000 / l.size))
        for (t in 0 until tours) {
            for (i in l.indices.shuffled(rnd)) pas(l[i].traits, classes.indexOf(l[i].outil))
        }
        nbVus = l.size
        sauver(ctx)
    }

    private fun interdit(ctx: Context, texte: String, outil: String): Boolean = try {
        val f = File(ctx.filesDir, "erreurs.json")
        if (!f.exists()) false else {
            val e = JSONObject(f.readText()).optString(Normaliser.nettoyer(texte))
            e.isNotEmpty() && (e == outil || e == "*")
        }
    } catch (e: Exception) { false }

    @Synchronized
    fun essayer(ctx: Context, texte: String): String? {
        if (Regex("\\d").containsMatchIn(texte)) return null
        preparer(ctx)
        val ex = exemples
        if (ex.size < MIN_EXEMPLES || classes.size < 2) return null
        val t = Texte.mots(texte)
        if (t.isEmpty()) return null
        val connus = t.filter { it in vocab }
        if (connus.isEmpty() || connus.size * 2 < t.size) return null
        val hid = FloatArray(H)
        val p = FloatArray(classes.size)
        avant(traits(t), hid, p)
        var b = 0
        for (k in p.indices) if (p[k] > p[b]) b = k
        val best = classes[b]
        val pr = p[b].toDouble()
        if (best !in SUR || pr < SEUIL) return null
        if (!motCle(best, t)) return null
        if (interdit(ctx, texte, best)) return null
        val ts = t.toSet()
        var proche: Ex? = null
        var sim = 0.0
        for (e in ex) {
            if (e.outil != best) continue
            val s = jaccard(ts, e.mots)
            if (s > sim) { sim = s; proche = e }
        }
        if (proche == null || sim < SIM_MIN) return null
        Journal.ajouter("[neurones] " + best + " p=" + (Math.round(pr * 100) / 100.0) + " sim=" + (Math.round(sim * 100) / 100.0))
        val argsF: JSONObject = if (best == "lampe") (lampeArgs(t) ?: return null) else JSONObject(proche.args.toString())
        return Agent.faire(ctx, best, argsF)
    }
}
