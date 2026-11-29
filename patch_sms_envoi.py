#!/usr/bin/env python3
# Lancer depuis ~/Astra :  python patch_sms_envoi.py
# Rend l'envoi de SMS fiable (Sms.kt et Messagerie.kt) :
#  - choisit le numero mobile du contact (pas le fixe ni un ancien numero)
#  - utilise la SIM par defaut pour les SMS (double SIM)
#  - attend la vraie confirmation d'Android (plus de faux "SMS envoye")
#  - note l'erreur exacte dans le journal
import shutil
import sys

BASE = "app/src/main/java/com/xillyam/astra/"
F_SMS = BASE + "Sms.kt"
F_MSG = BASE + "Messagerie.kt"

sms = open(F_SMS, encoding="utf-8").read()
msg = open(F_MSG, encoding="utf-8").read()

if "CountDownLatch" in sms:
    print("Déjà appliqué, rien à faire.")
    sys.exit(0)

# ---------- 1) Sms.kt : debut du fichier jusqu'a la fonction distance() conservee ----------
debut = sms.find("    private fun distance(")
fin = sms.find("    fun envoyer(")
if debut < 0 or fin < 0:
    print("ERREUR : repères introuvables dans Sms.kt. Rien modifié.")
    sys.exit(1)
distance = sms[debut:fin]

