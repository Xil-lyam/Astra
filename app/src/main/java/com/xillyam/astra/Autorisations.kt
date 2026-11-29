package com.xillyam.astra

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

class Autorisations(private val act: Activity) {

    companion object { const val CODE = 100 }

    private val prefs = act.getSharedPreferences("astra", Context.MODE_PRIVATE)
    private var enCours = false
    private var attenteReglage = false
    private var tLancement = 0L
    private var etape = 0

    private fun normales(): List<String> {
        val l = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) {
            l.add(Manifest.permission.POST_NOTIFICATIONS)
            l.add(Manifest.permission.READ_MEDIA_AUDIO)
            l.add(Manifest.permission.READ_MEDIA_IMAGES)
            l.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            l.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return l
    }

    // A appeler une fois dans onCreate
    fun demarrer() {
        if (prefs.getBoolean("perm_faites", false)) return
        enCours = true
        val manquantes = normales().filter {
            act.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (manquantes.isEmpty()) suite()
        else act.requestPermissions(manquantes.toTypedArray(), CODE)
    }

    // A appeler dans onResume (retour des reglages)
    fun reprendre() {
        if (enCours && attenteReglage && System.currentTimeMillis() - tLancement > 800) {
            attenteReglage = false
            suite()
        }
    }

    // A appeler quand onRequestPermissionsResult arrive avec CODE
    fun suite() {
        while (etape < 3) {
            val e = etape
            etape++
            val intent: Intent? = when (e) {
                0 -> if (!Settings.canDrawOverlays(act))
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + act.packageName)) else null
                1 -> {
                    val pm = act.getSystemService(Context.POWER_SERVICE) as PowerManager
                    if (!pm.isIgnoringBatteryOptimizations(act.packageName))
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + act.packageName)) else null
                }
                else -> if (!accessibiliteActive())
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) else null
            }
            if (intent != null) {
                attenteReglage = true
                tLancement = System.currentTimeMillis()
                try { act.startActivity(intent) } catch (ex: Exception) { attenteReglage = false; continue }
                return
            }
        }
        enCours = false
        prefs.edit().putBoolean("perm_faites", true).apply()
    }

    private fun accessibiliteActive(): Boolean {
        val s = Settings.Secure.getString(
            act.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains(act.packageName)
    }
}
