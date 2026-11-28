package com.xillyam.astra

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer

class AstraAccess : AccessibilityService() {
    companion object {
        @Volatile var instance: AstraAccess? = null

        fun norm(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "")
                .replace(Regex("[^a-z0-9 ]"), "")
                .replace(Regex("\\s+"), " ").trim()
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun racine(): AccessibilityNodeInfo? = rootInActiveWindow

    private fun parcourir(n: AccessibilityNodeInfo?, f: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        if (f(n)) return n
        for (i in 0 until n.childCount) {
            val r = parcourir(n.getChild(i), f)
            if (r != null) return r
        }
        return null
    }

    private fun libelle(n: AccessibilityNodeInfo): String =
        ((n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "")).trim()

    private fun saisie(n: AccessibilityNodeInfo): Boolean =
        n.className?.toString()?.contains("EditText") == true

    private fun cliquer(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var k = 0
        while (x != null && k < 8) {
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            x = x.parent
            k++
        }
        return false
    }

    private fun ecrire(n: AccessibilityNodeInfo, t: String): Boolean {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
        Thread.sleep(500)
        n.refresh()
        val debut = norm(t).take(8)
        if (norm(n.text?.toString() ?: "").startsWith(debut)) return true
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("astra", t))
            n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            Thread.sleep(400)
            n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            Thread.sleep(600)
            n.refresh()
        } catch (e: Exception) { }
        return norm(n.text?.toString() ?: "").startsWith(debut)
    }

    private fun attendre(delaiMs: Long, f: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val fin = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < fin) {
            val r = f()
            if (r != null) return r
            Thread.sleep(300)
        }
        return null
    }

    private fun rechercheBtn(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        return l.startsWith("rechercher") || l.startsWith("search")
    }

    private fun correspond(label: String, cible: String, mot: String): Boolean {
        val l = norm(label)
        if (l.isEmpty()) return false
        if (l.startsWith("rechercher") || l.startsWith("search")) return false
        return l.contains(cible) || (mot.length >= 3 && l.contains(mot))
    }

    private fun collecter(n: AccessibilityNodeInfo?, l: ArrayList<String>) {
        if (n == null || l.size >= 40) return
        val t = libelle(n)
        if (t.isNotEmpty()) l.add(t.take(25) + (if (n.isClickable) "*" else ""))
        for (i in 0 until n.childCount) collecter(n.getChild(i), l)
    }

    private fun diag(m: String): String {
        val l = ArrayList<String>()
        val rac = racine()
        collecter(rac, l)
        val pk = rac?.packageName?.toString() ?: "aucune fenetre"
        Journal.ajouter("[diag] " + pk + " n=" + l.size + " | " + l.take(25).joinToString(" | "))
        return m
    }

    private fun ouvrirMeta(): AccessibilityNodeInfo? {
        val b = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && !n.isEditable && (l.startsWith("demandez a meta ai") || l.startsWith("ask meta ai"))
            }
        }
        if (b == null) {
            Journal.ajouter("[meta] champ introuvable")
            return null
        }
        val ok = cliquer(b)
        Thread.sleep(1500)
        val champ = attendre(6000) { parcourir(racine()) { saisie(it) || it.isEditable } }
        Journal.ajouter("[meta] clic=" + ok + " champ=" + (champ != null))
        return champ
    }

    private fun ouvrirRecherche(): AccessibilityNodeInfo? {
        val b = attendre(5000) { parcourir(racine()) { rechercheBtn(it) } } ?: return null
        cliquer(b)
        return attendre(5000) { parcourir(racine()) { saisie(it) } }
    }

    private fun nouveauBtn(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        return l.startsWith("nouveau message") || l.startsWith("new message")
    }

    private fun ouvrirNouveau(): AccessibilityNodeInfo? {
        val b = attendre(4000) { parcourir(racine()) { nouveauBtn(it) } } ?: return null
        cliquer(b)
        return attendre(5000) { parcourir(racine()) { saisie(it) } }
    }

    private fun ligneConv(n: AccessibilityNodeInfo, cible: String): Boolean {
        if (saisie(n) || n.isEditable) return false
        val l = norm(libelle(n))
        if (l.isEmpty() || !l.contains(cible)) return false
        if (l.startsWith("demandez a meta ai")) return false
        if (l.contains("story") || l.contains("histoire")) return false
        return true
    }

    private fun vue(titre: String) {
        try {
            val l = ArrayList<String>()
            textes(racine(), l)
            Cartes.poser(titre, l.map { it.take(60) }.distinct().take(15).joinToString("\n"))
        } catch (e: Exception) { }
    }

    fun envoyer(contact: String, message: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible

        attendre(8000) { racine() } ?: return diag("Messenger ne s'est pas ouvert.")
        Thread.sleep(1500)

        val direct = attendre(3000) { parcourir(racine()) { n -> ligneConv(n, cible) } }
        if (direct != null) vue("MESSENGER")
        if (direct != null && cliquer(direct)) {
            Journal.ajouter("[liste] conversation ouverte")
            Thread.sleep(2500)
        } else {
        val champ = attendre(3000) { parcourir(racine()) { saisie(it) } }
            ?: ouvrirMeta()
            ?: ouvrirRecherche()
            ?: return diag("Je ne trouve pas la recherche.")
        ecrire(champ, contact)
        Thread.sleep(2000)

        val res = attendre(6000) { parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) } }
            ?: return diag("Je ne trouve pas " + contact + " dans Messenger.")
        vue("MESSENGER")
        cliquer(res)
        Thread.sleep(2500)
        }

        val zone = attendre(6000) { parcourir(racine()) { n -> saisie(n) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message.")
        ecrire(zone, message)
        Thread.sleep(1000)

        val env = attendre(4000) { parcourir(racine()) { n -> val l = norm(libelle(n)); l == "envoyer" || l == "send" } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        cliquer(env)
        return "Message envoyé à " + contact + "."
    }

    private fun tout(n: AccessibilityNodeInfo?, l: MutableList<String>) {
        if (n == null || l.size >= 300) return
        val t = libelle(n)
        if (t.isNotEmpty()) l.add(t)
        for (i in 0 until n.childCount) tout(n.getChild(i), l)
    }

    private fun whatsappPret(): AccessibilityNodeInfo? =
        attendre(10000) {
            val r = racine()
            if (r != null && r.packageName?.toString()?.startsWith("com.whatsapp") == true) r else null
        }

    private fun barreRecherche(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n) || n.isEditable) return false
        val l = norm(libelle(n))
        return l.startsWith("rechercher") || l.startsWith("search") ||
            l.contains("meta ai ou") || l.contains("meta ai or")
    }

    fun envoyerWhatsApp(contact: String, message: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        if (message.isBlank()) return "Quel message dois-je envoyer ?"
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible

        whatsappPret() ?: return diag("WhatsApp ne s'est pas ouvert.")
        Thread.sleep(2000)

        val bouton = attendre(5000) { parcourir(racine()) { barreRecherche(it) } }
        if (bouton != null) cliquer(bouton)
        val champ = attendre(5000) { parcourir(racine()) { saisie(it) } }
            ?: return diag("Je ne trouve pas la recherche WhatsApp.")
        ecrire(champ, contact)
        Thread.sleep(2000)

        val res = attendre(6000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
        } ?: return diag("Je ne trouve pas " + contact + " dans WhatsApp.")
        vue("WHATSAPP")
        cliquer(res)
        Thread.sleep(2500)

        val zone = attendre(6000) { parcourir(racine()) { n -> saisie(n) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message WhatsApp.")
        if (!ecrire(zone, message)) return diag("Je n'arrive pas à écrire dans WhatsApp.")
        Thread.sleep(800)

        val env = attendre(4000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l == "envoyer" || l == "send")
            }
        } ?: return diag("Je ne trouve pas le bouton Envoyer de WhatsApp.")
        cliquer(env)
        return "Message WhatsApp envoyé à " + contact + "."
    }

    private fun lireVues(): String? {
        val l = ArrayList<String>()
        tout(racine(), l)
        val r1 = Regex("""(\d+) (vues|vue|views|view)\b""")
        val r2 = Regex("""(vu par|viewed by|vues|views|vue|view) (\d+)""")
        for (t in l) {
            val x = norm(t)
            r1.find(x)?.let { return it.groupValues[1] }
            r2.find(x)?.let { return it.groupValues[2] }
        }
        return null
    }

    private fun attendreVues(ms: Long): String? {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) {
            val v = lireVues()
            if (v != null) return v
            Thread.sleep(500)
        }
        return null
    }

    fun vuesStatut(): String {
        whatsappPret() ?: return diag("WhatsApp ne s'est pas ouvert.")
        Thread.sleep(2000)

        val onglet = attendre(6000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l.startsWith("actus") || l.startsWith("updates") || l.startsWith("statut") || l.startsWith("status"))
            }
        } ?: return diag("Je ne trouve pas l'onglet des statuts.")
        cliquer(onglet)
        Thread.sleep(1500)

        val mon = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l.startsWith("mon statut") || l.startsWith("my status"))
            }
        } ?: return diag("Je ne trouve pas Mon statut.")
        cliquer(mon)
        Thread.sleep(1200)

        var v = attendreVues(5000)
        if (v == null) {
            val b = parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && n.isClickable && (l.contains("vues") || l.contains("views") || l.startsWith("vu par") || l.startsWith("viewed by"))
            }
            if (b != null) {
                cliquer(b)
                Thread.sleep(1200)
                v = attendreVues(4000)
            }
        }
        if (v == null) return diag("Je ne vois pas le nombre de vues de ton statut.")
        Cartes.poser("WHATSAPP", "Statut vu par " + v)
        return "Ton statut a été vu par " + v + (if (v == "1") " personne." else " personnes.")
    }

    private fun paquetPret(pkg: String): AccessibilityNodeInfo? =
        attendre(12000) {
            val r = racine()
            if (r != null && r.packageName?.toString() == pkg) r else null
        }

    private fun boutonEnvoyer(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        return l == "envoyer" || l == "send" || l == "envoyer un message" || l == "send a message" ||
            l.startsWith("envoyer le message") || l.startsWith("send message")
    }

    // Ecran de partage de WhatsApp ou Messenger, deja ouvert avec la photo.
    fun envoyerPhotoA(contact: String, pkg: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible
        paquetPret(pkg) ?: return diag("L'écran de partage ne s'est pas ouvert.")
        Thread.sleep(2000)
        var champ = attendre(2500) { parcourir(racine()) { saisie(it) } }
        if (champ == null) {
            val b = attendre(4000) {
                parcourir(racine()) { n ->
                    val l = norm(libelle(n))
                    !saisie(n) && !n.isEditable && (l.startsWith("rechercher") || l.startsWith("search"))
                }
            }
            if (b != null) cliquer(b)
            champ = attendre(4000) { parcourir(racine()) { saisie(it) } }
        }
        if (champ == null) return diag("Je ne trouve pas la recherche du partage.")
        ecrire(champ, contact)
        Thread.sleep(2000)
        val res = attendre(6000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
        } ?: return diag("Je ne trouve pas " + contact + " dans le partage.")
        cliquer(res)
        Thread.sleep(1500)
        val env = attendre(6000) { parcourir(racine()) { boutonEnvoyer(it) } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        cliquer(env)
        return "Photo envoyée à " + contact + "."
    }

    // Appareil photo : photo ou video, camera avant ou arriere.
    private fun versCamera(l: String, cote: String): Boolean {
        if (!(l.startsWith("passer") || l.startsWith("switch") || l.startsWith("basculer") ||
              l.startsWith("bascule") || l.startsWith("changer") || l.startsWith("retourner") || l.startsWith("flip"))) return false
        return if (cote == "avant") {
            l.contains("avant") || l.contains("frontal") || l.contains("selfie") || l.contains("front")
        } else {
            l.contains("arriere") || l.contains("principal") || l.contains("back") || l.contains("rear")
        }
    }

    private fun declencheur(n: AccessibilityNodeInfo, video: Boolean): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        if (l.isEmpty()) return false
        if (l.startsWith("arreter") || l.startsWith("stop")) return false
        if (!video) {
            return l.startsWith("prendre une photo") || l.startsWith("prendre photo") || l.startsWith("declencheur") ||
                l.startsWith("shutter") || l.startsWith("take photo") || l.startsWith("take picture") ||
                l.startsWith("capture") || l == "prendre"
        }
        return (l.startsWith("demarrer") && (l.contains("enregistr") || l.contains("video"))) ||
            l.startsWith("enregistrer") || l.startsWith("enregistrement") || l.startsWith("record") ||
            l.startsWith("start rec") || l.startsWith("start video") || l.startsWith("declencheur") ||
            l.startsWith("shutter")
    }

    private fun arretVideo(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        return l.startsWith("arreter") || l.startsWith("stop") || l.startsWith("terminer") || l.startsWith("end ")
    }

    fun cameraAction(video: Boolean, cote: String, duree: Int): String {
        attendre(10000) {
            val r = racine()
            val p = r?.packageName?.toString() ?: ""
            if (r != null && p.contains("cam", ignoreCase = true)) r else null
        } ?: return diag("L'appareil photo ne s'est pas ouvert.")
        Thread.sleep(2500)
        if (cote.isNotEmpty()) {
            val b = parcourir(racine()) { n -> !saisie(n) && versCamera(norm(libelle(n)), cote) }
            if (b != null) {
                cliquer(b)
                Thread.sleep(1500)
            }
        }
        val dec = attendre(6000) { parcourir(racine()) { declencheur(it, video) } }
            ?: return diag("Je ne trouve pas le bouton de l'appareil photo.")
        cliquer(dec)
        var msg = "Photo prise."
        if (video) {
            Thread.sleep(duree * 1000L)
            val stop = attendre(4000) { parcourir(racine()) { arretVideo(it) } }
                ?: parcourir(racine()) { declencheur(it, true) }
                ?: return diag("Je ne trouve pas le bouton pour arrêter la vidéo.")
            cliquer(stop)
            msg = "Vidéo enregistrée."
        }
        Thread.sleep(1500)
        try {
            val retour = packageManager.getLaunchIntentForPackage(packageName)
            if (retour != null) startActivity(retour.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
        return msg
    }

    // Capture d'ecran : action systeme, la photo va dans le dossier Screenshots.
    fun capture(): String {
        if (android.os.Build.VERSION.SDK_INT < 28) return "Ce téléphone est trop ancien pour la capture d'écran."
        Thread.sleep(400)
        val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        return if (ok) "Capture d'écran faite." else "Je n'ai pas pu faire la capture d'écran."
    }

    // ChatGPT ouvert avec la photo jointe : on ecrit la consigne et on envoie.
    fun envoyerPhotoChatGpt(consigne: String): String {
        paquetPret("com.openai.chatgpt") ?: return diag("ChatGPT ne s'est pas ouvert.")
        Thread.sleep(3500)
        val champ = attendre(8000) { parcourir(racine()) { saisie(it) } }
            ?: return diag("Je ne trouve pas la zone de texte de ChatGPT.")
        if (!ecrire(champ, consigne)) return diag("Je n'arrive pas à écrire dans ChatGPT.")
        Thread.sleep(1000)
        val env = attendre(5000) { parcourir(racine()) { boutonEnvoyer(it) } }
            ?: return diag("Je ne trouve pas le bouton Envoyer de ChatGPT.")
        cliquer(env)
        return "C'est envoyé à ChatGPT avec la photo. Regarde le résultat dans ChatGPT."
    }

    private fun textes(n: AccessibilityNodeInfo?, l: MutableList<String>) {
        if (n == null || l.size >= 200) return
        val t = (n.text?.toString() ?: "").trim()
        if (t.isNotEmpty() && !saisie(n)) l.add(t)
        for (i in 0 until n.childCount) textes(n.getChild(i), l)
    }

    private fun enGeneration(): Boolean =
        parcourir(racine()) { n ->
            val l = norm(libelle(n))
            !saisie(n) && (l.startsWith("stop") || l.startsWith("arreter") || l.startsWith("interrompre"))
        } != null

    private fun bruitUI(t: String): Boolean {
        val l = norm(t)
        return l.length < 12 || l.contains("peut faire des erreurs") ||
            l.contains("can make mistakes") || l.contains("verifiez les informations")
    }

    fun interroger(question: String): String {
        attendre(10000) { racine() } ?: throw IllegalStateException(diag("ChatGPT ne s'est pas ouvert."))
        Thread.sleep(3000)
        val champ = attendre(8000) { parcourir(racine()) { saisie(it) } }
            ?: throw IllegalStateException(diag("Je ne trouve pas la zone de texte de ChatGPT."))
        if (!ecrire(champ, question)) throw IllegalStateException(diag("Je n'arrive pas à écrire dans ChatGPT."))
        Thread.sleep(1000)
        val avant = ArrayList<String>()
        textes(racine(), avant)
        val env = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l == "envoyer" || l == "send" || l == "envoyer un message" || l == "send a message" || l.startsWith("envoyer le message") || l.startsWith("send message"))
            }
        } ?: throw IllegalStateException(diag("Je ne trouve pas le bouton Envoyer de ChatGPT."))
        cliquer(env)

        val qn = norm(question)
        val debut = System.currentTimeMillis()
        var reponse = ""
        var stable = 0
        while (System.currentTimeMillis() - debut < 50000) {
            Thread.sleep(1000)
            val l = ArrayList<String>()
            textes(racine(), l)
            val txt = l.filter { it !in avant }
                .filter { val x = norm(it); x.isNotEmpty() && !qn.contains(x) && !x.contains(qn) }
                .filter { !bruitUI(it) }
                .joinToString(" ")
            if (txt.isNotEmpty() && txt == reponse && !enGeneration()) {
                stable++
                if (stable >= 2) {
                    Cartes.poser("CHATGPT", question + "\n\n" + txt)
                    return txt
                }
            } else {
                stable = 0
                reponse = txt
            }
        }
        if (reponse.isNotEmpty()) {
            Cartes.poser("CHATGPT", question + "\n\n" + reponse)
            return reponse
        }
        throw IllegalStateException(diag("ChatGPT n'a pas répondu."))
    }

    fun ecrireClaude(question: String) {
        attendre(10000) { racine() } ?: throw IllegalStateException(diag("Claude ne s'est pas ouvert."))
        Thread.sleep(3000)
        val champ = attendre(8000) { parcourir(racine()) { saisie(it) } }
            ?: throw IllegalStateException(diag("Je ne trouve pas la zone de texte de Claude."))
        ecrire(champ, question)
        Thread.sleep(1000)
        val env = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l == "envoyer" || l == "send" || l == "envoyer un message" || l == "send a message" || l.startsWith("envoyer le message") || l.startsWith("send message"))
            }
        } ?: throw IllegalStateException(diag("Je ne trouve pas le bouton Envoyer de Claude."))
        cliquer(env)

        val debut = System.currentTimeMillis()
        var vu = false
        var ancien = ""
        var stable = 0
        Thread.sleep(3000)
        while (System.currentTimeMillis() - debut < 150000) {
            Thread.sleep(1000)
            val gen = enGeneration()
            if (gen) vu = true
            val l = ArrayList<String>()
            textes(racine(), l)
            val h = l.joinToString("|")
            if (h == ancien && !gen) {
                stable++
                if (vu && stable >= 2) return
                if (!vu && System.currentTimeMillis() - debut > 20000 && stable >= 4) return
            } else {
                stable = 0
                ancien = h
            }
        }
    }

    fun envoyerClaude(question: String) {
        attendre(10000) { racine() } ?: throw IllegalStateException(diag("Claude ne s'est pas ouvert."))
        Thread.sleep(3000)
        val champ = attendre(8000) { parcourir(racine()) { saisie(it) } }
            ?: throw IllegalStateException(diag("Je ne trouve pas la zone de texte de Claude."))
        ecrire(champ, question)
        Thread.sleep(1000)
        val env = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l == "envoyer" || l == "send" || l == "envoyer un message" || l == "send a message" || l.startsWith("envoyer le message") || l.startsWith("send message"))
            }
        } ?: throw IllegalStateException(diag("Je ne trouve pas le bouton Envoyer de Claude."))
        cliquer(env)
        Thread.sleep(2000)
    }

    fun claudeTermine(): Boolean? {
        attendre(8000) {
            val r = racine()
            if (r != null && r.packageName?.toString() == "com.anthropic.claude") r else null
        } ?: return null
        Thread.sleep(2500)
        if (!enGeneration()) return true
        // le bouton stop peut rester affiche : on regarde si le texte bouge encore
        val a = ArrayList<String>()
        textes(racine(), a)
        for (k in 0 until 3) {
            Thread.sleep(2500)
            val b = ArrayList<String>()
            textes(racine(), b)
            if (b != a) return false
        }
        return true
    }
}
