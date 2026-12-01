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
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD)
                .replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF\\u00AD]"), "")
                .replace(Regex("\\p{M}"), "")
                .replace(Regex("[^a-z0-9 ]"), "")
                .replace(Regex("\\s+"), " ").trim()
    }

    override fun onServiceConnected() { instance = this; BullesFlottantes.init(this) }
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
        val debut = norm(t).take(8)
        val finEcrire = System.currentTimeMillis() + 450L
        while (System.currentTimeMillis() < finEcrire) {
            Thread.sleep(40)
            n.refresh()
            if (norm(n.text?.toString() ?: "").startsWith(debut)) break
        }
        n.refresh()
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
        } catch (e: Exception) { Journal.erreur("coller texte", e) }
        return norm(n.text?.toString() ?: "").startsWith(debut)
    }

    private fun attendre(delaiMs: Long, f: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val fin = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < fin) {
            val r = f()
            if (r != null) return r
            Thread.sleep(40)
        }
        return null
    }

    // libRecherche : formulations élargies (versions récentes de Messenger et WhatsApp)
    private fun libRecherche(l: String): Boolean =
        l.startsWith("rechercher") || l.startsWith("search") || l.startsWith("recherche") ||
            l.startsWith("trouver") || l.startsWith("find") ||
            l.contains("rechercher ou") || l.contains("search or") || l.contains("search messenger") ||
            l.contains("rechercher dans") || l.contains("rechercher des") ||
            l.replace(" ", "").let { it.contains("metaai") && (it.contains("recherch") || it.contains("search")) }

    private fun idRecherche(n: AccessibilityNodeInfo): Boolean = try {
        (n.viewIdResourceName ?: "").lowercase().contains("search")
    } catch (e: Exception) { false }

    private fun rechercheBtn(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n)) return false
        val l = norm(libelle(n))
        return libRecherche(l) || idRecherche(n)
    }

    // Barre "Demandez a Meta AI" / "Ask Meta AI or search" (le texte change selon la version de Messenger)
    private fun barreMeta(l: String): Boolean =
        l.startsWith("demandez a meta ai") || l.startsWith("demander a meta ai") ||
            l.startsWith("ask meta ai") ||
            l.startsWith("search or ask") || l.startsWith("rechercher ou demander") || l.startsWith("demandez ou recherchez") ||
            (l.contains("meta ai") && (l.contains("recherch") || l.contains("search"))) ||
            l.replace(" ", "").let { it.contains("metaai") && (it.contains("recherch") || it.contains("search")) }

    private fun enMessenger(): Boolean {
        val pk = racine()?.packageName?.toString() ?: return false
        return pk == "com.facebook.orca" || pk == "com.facebook.mlite"
    }

    private fun attendreMessenger(ms: Long): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) {
            if (enMessenger()) return true
            Thread.sleep(40)
        }
        return false
    }

    // Bouton Envoyer (surtout pas "Envoyer un j'aime")
    private fun boutonEnvoyerMessenger(n: AccessibilityNodeInfo): Boolean {
        if (saisie(n) || n.isEditable) return false
        val l = norm(libelle(n))
        return l == "envoyer" || l == "send" || l == "envoyer le message" || l == "send message"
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
                !saisie(n) && !n.isEditable && barreMeta(l)
            }
        }
        if (b == null) {
            Journal.ajouter("[meta] champ introuvable")
            debugMeta()
            return null
        }
        val ok = cliquer(b)
        Thread.sleep(700)
        val champ = attendre(6000) { parcourir(racine()) { saisie(it) || it.isEditable } }
        Journal.ajouter("[meta] clic=" + ok + " champ=" + (champ != null))
        return champ
    }

    private fun debugMeta() {
        try {
            val n = parcourir(racine()) { x -> libelle(x).lowercase().contains("meta") }
            if (n == null) { Journal.ajouter("[meta-debug] aucun noeud meta"); return }
            val t = libelle(n)
            Journal.ajouter("[meta-debug] " + t.take(30).map { it.code.toString(16) }.joinToString(" ") +
                " | norm=" + norm(t).take(40) + " | cls=" + n.className + " | edit=" + n.isEditable)
        } catch (e: Exception) { Journal.erreur("meta-debug", e) }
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
        if (barreMeta(l)) return false
        if (l.contains("story") || l.contains("histoire")) return false
        return true
    }

    private fun vue(titre: String) {
        try {
            val l = ArrayList<String>()
            textes(racine(), l)
            Cartes.poser(titre, l.map { it.take(60) }.distinct().take(15).joinToString("\n"))
        } catch (e: Exception) { Journal.erreur("cartes", e) }
    }

    private fun bas(n: AccessibilityNodeInfo): Int {
        val r = android.graphics.Rect()
        try { n.refresh() } catch (e: Exception) { }
        n.getBoundsInScreen(r)
        return r.bottom
    }

    // 4 = nom exact, 3 = commence par le nom, 2 = contient le nom entier, 1 = contient le premier mot
    private fun scoreNom(label: String, cible: String, mot: String): Int {
        val l = norm(label)
        if (l.isEmpty() || barreMeta(l) || libRecherche(l)) return -1
        if (l.contains("story") || l.contains("histoire")) return -1
        if (l == cible) return 4
        if (l.startsWith(cible)) return 3
        if (l.contains(cible)) return 2
        if (mot.length >= 3 && l.contains(mot)) return 1
        return -1
    }

    private fun choisi(n: AccessibilityNodeInfo, sc: Int): AccessibilityNodeInfo {
        Journal.ajouter("[recherche] choisi=" + libelle(n).take(40) + " score=" + sc)
        return n
    }

    // Cherche le meilleur resultat sous le champ de recherche (nom exact en priorite)
    private fun meilleurResultat(cible: String, mot: String, ms: Long, minTop: Int): AccessibilityNodeInfo? {
        val fin = System.currentTimeMillis() + ms
        var premier = 0L
        while (System.currentTimeMillis() < fin) {
            var best: AccessibilityNodeInfo? = null
            var bs = 0
            var btop = Int.MAX_VALUE
            fun visite(n: AccessibilityNodeInfo?, prof: Int) {
                if (n == null || prof > 40) return
                if (!saisie(n) && !n.isEditable) {
                    val sc = scoreNom(libelle(n), cible, mot)
                    if (sc >= 1) {
                        val r = android.graphics.Rect()
                        n.getBoundsInScreen(r)
                        if (r.top >= minTop && (sc > bs || (sc == bs && r.top < btop))) {
                            best = n
                            bs = sc
                            btop = r.top
                        }
                    }
                }
                for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
            }
            visite(racine(), 0)
            val b = best
            if (b != null) {
                if (bs == 4) return choisi(b, bs)
                if (premier == 0L) premier = System.currentTimeMillis()
                if (System.currentTimeMillis() - premier > 900) return choisi(b, bs)
            }
            Thread.sleep(50)
        }
        return null
    }

    // Si on est deja dans une conversation / une recherche, on revient a l'accueil de Messenger
    private fun retourAccueilMessenger() {
        var k = 0
        while (k < 3 && parcourir(racine()) { saisie(it) } != null && !principal(false)) {
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(900)
            k++
        }
    }

    fun envoyer(contact: String, message: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible

        if (!attendreMessenger(10000)) {
            try {
                val i = packageManager.getLaunchIntentForPackage("com.facebook.orca")
                    ?: packageManager.getLaunchIntentForPackage("com.facebook.mlite")
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                }
            } catch (e: Exception) { }
            if (!attendreMessenger(10000)) return diag("Messenger ne s'est pas ouvert.")
        }
        Thread.sleep(550)

        val direct: AccessibilityNodeInfo? = null
        if (direct != null) vue("MESSENGER")
        if (direct != null && cliquer(direct)) {
            Journal.ajouter("[liste] conversation ouverte")
            Thread.sleep(700)
        } else {
        retourAccueilMessenger()
        val champ = ouvrirMeta()
            ?: ouvrirRecherche()
            ?: attendre(2500) { parcourir(racine()) { saisie(it) } }
            ?: return diag("Je ne trouve pas la recherche.")
        ecrire(champ, contact)
        Thread.sleep(550)

        val res = meilleurResultat(cible, mot, 7000, bas(champ))
            ?: return diag("Je ne trouve pas " + contact + " dans Messenger.")
        vue("MESSENGER")
        cliquer(res)
        Thread.sleep(700)
        }

        val zone = attendre(8000) { parcourir(racine()) { n -> (saisie(n) || n.isEditable) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message.")
        if (!ecrire(zone, message)) return diag("Je n'ai pas pu écrire le message dans Messenger.")
        Thread.sleep(250)

        val env = attendre(6000) { parcourir(racine()) { n -> boutonEnvoyerMessenger(n) } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        if (!cliquer(env)) return diag("Je n'ai pas pu appuyer sur Envoyer.")
        return "Message envoyé à " + contact + "."
    }

    private fun appuiLong(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var k = 0
        while (x != null && k < 8) {
            if (x.isLongClickable) return x.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            x = x.parent
            k++
        }
        return false
    }

    // Le message le plus bas a l'ecran dont le texte est celui qu'Astra a envoye.
    private fun bulle(texte: String): AccessibilityNodeInfo? {
        val cible = norm(texte)
        if (cible.isEmpty()) return null
        var meilleur: AccessibilityNodeInfo? = null
        var haut = -1
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40) return
            if (!saisie(n) && !n.isEditable) {
                val t = norm(n.text?.toString() ?: "")
                if (t.isNotEmpty() && (t == cible || (cible.length > 20 && t.startsWith(cible.take(20))))) {
                    val r = android.graphics.Rect()
                    n.getBoundsInScreen(r)
                    if (r.top > haut) {
                        haut = r.top
                        meilleur = n
                    }
                }
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(racine(), 0)
        return meilleur
    }

    private fun principal(wa: Boolean): Boolean =
        parcourir(racine()) { n ->
            if (saisie(n) || n.isEditable) false
            else if (wa) barreRecherche(n)
            else {
                val l = norm(libelle(n))
                rechercheBtn(n) || barreMeta(l)
            }
        } != null

    private fun ouvrirConv(wa: Boolean, contact: String): Boolean {
        val cible = norm(contact)
        if (cible.isEmpty()) return false
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible
        if (wa) {
            whatsappPret() ?: return false
        } else {
            attendre(8000) { racine() } ?: return false
        }
        Thread.sleep(1800)
        // deja dans la bonne conversation ?
        val titre = parcourir(racine()) { n ->
            !saisie(n) && !n.isEditable && norm(libelle(n)).let { it.isNotEmpty() && it.contains(cible) }
        }
        if (titre != null && parcourir(racine()) { saisie(it) } != null && !principal(wa)) return true
        // sinon : retour a l'ecran principal (3 retours maximum)
        var k = 0
        while (k < 3 && !principal(wa)) {
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(900)
            k++
        }
        if (!principal(wa)) return false
        if (wa) {
            val b = attendre(5000) { parcourir(racine()) { barreRecherche(it) } }
            if (b != null) cliquer(b)
            val champ = attendre(5000) { parcourir(racine()) { saisie(it) } } ?: return false
            ecrire(champ, contact)
            Thread.sleep(2000)
            val res = attendre(6000) {
                parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
            } ?: return false
            cliquer(res)
        } else {
            val direct = attendre(3000) { parcourir(racine()) { n -> ligneConv(n, cible) } }
            if (!(direct != null && cliquer(direct))) {
                val champ = attendre(3000) { parcourir(racine()) { saisie(it) } }
                    ?: ouvrirMeta()
                    ?: ouvrirRecherche()
                    ?: return false
                ecrire(champ, contact)
                Thread.sleep(2000)
                val res = attendre(6000) {
                    parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
                } ?: return false
                cliquer(res)
            }
        }
        Thread.sleep(2500)
        return attendre(6000) { parcourir(racine()) { saisie(it) } } != null
    }

    private fun retourAstra() {
        try {
            val i = packageManager.getLaunchIntentForPackage(packageName)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            }
        } catch (e: Exception) { }
    }

    private fun effacerEtapes(wa: Boolean, contact: String, texte: String): String {
        if (!ouvrirConv(wa, contact)) return diag("Je n'arrive pas à rouvrir la conversation avec " + contact + ".")
        val b = attendre(5000) { bulle(texte) } ?: return diag("Je ne retrouve pas le message à effacer.")
        if (!appuiLong(b)) return diag("Je n'arrive pas à sélectionner le message.")
        Thread.sleep(900)
        val niveau1 = listOf("supprimer", "delete", "retirer", "remove")
        val m1 = attendre(3500) { parcourir(racine()) { n -> !saisie(n) && niveau1.contains(norm(libelle(n))) } }
            ?: return diag("Je ne trouve pas le bouton pour supprimer.")
        cliquer(m1)
        Thread.sleep(900)
        // jamais « pour moi » : seulement pour tout le monde
        val tous = listOf("pour tous", "pour tout le monde", "for everyone", "annuler lenvoi", "unsend")
        val m2 = attendre(4000) {
            parcourir(racine()) { n -> !saisie(n) && norm(libelle(n)).let { l -> tous.any { l.contains(it) } } }
        }
        if (m2 == null) {
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return diag("Je ne trouve pas « supprimer pour tous », le message est peut-être trop ancien. Je n'ai rien effacé.")
        }
        cliquer(m2)
        Thread.sleep(900)
        if (!wa) {
            val c = parcourir(racine()) { n -> !saisie(n) && niveau1.contains(norm(libelle(n))) }
            if (c != null) {
                cliquer(c)
                Thread.sleep(700)
            }
        }
        Thread.sleep(1200)
        return if (bulle(texte) == null) "Message effacé pour tout le monde."
        else diag("Je ne suis pas sûre que le message soit effacé, vérifie.")
    }

    fun effacerDernier(pkg: String, contact: String, texte: String): String {
        val wa = pkg.startsWith("com.whatsapp")
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return "Cette appli n'est pas installée."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return try { effacerEtapes(wa, contact, texte) } finally { retourAstra() }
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
        return libRecherche(l) || idRecherche(n) ||
            l.contains("meta ai ou") || l.contains("meta ai or")
    }

    // Le libelle contient le nom complet du contact (evite de choisir un autre contact au meme prenom)
    private fun correspondComplet(label: String, cible: String): Boolean {
        val l = norm(label)
        if (l.isEmpty() || l.startsWith("rechercher") || l.startsWith("search")) return false
        return l.contains(cible)
    }

    fun envoyerWhatsApp(contact: String, message: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        if (message.isBlank()) return "Quel message dois-je envoyer ?"
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible

        whatsappPret() ?: return diag("WhatsApp ne s'est pas ouvert.")
        Thread.sleep(550)

        val bouton = attendre(5000) { parcourir(racine()) { barreRecherche(it) } }
        if (bouton != null) cliquer(bouton)
        val champ = attendre(5000) { parcourir(racine()) { saisie(it) } }
            ?: return diag("Je ne trouve pas la recherche WhatsApp.")
        ecrire(champ, contact)
        Thread.sleep(550)

        val res = meilleurResultat(cible, mot, 8000, bas(champ)) ?: return diag("Je ne trouve pas " + contact + " dans WhatsApp.")
        vue("WHATSAPP")
        cliquer(res)
        Thread.sleep(700)

        val zone = attendre(8000) { parcourir(racine()) { n -> (saisie(n) || n.isEditable) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message WhatsApp.")
        if (!ecrire(zone, message)) return diag("Je n'arrive pas à écrire dans WhatsApp.")
        Thread.sleep(200)

        val env = attendre(4000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l == "envoyer" || l == "send")
            }
        } ?: return diag("Je ne trouve pas le bouton Envoyer de WhatsApp.")
        if (!cliquer(env)) return diag("Je n'ai pas pu appuyer sur Envoyer dans WhatsApp.")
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
            Thread.sleep(200)
        }
        return null
    }

    fun vuesStatut(): String {
        whatsappPret() ?: return diag("WhatsApp ne s'est pas ouvert.")
        Thread.sleep(900)

        val onglet = attendre(6000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l.startsWith("actus") || l.startsWith("updates") || l.startsWith("statut") || l.startsWith("status"))
            }
        } ?: return diag("Je ne trouve pas l'onglet des statuts.")
        cliquer(onglet)
        Thread.sleep(700)

        val mon = attendre(5000) {
            parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && (l.startsWith("mon statut") || l.startsWith("my status"))
            }
        } ?: return diag("Je ne trouve pas Mon statut.")
        cliquer(mon)
        Thread.sleep(550)

        var v = attendreVues(5000)
        if (v == null) {
            val b = parcourir(racine()) { n ->
                val l = norm(libelle(n))
                !saisie(n) && n.isClickable && (l.contains("vues") || l.contains("views") || l.startsWith("vu par") || l.startsWith("viewed by"))
            }
            if (b != null) {
                cliquer(b)
                Thread.sleep(550)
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

    // Discussion WhatsApp ou Messenger actuellement a l'ecran : (paquet, nom du contact lu dans l'en-tete).
    fun discussionOuverte(): Pair<String, String>? {
        val rac = racine() ?: return null
        val pk = rac.packageName?.toString() ?: return null
        val wa = pk.startsWith("com.whatsapp")
        if (!wa && pk != "com.facebook.orca" && pk != "com.facebook.mlite") return null
        // une zone de saisie = on est bien dans une discussion
        if (parcourir(rac) { saisie(it) || it.isEditable } == null) return null
        val limite = (resources.displayMetrics.heightPixels * 0.2f).toInt()
        var titre: String? = null
        if (wa) {
            try {
                val l = rac.findAccessibilityNodeInfosByViewId(pk + ":id/conversation_contact_name")
                titre = l?.firstOrNull()?.text?.toString()?.trim()
            } catch (e: Exception) { }
        }
        if (titre.isNullOrBlank()) {
            var meilleur: String? = null
            var haut = Int.MAX_VALUE
            fun visite(n: AccessibilityNodeInfo?, prof: Int) {
                if (n == null || prof > 40) return
                if (!saisie(n) && !n.isEditable && n.isVisibleToUser) {
                    val t = n.text?.toString()?.trim() ?: ""
                    if (t.length in 2..40) {
                        val ln = norm(t)
                        val info = ln.startsWith("en ligne") || ln.startsWith("online") || ln.startsWith("actif") ||
                            ln.startsWith("active") || ln.startsWith("vu ") || ln.startsWith("derniere") ||
                            ln.startsWith("last seen") || ln.startsWith("ecrit") || ln.startsWith("typing") ||
                            ln.startsWith("appuyez") || ln.startsWith("tap ")
                        val r = android.graphics.Rect()
                        n.getBoundsInScreen(r)
                        if (!info && r.top >= 0 && r.bottom <= limite && r.top < haut) {
                            haut = r.top
                            meilleur = t
                        }
                    }
                }
                for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
            }
            visite(rac, 0)
            titre = meilleur
        }
        val nom = titre?.trim() ?: return null
        if (nom.isEmpty()) return null
        return Pair(pk, nom)
    }

    // Ecran de partage de WhatsApp ou Messenger, deja ouvert avec la photo.
    fun envoyerPhotoA(contact: String, pkg: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible
        paquetPret(pkg) ?: return diag("L'écran de partage ne s'est pas ouvert.")
        Thread.sleep(550)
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
        Thread.sleep(550)
        val res = attendre(6000) {
            parcourir(racine()) { n -> !saisie(n) && !n.isEditable && correspond(libelle(n), cible, mot) }
        } ?: return diag("Je ne trouve pas " + contact + " dans le partage.")
        cliquer(res)
        Thread.sleep(400)
        // WhatsApp demande souvent deux appuis : le contact choisi, puis l'apercu de la photo.
        var envois = 0
        while (envois < 3) {
            val env = attendre(if (envois == 0) 6000L else 3500L) { parcourir(racine()) { boutonEnvoyer(it) } }
            if (env == null) break
            cliquer(env)
            envois++
            Thread.sleep(500)
        }
        if (envois == 0) return diag("Je ne trouve pas le bouton Envoyer.")
        Journal.ajouter("[photo] " + envois + " appui(s) sur Envoyer")
        return "Photo envoyée à " + contact + "."
    }

    // Appareil photo : photo ou video, camera avant ou arriere.
    private fun versCamera(l: String, cote: String): Boolean {
        if (!(l.startsWith("passer") || l.startsWith("switch") || l.startsWith("basculer") ||
              l.startsWith("bascule") || l.startsWith("changer") || l.startsWith("retourner") || l.startsWith("flip") ||
              l.startsWith("inverser") || l.startsWith("reverse") || l.startsWith("tourner"))) return false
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

    private fun modeVideo(l: String): Boolean =
        l == "video" || l == "videos" || (l.startsWith("video ") && l.length < 14)

    private fun toucher(x: Float, y: Float): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            val chemin = android.graphics.Path()
            chemin.moveTo(x, y)
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(chemin, 0L, 80L))
                .build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) {
            false
        }
    }

    // Bouton rond sans nom : le plus proche du centre, dans le bas de l'ecran.
    private fun declencheurCentre(): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val ecranL = dm.widthPixels
        val ecranH = dm.heightPixels
        var meilleur: AccessibilityNodeInfo? = null
        var score = Int.MAX_VALUE
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40) return
            if (!saisie(n) && n.isClickable && n.isVisibleToUser) {
                val r = android.graphics.Rect()
                n.getBoundsInScreen(r)
                val larg = r.width()
                val haut = r.height()
                if (r.centerY() > ecranH * 0.62 && larg >= ecranL / 12 && larg <= ecranL / 2 &&
                    Math.abs(larg - haut) <= larg / 3) {
                    val s = Math.abs(r.centerX() - ecranL / 2)
                    if (s < score) {
                        score = s
                        meilleur = n
                    }
                }
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(racine(), 0)
        return if (score > ecranL / 6) null else meilleur
    }

    fun cameraAction(video: Boolean, cote: String, duree: Int): String {
        val dm = resources.displayMetrics
        val fenetre = attendre(8000) {
            val r = racine()
            val p = r?.packageName?.toString() ?: ""
            if (r != null && p.isNotEmpty() && p != packageName && p != "com.android.systemui") r else null
        }
        Journal.ajouter("[camera] fenetre=" + (fenetre?.packageName ?: "illisible") + " video=" + video + " cote=" + cote)
        Thread.sleep(2500)
        if (cote.isNotEmpty()) {
            val b = parcourir(racine()) { n -> !saisie(n) && versCamera(norm(libelle(n)), cote) }
            if (b != null) {
                cliquer(b)
                Thread.sleep(1500)
            }
        }
        var mode = "libelle"
        var dec = attendre(3000) { parcourir(racine()) { declencheur(it, video) } }
        if (dec == null && video) {
            val onglet = parcourir(racine()) { n -> !saisie(n) && modeVideo(norm(libelle(n))) }
            if (onglet != null) {
                cliquer(onglet)
                Thread.sleep(1500)
            }
            dec = attendre(3000) { parcourir(racine()) { declencheur(it, true) } }
        }
        if (dec == null) {
            dec = declencheurCentre()
            mode = "position"
        }
        var px = dm.widthPixels / 2f
        var py = dm.heightPixels * 0.9f
        val appui: Boolean
        if (dec != null) {
            val r = android.graphics.Rect()
            dec.getBoundsInScreen(r)
            px = r.exactCenterX()
            py = r.exactCenterY()
            appui = cliquer(dec) || toucher(px, py)
        } else {
            mode = "geste"
            appui = toucher(px, py)
        }
        Journal.ajouter("[camera] appui=" + mode + " ok=" + appui)
        if (!appui) return diag("Je ne trouve pas le bouton de l'appareil photo.")
        var msg = "Photo prise."
        if (video) {
            Thread.sleep(duree * 1000L)
            val stop = attendre(3000) { parcourir(racine()) { arretVideo(it) } } ?: declencheurCentre()
            val ok = if (stop != null) (cliquer(stop) || toucher(px, py)) else toucher(px, py)
            Journal.ajouter("[camera] arret ok=" + ok)
            if (!ok) return diag("Je ne trouve pas le bouton pour arrêter la vidéo.")
            msg = "Vidéo enregistrée."
        }
        if (mode != "libelle") msg += " Vérifie dans ta galerie."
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

    fun lireClaude(question: String): String {
        val l = ArrayList<String>()
        textes(racine(), l)
        val qn = norm(question).take(40)
        var idx = -1
        for (i in l.indices) if (qn.isNotEmpty() && norm(l[i]).contains(qn)) idx = i
        val apres = if (idx >= 0) l.drop(idx + 1) else l
        return apres.filter { !bruitUI(it) }.joinToString(" ")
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

    // ---------- controle de l'ecran SANS root ----------

    fun verrouiller(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false

    @Suppress("DEPRECATION")
    fun allumer(): Boolean = try {
        val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val wl = pm.newWakeLock(
            android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "astra:reveil")
        wl.acquire(4000L)
        true
    } catch (e: Exception) {
        false
    }

    fun glisserHaut(l: Int, h: Int): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            val p = android.graphics.Path()
            p.moveTo(l / 2f, h * 0.85f)
            p.lineTo(l / 2f, h * 0.25f)
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(p, 0L, 300L))
                .build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) {
            false
        }
    }

    // Reglages du clavier PIN (fractions de l'ecran). A ajuster si les touches sont ratees.
    private val pinX = floatArrayOf(0.20f, 0.50f, 0.80f)
    private val pinY = floatArrayOf(0.54f, 0.65f, 0.76f, 0.87f)

    private fun toucherAttendre(x: Float, y: Float): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            val chemin = android.graphics.Path()
            chemin.moveTo(x, y)
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(chemin, 0L, 40L))
                .build()
            val fini = java.util.concurrent.CountDownLatch(1)
            val cb = object : android.accessibilityservice.AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) { fini.countDown() }
                override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) { fini.countDown() }
            }
            val ok = dispatchGesture(g, cb, android.os.Handler(android.os.Looper.getMainLooper()))
            if (ok) fini.await(2, java.util.concurrent.TimeUnit.SECONDS)
            ok
        } catch (e: Exception) {
            false
        }
    }

    // Lit les touches du clavier PIN sur l'ecran de verrouillage (positions reelles, pas devinees).
    private fun lirePin(
        n: AccessibilityNodeInfo?, l: Int, h: Int,
        touches: MutableMap<Int, android.graphics.Rect>,
        entrer: Array<android.graphics.Rect?>, prof: Int
    ) {
        if (n == null || prof > 16) return
        try {
            val pk = n.packageName?.toString() ?: ""
            val r = android.graphics.Rect()
            n.getBoundsInScreen(r)
            if ((pk.contains("systemui") || pk.contains("keyguard")) &&
                r.width() > 0 && r.height() > 0 && r.width() < l / 2 && r.centerY() > h * 0.35f
            ) {
                val id = n.viewIdResourceName ?: ""
                val txt = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
                val bas = txt.lowercase()
                val touche = n.isClickable || n.parent?.isClickable == true ||
                    id.contains("key") || id.contains("digit") || id.contains("num")
                if (touche && txt.isNotEmpty() && txt[0].isDigit() && (txt.length == 1 || !txt[1].isLetterOrDigit())) {
                    val d = txt[0] - '0'
                    if (!touches.containsKey(d)) touches[d] = r
                } else if (entrer[0] == null &&
                    (id.endsWith("key_enter") || bas == "entrer" || bas == "enter" || bas == "valider")
                ) {
                    entrer[0] = r
                }
            }
            for (i in 0 until n.childCount) lirePin(n.getChild(i), l, h, touches, entrer, prof + 1)
        } catch (e: Exception) {
        }
    }

    private fun scannerPin(l: Int, h: Int): Pair<Map<Int, android.graphics.Rect>, android.graphics.Rect?> {
        val touches = HashMap<Int, android.graphics.Rect>()
        val entrer = arrayOfNulls<android.graphics.Rect>(1)
        lirePin(rootInActiveWindow, l, h, touches, entrer, 0)
        if (touches.size < 5) {
            try {
                for (w in windows) lirePin(w.root, l, h, touches, entrer, 0)
            } catch (e: Exception) {
            }
        }
        return Pair(touches, entrer[0])
    }

    // ---------- pilote : commandes vocales sur n'importe quelle appli ----------

    fun nav(a: String): Boolean = when (a) {
        "retour" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "accueil" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "reglages" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        else -> false
    }

    private fun glisser(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            val p = android.graphics.Path()
            p.moveTo(x1, y1)
            p.lineTo(x2, y2)
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(p, 0L, ms))
                .build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) {
            false
        }
    }

    // bas = true : on descend dans la page (le contenu monte).
    fun defilerEcran(bas: Boolean): Boolean {
        var meilleur: AccessibilityNodeInfo? = null
        var surface = 0L
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40) return
            if (n.isScrollable && n.isVisibleToUser) {
                val r = android.graphics.Rect()
                n.getBoundsInScreen(r)
                val s = r.width().toLong() * r.height()
                if (s > surface) {
                    surface = s
                    meilleur = n
                }
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(racine(), 0)
        val m = meilleur
        if (m != null) {
            val a = if (bas) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (m.performAction(a)) return true
        }
        val dm = resources.displayMetrics
        val l = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return if (bas) glisser(l / 2f, h * 0.72f, l / 2f, h * 0.30f, 350L)
        else glisser(l / 2f, h * 0.30f, l / 2f, h * 0.72f, 350L)
    }

    fun cliquerLibelle(cible: String, long: Boolean): String {
        val c = norm(cible)
        if (c.isEmpty()) return "Sur quoi dois-je appuyer ?"
        var best: AccessibilityNodeInfo? = null
        var bs = 0
        var bh = Int.MAX_VALUE
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40) return
            if (n.isVisibleToUser) {
                val l = norm(libelle(n))
                if (l.isNotEmpty()) {
                    val sc = if (l == c) 4 else if (l.startsWith(c)) 3 else if (l.contains(c)) 2
                        else if (l.length >= 4 && c.length >= 4 && c.contains(l)) 1 else 0
                    if (sc > 0) {
                        val r = android.graphics.Rect()
                        n.getBoundsInScreen(r)
                        if (sc > bs || (sc == bs && r.top < bh)) {
                            best = n
                            bs = sc
                            bh = r.top
                        }
                    }
                }
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(racine(), 0)
        val n = best ?: return "Je ne vois pas " + cible + " à l'écran."
        if (long) {
            return if (appuiLong(n)) "Appui long sur " + cible + "." else "Je n'arrive pas à faire un appui long sur " + cible + "."
        }
        if (cliquer(n)) return "J'appuie sur " + cible + "."
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        return if (toucher(r.exactCenterX(), r.exactCenterY())) "J'appuie sur " + cible + "." else "Je n'arrive pas à appuyer sur " + cible + "."
    }

    private fun champActif(): AccessibilityNodeInfo? {
        val r = racine() ?: return null
        val f = try { r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (e: Exception) { null }
        if (f != null && (saisie(f) || f.isEditable)) return f
        return parcourir(r) { (saisie(it) || it.isEditable) && it.isVisibleToUser }
    }

    fun taper(texte: String, remplacer: Boolean): String {
        val n = champActif() ?: return "Je ne vois pas de champ de texte à l'écran."
        if (n.isPassword) return "Je n'écris pas dans un champ de mot de passe."
        var actuel = ""
        if (!remplacer) {
            val indice = android.os.Build.VERSION.SDK_INT >= 26 && n.isShowingHintText
            if (!indice) actuel = n.text?.toString() ?: ""
        }
        val nouveau = if (actuel.isEmpty()) texte else actuel + (if (actuel.endsWith(" ")) "" else " ") + texte
        return if (ecrire(n, nouveau)) "C'est écrit." else "Je n'arrive pas à écrire dans ce champ."
    }

    fun effacerChamp(): String {
        val n = champActif() ?: return "Je ne vois pas de champ de texte à l'écran."
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        return if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) "Champ vidé." else "Je n'arrive pas à vider ce champ."
    }

    fun validerChamp(): String {
        val n = champActif()
        if (n != null && android.os.Build.VERSION.SDK_INT >= 30 &&
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return "C'est validé."
        val noms = setOf("rechercher", "search", "ok", "valider", "envoyer", "send", "go")
        val b = parcourir(racine()) { x -> !saisie(x) && noms.contains(norm(libelle(x))) }
        if (b != null && cliquer(b)) return "C'est validé."
        return "Je n'ai pas pu valider."
    }

    fun lireEcran(): String {
        val l = ArrayList<String>()
        textes(racine(), l)
        val u = l.map { it.trim() }.filter { it.length >= 2 }.distinct().take(25)
        if (u.isEmpty()) return "Je ne vois pas de texte à l'écran."
        return u.joinToString(". ").take(400)
    }

    // ---------- pilote 2 : systeme, gestes, edition de texte ----------

    fun actionSysteme(a: String): Boolean {
        val v = android.os.Build.VERSION.SDK_INT
        return when (a) {
            "verrouiller" -> v >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            "capture" -> v >= 28 && performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            "alimentation" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            "partage" -> v >= 24 && performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            else -> false
        }
    }

    // dir = sens du doigt : "gauche" = le doigt va vers la gauche (page suivante).
    fun balayer(dir: String): Boolean {
        val dm = resources.displayMetrics
        val l = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return when (dir) {
            "gauche" -> glisser(l * 0.80f, h / 2f, l * 0.20f, h / 2f, 250L)
            "droite" -> glisser(l * 0.20f, h / 2f, l * 0.80f, h / 2f, 250L)
            "haut" -> glisser(l / 2f, h * 0.72f, l / 2f, h * 0.30f, 250L)
            "bas" -> glisser(l / 2f, h * 0.30f, l / 2f, h * 0.72f, 250L)
            "rafraichir" -> glisser(l / 2f, h * 0.25f, l / 2f, h * 0.75f, 450L)
            else -> false
        }
    }

    fun pincer(zoomer: Boolean): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            val dm = resources.displayMetrics
            val cx = dm.widthPixels / 2f
            val cy = dm.heightPixels / 2f
            val petit = dm.widthPixels * 0.08f
            val grand = dm.widthPixels * 0.30f
            val a = if (zoomer) petit else grand
            val b = if (zoomer) grand else petit
            val p1 = android.graphics.Path()
            p1.moveTo(cx - a, cy)
            p1.lineTo(cx - b, cy)
            val p2 = android.graphics.Path()
            p2.moveTo(cx + a, cy)
            p2.lineTo(cx + b, cy)
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(p1, 0L, 350L))
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(p2, 0L, 350L))
                .build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) {
            false
        }
    }

    fun toucherZone(v: String, hz: String): Boolean {
        val dm = resources.displayMetrics
        val l = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val x = when (hz) { "gauche" -> l * 0.15f; "droite" -> l * 0.85f; else -> l / 2f }
        val y = when (v) { "haut" -> h * 0.10f; "bas" -> h * 0.90f; else -> h / 2f }
        return toucher(x, y)
    }

    // Repete le defilement quelques fois, en arriere-plan (ne bloque pas la reponse).
    fun defilerFin(bas: Boolean) {
        Thread {
            for (i in 0 until 10) {
                defilerEcran(bas)
                try { Thread.sleep(350L) } catch (e: Exception) { }
            }
        }.start()
    }

    private fun selectionnerTout(n: AccessibilityNodeInfo, len: Int): Boolean {
        val b = Bundle()
        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
    }

    fun editer(a: String): String {
        val n = champActif() ?: return "Je ne vois pas de champ de texte à l'écran."
        if (n.isPassword) return "Je ne touche pas à un champ de mot de passe."
        val indice = android.os.Build.VERSION.SDK_INT >= 26 && n.isShowingHintText
        val t = if (indice) "" else (n.text?.toString() ?: "")
        return when (a) {
            "tout" -> if (selectionnerTout(n, t.length)) "Tout est sélectionné." else "Je n'ai pas pu sélectionner."
            "copier", "couper" -> {
                if (n.textSelectionStart < 0 || n.textSelectionStart == n.textSelectionEnd) selectionnerTout(n, t.length)
                val ok = n.performAction(if (a == "copier") AccessibilityNodeInfo.ACTION_COPY else AccessibilityNodeInfo.ACTION_CUT)
                if (ok) (if (a == "copier") "Copié." else "Coupé.") else "Je n'ai pas pu le faire."
            }
            "coller" -> {
                n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                if (n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) "Collé." else "Je n'ai pas pu coller."
            }
            "dernier_mot" -> {
                val s = t.trimEnd()
                val i = s.lastIndexOf(' ')
                val nouveau = if (i < 0) "" else s.substring(0, i)
                if (ecrire(n, nouveau)) "Dernier mot effacé." else "Je n'ai pas pu l'effacer."
            }
            "ligne" -> if (ecrire(n, t + "\n")) "Nouvelle ligne." else "Je n'ai pas pu passer à la ligne."
            else -> "Je ne sais pas faire ça."
        }
    }

    fun listerBoutons(): String {
        val l = ArrayList<String>()
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40 || l.size >= 20) return
            if (n.isVisibleToUser && n.isClickable) {
                val t = libelle(n).trim()
                if (t.length in 2..30) l.add(t)
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(racine(), 0)
        val u = l.distinct().take(10)
        if (u.isEmpty()) return "Je ne vois aucun bouton à l'écran."
        return "Je vois : " + u.joinToString(", ") + "."
    }

    // ---------- autonome : l'IA voit l'ecran et agit par numero ----------
    private var noeudsEcran: List<AccessibilityNodeInfo> = emptyList()

    // Decrit l'ecran (appli, elements numerotes, textes). Retourne null si l'ecran est sensible (mot de passe...).
    fun decrireEcran(): String? {
        val r = racine() ?: return null
        val noeuds = ArrayList<AccessibilityNodeInfo>()
        val lignes = ArrayList<String>()
        var sensible = false
        fun visite(n: AccessibilityNodeInfo?, prof: Int) {
            if (n == null || prof > 40 || noeuds.size >= 60) return
            if (n.isPassword) sensible = true
            if (n.isVisibleToUser && !n.isPassword) {
                val edit = n.isEditable || saisie(n)
                if (n.isClickable || n.isCheckable || edit) {
                    val l = libelle(n).trim()
                    if (l.isNotEmpty() || edit) {
                        noeuds.add(n)
                        val pre = if (edit) "[champ] " else if (n.isCheckable) (if (n.isChecked) "[coché] " else "[case] ") else ""
                        lignes.add(noeuds.size.toString() + ". " + pre + (if (l.isEmpty()) "(sans nom)" else l.take(40)))
                    }
                }
            }
            for (i in 0 until n.childCount) visite(n.getChild(i), prof + 1)
        }
        visite(r, 0)
        if (sensible) return null
        noeudsEcran = noeuds
        val t = ArrayList<String>()
        textes(r, t)
        val vu = t.map { it.trim() }.filter { it.length >= 2 }.distinct().take(30).joinToString(" | ") { it.take(80) }
        if (Regex("mot de passe|code pin|cvv|numero de carte|iban").containsMatchIn(norm(vu))) return null
        return "Appli : " + (r.packageName ?: "?") + "\nÉléments :\n" + (if (lignes.isEmpty()) "(aucun)" else lignes.joinToString("\n")) + "\nTexte visible : " + vu
    }

    fun libelleIndex(i: Int): String {
        val n = noeudsEcran.getOrNull(i - 1) ?: return ""
        return libelle(n).trim()
    }

    fun cliquerIndex(i: Int, long: Boolean): Boolean {
        val n = noeudsEcran.getOrNull(i - 1) ?: return false
        if (long) return appuiLong(n)
        if (cliquer(n)) return true
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        return toucher(r.exactCenterX(), r.exactCenterY())
    }

    fun taperIndex(i: Int, texte: String, valider: Boolean): String {
        val n = noeudsEcran.getOrNull(i - 1) ?: return "numéro invalide"
        if (n.isPassword) return "champ de mot de passe refusé"
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!ecrire(n, texte)) return "écriture impossible"
        if (valider) {
            try { Thread.sleep(400L) } catch (e: Exception) { }
            validerChamp()
        }
        return "écrit"
    }

    fun taperPin(pin: String, l: Int, h: Int): Boolean {
        Thread {
            // Pendant la saisie seulement, Astra a le droit de lire l'ecran de verrouillage.
            var anciens: Array<String>? = null
            var flagsAvant = 0
            try {
                val i1 = serviceInfo
                if (i1 != null) {
                    anciens = i1.packageNames
                    flagsAvant = i1.flags
                    i1.packageNames = null
                    i1.flags = i1.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    serviceInfo = i1
                }
            } catch (e: Exception) {
            }
            try {
                Thread.sleep(300)
                var essai = 0
                var lu = scannerPin(l, h)
                while (lu.first.size < 5 && essai < 12) {
                    Thread.sleep(150)
                    lu = scannerPin(l, h)
                    essai++
                }
                Journal.ajouter("PIN : " + lu.first.size + " touches lues" +
                    (if (lu.first.size < 5) " (positions fixes)" else ""))
                val carte = HashMap<Int, android.graphics.Rect>(lu.first)
                for (ch in pin) {
                    if (!ch.isDigit()) continue
                    val d = ch - '0'
                    val r = carte[d] ?: scannerPin(l, h).first[d]
                    if (r != null) {
                        toucherAttendre(r.exactCenterX(), r.exactCenterY())
                    } else {
                        val col = if (d == 0) 1 else (d - 1) % 3
                        val lig = if (d == 0) 3 else (d - 1) / 3
                        toucherAttendre(l * pinX[col], h * pinY[lig])
                    }
                    Thread.sleep(120)
                }
                Thread.sleep(150)
                val fin = scannerPin(l, h).second
                if (fin != null) {
                    toucherAttendre(fin.exactCenterX(), fin.exactCenterY())
                    Journal.ajouter("PIN : touche Entrer appuyée")
                }
            } finally {
                try {
                    val i2 = serviceInfo
                    if (i2 != null && anciens != null) {
                        i2.packageNames = anciens
                        i2.flags = flagsAvant
                        serviceInfo = i2
                    }
                } catch (e: Exception) {
                }
            }
        }.start()
        return true
    }

    fun taperPinAncien(pin: String, l: Int, h: Int): Boolean {
        Thread.sleep(800)
        for (ch in pin) {
            if (!ch.isDigit()) continue
            val d = ch - '0'
            val col = if (d == 0) 1 else (d - 1) % 3
            val lig = if (d == 0) 3 else (d - 1) / 3
            toucher(l * pinX[col], h * pinY[lig])
            Thread.sleep(450)
        }
        return true
    }
}

// patch_actions applique
// patch_vitesse applique
// patch_pin_vite applique
// patch_pilote applique
// patch_pilote2 applique
// patch_autonome applique
