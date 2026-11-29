// ASTRA-SUGGESTIONS
package com.xillyam.astra

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * Quand Astra ne peut pas passer par l'IA (hors ligne, limite atteinte, serveur en panne) :
 * il cherche les mots qu'il connait dans la phrase, ouvre une petite fenetre avec ces mots
 * et des phrases qu'il sait comprendre ([nom], [WhatsApp]... remplis quand il les a reconnus),
 * puis demande « Que veux-tu exactement dire ? ».
 */
object Suggestions {
    private class Cat(val nom: String, val appli: String, val mots: List<String>, val phrases: List<String>)
    private class Trouve(val mot: String, val cat: Int)

    private val cats = listOf(
        Cat("WhatsApp", "WhatsApp",
            listOf("whatsapp", "watsap", "whatsap", "wassap", "zap"),
            listOf("Envoie [message] à [nom] sur WhatsApp", "Ouvre WhatsApp", "Lis mes messages WhatsApp",
                "Combien de vues sur mon statut WhatsApp")),
        Cat("Messenger", "Messenger",
            listOf("messenger", "messager", "facebook"),
            listOf("Envoie [message] à [nom] sur Messenger", "Ouvre Messenger", "Lis mes messages Messenger")),
        Cat("SMS", "SMS",
            listOf("sms", "texto", "textos"),
            listOf("Envoie un SMS à [nom] : [message]", "Lis mes derniers SMS")),
        Cat("Message", "",
            listOf("message", "messages", "ecris", "ecrire", "envoie", "envoyer", "discussion", "conversation"),
            listOf("Envoie [message] à [nom] sur [appli]", "Lis les messages de [nom]", "Lis mes derniers messages")),
        Cat("Appel", "",
            listOf("appelle", "appeler", "appel", "telephone", "telephoner", "sonne", "numero"),
            listOf("Appelle [nom]", "Appelle le [numéro]")),
        Cat("Musique", "",
            listOf("musique", "joue", "jouer", "chanson", "morceau", "titre", "ecoute", "ecouter", "pause",
                "suivant", "precedent", "playlist"),
            listOf("Joue [artiste ou titre]", "Mets de la musique de [artiste]", "Pause", "Titre suivant",
                "Reviens au titre précédent", "Quelles musiques j'ai de [artiste]")),
        Cat("Lampe", "",
            listOf("lampe", "torche", "lumiere"),
            listOf("Allume la lampe", "Éteins la lampe")),
        Cat("Volume", "",
            listOf("volume", "son", "fort", "doucement", "silence", "muet"),
            listOf("Monte le volume", "Baisse le volume", "Mets le son à [nombre] pour cent", "Coupe le son")),
        Cat("Luminosité", "",
            listOf("luminosite", "ecran", "lumineux", "sombre", "clair"),
            listOf("Mets la luminosité à [nombre] pour cent", "Augmente la luminosité", "Baisse la luminosité")),
        Cat("Minuteur / alarme", "",
            listOf("minuteur", "minuterie", "timer", "chrono", "alarme", "reveil", "reveille", "minutes", "minute"),
            listOf("Mets un minuteur de [durée]", "Mets une alarme à [heure]", "Réveille-moi à [heure]")),
        Cat("Heure / date", "",
            listOf("heure", "date", "jour"),
            listOf("Quelle heure est-il", "Quelle est la date")),
        Cat("Batterie", "",
            listOf("batterie", "charge", "pile"),
            listOf("Combien de batterie il me reste")),
        Cat("Photos", "",
            listOf("photo", "photos", "selfie", "galerie", "image", "images", "capture", "screenshot"),
            listOf("Prends une photo", "Prends un selfie", "Fais une capture d'écran",
                "Montre mes photos [dossier]", "Envoie cette photo à [nom] sur [appli]")),
        Cat("Wi-Fi / Bluetooth", "",
            listOf("wifi", "bluetooth", "internet", "connexion"),
            listOf("Active le Wi-Fi", "Coupe le Wi-Fi", "Active le Bluetooth", "Coupe le Bluetooth")),
        Cat("Ouvrir une appli", "",
            listOf("ouvre", "ouvrir", "lance", "lancer", "appli", "application"),
            listOf("Ouvre [appli]", "Lance [appli]")),
        Cat("Questions (avec internet)", "",
            listOf("question", "explique", "cherche", "recherche", "pourquoi", "comment", "combien"),
            listOf("Demande à ChatGPT [question]", "Demande à Claude [question]")),
        Cat("Musique (avancer / reculer)", "",
            listOf("avance", "avancer", "recule", "reculer", "rembobine", "saute"),
            listOf("Avance de [durée]", "Recule de [durée]", "Va à [durée] dans la chanson")),
        Cat("Recherche web", "",
            listOf("google", "web", "navigateur", "trouve"),
            listOf("Cherche [sujet] sur internet", "Ouvre Google et cherche [sujet]")),
        Cat("Caméra / traduction", "",
            listOf("scanner", "scanne", "camera", "traduis", "traduire", "traduction", "interprete", "direct", "live", "lire", "decris"),
            listOf("Lis ce texte avec la caméra", "Traduis ce texte en [langue]", "Traduis en direct en [langue]",
                "Arrête la traduction")),
        Cat("Mémoire", "",
            listOf("retiens", "retenir", "souviens", "memorise", "oublie", "oublier", "surnom"),
            listOf("Retiens que [surnom] c'est [nom]", "Oublie [sujet]")),
        Cat("Fenêtres", "",
            listOf("fenetre", "fenetres", "transparence", "transparent", "agrandis", "agrandir", "reduis", "reduire"),
            listOf("Rends les fenêtres transparentes à [nombre] pour cent", "Réduis les fenêtres de [nombre] pour cent",
                "Agrandis les fenêtres")),
        Cat("Notes / calcul", "",
            listOf("note", "notes", "calcule", "calcul", "racine", "moitie", "double"),
            listOf("Lis mes notes", "Efface mes notes", "Calcule [opération]")),
        Cat("Blague / hasard", "",
            listOf("blague", "drole", "hasard", "choisis", "choisir", "decide", "tranche"),
            listOf("Raconte-moi une blague", "Lance un dé", "Pile ou face", "Choisis entre [A] ou [B]"))
    )

