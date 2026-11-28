package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.provider.MediaStore

object AppareilPhoto {
    fun prendre(ctx: Context, video: Boolean, camera: String, secondes: Int): String {
        val acc = AstraAccess.instance ?: return "L'accessibilité d'Astra n'est pas activée."
        val c = AstraAccess.norm(camera)
        val cote = if (c.startsWith("avant") || c.contains("face") || c.contains("selfie") || c.contains("front")) "avant"
            else if (c.startsWith("arriere") || c.contains("derriere") || c.contains("back") || c.contains("rear")) "arriere"
            else ""
        val i = Intent(if (video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        if (cote == "avant") {
            i.putExtra("android.intent.extras.CAMERA_FACING", 1)
            i.putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
            i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
        } else if (cote == "arriere") {
            i.putExtra("android.intent.extras.CAMERA_FACING", 0)
            i.putExtra("android.intent.extras.LENS_FACING_BACK", 1)
            i.putExtra("android.intent.extra.USE_FRONT_CAMERA", false)
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            return "Je n'arrive pas à ouvrir l'appareil photo."
        }
        return acc.cameraAction(video, cote, secondes.coerceIn(3, 120))
    }
}
