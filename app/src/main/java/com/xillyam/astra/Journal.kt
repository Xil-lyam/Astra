package com.xillyam.astra

import java.util.concurrent.CopyOnWriteArrayList

object Journal {
    private val lignes = CopyOnWriteArrayList<String>()
    @Volatile var actif = false

    fun ajouter(texte: String) {
        lignes.add(texte)
        BullesFlottantes.nouvelleLigne(texte)
        while (lignes.size > 8) lignes.removeAt(0)
    }

    private var derniere = ""
    private var tDerniere = 0L

    fun erreur(quoi: String, e: Throwable) {
        val msg = "[erreur " + quoi + "] " + e.javaClass.simpleName +
            (e.message?.let { ": " + it.take(60) } ?: "")
        try { android.util.Log.e("Astra", msg, e) } catch (x: Throwable) { }
        val now = System.currentTimeMillis()
        if (msg == derniere && now - tDerniere < 10000) return
        derniere = msg
        tDerniere = now
        ajouter(msg)
    }

    fun texte(): String = lignes.joinToString("\n")
}
