package com.xillyam.astra

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CopyOnWriteArrayList

/** Une fenêtre flottante ouverte (par-dessus les autres applis). */
class Fen(
    val ctx: Context,
    val vue: View,
    private val champ: EditText,
    private val dest: EditText?,
    private val sortie: TextView
) {
    fun texte(): String = champ.text.toString()
    fun destinataire(): String = dest?.text?.toString()?.trim() ?: ""
    fun vider() { champ.setText("") }
    fun repondre(s: String) {
        FenetresVocales.main.post { sortie.text = s; sortie.visibility = View.VISIBLE }
    }
    fun fermer() = FenetresVocales.fermer(this)
}

class Bouton(val nom: String, val action: (Fen) -> Unit)

/**
 * « Ouvre une fenêtre pour écrire le message que je veux envoyer », « ouvre une fenêtre pour parler avec toi »,
 * « ouvre une fenêtre pour noter... », « ferme la fenêtre »... Reconnu par règles, sans internet.
 * Pour ajouter une nouvelle cible : une ligne dans la liste `cibles` de ouvrirDepuis().
 */
object FenetresVocales {
    val main = Handler(Looper.getMainLooper())
    private val ouvertes = CopyOnWriteArrayList<Fen>()

    // Texte déjà normalisé par Normaliser.nettoyer (minuscules, sans accents, apostrophes = espaces)
    val ouverture = Regex(
        """^(?:.*\b)?(?:ouvre|ouvrir|ouvres|affiche|afficher|montre|montrer|mets|met|fais|fait|sors|sortir|cree|creer|lance|donne|prepare|preparer)(?: moi| nous)? (?:une |un |la |le |cette |ce |ma |mon |l |d )?(?:petite |nouvelle |autre |grande |simple |petit )?(?:fenetre|champ|zone de texte|zone de saisie|zone d ecriture)\b(.*)$"""
    )
    val fermeture = Regex(
        """^(?:ferme|fermer|enleve|enlever|retire|retirer|cache|cacher|supprime|supprimer)(?: moi)? (?:la |cette |toutes les |tous les |les |ces |ma |mes )?(?:petite |petites )?(?:fenetres?|zones? de texte|champs?)(?: ouverte| ouvertes)?$"""
    )

    private val ecrire = Regex("""\b(?:ecrire|ecris|rediger|redige|taper|tape|composer|compose|preparer|prepare|saisir|saisis|dicter)\b""")
    private val cibleMessage = Regex("""\b(?:envoy\w*|message\w*|sms|texto|mail|mails|courriel|whatsapp|truc|reponse|repondre|lui dire)\b""")
    private val chatDirect = Regex("""\b(?:avec toi|a toi|avec astra|a astra|te parler|te poser|te demander|te donner|te dire|t ecrire|te commander|te taper)\b""")
    private val chatGenerique = Regex("""\b(?:parler|discuter|bavarder|chatter|tchatter|converser|dialoguer|echanger|conversation|discussion|question|questions|poser)\b""")
    private val avecQuelquunDAutre = Regex("""\b(?:avec|a) (?!toi\b|astra\b)\w+""")
    private val parametres = Regex("""\b(?:parametres|reglages|options|configuration|configurer|cle|cles|api|pin|code)\b""")
    private val cerveau = Regex("""\b(?:second cerveau|cerveau|entrainement|entrainer|entraine|apprendre|apprends|enseigner)\b""")
    private val photos = Regex("""\b(?:photos?|galerie|images?|captures?)\b""")
    private val notes = Regex("""\b(?:note|notes|noter|memo|pense bete|liste|courses|idee|idees|todo)\b""")
    private val intention = Regex("""^(?:pour|afin|qui|ou|dans laquelle|que|pour que)\b""")
    private val appliRx = Regex("""\b(?:(?:sur|par|via|dans|en|avec) )?(?:whatsapp|whats app|watsap|whatsap|ouatsap|messenger|messager|telegram|sms|texto|mail|mails|courriel|gmail)\b""")
    private val applis = listOf(
        Regex("""\b(?:whatsapp|whats app|watsap|whatsap|ouatsap)\b""") to "WhatsApp",
        Regex("""\b(?:messenger|messager)\b""") to "Messenger",
        Regex("""\btelegram\b""") to "Telegram",
        Regex("""\b(?:sms|texto)\b""") to "SMS",
        Regex("""\b(?:mail|mails|courriel|gmail)\b""") to "mail"
    )
    private val destRx = Regex("""\b(?:a|au|aux) ((?:[a-z]+ ){0,2}[a-z]+)$""")
    private val pasUnNom = setOf("moi", "toi", "lui", "elle", "eux", "demain", "maintenant", "plus tard", "ce soir", "quelqu un")

