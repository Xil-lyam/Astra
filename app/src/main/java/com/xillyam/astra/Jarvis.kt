package com.xillyam.astra

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** État partagé de l'interface Jarvis : les anneaux et le fond réagissent à ce que fait Astra. */
object Jarvis {
    /** 0 = arrêtée (rouge), 1 = en écoute, 2 = analyse, 3 = parle */
    @Volatile var mode = 1
    var bootJoue = false
    val CYAN: Int = Color.parseColor("#38BDFF")

    // Réglages d'apparence modifiables à la voix (sauvegardés)
    var theme: Int = CYAN
    var vit = 1f
    var intensite = 1f
    var jauges = true
    var grille = true
    var radar = true
    var donnees = true
    var anneaux = true
    var coins = true
    var impulsion = true
    private var charge = false

    fun charger(ctx: Context) {
        if (charge) return
        charge = true
        try {
            val p = ctx.applicationContext.getSharedPreferences("astra_style", Context.MODE_PRIVATE)
            theme = p.getInt("theme", CYAN)
            vit = p.getFloat("vit", 1f)
            intensite = p.getFloat("intensite", 1f)
            jauges = p.getBoolean("jauges", true)
            grille = p.getBoolean("grille", true)
            radar = p.getBoolean("radar", true)
            donnees = p.getBoolean("donnees", true)
            anneaux = p.getBoolean("anneaux", true)
            coins = p.getBoolean("coins", true)
            impulsion = p.getBoolean("impulsion", true)
        } catch (e: Exception) { }
    }

    fun sauver(ctx: Context) {
        try {
            ctx.applicationContext.getSharedPreferences("astra_style", Context.MODE_PRIVATE).edit()
                .putInt("theme", theme).putFloat("vit", vit).putFloat("intensite", intensite)
                .putBoolean("jauges", jauges).putBoolean("grille", grille).putBoolean("radar", radar)
                .putBoolean("donnees", donnees).putBoolean("anneaux", anneaux).putBoolean("coins", coins)
                .putBoolean("impulsion", impulsion).apply()
        } catch (e: Exception) { }
    }

    fun reinitialiser() {
        theme = CYAN; vit = 1f; intensite = 1f
        jauges = true; grille = true; radar = true; donnees = true; anneaux = true; coins = true; impulsion = true
    }

    /** Applique l'intensité globale à une opacité (0..255). */
    fun a(x: Int): Int = (x * intensite).toInt().coerceIn(0, 255)

    fun melange(c1: Int, c2: Int, k: Float): Int = Color.rgb(
        (Color.red(c1) * (1f - k) + Color.red(c2) * k).toInt().coerceIn(0, 255),
        (Color.green(c1) * (1f - k) + Color.green(c2) * k).toInt().coerceIn(0, 255),
        (Color.blue(c1) * (1f - k) + Color.blue(c2) * k).toInt().coerceIn(0, 255)
    )

    /** Version claire de la couleur du thème (textes). */
    fun clair(): Int = melange(theme, Color.WHITE, 0.5f)

    fun couleur(): Int = when (mode) {
        0 -> Color.parseColor("#FF5A3C")
        3 -> melange(theme, Color.WHITE, 0.65f)
        else -> theme
    }

    fun vitesse(): Float = vit * when (mode) {
        0 -> 0.15f
        1 -> 1f
        2 -> 2.4f
        else -> 3.6f
    }

