package com.xillyam.astra

import android.content.Context

/** Fenetres flottantes du lecteur Musique. Version minimale : pas encore d'affichage. */
object MusiqueFenetres {
    @Volatile var visible = false
        private set

    fun afficher(c: Context) {
        visible = true
    }

    fun masquer() {
        visible = false
    }
}