    // ---------- Reconnaissance ----------

    /** `reste` = ce qui suit « ouvre une fenêtre » dans la phrase normalisée. */
    fun ouvrirDepuis(ctx: Context, reste: String): String? {
        val r = reste.trim()

        // 1) Parler / écrire à Astra
        val chat = chatDirect.containsMatchIn(r) ||
            (chatGenerique.containsMatchIn(r) && !avecQuelquunDAutre.containsMatchIn(r))
        if (chat) return fenetreChat(ctx)

        // 2) Écrire un message à envoyer
        if ((ecrire.containsMatchIn(r) && cibleMessage.containsMatchIn(r)) || Regex("""\benvoy\w*""").containsMatchIn(r)) {
            val appli = applis.firstOrNull { it.first.containsMatchIn(r) }?.second ?: ""
            val sans = appliRx.replace(r, " ").replace(Regex("\\s+"), " ").trim()
            val d = destRx.find(sans)?.groupValues?.get(1)?.trim() ?: ""
            return fenetreMessage(ctx, if (d in pasUnNom) "" else d, appli)
        }

        // 3) Réglages / second cerveau / photos (ouverts dans l'appli)
        if (cerveau.containsMatchIn(r)) return lancerAppli(ctx, "cerveau", "J'ouvre le second cerveau.")
        if (parametres.containsMatchIn(r)) return lancerAppli(ctx, "parametres", "J'ouvre les paramètres.")
        if (photos.containsMatchIn(r) && !ecrire.containsMatchIn(r)) return Photos.montrer(ctx, "", 0)

        // 4) Notes
        if (notes.containsMatchIn(r)) return fenetreLibre(ctx, "NOTE", "Écris ta note ici")

        // 5) Fenêtre libre : « ouvre une fenêtre » tout court, ou « ... pour <quelque chose> »
        if (r.isEmpty() || intention.containsMatchIn(r)) return fenetreLibre(ctx, "FENÊTRE", "Écris ici")
        return null
    }

    fun fermerTout(): String {
        var n = 0
        for (f in ouvertes.toList()) { fermer(f); n++ }
        try {
            for (c in Cartes.liste()) if (!c.epinglee) { Cartes.retirer(c.id); n++ }
        } catch (e: Exception) { }
        return if (n == 0) "Il n'y a aucune fenêtre à fermer." else if (n == 1) "Fenêtre fermée." else "Fenêtres fermées."
    }

    // ---------- Les fenêtres ----------

    private fun fenetreChat(ctx: Context): String {
        val erreur = ouvrir(ctx, "PARLER AVEC ASTRA", "Écris ta question ou ton ordre", "", null, listOf(
            Bouton("ENVOYER") { f ->
                val q = f.texte().trim()
                if (q.isNotEmpty()) {
                    f.vider()
                    f.repondre("…")
                    envoyerAAstra(ctx, q, false, f)
                }
            }
        ))
        return erreur ?: "Voilà, écris-moi ici."
    }

