package com.xillyam.astra

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** Cadre decoratif bleu et argent, dans le style de l'icone. Ne reagit pas au toucher. */
class CadreView(c: Context) : View(c) {
    private val d = resources.displayMetrics.density
    private val lueur = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fin = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val argent = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val cyan = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        argent.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFFF2F7FF.toInt(), 0xFF7E90A8.toInt(), 0xFFDDE8F7.toInt(), 0xFF6D7F98.toInt()),
            null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(cv: Canvas) {
        val ins = 5f * d
        val l = ins
        val t = ins
        val r = width - ins
        val b = height - ins
        val rr = 26f * d
        val long = 58f * d

        rect.set(l, t, r, b)
        lueur.strokeWidth = 7f * d
        lueur.color = 0x331E90FF
        cv.drawRoundRect(rect, rr, rr, lueur)
        lueur.strokeWidth = 2.4f * d
        lueur.color = 0xE02E9BFF.toInt()
        cv.drawRoundRect(rect, rr, rr, lueur)

        rect.set(l + 8f * d, t + 8f * d, r - 8f * d, b - 8f * d)
        fin.strokeWidth = 1f * d
        fin.color = 0x555CC8FF
        cv.drawRoundRect(rect, rr - 6f * d, rr - 6f * d, fin)

        argent.strokeWidth = 4.5f * d
        rect.set(l, t, l + 2 * rr, t + 2 * rr)
        cv.drawArc(rect, 180f, 90f, false, argent)
        rect.set(r - 2 * rr, t, r, t + 2 * rr)
        cv.drawArc(rect, 270f, 90f, false, argent)
        rect.set(r - 2 * rr, b - 2 * rr, r, b)
        cv.drawArc(rect, 0f, 90f, false, argent)
        rect.set(l, b - 2 * rr, l + 2 * rr, b)
        cv.drawArc(rect, 90f, 90f, false, argent)

        cv.drawLine(l + rr, t, l + rr + long, t, argent)
        cv.drawLine(r - rr - long, t, r - rr, t, argent)
        cv.drawLine(l + rr, b, l + rr + long, b, argent)
        cv.drawLine(r - rr - long, b, r - rr, b, argent)
        cv.drawLine(l, t + rr, l, t + rr + long, argent)
        cv.drawLine(l, b - rr - long, l, b - rr, argent)
        cv.drawLine(r, t + rr, r, t + rr + long, argent)
        cv.drawLine(r, b - rr - long, r, b - rr, argent)

        cyan.strokeWidth = 3f * d
        cyan.color = 0xFF3DB8FF.toInt()
        val mx = width / 2f
        val my = height / 2f
        val m = 34f * d
        cv.drawLine(mx - m, t, mx + m, t, cyan)
        cv.drawLine(mx - m, b, mx + m, b, cyan)
        cv.drawLine(l, my - m, l, my + m, cyan)
        cv.drawLine(r, my - m, r, my + m, cyan)
    }
}
