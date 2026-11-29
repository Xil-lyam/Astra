package com.xillyam.astra

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.util.concurrent.ConcurrentHashMap

object Photos {
    @Volatile var rev = 0
    @Volatile var choisie: Long? = null
    @Volatile var ecouteur: (() -> Unit)? = null
    @Volatile private var ids: List<Long> = emptyList()
    val cache = ConcurrentHashMap<Long, Bitmap>()

    @Volatile var active: Long? = null
    @Volatile var parole: ((String) -> Unit)? = null
    private val detach = java.util.concurrent.CopyOnWriteArrayList<Long>()

    fun detachees(): List<Long> = detach.toList()

    // Photo sortie du bandeau : pas de change() ici, pour ne pas reconstruire le bandeau pendant le geste.
    fun detacher(id: Long) {
        if (id !in detach) detach.add(id)
        active = id
    }

    fun retirerDetachee(id: Long) {
        detach.remove(id)
        if (active == id) active = detach.lastOrNull()
        change()
    }

    fun fermerBandeau() {
        ids = emptyList()
        choisie = null
        cache.clear()
        change()
    }

    fun demander() {
        parole?.invoke("Que veux-tu faire de cette photo ?")
    }

    fun liste(): List<Long> = ids

    fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    // La photo que tu as touchee : sert aux prochaines actions (envoyer, decrire...).
    fun uriChoisie(): Uri? = (active ?: choisie)?.let { uri(it) }

    private fun change() {
        rev++
        ecouteur?.invoke()
    }

    fun choisir(id: Long) {
        choisie = id
        change()
    }

    fun vider() {
        PhotoCarte.fermerTout()
        detach.clear()
        active = null
        ids = emptyList()
        choisie = null
        cache.clear()
        change()
    }

    // Partage la photo choisie : WhatsApp ou Messenger si demande, sinon le menu Android.
    fun partager(ctx: Context, appli: String, contact: String = "", consigne: String = "", revenir: Boolean = true): String {
        val u = uriChoisie() ?: return "Aucune photo n'est choisie."
        val i = Intent(Intent.ACTION_SEND)
        i.type = "image/*"
        i.putExtra(Intent.EXTRA_STREAM, u)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val a = AstraAccess.norm(appli)
        val pkg = if (a.contains("whatsapp")) "com.whatsapp" else if (a.contains("messenger")) "com.facebook.orca" else if (a.contains("chatgpt") || a.contains("chat gpt")) "com.openai.chatgpt" else ""
        val direct = pkg.isNotEmpty() && ctx.packageManager.getLaunchIntentForPackage(pkg) != null
        if (direct) i.setPackage(pkg)
        return try {
            if (direct) ctx.startActivity(i)
            else ctx.startActivity(Intent.createChooser(i, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (direct && pkg == "com.openai.chatgpt") {
                val acc = AstraAccess.instance
                if (acc == null) "L'accessibilité n'est pas activée, écris la consigne dans ChatGPT."
                else acc.envoyerPhotoChatGpt(if (consigne.isBlank()) "Améliore cette photo" else consigne)
            } else if (direct && contact.isNotBlank()) {
                val acc = AstraAccess.instance
                if (acc == null) {
                    "L'accessibilité n'est pas activée, choisis le contact à l'écran."
                } else {
                    val r = acc.envoyerPhotoA(contact, pkg)
                    if (revenir) retour(ctx)
                    r
                }
            } else if (direct) "Choisis le contact à l'écran." else "Choisis l'appli à l'écran."
        } catch (e: Exception) {
            Journal.ajouter("[photo] " + e.javaClass.simpleName)
            "Je n'ai pas pu partager la photo."
        }
    }

    // "Envoie ca dans cette discussion" : lit la discussion WhatsApp ou Messenger ouverte, puis envoie la photo choisie.
    fun dansDiscussion(ctx: Context): String {
        if (uriChoisie() == null) return "Aucune photo n'est choisie. Touche une photo dans la fenêtre."
        val acc = AstraAccess.instance ?: return "L'accessibilité d'Astra n'est pas activée."
        val d = acc.discussionOuverte()
            ?: return "Je ne vois pas de discussion WhatsApp ou Messenger ouverte. Dis-moi à qui l'envoyer."
        Journal.ajouter("[photo] discussion lue : " + d.second + " (" + d.first + ")")
        val appli = if (d.first.startsWith("com.whatsapp")) "WhatsApp" else "Messenger"
        return partager(ctx, appli, d.second, "", false)
    }

    private fun retour(ctx: Context) {
        try {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            ctx.startActivity(i)
        } catch (e: Exception) { }
    }

    private fun permission(ctx: Context): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
                else Manifest.permission.READ_EXTERNAL_STORAGE
        return ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    fun montrer(ctx: Context, dossier: String, jours: Int): String {
        if (!permission(ctx)) return "Je n'ai pas accès à tes photos. Autorise Photos dans les réglages d'Astra."
        val cond = ArrayList<String>()
        val args = ArrayList<String>()
        if (jours > 0) {
            cond.add(MediaStore.Images.Media.DATE_ADDED + " >= ?")
            args.add(((System.currentTimeMillis() / 1000) - jours * 86400L).toString())
        }
        val cible = AstraAccess.norm(dossier)
        val res = ArrayList<Long>()
        val c = try {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                if (cond.isEmpty()) null else cond.joinToString(" AND "),
                if (args.isEmpty()) null else args.toTypedArray(),
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )
        } catch (e: Exception) { null } ?: return "Je n'ai pas pu lire tes photos."
        c.use {
            while (it.moveToNext() && res.size < 40) {
                if (cible.isNotEmpty() && !AstraAccess.norm(it.getString(1) ?: "").contains(cible)) continue
                res.add(it.getLong(0))
            }
        }
        if (res.isEmpty()) return "Je ne trouve aucune photo correspondante."
        ids = res
        choisie = null
        cache.clear()
        change()
        if (android.provider.Settings.canDrawOverlays(ctx)) {
            PhotosFenetre.afficher(ctx)
            return "Voilà " + res.size + " photos dans la fenêtre flottante. Touche celle que tu veux, puis dis-moi à qui l'envoyer ou dis : dans cette discussion."
        }
        try {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                ctx.startActivity(i)
            }
        } catch (e: Exception) { }
        return "Voilà " + res.size + " photos. Fais défiler et touche celle que tu veux."
    }

    fun miniature(ctx: Context, id: Long, taille: Int = 240): Bitmap? {
        try {
            val u = uri(id)
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (o.outWidth / (s * 2) >= taille && o.outHeight / (s * 2) >= taille) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            val b = ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
            val rot = try {
                ctx.contentResolver.openInputStream(u)?.use {
                    android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                } ?: 1
            } catch (e: Exception) { 1 }
            val deg = when (rot) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
            if (deg == 0f) return b
            val m = Matrix()
            m.postRotate(deg)
            return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        } catch (e: Exception) {
            return null
        }
    }
}
