package com.xillyam.astra

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings

/**
 * Modifications à la voix : apparence d'Astra (couleurs, jauges, vitesse...) et réglages du téléphone
 * (pages de réglages, rotation, veille, sonnerie, ne pas déranger...).
 * Les règles sont branchées en tête de Regles.liste. Texte déjà normalisé (minuscules, sans accents).
 */
object ModifsVoix {
    private fun a(t: String, rx: String): Boolean = Regex(rx).containsMatchIn(t)

    private const val CACHER = "(?:cache|cacher|masque|masquer|enleve|enlever|retire|retirer|supprime|supprimer|desactive|desactiver|coupe|couper|vire)"

    val regles: List<Regle> = listOf(
        // ===== Apparence d'Astra =====
        Regle("style_reset", Regex("""^(?=.*\b(?:remets|remet|remettre|reinitialise|reinitialiser|reset|retablis|restaure|annule)\b)(?=.*\b(?:style|couleurs?|theme|interface|apparence|affichage)\b)""")) { ctx, _, _ ->
            StyleVoix.reinitialiser(ctx)
        },
        Regle("style_mode", Regex("""\bmode (sobre|discret|minimal|complet|jarvis)\b""")) { ctx, _, m ->
            StyleVoix.mode(ctx, m.groupValues[1])
        },
        Regle("style_couleur", Regex("""^(?=.*\b(?:interface|theme|couleurs?|ecran|hud|reacteur|appli|application|astra|jarvis)\b)(?=.*\b(rouge|bleu|vert|orange|violet|rose|jaune|blanc|dore|doree|cyan|turquoise)\b)""")) { ctx, _, m ->
            StyleVoix.couleur(ctx, m.groupValues[1])
        },
        Regle("style_vitesse", Regex("""^(?!.*\b(?:musique|chanson|video|lecture|morceau)\b)(?=.*\b(?:animations?|vitesse|reacteur|anneaux|interface|hud|effets)\b)(?=.*\b(accelere|accelerer|plus vite|plus rapides?|ralentis|ralentir|plus lents?|plus lentement|moins vite|vitesse normale|normale)\b)""")) { ctx, _, m ->
            StyleVoix.vitesse(ctx, m.groupValues[1])
        },
        Regle("style_intensite", Regex("""^(?=.*\b(?:interface|hud|fond|effets|affichage|jauges|grille)\b)(?=.*\b(plus lumineux|plus lumineuse|plus lumineuses|plus fort|plus forts|plus visible|plus visibles|plus discret|plus discrets|plus discrete|plus faible|plus faibles|moins lumineux|moins lumineuse|moins visible|moins visibles)\b)""")) { ctx, _, m ->
            StyleVoix.intensite(ctx, m.groupValues[1])
        },
        Regle("style_element", Regex("""^(?=.*\b(?:cache|cacher|masque|masquer|enleve|enlever|retire|retirer|supprime|supprimer|desactive|desactiver|coupe|couper|vire|affiche|afficher|montre|montrer|active|activer|remets|remet|remettre|reactive|reactiver|mets|met|ajoute|rajoute)\b)(?=.*\b(jauges?|grille|hexagones?|radar|balayage|anneaux|donnees|coins|impulsions?)\b)""")) { ctx, t, m ->
            StyleVoix.element(ctx, m.groupValues[1], !a(t, "\\b" + CACHER + "\\b"))
        },

        // ===== Réglages du téléphone =====
        Regle("tel_pages", Regex("""^(?:(?:s il te plait|stp|peux tu|tu peux|astra) )*(?:ouvre|ouvrir|va dans|va sur|aller dans|aller sur|affiche|montre|emmene moi dans|emmene moi sur)(?: moi)? (?:les |le |la |l |mes |mon |ma )?(?:parametres|reglages|options)(?: (.+))?$""")) { ctx, _, m ->
            ReglagesVoix.page(ctx, m.groupValues[1])
        },
        Regle("tel_npd", Regex("""\b(?:ne pas deranger|npd)\b""")) { ctx, t, _ ->
            ReglagesVoix.nePasDeranger(ctx, !a(t, "\\b(?:desactive|desactiver|coupe|couper|enleve|enlever|retire|retirer|arrete|arreter|stop|sors|sortir)\\b"))
        },
        Regle("tel_rotation", Regex("""^(?=.*\brotation\b)(?=.*\b(?:ecran|auto|automatique|automatiquement)\b)""")) { ctx, t, _ ->
            ReglagesVoix.rotation(ctx, !a(t, "\\b(?:desactive|desactiver|coupe|couper|eteins|eteindre|bloque|bloquer|verrouille|verrouiller|arrete|arreter|stop|empeche|sans)\\b"))
        },
        Regle("tel_veille", Regex("""^(?=.*\b(?:veille|s eteigne|s eteint|extinction)\b)(?=.*\becran\b)""")) { ctx, t, _ ->
            ReglagesVoix.veille(ctx, t)
        },
        Regle("tel_luminosite_auto", Regex("""^(?=.*\bluminosite\b)(?=.*\b(?:auto|automatique|automatiquement|adaptative)\b)""")) { ctx, t, _ ->
            ReglagesVoix.luminositeAuto(ctx, !a(t, "\\b(?:desactive|desactiver|coupe|couper|eteins|eteindre|arrete|arreter|stop|sans|manuelle|manuel)\\b"))
        },
        Regle("tel_vibreur", Regex("""^(?=.*\b(?:telephone|portable|sonnerie|mode)\b)(?=.*\b(?:vibreur|vibration|vibrer)\b)""")) { ctx, _, _ ->
            ReglagesVoix.sonnerie(ctx, "vibreur")
        },
        Regle("tel_silencieux", Regex("""^(?!.*\b(?:volume|son)\b)(?=.*\b(?:telephone|portable|sonnerie|mode)\b)(?=.*\b(?:silencieux|silence)\b)""")) { ctx, _, _ ->
            ReglagesVoix.sonnerie(ctx, "silence")
        },
        Regle("tel_sonnerie_normale", Regex("""\bmode (?:normal|sonnerie)\b""")) { ctx, _, _ ->
            ReglagesVoix.sonnerie(ctx, "normal")
        },
        Regle("tel_avion", Regex("""^(?=.*\bavion\b)(?=.*\b(?:mets|met|active|activer|desactive|desactiver|passe|coupe|couper|enleve|enlever|retire|retirer|allume|eteins)\b)""")) { ctx, _, _ ->
            ReglagesVoix.ouvrirPage(ctx, Settings.ACTION_AIRPLANE_MODE_SETTINGS,
                "Android ne me laisse pas basculer le mode avion moi-même. Je t'ouvre la page.")
        },
        Regle("tel_economiseur", Regex("""\b(?:economiseur|economie d energie|mode economie|economie de batterie|economie batterie)\b""")) { ctx, _, _ ->
            ReglagesVoix.ouvrirPage(ctx, Settings.ACTION_BATTERY_SAVER_SETTINGS,
                "Android ne me laisse pas activer l'économiseur moi-même. Je t'ouvre la page.")
        }
    )
}

