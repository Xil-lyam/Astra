package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.File

// Memoire des phrases : phrase nettoyee -> outil + parametres, apprise quand l'IA l'a deja traitee avec succes.
object Appris {
    // Appris et rejoues directement.
    private val SURS = setOf(
        "lampe", "minuteur", "alarme", "heure_date", "batterie", "volume", "volume_reglage", "luminosite",
        "wifi_bluetooth", "capture_ecran", "prendre_photo", "prendre_video", "musique_controle", "musique_jouer",
        "ouvrir_appli", "recherche_web", "transparence_fenetres", "fenetres_taille", "scanner_camera",
        // appel (garde sa confirmation habituelle), questions, memoire, lecture
        "appeler", "demander_chatgpt", "demander_claude", "etat_claude", "retenir", "lire_messages",
        "montrer_photos", "fermer_photos", "vues_statut_whatsapp"
    )
    // Appris, mais relus a voix haute : Astra attend « oui » avant d'envoyer.
    private val ENVOIS = setOf("envoyer_whatsapp", "envoyer_message", "envoyer_sms", "partager_photo")

    private val OUI = setOf("oui", "ok", "vas y", "confirme", "d accord", "go", "envoie", "yes")
    private val NON = setOf("non", "annule", "laisse tomber", "pas maintenant")
    private val ANNULER = setOf(
        "ce n est pas ca", "c est pas ca", "pas ca", "non pas ca", "ce n est pas ce que j ai dit", "oublie ca", "oublie cette regle"
    )
    private val TOUT = setOf(
        "oublie tout ce que tu as appris", "efface ce que tu as appris", "efface tout ce que tu as appris", "reinitialise ton apprentissage"
    )

    // ERREURS : phrases où Astra s'est trompée. On ne les réapprend plus avec le même outil.
    private val ANNULER_RX = Regex("^(pas ca|ce n est pas|c est pas|tu t es trompe|c est faux|mauvais)")
    private val CORRECTION = Regex("^(non$|non |pas ca|ce n est pas|c est pas|tu t es trompe|tu te trompes|mauvais|c est faux|j ai pas dit|je n ai pas dit|j ai jamais dit|pas du tout|c etait pas)")
    private var derIA: String? = null
    private var derIAT = 0L
    private var derIAOutil: String? = null
    private var corrigerCle: String? = null
    private var corrigerT = 0L
    private var cacheErr: JSONObject? = null

