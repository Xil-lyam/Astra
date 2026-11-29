#!/usr/bin/env python3
# patch_permissions.py - Astra : demande toutes les autorisations au premier lancement
# Version pour MainActivity : Activity (pas ComponentActivity)
# Usage (depuis la racine du projet) : python patch_permissions.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."

PERMISSIONS = [
    "RECORD_AUDIO", "CAMERA", "READ_CONTACTS", "CALL_PHONE", "SEND_SMS",
    "READ_SMS", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION",
    "POST_NOTIFICATIONS", "READ_MEDIA_AUDIO", "READ_MEDIA_IMAGES",
    "READ_MEDIA_VIDEO", "READ_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW",
    "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
]

KOTLIN = '''package __PKG__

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
'''


def trouver(nom):
    for d, dirs, files in os.walk(RACINE):
        dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
        if nom in files:
            return os.path.join(d, nom)
    return None


def lire(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def ecrire(p, t):
    with open(p, "w", encoding="utf-8") as f:
        f.write(t)


# 1. Manifest
manifest = trouver("AndroidManifest.xml")
if not manifest:
    sys.exit("ERREUR : AndroidManifest.xml introuvable. Lance le script depuis la racine du projet.")
m = lire(manifest)
ajout = ""
for p in PERMISSIONS:
    if "android.permission." + p + '"' not in m:
        ajout += '    <uses-permission android:name="android.permission.%s" />\n' % p
if ajout:
    shutil.copy(manifest, manifest + ".bak")
    m2 = re.sub(r"(<manifest[^>]*>)", lambda x: x.group(1) + "\n" + ajout, m, count=1)
    if m2 == m:
        sys.exit("ERREUR : balise <manifest> introuvable.")
    ecrire(manifest, m2)
    print("Manifest : permissions ajoutees :\n" + ajout)
else:
    print("Manifest : toutes les permissions sont deja la.")

# 2. MainActivity
main = trouver("MainActivity.kt")
if not main:
    sys.exit("ERREUR : MainActivity.kt introuvable.")
src = lire(main)
pkg = re.search(r"^package\s+([\w.]+)", src, re.M)
if not pkg:
    sys.exit("ERREUR : package introuvable dans MainActivity.kt")
pkg = pkg.group(1)

# 3. Autorisations.kt (toujours reecrit)
dest = os.path.join(os.path.dirname(main), "Autorisations.kt")
ecrire(dest, KOTLIN.replace("__PKG__", pkg))
print("Cree :", dest)

# 4. Brancher dans MainActivity
if "Autorisations(this)" in src and "autor.reprendre()" in src:
    print("MainActivity : deja branche.")
    sys.exit(0)

shutil.copy(main, main + ".bak")

# nettoyage de l'ancienne version du patch (bloc ComponentActivity)
src = re.sub(r"\n[ \t]*// --- Astra : autorisations au premier lancement ---.*?// --- fin autorisations ---\n",
             "\n", src, flags=re.S)

erreurs = []

def remplacer(src, ancre, nouveau, nom):
    if ancre not in src:
        erreurs.append(nom)
        return src
    return src.replace(ancre, nouveau, 1)

src = remplacer(src,
    "    private val handler = Handler(Looper.getMainLooper())\n",
    "    private val handler = Handler(Looper.getMainLooper())\n    private lateinit var autor: Autorisations\n",
    "champ autor")

src = remplacer(src,
    "        setContentView(racine)\n",
    "        setContentView(racine)\n        autor = Autorisations(this)\n        autor.demarrer()\n",
    "setContentView(racine)")

src = remplacer(src,
    "        super.onRequestPermissionsResult(requestCode, permissions, grantResults)\n",
    "        super.onRequestPermissionsResult(requestCode, permissions, grantResults)\n"
    "        if (requestCode == Autorisations.CODE) {\n            autor.suite()\n            return\n        }\n",
    "onRequestPermissionsResult")

src = remplacer(src,
    "    override fun onResume() {\n        super.onResume()\n",
    "    override fun onResume() {\n        super.onResume()\n        if (::autor.isInitialized) autor.reprendre()\n",
    "onResume")

ecrire(main, src)

if erreurs:
    print("ATTENTION : points d'ancrage introuvables :", ", ".join(erreurs))
    print("Envoie-moi MainActivity.kt a nouveau.")
else:
    print("MainActivity : branche (champ, onCreate, onResume, onRequestPermissionsResult).")

print("\nTermine. Lance ensuite ton build GitHub.")
print("En cas d'erreur, envoie les lignes qui commencent par 'e:'.")