/** Changements d'apparence, appliqués tout de suite et sauvegardés. */
object StyleVoix {
    // nom normalisé -> (couleur, nom à dire)
    private val teintes = mapOf(
        "rouge" to Pair("#FF4B3A", "rouge"),
        "bleu" to Pair("#38BDFF", "bleu"),
        "cyan" to Pair("#38BDFF", "cyan"),
        "vert" to Pair("#3CFF8F", "vert"),
        "orange" to Pair("#FF9A2E", "orange"),
        "violet" to Pair("#B66CFF", "violet"),
        "rose" to Pair("#FF5FB8", "rose"),
        "jaune" to Pair("#FFE24D", "jaune"),
        "blanc" to Pair("#E6F3FF", "blanc"),
        "dore" to Pair("#FFC53D", "doré"),
        "doree" to Pair("#FFC53D", "doré"),
        "turquoise" to Pair("#2EF2D0", "turquoise")
    )

    fun couleur(ctx: Context, nom: String): String {
        Jarvis.charger(ctx)
        val t = teintes[nom] ?: return "Je ne connais pas cette couleur."
        Jarvis.theme = Color.parseColor(t.first)
        Jarvis.sauver(ctx)
        return "Interface en " + t.second + "."
    }

    fun reinitialiser(ctx: Context): String {
        Jarvis.charger(ctx)
        Jarvis.reinitialiser()
        Jarvis.sauver(ctx)
        return "Interface remise comme au départ."
    }

    fun vitesse(ctx: Context, mot: String): String {
        Jarvis.charger(ctx)
        when {
            mot == "normale" || mot == "vitesse normale" -> Jarvis.vit = 1f
            mot.startsWith("accel") || mot.startsWith("plus vite") || mot.startsWith("plus rapide") ->
                Jarvis.vit = (Jarvis.vit * 1.5f).coerceAtMost(4f)
            else -> Jarvis.vit = (Jarvis.vit / 1.5f).coerceAtLeast(0.2f)
        }
        Jarvis.sauver(ctx)
        return "Animations à " + Math.round(Jarvis.vit * 100) + " pour cent."
    }

