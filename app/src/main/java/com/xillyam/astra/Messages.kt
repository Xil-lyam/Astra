package com.xillyam.astra

import android.content.Context
import org.json.JSONObject

// Ordres « ecris ... sur <appli> a <contact> » dans plusieurs ordres de mots, sans IA.
object Messages {
    private val OPT = RegexOption.IGNORE_CASE
    private val appelDebut = Regex("^(?:astr|ostra|hastra|aster|estra|asra|ahstra|hastr)\\w*[ ,.!?:;]+", OPT)
    private val politesse = Regex("^(?:(?:s'il te pla[iî]t|s'il vous pla[iî]t|stp|svp|peux-tu|peux tu|tu peux|pourrais-tu|pourrais tu|tu pourrais|je veux|je voudrais|j'aimerais|maintenant|ok|alors|bon|et)[ ,.!?:;]+)+", OPT)
    private val interdits = Regex("\\b(photos?|images?|vid[eé]os?|fichiers?|documents?|statuts?|captures?|position|vocal|vocaux|audio)\\b", OPT)
    private val verbe = Regex("^(?:envoie|envoyer|[eé]cris|[eé]crire)(?:-moi)?\\s+(?:(?:un|le|ce)\\s+)?(?:message|sms|texto|mot)?\\s*", OPT)
    private val appli = Regex("\\b(?:sur|par|via|avec|en)\\s+(whatsapp|watsap|whatsap|ouatsap|whats app|what's app|messenger|messager|sms|texto)\\b", OPT)
    private val commenceA = Regex("^[àa]\\s+(.+)$", setOf(OPT, RegexOption.DOT_MATCHES_ALL))
    private val dernierA = Regex("^(.+)\\s[àa]\\s+(.+)$", setOf(OPT, RegexOption.DOT_MATCHES_ALL))
    private val preMsg = Regex("^(?:que\\s+|qu'|pour dire\\s+|pour lui dire\\s+|lui dire\\s+|dire\\s+)", OPT)
    private const val BORDS = " ,:;-\"«»"

    private fun nom(x: String): String? {
        val c = x.trim { it in BORDS }
        if (c.isEmpty() || c.length > 40) return null
        if (c.split(Regex("\\s+")).size > 3) return null
        return c
    }

    private fun texteMsg(x: String): String? {
        val t = preMsg.replace(x.trim { it in BORDS }, "").trim { it in BORDS }
        if (t.isEmpty() || t.length > 300) return null
        return t
    }

    fun traiter(ctx: Context, texte: String): String? {
        var s = texte.replace('’', '\'').replace('‘', '\'').trim()
        s = appelDebut.replace(s, "")
        s = politesse.replace(s, "")
        if (attContact.isNotEmpty() && System.currentTimeMillis() - attT < 30000L) {
            val rep = Regex("^(?:sur |par |en |via )?(whatsapp|watsap|whatsap|ouatsap|whats app|what's app|messenger|messager|sms|texto)[ .!?]*$", OPT).find(s)
            if (rep != null) {
                val c = attContact
                val mm = attMessage
                attContact = ""
                attMessage = ""
                val outil = when (rep.groupValues[1].lowercase()) {
                    "messenger", "messager" -> "envoyer_message"
                    "sms", "texto" -> "envoyer_sms"
                    else -> "envoyer_whatsapp"
                }
                return Appris.confirmer(outil, JSONObject().put("contact", c).put("message", mm))
            }
        }
        if (interdits.containsMatchIn(s)) return null
        val v = verbe.find(s) ?: return null
        val r = s.substring(v.range.last + 1)
        val trouves = appli.findAll(r).toList()
        if (trouves.isEmpty()) return sansAppli(r)
        if (trouves.size != 1) return null
        val m = trouves[0]
        val av = r.substring(0, m.range.first).trim()
        val ap = r.substring(m.range.last + 1).trim()
        val contact: String?
        val message: String?
        val aDebut = commenceA.find(av)
        val aApres = commenceA.find(ap)
        if (aDebut != null) {
            // « a Maman sur WhatsApp : j'arrive »
            if (ap.isBlank()) return null
            contact = nom(aDebut.groupValues[1])
            message = texteMsg(ap)
        } else if (ap.isBlank()) {
            // « j'arrive a Maman sur WhatsApp »
            val d = dernierA.find(av) ?: return null
            message = texteMsg(d.groupValues[1])
            contact = nom(d.groupValues[2])
        } else if (aApres != null && av.isNotBlank()) {
            // « j'arrive sur WhatsApp a Maman »
            message = texteMsg(av)
            contact = nom(aApres.groupValues[1])
        } else {
            return null
        }
        if (contact == null || message == null) return null
        val outil = when (m.groupValues[1].lowercase()) {
            "messenger", "messager" -> "envoyer_message"
            "sms", "texto" -> "envoyer_sms"
            else -> "envoyer_whatsapp"
        }
        val args = JSONObject().put("contact", contact).put("message", message)
        return Appris.confirmer(outil, args)
    }

    private var attContact = ""
    private var attMessage = ""
    private var attT = 0L

    // « ecris a Maman que j'arrive » sans nom d'appli : on demande laquelle, puis on confirme.
    private fun sansAppli(r: String): String? {
        val x = Regex("^[àa]\\s+(.+?)\\s*(?::|\\bque\\b|\\bqu'|\\bpour dire\\b|\\blui dire\\b)\\s*(.+)$", setOf(OPT, RegexOption.DOT_MATCHES_ALL)).find(r.trim()) ?: return null
        val contact = nom(x.groupValues[1]) ?: return null
        val message = texteMsg(x.groupValues[2]) ?: return null
        attContact = contact
        attMessage = message
        attT = System.currentTimeMillis()
        return "Sur quelle appli : WhatsApp, Messenger ou SMS ?"
    }
}
