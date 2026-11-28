package com.xillyam.astra

object Etat {
    class Tache(val nom: String, val detail: String) {
        @Volatile var res = ""
        @Volatile var fini = false
    }
    @Volatile var parle = false
    @Volatile var reflechit = false
    @Volatile var taches: List<Tache> = emptyList()
    @Volatile var courant = -1
    @Volatile var tDebut = 0L
    @Volatile var tFin = 0L

    fun nouvelles(l: List<Pair<String, String>>) {
        taches = l.map { Tache(it.first, it.second) }
        courant = 0
        tDebut = System.currentTimeMillis()
        tFin = tDebut
    }

    fun debut(i: Int) { courant = i }

    fun finir(i: Int, r: String) {
        taches.getOrNull(i)?.let { it.res = r; it.fini = true }
        tFin = System.currentTimeMillis()
    }

    fun visibles(): Boolean {
        val l = taches
        if (l.isEmpty()) return false
        val now = System.currentTimeMillis()
        if (now - tDebut > 60000) return false
        return l.any { !it.fini } || now - tFin < 12000
    }
}