NOUVEAU_SMS = '''package com.xillyam.astra

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object Sms {
    private class Res(val num: String? = null, val nom: String = "", val erreur: String? = null)

    private fun autorise(ctx: Context, p: String): Boolean =
        ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // Un contact peut avoir plusieurs numeros : on prefere le mobile.
    private fun scoreNumero(num: String, type: Int): Int {
        val n = num.filter { it.isDigit() || it == '+' }
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) return 3
        if (n.startsWith("06") || n.startsWith("07") || n.startsWith("+336") ||
            n.startsWith("+337") || n.startsWith("00336") || n.startsWith("00337")) return 3
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_HOME ||
            type == ContactsContract.CommonDataKinds.Phone.TYPE_WORK) return 1
        return 2
    }

    private fun garder(m: LinkedHashMap<String, String>, sc: HashMap<String, Int>, nom: String, num: String, s: Int) {
        val ancien = sc[nom]
        if (ancien == null || s > ancien) {
            m[nom] = num
            sc[nom] = s
        }
    }

    private fun trouver(ctx: Context, saisi: String): Res {
        val s = saisi.trim()
        if (s.any { it.isDigit() } && s.none { it.isLetter() } && s.count { it.isDigit() } >= 8) {
            return Res(s.filter { it.isDigit() || it == '+' }, s)
        }
        if (!autorise(ctx, Manifest.permission.READ_CONTACTS)) {
            return Res(erreur = "Il faut autoriser les contacts pour Astra dans les réglages.")
        }
        val cible = AstraAccess.norm(s)
        if (cible.isEmpty()) return Res(erreur = "Je n'ai pas compris le nom.")
        val mot = cible.split(" ").firstOrNull { it.length >= 3 } ?: cible
        val exacts = LinkedHashMap<String, String>()
        val proches = LinkedHashMap<String, String>()
        val tous = LinkedHashMap<String, String>()
        val scE = HashMap<String, Int>()
        val scP = HashMap<String, Int>()
        val scT = HashMap<String, Int>()
        val c = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE
            ), null, null, null
        )
        c?.use {
            while (it.moveToNext()) {
                val nom = it.getString(0) ?: continue
                val num = it.getString(1) ?: continue
                val sc = scoreNumero(num, it.getInt(2))
                val nn = AstraAccess.norm(nom)
                garder(tous, scT, nom, num, sc)
                if (nn == cible) {
                    garder(exacts, scE, nom, num, sc)
                } else if (nn.contains(cible) || nn.split(" ").any { w -> w.startsWith(mot) }) {
                    garder(proches, scP, nom, num, sc)
                }
            }
        }
        var liste = if (exacts.isNotEmpty()) exacts else proches
        if (liste.isEmpty() && mot.length >= 3) {
            val seuil = if (mot.length >= 6) 2 else 1
            var mini = 99
            val flous = LinkedHashMap<String, String>()
            for ((nom, num) in tous) {
                val d = AstraAccess.norm(nom).split(" ").minOfOrNull { w -> distance(w, mot) } ?: 99
                if (d > seuil) continue
                if (d < mini) { mini = d; flous.clear() }
                if (d == mini) flous[nom] = num
            }
            liste = flous
        }
        if (liste.isEmpty()) return Res(erreur = "Je ne trouve pas " + s + " dans tes contacts.")
        if (liste.size > 1) {
            return Res(erreur = "J'ai plusieurs contacts : " + liste.keys.take(3).joinToString(", ") + ". Précise le nom.")
        }
        val e = liste.entries.first()
        return Res(e.value.filter { it.isDigit() || it == '+' }, e.key)
    }

''' + distance + '''    // SIM par defaut pour les SMS (important en double SIM)
    private fun gestionnaire(ctx: Context): SmsManager {
        val id = try { SubscriptionManager.getDefaultSmsSubscriptionId() } catch (e: Exception) { -1 }
        val valide = id != SubscriptionManager.INVALID_SUBSCRIPTION_ID && id >= 0
        if (Build.VERSION.SDK_INT >= 31) {
            val base = ctx.getSystemService(SmsManager::class.java)
            return if (valide) base.createForSubscriptionId(id) else base
        }
        @Suppress("DEPRECATION")
        return if (valide) SmsManager.getSmsManagerForSubscriptionId(id) else SmsManager.getDefault()
    }

    fun envoyer(ctx0: Context, contact: String, message: String): String {
        val ctx = ctx0.applicationContext
        if (!autorise(ctx, Manifest.permission.SEND_SMS)) {
            Journal.ajouter("[sms] permission SEND_SMS refusée")
            return "Il faut autoriser l'envoi de SMS pour Astra dans les réglages de l'application."
        }
        if (message.isBlank()) return "Le message est vide."
        val r = trouver(ctx, contact)
        if (r.erreur != null) {
            Journal.ajouter("[sms] " + r.erreur)
            return r.erreur
        }
        val num = r.num ?: return "Je n'ai pas de numéro."
        val action = "com.xillyam.astra.SMS_ENVOI_" + System.nanoTime()
        var rec: BroadcastReceiver? = null
        try {
            val sm = gestionnaire(ctx)
            val parts = sm.divideMessage(message)
            val attente = CountDownLatch(parts.size)
            val ok = AtomicBoolean(true)
            rec = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    if (resultCode != Activity.RESULT_OK) {
                        ok.set(false)
                        Journal.ajouter("[sms] échec Android, code " + resultCode)
                    }
                    attente.countDown()
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(rec, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            } else {
                ctx.registerReceiver(rec, IntentFilter(action))
            }
            val sent = ArrayList<PendingIntent>()
            for (k in 0 until parts.size) {
                sent.add(PendingIntent.getBroadcast(
                    ctx, k, Intent(action).setPackage(ctx.packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            sm.sendMultipartTextMessage(num, null, parts, sent, null)
            val fini = attente.await(25, TimeUnit.SECONDS)
            if (!fini) {
                Journal.ajouter("[sms] pas de confirmation Android")
                return "Je n'ai pas reçu de confirmation d'envoi du SMS à " + r.nom + "."
            }
            if (!ok.get()) {
                return "Le SMS à " + r.nom + " n'est pas parti. Vérifie le réseau et la carte SIM."
            }
            return "SMS envoyé à " + r.nom + "."
        } catch (e: Exception) {
            Journal.ajouter("[sms] erreur : " + e)
            return "Je n'ai pas pu envoyer le SMS."
        } finally {
            try { if (rec != null) ctx.unregisterReceiver(rec) } catch (e: Exception) { }
        }
    }
}
'''

# ---------- 2) Messagerie.kt : memoriser l'appli SMS apres un vrai envoi ----------
ancien = '''val r = try { Sms.envoyer(ctx, c, m) } catch (e: Exception) { "Je n'ai pas pu envoyer le SMS." }'''
if msg.count(ancien) != 1:
    print("ERREUR : repère SMS trouvé %d fois dans Messagerie.kt. Rien modifié." % msg.count(ancien))
    sys.exit(1)
nouveau = ancien + '''
                    try { if (r.contains("envoyé") && !r.contains(" pas ")) { Memoire.compter(ctx, c, "SMS"); Effacer.noter("SMS", c, m) } } catch (e: Exception) { }'''
msg = msg.replace(ancien, nouveau, 1)

shutil.copy(F_SMS, F_SMS + ".bak_sms")
shutil.copy(F_MSG, F_MSG + ".bak_sms")
open(F_SMS, "w", encoding="utf-8").write(NOUVEAU_SMS)
open(F_MSG, "w", encoding="utf-8").write(msg)

print("Patch appliqué (sauvegardes en .bak_sms).")
print("Ensuite : git add -A && git commit -m 'sms fiable' && git push")
