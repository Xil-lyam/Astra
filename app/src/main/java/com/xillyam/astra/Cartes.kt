package com.xillyam.astra

import java.util.concurrent.CopyOnWriteArrayList

object Cartes {
    class Carte(val id: Int, @Volatile var titre: String, @Volatile var texte: String) {
        @Volatile var epinglee = false
        @Volatile var rev = 0
    }

    private val cartes = CopyOnWriteArrayList<Carte>()
    private var compteur = 0

    fun liste(): List<Carte> = cartes.toList()

    // Une nouvelle recherche remplace la derniere carte non epinglee, sinon elle ouvre une nouvelle carte.
    @Synchronized
    fun poser(titre: String, texte: String) {
        val t = texte.trim()
        if (t.isEmpty()) return
        val libre = cartes.lastOrNull { !it.epinglee }
        if (libre != null) {
            libre.titre = titre
            libre.texte = t
            libre.rev++
        } else {
            compteur++
            cartes.add(Carte(compteur, titre, t))
        }
        while (cartes.size > 4) cartes.removeAt(0)
    }

    @Synchronized
    fun epingler(): Boolean {
        val c = cartes.lastOrNull { !it.epinglee } ?: return false
        c.epinglee = true
        c.rev++
        return true
    }

    @Synchronized
    fun retirer(id: Int) {
        cartes.removeAll { it.id == id }
    }

    @Synchronized
    fun vider() {
        cartes.clear()
    }
}
