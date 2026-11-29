package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Réponses sans internet : heure, date, batterie, calculs, blagues, politesse. */
object Hors {
    private val blagues = listOf(
        "Pourquoi les plongeurs plongent-ils toujours en arrière ? Parce que sinon ils tombent dans le bateau.",
        "Qu'est-ce qu'un crocodile qui surveille la pharmacie ? Un Lacoste garde.",
        "Que fait une fraise sur un cheval ? Tagada tagada.",
        "Pourquoi les robots ne stressent jamais ? Ils ont des nerfs d'acier."
    )

    private fun norm(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9+*/.,% -]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    fun repondre(ctx: Context, texte: String): String? {
        val n = Epure.nettoyer(Nombres.convertir(norm(texte)))
        try {
            val sv = Souvenir.repondre(ctx, n)
            if (sv != null) return sv
            val ev = Envoi.repondre(ctx, n, texte)
            if (ev != null) return ev
            val dm = Demande.repondre(ctx, n, texte)
            if (dm != null) return dm
            val plus = HorsPlus.repondre(ctx, n)
            if (plus != null) return plus
            if (n.contains("quelle heure") || (n.contains("l heure") && n.contains("il est"))) {
                val c = Calendar.getInstance()
                val h = c.get(Calendar.HOUR_OF_DAY)
                val m = c.get(Calendar.MINUTE)
                return "Il est " + h + " heures" + (if (m == 0) " pile." else " " + m + ".")
            }
            if (n.contains("quel jour") || n.contains("quelle date") || n.contains("la date")) {
                val f = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRENCH)
                return "Nous sommes le " + f.format(Date()) + "."
            }
            if ((n.contains("batterie") || n.contains("charge") || n.contains("pile")) &&
                (n.contains("combien") || n.contains("reste") || n.contains("niveau") || n.contains("pourcent"))) {
                val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val niv = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val ech = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (niv >= 0 && ech > 0) return "Il te reste " + (niv * 100 / ech) + " pour cent de batterie."
            }
            val dir = directes(ctx, n)
            if (dir != null) return dir
            val act = actions(ctx, n)
            if (act != null) return act
            val calc = calcul(n)
            if (calc != null) return calc
            if (n.contains("blague")) return blagues.random()
            if (n.length < 30) {
                if (n.contains("merci")) return "Avec plaisir."
                if (n.contains("ca va")) return "Ça va bien, merci. Je suis hors ligne, mais je gère encore les commandes du téléphone."
                if (Regex("\\b(bonjour|salut|coucou|bonsoir)\\b").containsMatchIn(n))
                    return "Salut ! Je suis hors ligne, mais je t'écoute."
            }
        } catch (e: Exception) { }
        return null
    }

    private var lampe = false

    private fun actions(ctx: Context, n: String): String? {
        if (Regex("\\b(lampe|torche|lumiere)\\b").containsMatchIn(n)) {
            val allume = Regex("\\b(allume|active|mets|met)\\b").containsMatchIn(n)
            val eteint = Regex("\\b(eteins|eteint|coupe|desactive|arrete)\\b").containsMatchIn(n)
            if (allume || eteint) {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return "Je ne trouve pas de lampe sur ce téléphone."
                lampe = allume && !eteint
                cm.setTorchMode(id, lampe)
                return if (lampe) "Lampe allumée." else "Lampe éteinte."
            }
        }
        if (Regex("\\b(volume|son)\\b").containsMatchIn(n)) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val st = android.media.AudioManager.STREAM_MUSIC
            val max = am.getStreamMaxVolume(st)
            val pc = Regex("(\\d{1,3}) ?(pour cent|%)").find(n)
            if (pc != null) {
                val v = pc.groupValues[1].toInt().coerceIn(0, 100)
                am.setStreamVolume(st, Math.round(max * v / 100f), 0)
                return "Volume à " + v + " pour cent."
            }
            if (Regex("\\b(monte|augmente|plus fort|fort)\\b").containsMatchIn(n)) {
                am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_RAISE, 0)
                return "Volume augmenté."
            }
            if (Regex("\\b(baisse|diminue|moins fort|doucement)\\b").containsMatchIn(n)) {
                am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_LOWER, 0)
                return "Volume baissé."
            }
        }
        return null
    }

    private fun directes(ctx: Context, n: String): String? {
        // Minuteur : "mets un minuteur de 5 minutes", "minuteur 1 heure 30"
        if (Regex("\\b(minuteur|minuterie|timer)\\b").containsMatchIn(n)) {
            var s = 0
            Regex("(\\d+) ?(heures?|h|minutes?|min|secondes?|sec)\\b").findAll(n).forEach { m ->
                val v = m.groupValues[1].toInt()
                val u = m.groupValues[2]
                s += if (u.startsWith("h")) v * 3600 else if (u.startsWith("m")) v * 60 else v
            }
            if (s <= 0) return "Quelle durée ?"
            val i = Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, s)
                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            val parts = ArrayList<String>()
            if (s / 3600 > 0) parts.add((s / 3600).toString() + " heures")
            if (s % 3600 / 60 > 0) parts.add((s % 3600 / 60).toString() + " minutes")
            if (s % 60 > 0) parts.add((s % 60).toString() + " secondes")
            return "Minuteur de " + parts.joinToString(" ") + " lancé."
        }
        // Alarme : "mets une alarme à 7 heures 30", "réveille-moi à 6h"
        if (Regex("\\b(alarme|reveil|reveille moi)\\b").containsMatchIn(n)) {
            val m = Regex("\\b(\\d{1,2}) ?(?:h|heures?) ?(\\d{1,2})?\\b").find(n) ?: return "À quelle heure ?"
            val h = m.groupValues[1].toInt()
            val mi = if (m.groupValues[2].isEmpty()) 0 else m.groupValues[2].toInt()
            if (h !in 0..23 || mi !in 0..59) return "À quelle heure ?"
            val i = Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                .putExtra(android.provider.AlarmClock.EXTRA_HOUR, h)
                .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, mi)
                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return "Alarme réglée à " + h + " heures " + mi + "."
        }
        // Appel : "appelle maman", "appelle le 0612345678"
        val ap = Regex("^(?:astra )?(?:appelle|appeler)(?: moi)? (?:a |au |le |la |l )?(.+)$").find(n)
        if (ap != null) {
            val cible = ap.groupValues[1].trim()
            val chiffres = cible.filter { it.isDigit() }
            return if (chiffres.length >= 6) Appel.demarrer(ctx, "", chiffres) else Appel.demarrer(ctx, Souvenir.contact(ctx, cible), "")
        }
        // Applis : "ouvre WhatsApp", "lance YouTube" (le déverrouillage est traité avant)
        val ou = Regex("^(?:astra )?(?:ouvre|ouvrir|lance|lancer)(?: moi)? (?:l |la |le |les |mon |ma )?(.+)$").find(n)
        if (ou != null) {
            val nom = ou.groupValues[1].trim()
            if (Regex("\\b(tel|telephone|portable|phone|mobile|smartphone|ecran|session)\\b").containsMatchIn(nom)) return null
            return AppLauncher.ouvrir(ctx, nom)
        }
        return null
    }

    private fun calcul(n: String): String? {
        if (!Regex("combien|calcul|resultat|font|fait|egal").containsMatchIn(n)) return null
        val nb = "(-?\\d+(?:[.,]\\d+)?)"
        val m = Regex(nb + " ?(divise par|multiplie par|plus|moins|fois|x|\\*|\\+|-|/) ?" + nb).find(n) ?: return null
        val a = m.groupValues[1].replace(",", ".").toDouble()
        val b = m.groupValues[3].replace(",", ".").toDouble()
        val r = when (m.groupValues[2]) {
            "plus", "+" -> a + b
            "moins", "-" -> a - b
            "fois", "x", "*", "multiplie par" -> a * b
            else -> {
                if (b == 0.0) return "On ne peut pas diviser par zéro."
                a / b
            }
        }
        val s = if (r == Math.floor(r) && Math.abs(r) < 1e15) r.toLong().toString()
                else String.format(Locale.FRENCH, "%.2f", r)
        return "Ça fait " + s + "."
    }
}