    /** Journal en couleurs : toi en ambre, Astra en cyan clair, préfixes en gras. */
    fun colorier(txt: String): CharSequence {
        val sb = SpannableStringBuilder()
        val parties = txt.split("\n")
        var coul = Color.parseColor("#BFE3FF")
        for ((k, l) in parties.withIndex()) {
            val deb = sb.length
            var gras = 0
            if (l.startsWith("Toi :") || l.startsWith("Toi:")) {
                coul = Color.parseColor("#FFC44D")
                gras = l.indexOf(':') + 1
            } else if (l.startsWith("Astra :") || l.startsWith("Astra:")) {
                coul = clair()
                gras = l.indexOf(':') + 1
            }
            sb.append(l)
            if (k < parties.size - 1) sb.append('\n')
            if (l.isNotEmpty()) sb.setSpan(ForegroundColorSpan(coul), deb, deb + l.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (gras > 0) sb.setSpan(StyleSpan(Typeface.BOLD), deb, deb + gras, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    /** Petit parasite holographique sur le titre, toutes les quelques secondes. */
    fun glitch(v: View) {
        val d = v.resources.displayMetrics.density
        val r = object : Runnable {
            var etape = 0
            override fun run() {
                if (!v.isAttachedToWindow) return
                if (etape < 6) {
                    v.translationX = ((Math.random() - 0.5) * 12.0 * d).toFloat()
                    v.alpha = (0.5 + Math.random() * 0.5).toFloat()
                    etape++
                    v.postDelayed(this, 45L)
                } else {
                    v.translationX = 0f
                    v.alpha = 1f
                    etape = 0
                    v.postDelayed(this, 3500L + (Math.random() * 5000.0).toLong())
                }
            }
        }
        v.postDelayed(r, 4000L)
    }
}

/** Fond : grille hexagonale, balayage radar, impulsion, coins de visée, colonnes de données hexadécimales. */
class JarvisFond(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val pScan = Paint()
    private val pGrille = Paint()
    private val pLigne = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f * d }
    private val pCoin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        strokeCap = Paint.Cap.SQUARE
    }
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 8f * d
    }
    private val pPulse = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    private var grille: Bitmap? = null
    private var grilleCol = 0
    private val lignes = Array(26) { hex() }
    private var dernier = SystemClock.uptimeMillis()
    private var maj = 0L
    private var scan = 0f
    private var pulse = 0f
    private val hauteurScan = 70f * d

    init { Jarvis.charger(c) }

    private fun hex(): String {
        val s = StringBuilder()
        for (i in 0 until 6) s.append("0123456789ABCDEF"[(Math.random() * 16).toInt()])
        return s.toString()
    }

    /** (Re)construit la grille et le dégradé du radar dans la couleur du thème. */
    private fun construire() {
        grilleCol = Jarvis.theme
        pScan.shader = LinearGradient(0f, 0f, 0f, hauteurScan,
            Color.TRANSPARENT, al(Jarvis.theme, 50), Shader.TileMode.CLAMP)
        grille?.recycle()
        grille = null
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = al(Jarvis.theme, 26)
        }
        val plein = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = al(Jarvis.theme, 14)
        }
        val rayon = 26f * d
        val larg = (Math.sqrt(3.0) * rayon).toFloat()
        val alea = java.util.Random(7)
        val chemin = Path()
        var rang = 0
        var y = 0f
        while (y < h + rayon) {
            var x = if (rang % 2 == 1) larg / 2f else 0f
            while (x < w + larg) {
                chemin.reset()
                for (k in 0 until 6) {
                    val ang = Math.toRadians(60.0 * k + 30.0)
                    val px = x + (rayon * cos(ang)).toFloat()
                    val py = y + (rayon * sin(ang)).toFloat()
                    if (k == 0) chemin.moveTo(px, py) else chemin.lineTo(px, py)
                }
                chemin.close()
                if (alea.nextInt(9) == 0) cv.drawPath(chemin, plein)
                cv.drawPath(chemin, trait)
                x += larg
            }
            y += rayon * 1.5f
            rang++
        }
        grille = bmp
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        construire()
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val dt = (now - dernier).coerceAtMost(100L)
        dernier = now
        val v = Jarvis.vitesse()
        val col = Jarvis.couleur()
        if (Jarvis.theme != grilleCol) construire()

