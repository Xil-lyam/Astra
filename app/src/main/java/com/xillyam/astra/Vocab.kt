package com.xillyam.astra

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract

object Vocab {
    private var cache = ""
    private var quand = 0L

    fun vider() { cache = ""; quand = 0L }

    fun prompt(ctx: Context): String {
        val maintenant = System.currentTimeMillis()
        if (cache.isNotEmpty() && maintenant - quand < 600000) return cache
        val mots = LinkedHashSet<String>()
        mots.addAll(listOf("Astra", "Claude", "ChatGPT", "Messenger", "SMS"))
        try { mots.addAll(Noms.liste(ctx)) } catch (e: Exception) { }
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                val c = ctx.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
                    null, null, "starred DESC"
                )
                c?.use {
                    var n = 0
                    while (it.moveToNext() && n < 25) {
                        val nom = it.getString(0) ?: continue
                        val prenom = nom.trim().split(" ").firstOrNull() ?: continue
                        if (prenom.length >= 2) { mots.add(prenom); n++ }
                    }
                }
            }
        } catch (e: Exception) { }
        try {
            val pm = ctx.packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(i, 0).map { it.loadLabel(pm).toString() }
                .distinct().sorted().take(20).forEach { mots.add(it) }
        } catch (e: Exception) { }
        val ordres = "Ordres : ouvre, ferme, appelle, envoie un message, écris à, allume la lampe, éteins, " +
            "volume, luminosité, mets de la musique, minuteur, alarme, capture d'écran, prends une photo, banc d'essai, pause. "
        val t = "Astra, assistant vocal. " + ordres + "Vocabulaire : " + mots.joinToString(", ") + "."
        cache = t.take(600)
        quand = maintenant
        return cache
    }
}
// patch_voix applique