    private fun fenetreMessage(ctx: Context, dest: String, appli: String): String {
        val titre = "MESSAGE" + (if (appli.isNotEmpty()) " · " + appli.uppercase() else "")
        val erreur = ouvrir(ctx, titre, "Écris ton message ici", "", dest, listOf(
            Bouton("ENVOYER") { f ->
                val msg = f.texte().trim()
                val d = f.destinataire()
                if (msg.isEmpty()) {
                    f.repondre("Écris d'abord ton message.")
                } else if (d.isEmpty()) {
                    f.repondre("À qui je l'envoie ? Remplis le champ du haut.")
                } else {
                    val q = when (appli) {
                        "SMS" -> "envoie un sms a $d : $msg"
                        "mail" -> "envoie un mail a $d : $msg"
                        "" -> "envoie un message a $d : $msg"
                        else -> "envoie un message a $d sur $appli : $msg"
                    }
                    envoyerAAstra(ctx, q, true, null)
                    f.fermer()
                }
            },
            Bouton("COPIER") { f -> copier(f) }
        ))
        return erreur ?: if (dest.isNotEmpty()) "Voilà, écris ton message pour $dest." else "Voilà, écris ton message et dis-moi à qui l'envoyer."
    }

    private fun fenetreLibre(ctx: Context, titre: String, indice: String): String {
        val erreur = ouvrir(ctx, titre, indice, "", null, listOf(
            Bouton("COPIER") { f -> copier(f) },
            Bouton("ENVOYER À ASTRA") { f ->
                val q = f.texte().trim()
                if (q.isNotEmpty()) { f.vider(); f.repondre("…"); envoyerAAstra(ctx, q, false, f) }
            }
        ))
        return erreur ?: "Voilà, la fenêtre est ouverte."
    }

    private fun lancerAppli(ctx: Context, quoi: String, rep: String): String {
        try {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java).putExtra("fenetre", quoi)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (e: Exception) {
            return "Je n'arrive pas à ouvrir ça."
        }
        return rep
    }

    // ---------- Actions ----------

    private fun cle(ctx: Context): String =
        (ctx.getSharedPreferences("astra", Context.MODE_PRIVATE).getString("cle", "") ?: "").trim().ifEmpty { BuildConfig.GROQ_KEY }

    private fun envoyerAAstra(ctx: Context, q: String, parler: Boolean, f: Fen?) {
        Journal.ajouter("Toi : $q")
        Thread {
            val rep = try { Agent.executer(ctx, cle(ctx), q) } catch (e: Exception) { "Je n'ai pas pu faire ça." }
            Journal.ajouter("Astra : $rep")
            f?.repondre(rep)
            if (parler) Photos.parole?.invoke(rep)
        }.start()
    }

    private fun copier(f: Fen) {
        try {
            (f.ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("astra", f.texte()))
            f.repondre("Copié.")
        } catch (e: Exception) { }
    }