        if (Jarvis.grille) {
            grille?.let {
                pGrille.alpha = Jarvis.a(255)
                cv.drawBitmap(it, 0f, 0f, pGrille)
            }
        }

        // Balayage radar du haut vers le bas
        if (Jarvis.radar) {
            scan = (scan + dt * 0.00018f * (0.6f + v * 0.4f)) % 1f
            val y = scan * h
            pScan.alpha = Jarvis.a(255)
            cv.save()
            cv.translate(0f, y - hauteurScan)
            cv.drawRect(0f, 0f, w, hauteurScan, pScan)
            cv.restore()
            pLigne.color = col
            pLigne.alpha = Jarvis.a(70)
            cv.drawLine(0f, y, w, y, pLigne)
        }

        // Impulsion qui part du réacteur
        if (Jarvis.impulsion && Jarvis.mode != 0) {
            pulse = (pulse + dt * 0.00035f * v) % 1f
            pPulse.color = col
            pPulse.alpha = Jarvis.a(((1f - pulse) * 70f).toInt())
            cv.drawCircle(w / 2f, 260f * d, pulse * w * 0.95f, pPulse)
        }

        // Coins de visée
        if (Jarvis.coins) {
            pCoin.color = col
            pCoin.alpha = Jarvis.a(170)
            val m = 8f * d
            val l = 22f * d
            cv.drawLine(m, m, m + l, m, pCoin); cv.drawLine(m, m, m, m + l, pCoin)
            cv.drawLine(w - m, m, w - m - l, m, pCoin); cv.drawLine(w - m, m, w - m, m + l, pCoin)
            cv.drawLine(m, h - m, m + l, h - m, pCoin); cv.drawLine(m, h - m, m, h - m - l, pCoin)
            cv.drawLine(w - m, h - m, w - m - l, h - m, pCoin); cv.drawLine(w - m, h - m, w - m, h - m - l, pCoin)
        }

        // Colonnes de données qui défilent sur les bords
        if (Jarvis.donnees) {
            if (now - maj > 140L) {
                lignes[(Math.random() * lignes.size).toInt()] = hex()
                maj = now
            }
            pTxt.color = al(Jarvis.clair(), Jarvis.a(48))
            val hl = 14f * d
            val pos = now * 0.015f * (0.4f + 0.3f * v)
            val base = (pos / hl).toInt()
            val off = pos % hl
            val n = (h / hl).toInt() + 1
            for (i in 0..n) {
                val s = lignes[(i + base) % lignes.size]
                val yy = i * hl - off
                pTxt.textAlign = Paint.Align.LEFT
                cv.drawText(s, 3f * d, yy, pTxt)
                pTxt.textAlign = Paint.Align.RIGHT
                cv.drawText(s, w - 3f * d, yy, pTxt)
            }
        }

        postInvalidateDelayed(33L)
    }
}

