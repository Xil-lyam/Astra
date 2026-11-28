package com.xillyam.astra

import android.accessibilityservice.AccessibilityService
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
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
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
        collecter(racine(), l)
        Journal.ajouter("[diag] " + l.take(25).joinToString(" | "))
        return m
    }

    private fun ouvrirRecherche(): AccessibilityNodeInfo? {
        val b = attendre(5000) { parcourir(racine()) { rechercheBtn(it) } } ?: return null
        cliquer(b)
        return attendre(5000) { parcourir(racine()) { saisie(it) } }
    }

    fun envoyer(contact: String, message: String): String {
        val cible = norm(contact)
        if (cible.isEmpty()) return "Je n'ai pas compris le nom."
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible

        attendre(8000) { racine() } ?: return diag("Messenger ne s'est pas ouvert.")
        Thread.sleep(1500)

        val champ = attendre(3000) { parcourir(racine()) { saisie(it) } }
            ?: ouvrirRecherche()
            ?: return diag("Je ne trouve pas la recherche.")
        ecrire(champ, contact)
        Thread.sleep(2000)

        val res = attendre(6000) { parcourir(racine()) { n -> !saisie(n) && correspond(libelle(n), cible, mot) } }
            ?: return diag("Je ne trouve pas " + contact + " dans Messenger.")
        cliquer(res)
        Thread.sleep(2500)

        val zone = attendre(6000) { parcourir(racine()) { n -> saisie(n) && norm(n.text?.toString() ?: "") != cible } }
            ?: return diag("Je ne trouve pas la zone de message.")
        ecrire(zone, message)
        Thread.sleep(1000)

        val env = attendre(4000) { parcourir(racine()) { n -> val l = norm(libelle(n)); l == "envoyer" || l == "send" } }
            ?: return diag("Je ne trouve pas le bouton Envoyer.")
        cliquer(env)
        return "Message envoyé à " + contact + "."
    }
}