    fun intensite(ctx: Context, mot: String): String {
        Jarvis.charger(ctx)
        val plus = mot.startsWith("plus lumineu") || mot.startsWith("plus fort") || mot.startsWith("plus visible")
        Jarvis.intensite = if (plus) (Jarvis.intensite * 1.3f).coerceAtMost(2f) else (Jarvis.intensite / 1.3f).coerceAtLeast(0.25f)
        Jarvis.sauver(ctx)
        return if (plus) "Effets plus lumineux." else "Effets plus discrets."
    }

    fun element(ctx: Context, nom: String, afficher: Boolean): String {
        Jarvis.charger(ctx)
        val libelle: String
        when {
            nom.startsWith("jauge") -> { Jarvis.jauges = afficher; libelle = "les jauges" }
            nom == "grille" || nom.startsWith("hexagone") -> { Jarvis.grille = afficher; libelle = "la grille" }
            nom == "radar" || nom == "balayage" -> { Jarvis.radar = afficher; libelle = "le radar" }
            nom == "anneaux" -> { Jarvis.anneaux = afficher; libelle = "les anneaux" }
            nom == "donnees" -> { Jarvis.donnees = afficher; libelle = "les colonnes de données" }
            nom == "coins" -> { Jarvis.coins = afficher; libelle = "les coins de visée" }
            else -> { Jarvis.impulsion = afficher; libelle = "l'impulsion" }
        }
        Jarvis.sauver(ctx)
        return (if (afficher) "J'affiche " else "Je cache ") + libelle + "."
    }

    fun mode(ctx: Context, nom: String): String {
        Jarvis.charger(ctx)
        return when (nom) {
            "sobre", "discret" -> {
                Jarvis.grille = false; Jarvis.radar = false; Jarvis.donnees = false
                Jarvis.impulsion = false; Jarvis.coins = false
                Jarvis.anneaux = true; Jarvis.jauges = true
                Jarvis.intensite = 0.7f; Jarvis.vit = 0.8f
                Jarvis.sauver(ctx)
                "Mode sobre."
            }
            "minimal" -> {
                Jarvis.grille = false; Jarvis.radar = false; Jarvis.donnees = false
                Jarvis.impulsion = false; Jarvis.coins = false
                Jarvis.anneaux = false; Jarvis.jauges = false
                Jarvis.sauver(ctx)
                "Mode minimal : seul le réacteur reste."
            }
            else -> {
                Jarvis.grille = true; Jarvis.radar = true; Jarvis.donnees = true
                Jarvis.impulsion = true; Jarvis.coins = true
                Jarvis.anneaux = true; Jarvis.jauges = true
                Jarvis.intensite = 1f; Jarvis.vit = 1f
                Jarvis.sauver(ctx)
                "Mode Jarvis complet."
            }
        }
    }
}

/** Réglages du téléphone que Android autorise à une appli normale. */
object ReglagesVoix {
    private class Page(val rx: Regex, val action: String, val nom: String)

    private val pages = listOf(
        Page(Regex("""wi ?fi"""), Settings.ACTION_WIFI_SETTINGS, "du Wi-Fi"),
        Page(Regex("""blue ?tooth"""), Settings.ACTION_BLUETOOTH_SETTINGS, "du Bluetooth"),
        Page(Regex("""avion"""), Settings.ACTION_AIRPLANE_MODE_SETTINGS, "du mode avion"),
        Page(Regex("""batterie|energie"""), Settings.ACTION_BATTERY_SAVER_SETTINGS, "de la batterie"),
        Page(Regex("""stockage|memoire interne"""), Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "du stockage"),
        Page(Regex("""ecran|affichage|luminosite"""), Settings.ACTION_DISPLAY_SETTINGS, "de l'écran"),
        Page(Regex("""\b(?:son|volume|sonnerie)\b"""), Settings.ACTION_SOUND_SETTINGS, "du son"),
        Page(Regex("""localisation|gps"""), Settings.ACTION_LOCATION_SOURCE_SETTINGS, "de la localisation"),
        Page(Regex("""applis|applications?"""), Settings.ACTION_APPLICATION_SETTINGS, "des applications"),
        Page(Regex("""accessibilite"""), Settings.ACTION_ACCESSIBILITY_SETTINGS, "d'accessibilité"),
        Page(Regex("""\b(?:date|heure)\b"""), Settings.ACTION_DATE_SETTINGS, "de la date et de l'heure"),
        Page(Regex("""langues?"""), Settings.ACTION_LOCALE_SETTINGS, "de la langue"),
        Page(Regex("""developpeur"""), Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "développeur"),
        Page(Regex("""\bnfc\b"""), Settings.ACTION_NFC_SETTINGS, "NFC"),
        Page(Regex("""\bvpn\b"""), Settings.ACTION_VPN_SETTINGS, "du VPN"),
        Page(Regex("""donnees mobiles|reseau mobile|roaming"""), Settings.ACTION_DATA_ROAMING_SETTINGS, "des données mobiles"),
        Page(Regex("""securite|empreinte|verrouillage"""), Settings.ACTION_SECURITY_SETTINGS, "de sécurité"),
        Page(Regex("""a propos|infos|information"""), Settings.ACTION_DEVICE_INFO_SETTINGS, "du téléphone"),
        Page(Regex("""confidentialite"""), "android.settings.PRIVACY_SETTINGS", "de confidentialité")
    )