/** Anneaux tournants autour du réacteur : plus rapides quand Astra réfléchit ou parle, rouges quand elle est arrêtée. */
class JarvisAnneaux(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val rect = RectF()
    private var a1 = 0f
    private var a2 = 0f
    private var a3 = 0f
    private var dernier = SystemClock.uptimeMillis()

    init { Jarvis.charger(c) }

    override fun onDraw(cv: Canvas) {
        if (!Jarvis.anneaux) {
            dernier = SystemClock.uptimeMillis()
            postInvalidateDelayed(400L)
            return
        }
        val now = SystemClock.uptimeMillis()
        val dt = (now - dernier).coerceAtMost(100L)
        dernier = now
        val v = Jarvis.vitesse()
        a1 = (a1 + dt * 0.020f * v) % 360f
        a2 = (a2 - dt * 0.032f * v) % 360f
        a3 = (a3 + dt * 0.008f * v) % 360f
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val col = Jarvis.couleur()

        // Anneau extérieur : 3 grands arcs
        p.color = col
        p.alpha = Jarvis.a(190)
        p.strokeWidth = 2.5f * d
        rect.set(cx - r * 0.97f, cy - r * 0.97f, cx + r * 0.97f, cy + r * 0.97f)
        for (i in 0 until 3) cv.drawArc(rect, a1 + i * 120f, 70f, false, p)

        // Anneau intermédiaire : petits arcs, sens inverse
        p.alpha = Jarvis.a(120)
        p.strokeWidth = 1.2f * d
        rect.set(cx - r * 0.91f, cy - r * 0.91f, cx + r * 0.91f, cy + r * 0.91f)
        for (i in 0 until 12) cv.drawArc(rect, a2 + i * 30f, 16f, false, p)

        // Graduations
        p.alpha = Jarvis.a(150)
        for (i in 0 until 72) {
            val ang = Math.toRadians(a3 + i * 5.0)
            val grand = i % 6 == 0
            val r0 = r * (if (grand) 0.81f else 0.84f)
            val r1 = r * 0.87f
            cv.drawLine(
                cx + (r0 * cos(ang)).toFloat(), cy + (r0 * sin(ang)).toFloat(),
                cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), p
            )
        }
        postInvalidateDelayed(33L)
    }
}

/** Rectangle aux coins coupés (style HUD), dégradé + trait lumineux. Remplace les coins arrondis. */
class CoinCoupe(
    private val c1: Int,
    private val c2: Int,
    private val trait: Int,
    private val coupe: Float,
    private val epais: Float
) : Drawable() {
    private val pF = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pT = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pL = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val chemin = Path()

    override fun onBoundsChange(b: Rect) {
        val l = b.left + epais
        val t = b.top + epais
        val r = b.right - epais
        val bt = b.bottom - epais
        chemin.reset()
        chemin.moveTo(l + coupe, t)
        chemin.lineTo(r, t)
        chemin.lineTo(r, bt - coupe)
        chemin.lineTo(r - coupe, bt)
        chemin.lineTo(l, bt)
        chemin.lineTo(l, t + coupe)
        chemin.close()
        pF.shader = LinearGradient(b.left.toFloat(), 0f, b.right.toFloat(), 0f, c1, c2, Shader.TileMode.CLAMP)
    }

    override fun draw(cv: Canvas) {
        cv.drawPath(chemin, pF)
        pL.color = trait
        pL.alpha = 45
        pL.strokeWidth = epais * 3f
        cv.drawPath(chemin, pL)
        pT.color = trait
        pT.strokeWidth = epais
        cv.drawPath(chemin, pT)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Séquence de démarrage : texte machine à écrire, barre de progression, fondu. Une seule fois par lancement. */
class JarvisBoot(c: Context, private val parent: ViewGroup) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val lignes = listOf(
        "ASTRA OS  //  DÉMARRAGE",
        "NOYAU VOCAL ............. OK",
        "MODULE D'ÉCOUTE ......... EN LIGNE",
        "LIAISON NEURONALE ....... OK",
        "TOUS LES SYSTÈMES SONT OPÉRATIONNELS"
    )
    private val debut = SystemClock.uptimeMillis()
    private val total = 2600L
    private val fondu = 500L
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 12f * d
    }
    private val pBarre = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rectB = RectF()
    private val pCadre = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }

    override fun onDraw(cv: Canvas) {
        val t = SystemClock.uptimeMillis() - debut
        if (t > total + fondu) {
            post { parent.removeView(this) }
            return
        }
        val a = if (t <= total) 255 else (255 * (1f - (t - total) / fondu.toFloat())).toInt().coerceIn(0, 255)
        cv.drawColor(Color.argb(a, 2, 6, 17))

        // Réacteur qui monte en puissance
        val k = (t.toFloat() / total).coerceIn(0f, 1f)
        val cx = width / 2f
        val cy = height * 0.20f
        pCadre.color = al(Jarvis.theme, a)
        pCadre.strokeWidth = 2f * d
        for (i in 0 until 3) {
            val rr = (34f + i * 20f) * d * (0.35f + 0.65f * k)
            rectB.set(cx - rr, cy - rr, cx + rr, cy + rr)
            val rot = t * 0.09f * (i + 1) * (if (i % 2 == 0) 1f else -1f)
            for (s in 0 until 3) cv.drawArc(rectB, rot + s * 120f, 70f, false, pCadre)
        }
        pBarre.color = Color.argb((a * (0.3f + 0.7f * k)).toInt().coerceIn(0, 255), 200, 245, 255)
        cv.drawCircle(cx, cy, (6f + 12f * k) * d, pBarre)
        pCadre.strokeWidth = 1f * d

        var reste = (t / 12L).toInt()
        var y = height * 0.40f
        pTxt.color = al(Jarvis.clair(), a)
        for (l in lignes) {
            if (reste <= 0) break
            cv.drawText(l.take(reste), 24f * d, y, pTxt)
            reste -= l.length + 8
            y += 22f * d
        }

        val x0 = 24f * d
        val x1 = width - 24f * d
        val yb = height * 0.40f + 22f * d * (lignes.size + 1)
        val prog = (t.toFloat() / total).coerceIn(0f, 1f)
        pCadre.color = al(Jarvis.theme, a)
        cv.drawRect(x0, yb, x1, yb + 8f * d, pCadre)
        pBarre.color = al(Jarvis.theme, a)
        cv.drawRect(x0, yb, x0 + (x1 - x0) * prog, yb + 8f * d, pBarre)

        postInvalidateOnAnimation()
    }
}

