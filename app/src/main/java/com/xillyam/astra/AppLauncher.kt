package com.xillyam.astra

import android.content.Context
import android.content.Intent
import java.text.Normalizer

object AppLauncher {
    private val ALIAS = mapOf(
        "cloud" to "claude", "clode" to "claude",
        "claud" to "claude", "clod" to "claude"
    )

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    fun ouvrir(ctx: Context, demande: String): String {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(i, 0)
            .map { Pair(norm(it.loadLabel(pm).toString()), it.activityInfo.packageName) }
        val noms = demande.split(Regex(" et |,"))
            .map { norm(it).replace(Regex("^((l|le|la|les|application|appli) )+"), "") }
            .filter { it.isNotEmpty() }
        val ouverts = ArrayList<String>()
        val rates = ArrayList<String>()
        for (brut in noms) {
            val n = ALIAS[brut] ?: brut
            val trouve = apps.firstOrNull { it.first == n }
                ?: apps.firstOrNull { it.first.contains(n) }
                ?: apps.firstOrNull { it.first.length >= 3 && n.contains(it.first) }
                ?: apps.firstOrNull { a -> Phonetique.proche(a.first, n) || a.first.split(" ").any { w -> w.length >= 4 && Phonetique.proche(w, n) } }
            val lancer = trouve?.let { pm.getLaunchIntentForPackage(it.second) }
            if (lancer != null) {
                lancer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(lancer)
                ouverts.add(trouve.first)
            } else rates.add(brut)
        }
        if (ouverts.isEmpty() && rates.isEmpty()) return "Quelle application ?"
        val a = if (ouverts.isNotEmpty()) "J'ouvre " + ouverts.joinToString(" et ") + ". " else ""
        val b = if (rates.isNotEmpty()) "Je ne trouve pas " + rates.joinToString(" ni ") + "." else ""
        return (a + b).trim()
    }
}