    private fun erreurs(ctx: Context): JSONObject {
        cacheErr?.let { return it }
        val j = try {
            val f = File(ctx.filesDir, "erreurs.json")
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
        cacheErr = j
        return j
    }

    private fun noterErreur(ctx: Context, cle: String, outil: String) {
        if (cle.length < 3) return
        val j = erreurs(ctx)
        j.put(cle, if (outil.isEmpty()) "*" else outil)
        try { File(ctx.filesDir, "erreurs.json").writeText(j.toString()) } catch (e: Exception) { }
        Journal.ajouter("[erreur retenue] " + cle)
    }

    private var dernierCle: String? = null
    private var dernierT = 0L
    private var contexte: Context? = null
    private var cache: JSONObject? = null
    private var attOutil: String? = null
    private var attArgs: JSONObject? = null
    private var attT = 0L

    private fun fichier(ctx: Context) = File(ctx.filesDir, "appris.json")

    private fun charger(ctx: Context): JSONObject {
        cache?.let { return it }
        val j = try {
            val f = fichier(ctx)
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
        cache = j
        return j
    }

    private fun sauver(ctx: Context, j: JSONObject) {
        try { fichier(ctx).writeText(j.toString()) } catch (e: Exception) { }
    }

    private fun faut_confirmer(outil: String, args: JSONObject): Boolean = when (outil) {
        "envoyer_whatsapp", "envoyer_message", "envoyer_sms" -> args.optString("message").isNotBlank()
        "partager_photo" -> args.optString("contact").isNotBlank() && args.optString("appli").isNotBlank()
        else -> false
    }

    private fun question(outil: String, args: JSONObject): String {
        val c = args.optString("contact")
        val m = args.optString("message")
        return when (outil) {
            "envoyer_whatsapp" -> "J'envoie « " + m + " » à " + c + " sur WhatsApp. Dis oui pour confirmer."
            "envoyer_message" -> "J'envoie « " + m + " » à " + c + " sur Messenger. Dis oui pour confirmer."
            "envoyer_sms" -> "J'envoie « " + m + " » à " + c + " par SMS. Dis oui pour confirmer."
            else -> "J'envoie la photo à " + c + " sur " + args.optString("appli") + ". Dis oui pour confirmer."
        }
    }

    // Prepare un envoi : Astra le relit et attend « oui » (gere par chercher).
    fun confirmer(outil: String, args: JSONObject): String {
        attOutil = outil
        attArgs = args
        attT = System.currentTimeMillis()
        return question(outil, args)
    }

    // Appele avant l'IA : retourne la reponse si la phrase est connue, null sinon.
    fun chercher(ctx: Context, texte: String): String? {
        contexte = ctx.applicationContext
        val cle = Normaliser.nettoyer(texte)
        val now = System.currentTimeMillis()
        val ao = attOutil
        if (ao != null) {
            val aa = attArgs ?: JSONObject()
            val frais = now - attT < 20000L
            attOutil = null
            attArgs = null
            if (frais) {
                if (cle in OUI) return Agent.faire(ctx, ao, aa)
                if (cle in NON) return "D'accord, j'annule."
            }
        }
        if (cle.isEmpty()) return null
        val j = charger(ctx)
        val recent = dernierCle != null && now - dernierT < 120000L
        if (cle in TOUT) {
            val vide = JSONObject()
            cache = vide
            sauver(ctx, vide)
            Gabarits.vider(ctx)
            dernierCle = null
            return "J'ai tout oublié de ce que j'avais appris."
        }
        if ((cle in ANNULER || ANNULER_RX.containsMatchIn(cle)) && recent) {
            val c = dernierCle!!
            noterErreur(ctx, c, j.optJSONObject(c)?.optString("outil") ?: "")
            if (c.startsWith("gabarit:")) {
                Gabarits.oublier(ctx, c.removePrefix("gabarit:"))
            } else {
                j.remove(c)
                sauver(ctx, j)
            }
            dernierCle = null
            return "D'accord, j'oublie cette règle. Dis-moi ce que tu voulais."
        }
        // Correction juste après une action de l'IA : on retient l'erreur, l'IA refait avec la correction.
        val dIA = derIA
        if (CORRECTION.containsMatchIn(cle) && dIA != null && now - derIAT < 120000L) {
            noterErreur(ctx, dIA, derIAOutil ?: "")
            corrigerCle = dIA
            corrigerT = now
            derIA = null
        }
        val e = j.optJSONObject(cle)
        val outil: String
        val args: JSONObject
        if (e != null) {
            dernierCle = cle
            dernierT = now
            outil = e.optString("outil")
            args = e.optJSONObject("args") ?: JSONObject()
        } else {
            val g = Gabarits.trouver(ctx, texte) ?: return null
            dernierCle = "gabarit:" + g.id
            dernierT = now
            outil = g.outil
            args = g.args
        }
        if (outil in ENVOIS && faut_confirmer(outil, args)) {
            attOutil = outil
            attArgs = args
            attT = now
            return question(outil, args)
        }
        return Agent.faire(ctx, outil, args)
    }

    // Appele apres une action reussie de l'IA (un seul outil).
    fun apprendre(texte: String, outil: String, args: JSONObject, resultat: String) {
        val ctx = contexte ?: return
        val cleN = Normaliser.nettoyer(texte)
        val interdit = erreurs(ctx).optString(cleN)
        if (interdit.isNotEmpty() && (interdit == outil || interdit == "*")) { derIA = null; return }
        derIA = cleN
        derIAOutil = outil
        try { Moi.apprendre(ctx, cleN, outil) } catch (e: Exception) { }
        derIAT = System.currentTimeMillis()
        val ck = corrigerCle
        if (ck != null && System.currentTimeMillis() - corrigerT < 120000L) {
            corrigerCle = null
            if (outil in SURS && outil != "recherche_web" && outil != "appeler" &&
                !Regex("\\d").containsMatchIn(ck) && ck.length in 4..120) {
                val j2 = charger(ctx)
                if (!j2.has(ck)) {
                    j2.put(ck, JSONObject().put("outil", outil).put("args", JSONObject(args.toString())))
                    sauver(ctx, j2)
                    Journal.ajouter("[appris] correction retenue : " + ck + " -> " + outil)
                }
            }
        }
        if (outil !in SURS && outil !in ENVOIS) return
        // PRUDENT : on n'apprend pas les actions risquées ni les phrases douteuses.
        if (outil == "recherche_web" || outil == "appeler") return
        if (Regex("\\d").containsMatchIn(texte)) return
        if (Regex("\\b(non|pas ca|pas ça|je voulais dire|laisse tomber)\\b", RegexOption.IGNORE_CASE).containsMatchIn(texte)) return
        if (outil in ENVOIS) {
            val r = resultat.lowercase()
            if (outil == "partager_photo") {
                if (args.optBoolean("discussion_actuelle", false) || args.optString("contact").isBlank() || args.optString("appli").isBlank()) return
            } else if (!(r.contains("envoyé") && !r.contains(" pas "))) {
                return
            }
        }
        val cle = Normaliser.nettoyer(texte)
        if (cle.length < 4 || cle.length > 120) return
        val j = charger(ctx)
        if (j.has(cle) || j.length() >= 500) return
        j.put(cle, JSONObject().put("outil", outil).put("args", JSONObject(args.toString())))
        sauver(ctx, j)
        dernierCle = cle
        dernierT = System.currentTimeMillis()
        Journal.ajouter("[appris] nouvelle règle : " + cle + " -> " + outil)
        Gabarits.apprendre(ctx, texte, outil, args)
    }
}