    // Categories montrees quand aucun mot connu n'a ete reconnu
    private val parDefaut = listOf(4, 3, 5, 12, 14, 6)

    private val ui = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var racine: LinearLayout? = null
    private var titre: TextView? = null
    private var puces: LinearLayout? = null
    private var liste: LinearLayout? = null
    private var ctxApp: Context? = null
    private var permissionDemandee = false

    // Etat de la proposition affichee
    private var trouves: List<Trouve> = emptyList()
    private var groupes: List<Pair<Int, List<String>>> = emptyList()
    private var filtre: Int? = null
    private var aucun = false

    @Volatile var visible = false
        private set

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    // ---------- Comprehension des mots ----------

    private fun jetons(t: String): List<String> =
        Normaliser.sansAccents(t.lowercase()).replace(Regex("[^a-z0-9]+"), " ").trim()
            .split(" ").filter { it.isNotEmpty() }

    private fun distance(a: String, b: String): Int {
        var prec = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cout = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prec[j] + 1, cur[j - 1] + 1, prec[j - 1] + cout)
            }
            prec = cur
        }
        return prec[b.length]
    }

    // Le mot dit ressemble au mot connu (fautes de reconnaissance vocale tolerees)
    private fun proche(dit: String, connu: String): Boolean {
        if (dit == connu) return true
        if (dit.length < 4 || connu.length < 4) return false
        if (connu.length >= 5 && dit.startsWith(connu)) return true
        if (dit.length >= 5 && connu.length >= 5 && abs(dit.length - connu.length) <= 1 && distance(dit, connu) <= 1) return true
        if (connu.length >= 6 && dit.length >= 6 && dit.endsWith(connu)) return true
        if (connu.length >= 8 && dit.length >= 8 && abs(dit.length - connu.length) <= 2 && distance(dit, connu) <= 2) return true
        return false
    }

    private fun noms(ctx: Context): List<String> {
        val r = ArrayList<String>()
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                val c = ctx.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
                    null, null, "starred DESC, display_name ASC"
                )
                c?.use {
                    while (it.moveToNext() && r.size < 300) {
                        val n = (it.getString(0) ?: "").trim()
                        if (n.isNotEmpty()) r.add(n)
                    }
                }
            }
        } catch (e: Exception) { }
        try { r.addAll(Noms.liste(ctx)) } catch (e: Exception) { }
        return r
    }

    private fun trouverNom(ctx: Context, mots: List<String>, connus: Set<String>): String? {
        for (n in noms(ctx)) {
            val prenom = jetons(n).firstOrNull() ?: continue
            if (prenom.length < 3 || prenom in connus) continue
            if (mots.any { it !in connus && proche(it, prenom) }) return n.trim().split(" ").first()
        }
        return null
    }

    private fun remplir(p: String, nom: String?, appli: String?): String {
        var s = p
        if (nom != null) s = s.replace("[nom]", nom)
        if (appli != null) s = s.replace("[appli]", appli)
        return s
    }

    /** Appelee par Agent quand l'IA est injoignable ou a sa limite. Renvoie ce qu'Astra dit a voix haute. */
    fun proposer(ctx: Context, texte: String): String {
        val app = ctx.applicationContext
        val mots = jetons(texte)
        val liste0 = ArrayList<Trouve>()
        val vus = HashSet<String>()
        val connus = HashSet<String>()
        for ((i, c) in cats.withIndex()) {
            for (k in c.mots) {
                if (mots.any { proche(it, k) } && vus.add(k)) {
                    liste0.add(Trouve(k, i))
                    connus.add(k)
                }
            }
        }
        val nom = try { trouverNom(app, mots, connus) } catch (e: Exception) { null }
        val appli = liste0.firstOrNull { cats[it.cat].appli.isNotEmpty() }?.let { cats[it.cat].appli }

        // Categories les plus touchees d'abord
        val ordre = liste0.groupingBy { it.cat }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }
        val sans = ordre.isEmpty()
        val choisies = if (sans) parDefaut else ordre
        val gr = choisies.map { i ->
            val c = cats[i]
            val ph = (if (sans) c.phrases.take(2) else c.phrases).map { remplir(it, nom, appli) }
            Pair(i, ph)
        }
        Journal.ajouter("[suggestions] mots : " + liste0.joinToString(",") { it.mot } + (if (nom != null) " nom : " + nom else ""))

        val dire = if (sans) "Je n'ai pas compris. Que veux-tu exactement dire ?" else "Que veux-tu exactement dire ?"
        if (!Settings.canDrawOverlays(app)) {
            val ex = gr.firstOrNull()?.second?.firstOrNull()
            return dire + (if (ex != null) " Tu peux dire par exemple : " + ex + "." else "")
        }
        trouves = liste0
        groupes = gr
        filtre = null
        aucun = sans
        afficher(app, nom)
        return dire
    }

    // ---------- Fenetre ----------

    private fun afficher(app: Context, nom: String?) {
        ctxApp = app
        ui.post {
            try {
                if (racine == null) creer(app)
                visible = true
                maj(nom)
            } catch (e: Exception) {
                Journal.ajouter("[suggestions] fenetre " + e.javaClass.simpleName)
            }
        }
    }

    fun masquer() {
        ui.post {
            visible = false
            Fenetres.retirer(racine, wm)
            racine = null
            titre = null
            puces = null
            liste = null
        }
    }

    private fun puce(c: Context, texte: String, actif: Boolean, clic: () -> Unit): TextView = TextView(c).apply {
        text = texte
        textSize = 12f
        setTextColor(if (actif) 0xFF06152B.toInt() else 0xFFFFFFFF.toInt())
        setPadding(dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5))
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 14).toFloat()
            if (actif) setColor(0xFF38BDFF.toInt()) else {
                setColor(0x3338BDFF)
                setStroke(dp(c, 1), 0x8838BDFF.toInt())
            }
        }
        setOnClickListener { clic() }
    }

    private fun bouton(c: Context, txt: String, action: () -> Unit): TextView = TextView(c).apply {
        text = txt
        textSize = 20f
        setTextColor(0xFF9ED8FF.toInt())
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 2))
        setOnClickListener { action() }
    }

    private fun creer(c: Context) {
        val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val dm = c.resources.displayMetrics
        val prefs = c.getSharedPreferences("astra", Context.MODE_PRIVATE)

        val fond = GradientDrawable().apply {
            setColor(0xF006152B.toInt())
            cornerRadius = dp(c, 18).toFloat()
            setStroke(dp(c, 2), 0xFF38BDFF.toInt())
        }
        val r = ZoomBox(c).apply {
            orientation = LinearLayout.VERTICAL
            background = fond
            setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 10))
        }
        Transparence.enregistrer(c, fond)

        val entete = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(c).apply {
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val chips = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 4), 0, dp(c, 4)) }
        val defile = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) }

        val l = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(c).apply {
            addView(l)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, prefs.getInt("sg_h", dp(c, 240)))
        }

        val p = WindowManager.LayoutParams(
            prefs.getInt("sg_w", (dm.widthPixels * 0.88f).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.06f).toInt()
        p.y = dp(c, 110)

        // Agrandir / rétrécir : boutons (et pincement a deux doigts ci-dessous)
        val redim: (Float) -> Unit = { f ->
            p.width = (p.width * f).toInt().coerceIn(dp(c, 180), dm.widthPixels)
            sv.layoutParams.height = (sv.layoutParams.height * f).toInt().coerceIn(dp(c, 80), (dm.heightPixels * 0.8f).toInt())
            sv.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
            prefs.edit().putInt("sg_w", p.width).putInt("sg_h", sv.layoutParams.height).apply()
        }

        entete.addView(t)
        entete.addView(bouton(c, "−") { redim(0.8f) })
        entete.addView(bouton(c, "+") { redim(1.25f) })
        entete.addView(bouton(c, "X") { masquer() })

        r.addView(entete)
        r.addView(defile)
        r.addView(sv)
        r.addView(Transparence.curseur(c))

        var zw0 = 0
        var zh0 = 0
        r.onPinchStart = {
            zw0 = p.width
            zh0 = sv.layoutParams.height
        }
        r.onPinch = { rx, ry ->
            p.width = (zw0 * rx).toInt().coerceIn(dp(c, 180), dm.widthPixels)
            sv.layoutParams.height = (zh0 * ry).toInt().coerceIn(dp(c, 80), (dm.heightPixels * 0.8f).toInt())
            sv.requestLayout()
            Fenetres.recadrer(r)
            try { w.updateViewLayout(r, p) } catch (ex: Exception) { }
        }
        r.onPinchEnd = {
            prefs.edit().putInt("sg_w", p.width).putInt("sg_h", sv.layoutParams.height).apply()
        }

        w.addView(r, p)
        // Poignee = le titre : on glisse la fenetre, et un lancer vers le bas la ferme
        Fenetres.ajouter(c, w, r, p, t, sv, "sg") { masquer() }
        racine = r
        titre = t
        puces = chips
        liste = l
    }

    private fun maj(nom: String?) {
        val c = ctxApp ?: return
        val ch = puces ?: return
        val l = liste ?: return
        titre?.text = if (aucun) "Je n'ai pas compris. Que veux-tu exactement dire ?" else "Que veux-tu exactement dire ?"

        ch.removeAllViews()
        fun ajouterPuce(v: View) {
            ch.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(0, 0, dp(c, 6), 0) })
        }
        if (aucun) {
            ajouterPuce(puce(c, "aucun mot connu", false) { })
        } else {
            for (tr in trouves) {
                ajouterPuce(puce(c, tr.mot, filtre == tr.cat) {
                    filtre = if (filtre == tr.cat) null else tr.cat
                    maj(nom)
                })
            }
        }
        if (nom != null) ajouterPuce(puce(c, "nom : " + nom, false) { })

        l.removeAllViews()
        for ((i, phrases) in groupes) {
            if (filtre != null && filtre != i) continue
            val en = TextView(c).apply {
                text = cats[i].nom.uppercase()
                textSize = 10f
                setTextColor(0xFF7FB7D6.toInt())
                typeface = Typeface.MONOSPACE
                setPadding(dp(c, 4), dp(c, 8), 0, dp(c, 2))
            }
            l.addView(en)
            for (ph in phrases) {
                val tv = TextView(c).apply {
                    text = ph
                    textSize = 15f
                    setTextColor(0xFFFFFFFF.toInt())
                    setPadding(dp(c, 10), dp(c, 9), dp(c, 10), dp(c, 9))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(c, 10).toFloat()
                        setColor(0x2238BDFF)
                    }
                    setOnClickListener {
                        if (ph.contains("[")) titre?.text = "Dis la phrase en remplaçant ce qui est entre crochets."
                        else lancer(c, ph)
                    }
                }
                l.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(0, dp(c, 3), 0, dp(c, 3)) })
            }
        }
    }

    // Touche une phrase complete : Astra la fait tout de suite et dit le resultat
    private fun lancer(c: Context, phrase: String) {
        masquer()
        Thread {
            val sp = c.getSharedPreferences("astra", Context.MODE_PRIVATE)
            val cle = (sp.getString("cle", "") ?: "").trim().ifEmpty { BuildConfig.GROQ_KEY }
            val rep = try { Agent.executer(c, cle, phrase) } catch (e: Exception) { "Je n'ai pas pu faire ça." }
            Journal.ajouter("Astra : " + rep)
            Photos.parole?.invoke(rep)
        }.start()
    }
}