private fun al(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)

/**
 * Réacteur Arc : anneau de bobines avec chenillard, noyau qui respire, couronne de barres qui réagit à Astra
 * (écoute = ondulation calme, analyse = balayage radar, parole = spectre vocal, arrêt = rouge éteint).
 */
class ArcReactor(c: Context) : View(c) {
    var actif: Boolean = true
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLueur = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pCoeur = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ro = RectF()
    private val ri = RectF()
    private val rr = RectF()
    private val chemin = Path()
    private var phase = 0f
    private var a2 = 0f
    private var souffle = 0f
    private var balai = 0f
    private var dernier = SystemClock.uptimeMillis()
    private var coulCache = 0

    init { Jarvis.charger(c) }

    override fun onDraw(cv: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - dernier).coerceAtMost(100L)
        dernier = now
        val mode = if (actif) Jarvis.mode else 0
        val v = Jarvis.vitesse()
        val col = Jarvis.couleur()
        if (col != coulCache) {
            coulCache = col
            pLueur.shader = RadialGradient(0f, 0f, 1f, intArrayOf(al(col, 100), al(col, 40), Color.TRANSPARENT),
                floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
            pCoeur.shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.WHITE, al(col, 210), Color.TRANSPARENT),
                floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP)
        }
        phase = (phase + dt * 0.0016f * v) % 1f
        a2 = (a2 + dt * 0.05f * v) % 360f
        souffle = (souffle + dt * 0.0022f * (0.6f + 0.4f * v)) % (2f * Math.PI.toFloat())
        balai = (balai + dt * 0.22f * v) % 360f
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val respire = 0.5f + 0.5f * sin(souffle)

        // Halo
        cv.save()
        cv.translate(cx, cy)
        val hs = r * (0.95f + 0.05f * respire)
        cv.scale(hs, hs)
        cv.drawCircle(0f, 0f, 1f, pLueur)
        cv.restore()

        // Couronne de barres (spectre)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 2.2f * d
        p.color = col
        val n = 72
        val enveloppe = 0.55f + 0.45f * sin(now * 0.003f)
        for (i in 0 until n) {
            val ang = 2.0 * Math.PI * i / n - Math.PI / 2.0
            val bruit = (sin(now * 0.006f + i * 0.55f) * sin(now * 0.0041f + i * 1.7f) + 1f) / 2f
            var niveau = when (mode) {
                0 -> 0.04f
                1 -> 0.10f + 0.06f * bruit
                2 -> 0.12f
                else -> (0.25f + 0.75f * bruit) * enveloppe
            }
            var alpha = 110 + (110 * niveau).toInt()
            if (mode == 2) {
                val e = ((i * (360f / n) - balai) % 360f + 360f) % 360f
                val prox = (1f - e / 90f).coerceIn(0f, 1f)
                niveau += 0.5f * prox
                alpha += (135 * prox).toInt()
            }
            val r0 = r * 0.80f
            val r1 = r0 + r * 0.20f * niveau + 1.5f * d
            p.alpha = alpha.coerceIn(0, 255)
            cv.drawLine(
                cx + (r0 * cos(ang)).toFloat(), cy + (r0 * sin(ang)).toFloat(),
                cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), p
            )
        }

        // Anneaux métalliques extérieurs
        p.strokeCap = Paint.Cap.BUTT
        p.color = col
        p.strokeWidth = 2.5f * d
        p.alpha = 210
        cv.drawCircle(cx, cy, r * 0.76f, p)
        p.strokeWidth = 1f * d
        p.alpha = 130
        cv.drawCircle(cx, cy, r * 0.71f, p)

        // 10 bobines avec chenillard lumineux
        val rO = r * 0.67f
        val rI = r * 0.47f
        ro.set(cx - rO, cy - rO, cx + rO, cy + rO)
        ri.set(cx - rI, cy - rI, cx + rI, cy + rI)
        for (i in 0 until 10) {
            val debut = i * 36f - 12f
            chemin.reset()
            chemin.arcTo(ro, debut, 24f)
            chemin.arcTo(ri, debut + 24f, -24f)
            chemin.close()
            val dist = ((phase - i / 10f) % 1f + 1f) % 1f
            val inten = if (mode == 0) 0.1f else (1f - dist * 2.2f).coerceIn(0f, 1f)
            p.style = Paint.Style.FILL
            p.color = col
            p.alpha = (45 + 170 * inten + 20 * respire).toInt().coerceIn(0, 255)
            cv.drawPath(chemin, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f * d
            p.alpha = 210
            cv.drawPath(chemin, p)
        }

        // Anneau intérieur et arcs tournants
        p.strokeWidth = 1.5f * d
        p.alpha = 170
        cv.drawCircle(cx, cy, r * 0.43f, p)
        p.strokeWidth = 2f * d
        p.alpha = 210
        val r38 = r * 0.39f
        rr.set(cx - r38, cy - r38, cx + r38, cy + r38)
        for (i in 0 until 6) cv.drawArc(rr, a2 + i * 60f, 30f, false, p)

        // Noyau
        cv.save()
        cv.translate(cx, cy)
        val cs = r * 0.40f * (0.9f + 0.12f * respire)
        cv.scale(cs, cs)
        cv.drawCircle(0f, 0f, 1f, pCoeur)
        cv.restore()
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.alpha = (200 + 55 * respire).toInt().coerceIn(0, 255)
        cv.drawCircle(cx, cy, r * 0.07f * (0.9f + 0.2f * respire), p)

        postInvalidateOnAnimation()
    }
}