    private fun lancer(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    fun ouvrirPage(ctx: Context, action: String, message: String): String =
        if (lancer(ctx, Intent(action))) message else "Je n'arrive pas à ouvrir cette page."

    fun page(ctx: Context, cible: String): String {
        val c = cible.trim()
        if (c.isEmpty()) return ouvrirPage(ctx, Settings.ACTION_SETTINGS, "J'ouvre les paramètres.")
        if (Regex("""\bastra\b""").containsMatchIn(c)) {
            val ok = lancer(ctx, Intent(ctx, MainActivity::class.java).putExtra("fenetre", "parametres")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            return if (ok) "J'ouvre mes paramètres." else "Je n'arrive pas à les ouvrir."
        }
        for (p in pages) {
            if (p.rx.containsMatchIn(c)) return ouvrirPage(ctx, p.action, "J'ouvre les paramètres " + p.nom + ".")
        }
        return ouvrirPage(ctx, Settings.ACTION_SETTINGS, "Je ne connais pas cette page, je t'ouvre les paramètres.")
    }

    /** Autorisation « modifier les réglages du système ». Renvoie null si OK, sinon le message à dire. */
    private fun ecriture(ctx: Context): String? {
        if (Settings.System.canWrite(ctx)) return null
        lancer(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        return "Il me faut l'autorisation de modifier les réglages du système. Je t'ouvre la page : active-la, puis redemande-moi."
    }

    fun rotation(ctx: Context, activer: Boolean): String {
        ecriture(ctx)?.let { return it }
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (activer) 1 else 0)
            if (activer) "Rotation automatique activée." else "Rotation de l'écran verrouillée."
        } catch (e: Exception) {
            "Je n'ai pas pu changer la rotation."
        }
    }

    fun luminositeAuto(ctx: Context, activer: Boolean): String {
        ecriture(ctx)?.let { return it }
        return try {
            Settings.System.putInt(
                ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (activer) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            if (activer) "Luminosité automatique activée." else "Luminosité automatique désactivée."
        } catch (e: Exception) {
            "Je n'ai pas pu changer la luminosité automatique."
        }
    }

    private fun duree(t: String): Int {
        val tok = t.split(" ").filter { it.isNotEmpty() }
        var total = 0
        for (i in tok.indices) {
            val u = when (tok[i]) {
                "seconde", "secondes", "sec" -> 1
                "minute", "minutes", "min" -> 60
                else -> 0
            }
            if (u == 0) continue
            val n: Int? = (if (i > 0) tok[i - 1].toIntOrNull() else null) ?: Normaliser.nombreAvant(tok, i)
            if (n != null) total += n * u
        }
        return total
    }

    fun veille(ctx: Context, t: String): String {
        val sec = duree(t)
        if (sec < 5 || sec > 1800) return "Dis-moi une durée entre 5 secondes et 30 minutes."
        ecriture(ctx)?.let { return it }
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, sec * 1000)
            val txt = if (sec % 60 == 0) (sec / 60).toString() + (if (sec / 60 > 1) " minutes" else " minute") else "$sec secondes"
            "L'écran s'éteindra après $txt."
        } catch (e: Exception) {
            "Je n'ai pas pu changer la mise en veille."
        }
    }

    fun sonnerie(ctx: Context, mode: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            when (mode) {
                "vibreur" -> { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Mode vibreur." }
                "silence" -> { am.ringerMode = AudioManager.RINGER_MODE_SILENT; "Téléphone en silencieux." }
                else -> { am.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Sonnerie remise." }
            }
        } catch (e: SecurityException) {
            lancer(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            "Il me faut l'accès « Ne pas déranger » pour changer ça. Je t'ouvre la page : autorise Astra, puis redemande-moi."
        } catch (e: Exception) {
            "Je n'ai pas pu changer le mode de la sonnerie."
        }
    }

    fun nePasDeranger(ctx: Context, activer: Boolean): String {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            lancer(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "Il me faut l'accès « Ne pas déranger ». Je t'ouvre la page : autorise Astra, puis redemande-moi."
        }
        return try {
            nm.setInterruptionFilter(
                if (activer) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            if (activer) "Ne pas déranger activé." else "Ne pas déranger désactivé."
        } catch (e: Exception) {
            "Je n'ai pas pu changer ce mode."
        }
    }
}
