package com.xillyam.astra

import android.content.Context
import android.content.Intent
import java.util.Locale

object Messagerie {
    @Volatile var etape = 0
    @Volatile var t = 0L
    private var contact = ""
    private var message = ""
    private var sms = false

    fun annuler() { etape = 0; contact = ""; message = ""; sms = false }

    fun demarrer(ctx: Context, c: String, m: String, parSms: Boolean = false): String {
        if (c.isBlank()) return "À qui dois-je écrire ?"
        sms = parSms
        contact = if (parSms) c.trim() else Noms.exact(ctx, c.trim())
        t = System.currentTimeMillis()
        if (m.isBlank()) {
            message = ""
            etape = 1
            return "Que veux-tu écrire à " + contact + " ?"
        }
        message = m.trim()
        etape = 2
        return "Je lui écris : " + message + ". J'envoie ?"
    }

    private fun lancer(ctx: Context): Boolean {
        val pm = ctx.packageManager
        val i = pm.getLaunchIntentForPackage("com.facebook.orca")
            ?: pm.getLaunchIntentForPackage("com.facebook.mlite")
            ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        return true
    }

    fun suite(ctx: Context, texte: String, fin: (String) -> Unit): String {
        val b = texte.lowercase(Locale.FRENCH)
        t = System.currentTimeMillis()
        if (Regex("\\b(annule|annuler|laisse tomber|oublie)\\b").containsMatchIn(b)) {
            annuler()
            return "D'accord, j'annule."
        }
        if (etape == 1) {
            message = texte.trim()
            etape = 2
            return "Je lui écris : " + message + ". J'envoie ?"
        }
        if (Regex("\\b(oui|okay|ok|envoie|envoi|confirme|vas-y|d'accord|go)\\b").containsMatchIn(b)) {
            val c = contact
            val m = message
            if (sms) {
                etape = 0
                Thread {
                    val r = try { Sms.envoyer(ctx, c, m) } catch (e: Exception) { "Je n'ai pas pu envoyer le SMS." }
                    try { if (r.contains("envoyé") && !r.contains(" pas ")) { Memoire.compter(ctx, c, "SMS"); Effacer.noter("SMS", c, m) } } catch (e: Exception) { }
                    fin(r)
                }.start()
                return "J'envoie."
            }
            val acc = AstraAccess.instance
            if (acc == null) {
                annuler()
                return "Il faut activer l'accessibilité d'Astra dans les paramètres."
            }
            if (!lancer(ctx)) {
                annuler()
                return "Messenger n'est pas installé."
            }
            etape = 0
            Thread {
                val r = try { acc.envoyer(c, m) } catch (e: Exception) { "Je n'ai pas pu envoyer le message." }
                fin(r)
            }.start()
            return "J'envoie."
        }
        if (Regex("\\b(non|change|modifie|autre|refais)\\b").containsMatchIn(b)) {
            etape = 1
            return "Que veux-tu écrire à " + contact + " ?"
        }
        return "J'envoie le message à " + contact + " ? Dis oui ou non."
    }
}
