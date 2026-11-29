// ASTRA-ZOOM
package com.xillyam.astra

import android.content.Context
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Conteneur qui detecte le pincement a deux doigts.
 * Pincer en travers regle la largeur, de haut en bas regle la hauteur,
 * en diagonale regle les deux.
 */
class ZoomBox(c: Context) : LinearLayout(c) {
    var onPinchStart: () -> Unit = {}
    var onPinch: (Float, Float) -> Unit = { _, _ -> }
    var onPinchEnd: () -> Unit = {}

    private var actif = false
    private var sx0 = 1f
    private var sy0 = 1f
    private val plancher = 48f * c.resources.displayMetrics.density

    private fun spanX(e: MotionEvent): Float = maxOf(abs(e.getX(0) - e.getX(1)), plancher)
    private fun spanY(e: MotionEvent): Float = maxOf(abs(e.getY(0) - e.getY(1)), plancher)

    private fun fin() {
        if (actif) {
            actif = false
            onPinchEnd()
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount >= 2) return true
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount >= 2) {
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fin()
                else -> {
                    if (!actif) {
                        actif = true
                        sx0 = spanX(e)
                        sy0 = spanY(e)
                        onPinchStart()
                    } else {
                        onPinch(spanX(e) / sx0, spanY(e) / sy0)
                    }
                }
            }
            return true
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) fin()
        return actif || super.onTouchEvent(e)
    }
}