    // ---------- Construction de la fenêtre ----------

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** Renvoie null si la fenêtre s'ouvre, sinon le message d'erreur à dire. dest = null : pas de champ « À ». */
    fun ouvrir(ctx0: Context, titre: String, indice: String, texte: String, dest: String?, boutons: List<Bouton>): String? {
        val ctx = ctx0.applicationContext
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(ctx)) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) { }
            return "Il me faut l'autorisation d'afficher par-dessus les autres applications. Je t'ouvre les réglages."
        }
        main.post { try { construire(ctx, titre, indice, texte, dest, boutons) } catch (e: Exception) { } }
        return null
    }

    private fun construire(ctx: Context, titre: String, indice: String, texte: String, dest: String?, boutons: List<Bouton>) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val cyan = Color.parseColor("#38BDFF")
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        val racine = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#F010202B"), Color.parseColor("#F0051019"))
            ).apply {
                setStroke(dp(ctx, 1), Color.parseColor("#6670E8FF"))
                cornerRadius = dp(ctx, 18).toFloat()
            }
            setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 10))
            elevation = dp(ctx, 8).toFloat()
        }

        val tit = TextView(ctx).apply {
            text = titre
            textSize = 10f
            setTextColor(cyan)
            typeface = mono
            setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 8))
        }
        val croix = TextView(ctx).apply {
            text = "X"
            textSize = 13f
            setTextColor(cyan)
            typeface = mono
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8))
        }
        val entete = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tit, LinearLayout.LayoutParams(0, -2, 1f))
            addView(croix)
        }
        racine.addView(entete, LinearLayout.LayoutParams(-1, -2))

        fun champ(ind: String, multi: Boolean) = EditText(ctx).apply {
            hint = ind
            setHintTextColor(Color.parseColor("#5E86A8"))
            setTextColor(Color.parseColor("#D6ECFF"))
            typeface = Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.TOP
            background = GradientDrawable().apply {
                setColor(Color.argb(60, 0, 0, 0))
                setStroke(dp(ctx, 1), Color.argb(90, 0, 229, 255))
                cornerRadius = dp(ctx, 8).toFloat()
            }
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            if (multi) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 4
                maxLines = 8
            } else {
                inputType = InputType.TYPE_CLASS_TEXT
                maxLines = 1
            }
        }

        var champDest: EditText? = null
        if (dest != null) {
            champDest = champ("À : nom ou contact", false).apply { setText(dest) }
            racine.addView(champDest, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(ctx, 4), 0, dp(ctx, 4), dp(ctx, 6)) })
        }
        val champTexte = champ(indice, true).apply { setText(texte) }
        racine.addView(champTexte, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(ctx, 4), 0, dp(ctx, 4), 0) })

        val sortie = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#B9F7FF"))
            typeface = Typeface.MONOSPACE
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), 0)
            maxLines = 10
            movementMethod = ScrollingMovementMethod()
            visibility = View.GONE
        }
        racine.addView(sortie, LinearLayout.LayoutParams(-1, -2))

        val fen = Fen(ctx, racine, champTexte, champDest, sortie)

        val rangee = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (b in boutons) {
            val tv = TextView(ctx).apply {
                text = b.nom
                textSize = 12f
                setTextColor(cyan)
                gravity = Gravity.CENTER
                typeface = mono
                letterSpacing = 0.06f
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.parseColor("#16365A"), Color.parseColor("#07142A"))
                ).apply {
                    setStroke(dp(ctx, 1), Color.parseColor("#7FB4E6"))
                    cornerRadius = dp(ctx, 14).toFloat()
                }
                setOnClickListener { b.action(fen) }
            }
            rangee.addView(tv, LinearLayout.LayoutParams(0, dp(ctx, 42), 1f).apply { setMargins(dp(ctx, 4), dp(ctx, 10), dp(ctx, 4), 0) })
        }
        racine.addView(rangee, LinearLayout.LayoutParams(-1, -2))
        croix.setOnClickListener { fermer(fen) }

        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val n = ouvertes.size
        lp.x = dp(ctx, 16 + 14 * n)
        lp.y = dp(ctx, 90 + 30 * n)
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE

        // Déplacer la fenêtre en tirant sur la barre du haut
        var dx = 0f
        var dy = 0f
        entete.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = lp.x - e.rawX; dy = lp.y - e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (e.rawX + dx).toInt()
                    lp.y = (e.rawY + dy).toInt()
                    try { wm.updateViewLayout(racine, lp) } catch (ex: Exception) { }
                }
            }
            true
        }

        racine.alpha = 0f
        racine.scaleX = 0.8f
        racine.scaleY = 0.8f
        wm.addView(racine, lp)
        ouvertes.add(fen)
        racine.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
            .setInterpolator(OvershootInterpolator(1.4f)).start()
        champTexte.requestFocus()
        main.postDelayed({
            try {
                (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(champTexte, InputMethodManager.SHOW_IMPLICIT)
            } catch (e: Exception) { }
        }, 250)
    }

    fun fermer(f: Fen) {
        main.post {
            try {
                (f.ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(f.vue.windowToken, 0)
                (f.ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(f.vue)
            } catch (e: Exception) { }
            ouvertes.remove(f)
        }
    }
}
