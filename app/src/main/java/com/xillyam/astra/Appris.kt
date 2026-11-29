package com.xillyam.astra

import android.content.Context
import org.json.JSONObject
import java.io.File

// Memoire des phrases : phrase nettoyee -> outil + parametres, apprise quand l'IA l'a deja traitee avec succes.
object Appris {
    // Seuls les outils sans risque et sans contexte sont appris (jamais messages, appels, photos envoyees, questions...).
    private val SURS = setOf(
        "lampe", "minuteur", "alarme", "heure_date", "batterie", "volume", "volume_reglage", "luminosite",
        "wifi_bluetooth", "capture_ecran", "prendre_photo", "prendre_video", "musique_controle", "musique_jouer",
        "ouvrir_appli", "recherche_web", "transparence_fenetres", "fenetres_taille"
    )
    private val ANNULER = setOf(
        "ce n est pas ca", "c est pas ca", "pas ca", "non pas ca", "ce n est pas ce que j ai dit", "oublie ca", "oublie cette regle"
    )
    private val TOUT = setOf(
        "oublie tout ce que tu as appris", "efface ce que tu as appris", "efface tout ce que tu as appris", "reinitialise ton apprentissage"
    )

    private var dernierCle: String? = null
    private var dernierT = 0L
    private var contexte: Context? = null
    private var cache: JSONObject? = null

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

    // Appele avant l'IA : retourne la reponse si la phrase est connue, null sinon.
    fun chercher(ctx: Context, texte: String): String? {
        contexte = ctx.applicationContext
        val cle = Normaliser.nettoyer(texte)
        if (cle.isEmpty()) return null
        val j = charger(ctx)
        val recent = dernierCle != null && System.currentTimeMillis() - dernierT < 120000L
        if (cle in TOUT) {
            cache = JSONObject()
            sauver(ctx, cache!!)
            dernierCle = null
            return "J'ai tout oublié de ce que j'avais appris."
        }
        if (cle in ANNULER && recent) {
            val c = dernierCle!!
            j.remove(c)
            sauver(ctx, j)
            dernierCle = null
            return "D'accord, j'oublie cette règle."
        }
        val e = j.optJSONObject(cle) ?: return null
        dernierCle = cle
        dernierT = System.currentTimeMillis()
        val args = e.optJSONObject("args") ?: JSONObject()
        return Agent.faire(ctx, e.optString("outil"), args)
    }

    // Appele apres une action reussie de l'IA (un seul outil).
    fun apprendre(texte: String, outil: String, args: JSONObject) {
        val ctx = contexte ?: return
        if (outil !in SURS) return
        val cle = Normaliser.nettoyer(texte)
        if (cle.length < 4 || cle.length > 80) return
        val j = charger(ctx)
        if (j.has(cle) || j.length() >= 500) return
        j.put(cle, JSONObject().put("outil", outil).put("args", JSONObject(args.toString())))
        sauver(ctx, j)
        dernierCle = cle
        dernierT = System.currentTimeMillis()
        Journal.ajouter("[appris] nouvelle règle : " + cle + " -> " + outil)
    }
}
