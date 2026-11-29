// ASTRA-TRANSPARENCE
package com.xillyam.astra

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Collections
import java.util.WeakHashMap

/** Transparence commune a toutes les fenetres d'Astra, reglable en direct et memorisee. */
object Transparence {
    private val ui = Handler(Looper.getMainLooper())
    private val fonds = Collections.newSetFromMap(WeakHashMap<GradientDrawable, Boolean>())

    fun valeur(c: Context): Float =
        c.applicationContext.getSharedPreferences("astra", Context.MODE_PRIVATE).getFloat("opacite", 0.7f)

    fun enregistrer(c: Context, d: GradientDrawable) {
        fonds.add(d)
        d.alpha = (valeur(c) * 255).toInt()
    }

    fun regler(c: Context, v: Float): String {
        val n = v.coerceIn(0.2f, 1.0f)
        c.applicationContext.getSharedPreferences("astra", Context.MODE_PRIVATE)
            .edit().putFloat("opacite", n).apply()
        ui.post { for (d in fonds.toList()) d.alpha = (n * 255).toInt() }
        return "Fenêtres réglées à " + (n * 100).toInt() + " pour cent d'opacité."
    }

    fun curseur(c: Context, etiquette: Boolean = true): View {
        val dens = c.resources.displayMetrics.density
        val ligne = LinearLayout(c)
        ligne.orientation = LinearLayout.HORIZONTAL
        ligne.gravity = Gravity.CENTER_VERTICAL
        ligne.setPadding(0, (4 * dens).toInt(), 0, 0)
        if (etiquette) {
            val t = TextView(c)
            t.text = "OPACITÉ"
            t.textSize = 10f
            t.setTextColor(0xFF7FB7D6.toInt())
            t.typeface = Typeface.MONOSPACE
            ligne.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val sb = SeekBar(c)
        sb.max = 80
        sb.progress = (valeur(c) * 100).toInt() - 20
        val teinte = ColorStateList.valueOf(0xFF38BDFF.toInt())
        sb.progressTintList = teinte
        sb.thumbTintList = teinte
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) regler(c, (20 + p) / 100f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        ligne.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return ligne
    }
}
