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

    fun texte(): String = lignes.joinToString("\n")
}