/** Jauges HUD : batterie et mémoire en haut, réseau / mode en bas, horloge au centre bas. */
class JarvisJauges(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val rect = RectF()
    private var maj = 0L
    private var bat = -1
    private var charge = false
    private var ram = 0
    private var reseau = "HORS LIGNE"
    private val fHeure = SimpleDateFormat("HH:mm:ss", Locale.FRENCH)
    private val fDate = SimpleDateFormat("EEE d MMM", Locale.FRENCH)
    private val date = Date()

    init { Jarvis.charger(c) }

    private fun lire() {
        try {
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val n = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (n >= 0 && s > 0) bat = n * 100 / s
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charge = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
        } catch (e: Exception) { }
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem > 0) ram = (100L - mi.availMem * 100L / mi.totalMem).toInt()
        } catch (e: Exception) { }
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val net = cm.activeNetwork
            val cap = if (net == null) null else cm.getNetworkCapabilities(net)
            reseau = when {
                cap == null -> "HORS LIGNE"
                cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
                cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "DONNÉES"
                else -> "RÉSEAU"
            }
        } catch (e: Exception) {
            reseau = "—"
        }
    }

    private fun jauge(cv: Canvas, cx: Float, cy: Float, r: Float, pct: Int, texte: String, label: String, col: Int) {
        rect.set(cx - r, cy - r, cx + r, cy + r)
        p.strokeCap = Paint.Cap.BUTT
        p.strokeWidth = 4f * d
        p.color = col
        p.alpha = 50
        cv.drawArc(rect, 135f, 270f, false, p)
        p.alpha = 235
        cv.drawArc(rect, 135f, 270f * pct.coerceIn(0, 100) / 100f, false, p)
        t.textAlign = Paint.Align.CENTER
        t.color = col
        t.textSize = 11f * d
        t.isFakeBoldText = true
        cv.drawText(texte, cx, cy + 4f * d, t)
        t.isFakeBoldText = false
        t.textSize = 8f * d
        t.alpha = 170
        cv.drawText(label, cx, cy + r + 10f * d, t)
    }

    override fun onDraw(cv: Canvas) {
        // ANCIENNES_JAUGES_OFF : les panneaux HUD affichent déjà BAT, RAM, heure, réseau et mode
        if (true) {
            postInvalidateDelayed(1000L)
            return
        }
        val now = System.currentTimeMillis()
        if (now - maj > 4000L) { lire(); maj = now }
        val col = Jarvis.couleur()
        val w = width.toFloat()
        val h = height.toFloat()
        val rouge = Color.parseColor("#FF5A3C")
        val ambre = Color.parseColor("#FFB300")

        val cb = if (bat in 0..15) rouge else if (bat in 0..35) ambre else col
        jauge(cv, 46f * d, 46f * d, 24f * d, bat, if (bat < 0) "--" else bat.toString(), if (charge) "BAT +" else "BAT", cb)
        val cr = if (ram > 88) rouge else if (ram > 75) ambre else col
        jauge(cv, w - 46f * d, 46f * d, 24f * d, ram, ram.toString(), "RAM", cr)

        // Horloge
        date.time = now
        t.textAlign = Paint.Align.CENTER
        t.color = col
        t.alpha = 255
        t.isFakeBoldText = true
        t.textSize = 16f * d
        cv.drawText(fHeure.format(date), w / 2f, h - 24f * d, t)
        t.isFakeBoldText = false
        t.textSize = 9f * d
        t.alpha = 180
        cv.drawText(fDate.format(date).uppercase(Locale.FRENCH), w / 2f, h - 10f * d, t)

        // Réseau (bas gauche) et mode (bas droite)
        t.textSize = 8f * d
        t.alpha = 140
        t.textAlign = Paint.Align.LEFT
        cv.drawText("RÉSEAU", 14f * d, h - 24f * d, t)
        t.alpha = 235
        t.textSize = 10f * d
        cv.drawText(reseau, 14f * d, h - 10f * d, t)
        val mode = when (Jarvis.mode) {
            0 -> "ARRÊT"
            1 -> "ÉCOUTE"
            2 -> "ANALYSE"
            else -> "PAROLE"
        }
        t.textAlign = Paint.Align.RIGHT
        t.textSize = 8f * d
        t.alpha = 140
        cv.drawText("MODE", w - 14f * d, h - 24f * d, t)
        t.alpha = 235
        t.textSize = 10f * d
        cv.drawText(mode, w - 14f * d, h - 10f * d, t)

        postInvalidateDelayed(250L)
    }
}
