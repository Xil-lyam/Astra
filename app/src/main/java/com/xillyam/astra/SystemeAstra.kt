// ASTRA-SYSTEME
package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings

object Systeme {

    private fun nouvelle(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    fun luminosite(ctx: Context, action: String, pourcent: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            try {
                nouvelle(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + ctx.packageName)))
            } catch (e: Exception) { }
            return "Autorise Astra à modifier les réglages, puis redemande."
        }
        val cr = ctx.contentResolver
        try {
            if (action == "auto") {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                return "Luminosité automatique activée."
            }
            val actuel = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255
            val n = when (action) {
                "plus" -> actuel + 20
                "moins" -> actuel - 20
                else -> pourcent
            }.coerceIn(1, 100)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, n * 255 / 100)
            return "Luminosité à " + n + " pour cent."
        } catch (e: Exception) {
            return "Je n'ai pas pu changer la luminosité."
        }
    }

    fun volume(ctx: Context, action: String, flux: String, pourcent: Int): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (flux.lowercase()) {
            "sonnerie" -> AudioManager.STREAM_RING
            "alarme" -> AudioManager.STREAM_ALARM
            "appel" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val nomFlux = when (stream) {
            AudioManager.STREAM_RING -> "de la sonnerie"
            AudioManager.STREAM_ALARM -> "des alarmes"
            AudioManager.STREAM_VOICE_CALL -> "des appels"
            else -> "du son"
        }
        try {
            val mx = am.getStreamMaxVolume(stream)
            val cur = am.getStreamVolume(stream)
            val pas = maxOf(1, mx / 5)
            when (action) {
                "monter" -> am.setStreamVolume(stream, minOf(mx, cur + pas), 0)
                "baisser" -> am.setStreamVolume(stream, maxOf(0, cur - pas), 0)
                "couper" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                "remettre" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
                else -> am.setStreamVolume(stream, (mx * pourcent.coerceIn(0, 100) / 100).coerceIn(0, mx), 0)
            }
            if (action == "couper") return "Volume " + nomFlux + " coupé."
            if (action == "remettre") return "Volume " + nomFlux + " remis."
            val n = am.getStreamVolume(stream) * 100 / maxOf(1, mx)
            return "Volume " + nomFlux + " à " + n + " pour cent."
        } catch (e: Exception) {
            return "Android refuse ce réglage de volume."
        }
    }

    // Android 10 et plus interdit aux applis d'activer le Wi-Fi ou le Bluetooth seules :
    // on ouvre le bon panneau.
    @Suppress("DEPRECATION")
    fun reseau(ctx: Context, quoi: String, allumer: Boolean): String {
        val wifi = quoi.lowercase().contains("wi") || quoi.lowercase().contains("fi")
        var etat: Boolean? = null
        if (wifi) {
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                etat = wm.isWifiEnabled
                if (Build.VERSION.SDK_INT < 29 && etat != allumer) {
                    wm.isWifiEnabled = allumer
                    return if (allumer) "Wi-Fi activé." else "Wi-Fi coupé."
                }
            } catch (e: Exception) { Journal.erreur("wifi", e) }
        }
        val nom = if (wifi) "Wi-Fi" else "Bluetooth"
        if (etat != null && etat == allumer) {
            return "Le " + nom + " est déjà " + (if (allumer) "activé." else "coupé.")
        }
        val i = if (wifi) {
            if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
        } else Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        return try {
            nouvelle(ctx, i)
            "J'ouvre les réglages " + nom + ", touche l'interrupteur."
        } catch (e: Exception) {
            "Je n'ai pas pu ouvrir les réglages " + nom + "."
        }
    }
}
