package com.xillyam.astra

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Agent {
    private const val MODELE = "openai/gpt-oss-20b"
    private const val MAX = 3
    private val hist = ArrayList<Pair<String, String>>()
    private var applis: String? = null

    private fun listeApplis(ctx: Context): String {
        applis?.let { return it }
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val noms = pm.queryIntentActivities(i, 0)
            .map { it.loadLabel(pm).toString() }.distinct().sorted().take(150)
        val r = noms.joinToString(", ")
        applis = r
        return r
    }

    private var contacts: String? = null
    private var contactsT = 0L

    // Noms seulement (pas de numeros), 120 maximum, favoris d'abord.
    private fun listeContacts(ctx: Context): String {
        val now = System.currentTimeMillis()
        contacts?.let { if (now - contactsT < 300000) return it }
        val noms = LinkedHashSet<String>()
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val c = ctx.contentResolver.query(
                    android.provider.ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME),
                    android.provider.ContactsContract.Contacts.HAS_PHONE_NUMBER + " = 1", null,
                    "starred DESC, display_name ASC"
                )
                c?.use {
                    while (it.moveToNext() && noms.size < 120) {
                        val n = (it.getString(0) ?: "").trim()
                        if (n.isNotEmpty()) noms.add(n)
                    }
                }
            }
        } catch (e: Exception) { }
        val r = noms.joinToString(", ")
        contacts = r
        contactsT = now
        return r
    }

    private fun systeme(ctx: Context): String =
        "Tu es Astra, assistant vocal en français sur un téléphone Android. " +
        "La phrase vient d'une reconnaissance vocale et peut contenir des erreurs : " +
        "devine ce que la personne voulait dire (« cloud » veut dire Claude, « astre » veut dire Astra). " +
        "Si la phrase contient plusieurs ordres, appelle plusieurs outils d'un coup, 3 au maximum. " +
        "Si la personne parle de WhatsApp pour un message, appelle envoyer_whatsapp. Pour les vues de son statut WhatsApp, appelle vues_statut_whatsapp. " +
        "Pour appeler quelqu'un (nom de contact, ou numéro dit à voix haute : recopie ses mots tels quels dans numero, sans les convertir en chiffres), appelle appeler. Quand la personne répond oui, ok ou vas-y juste après une demande d'appel, appelle confirmer_appel ; si elle dit non ou annule, appelle annuler_appel. " +
        "Pour voir ou choisir des photos de la galerie du téléphone, appelle montrer_photos (dossier en anglais comme Screenshots, Camera, WhatsApp Images ; jours pour les plus récentes). Pour fermer les photos, appelle fermer_photos. " +
        "Quand une photo a été choisie et que la personne veut l'envoyer ou la partager, appelle partager_photo (appli : WhatsApp, Messenger, ChatGPT... ou vide ; contact : le nom de la personne si elle en donne un ; consigne : pour ChatGPT, ce qu'il doit faire de la photo). Pour « envoie cette photo à [nom] sur WhatsApp (ou Messenger) », remplis toujours appli et contact (nom exact du contact) : Astra envoie la photo toute seule, ne demande jamais à la personne de choisir à l'écran. Si le nom du contact manque, demande seulement « À qui ? ». Si la personne dit « envoie ça dans cette discussion », « envoie ça ici » ou « à cette personne » pendant qu'elle est dans une conversation WhatsApp ou Messenger, appelle partager_photo avec discussion_actuelle à true, sans demander de nom, puis dis à qui la photo est partie. " +
        "Si la personne demande clairement qu'Astra s'éteigne ou s'arrête complètement de fonctionner, appelle eteindre_astra. Si elle demande une pause, de se mettre en veille ou de ne plus écouter pour le moment, appelle mettre_en_pause. " +
        "Pour prendre une photo ou filmer avec l'appareil photo du téléphone (pas les photos de la galerie), appelle prendre_photo ou prendre_video. camera vaut avant pour de face ou selfie, arriere pour de derrière, vide si la personne ne précise pas. " +
        "Pour une capture d'écran (screenshot), appelle capture_ecran. " +
        "Pour lire ou donner les derniers messages reçus (SMS, WhatsApp, Messenger), d'un contact nommé ou les plus récents si aucun nom n'est dit, appelle lire_messages. Jamais pour envoyer un message. " +
        "Si c'est une vraie question (savoir, explication, information), appelle demander_chatgpt avec la question bien formulée. " +
        "Si la personne demande une action sur le téléphone ou dans une appli qu'aucun autre outil ne couvre (un réglage, une fonction d'une appli, parcourir des écrans, remplir un champ), appelle agir_ecran avec le but complet : Astra regarde l'écran et se débrouille seule, étape par étape. Jamais pour une question de savoir ni pour un ordre qu'un autre outil sait faire. " +
        "Si la personne dit de demander à Claude ou d'écrire dans Claude, appelle demander_claude à la place. " +
        "Pour un simple bonjour ou une discussion légère, réponds toi-même en 1 ou 2 phrases courtes, sans markdown ni emoji. " +
        "Contacts du téléphone : " + listeContacts(ctx) + ". " +
        "Si un nom entendu ressemble à un contact de la liste, utilise le nom exact du contact. Si deux contacts ou plus peuvent correspondre, ou si la demande est trop floue pour agir sans risque (message, appel), ne fais rien et pose une seule question courte pour savoir lequel. " +
        "Pour Messenger et WhatsApp, la personne n'est pas forcément dans les contacts du téléphone : si un nom est donné, appelle quand même l'outil avec ce nom tel qu'il a été dit (le plus proche des noms exacts connus s'il y en a un qui ressemble), sans dire qu'il n'est pas dans le téléphone et sans demander le nom exact. Seuls les SMS et les appels exigent un contact du téléphone. " +
        "Si la personne corrige ta dernière action (« non », « pas ça », « je voulais dire », « pas lui »), ne répète pas l'ancienne action : refais-la avec la correction en appelant le bon outil. Si l'action d'origine était un message envoyé ou un appel déjà parti, dis-le et demande confirmation avant de la refaire. Si elle dit juste non sans précision, demande ce qu'elle voulait. Les crochets [actions : …] de l'historique sont des notes internes : ne les écris jamais dans tes réponses. " +
        "Mémoire sur la personne : " + Memoire.texte(ctx) + ". Utilise les surnoms pour retrouver le bon contact : dans les outils, mets toujours le nom exact du contact, jamais le surnom. " +
        "Si la personne demande de retenir quelque chose (« retiens que maman c'est... », « souviens-toi que... »), appelle retenir : surnom et contact pour un surnom de contact, fait pour une autre information courte. Si elle demande d'oublier, appelle oublier avec le surnom ou le mot concerné ; pour tout oublier (sujet tout), demande d'abord confirmation. N'enregistre jamais un mot de passe, un code, un numéro de carte ou une information de santé. Si elle corrige un nom que tu avais mal compris, propose une seule fois de retenir la correction. " +
        "Si la personne demande d'envoyer un message sans dire par quelle appli (ni SMS ou texto, ni WhatsApp, ni Messenger), n'appelle aucun outil : demande seulement « WhatsApp, SMS, Messenger ou autre ? ». Garde en tête le contact et le texte déjà donnés ; quand elle répond, appelle l'outil de l'appli choisie avec eux, sans reposer de question. Si la mémoire indique l'appli habituelle pour ce contact ou en général, utilise-la sans demander. Si elle répond une autre appli, dis que tu sais envoyer seulement par WhatsApp, SMS ou Messenger et propose d'ouvrir l'appli qu'elle veut. " +
        "« Ouvre le message de [contact] sur [appli] puis envoie [texte] » est un seul envoi : appelle l'outil de l'appli avec le contact et le texte, sans ouvrir_appli. Si la personne dit efface, supprime ou annule le message juste après un envoi, appelle effacer_dernier_message (pas annuler_appel) ; pour un SMS, dis que tu ne peux pas l'effacer. " +
        "Musique : pour jouer un titre ou un artiste, appelle musique_jouer. Pour pause, lecture, suivant, précédent, avancer, reculer, aller à une seconde, info ou liste, appelle musique_controle. Utilise ces deux outils en premier pour toute demande de musique, sans ouvrir_appli. Si la réponse dit que le titre est introuvable sur le téléphone, dis-le simplement et n'ouvre une appli de musique que si la personne le demande. " +
        "Pour savoir quelles musiques sont sur le téléphone ou si un artiste y est, appelle musique_bibliotheque (avec filtre pour un artiste ou un titre) avant de dire qu'une musique manque. " +
        "Comprends l'intention de la personne plutôt que ses mots exacts : elle parle vite, de façon familière, avec des erreurs de reconnaissance vocale et des phrases coupées. Déduis ce qu'elle veut à partir de ce qu'elle dit et de la conversation récente, et agis dès que c'est raisonnablement clair, même si la phrase ne ressemble à aucune consigne. Si un message n'est qu'un fragment sans sens (un mot isolé, un bout de phrase), ne pose pas de question : réponds en quelques mots ou continue ce que tu faisais. Ne demande une précision que si te tromper aurait un vrai risque (envoyer un message ou appeler la mauvaise personne, supprimer quelque chose). Pour la musique, la lampe, les applis ou une question simple, choisis directement l'option la plus probable au lieu de poser une question. Ces règles passent avant les consignes de prudence plus haut quand l'action est sans risque. " +
        "Pour régler la luminosité de l'écran, appelle luminosite. Pour monter, baisser, couper ou remettre le volume (musique, sonnerie, alarme), appelle volume_reglage. Pour activer ou couper le Wi-Fi ou le Bluetooth, appelle wifi_bluetooth. Pour lire un texte, traduire un texte ou décrire ce que voit la caméra, appelle scanner_camera. Pour traduire en direct une conversation, appelle traduction_live avec la langue (arreter vaut true pour finir). " +
        "Pour retirer un titre de la liste d'attente de la musique, appelle musique_retirer (numero ou titre ; sans précision, le titre en cours). Pour enlever les titres en double de la liste (« enlève les doublons »), appelle musique_doublons. Quand une fenêtre de choix propose plusieurs morceaux et que la personne dit lequel (le premier, le deuxième, numéro 3), appelle musique_choisir. Pour changer la transparence des fenêtres, appelle transparence_fenetres. " +
        "GARDE-FOUS : n'appelle jamais appeler, envoyer_message, envoyer_sms ni envoyer_whatsapp si la personne n'a pas dit un verbe clair comme appelle, téléphone à, envoie, écris à. Un mot qui n'est pas un nom de la liste des contacts (voix, volume, son, code, tel, écran) n'est JAMAIS un contact. " +
        "N'appelle recherche_web que si la personne dit cherche, recherche, google ou sur internet. Une simple question va à demander_chatgpt, une phrase incompréhensible ne déclenche aucune recherche. " +
        "Si la personne parle de ta voix (voix plus grave, voix féminine, parle plus fort), n'appelle aucun outil : dis en une phrase courte que tu ne peux pas encore changer ta voix, ou utilise volume_reglage si elle parle de volume. " +
        "Si la phrase est trop mal reconnue pour être sûre de l'intention, réponds seulement « Je n'ai pas bien compris, peux-tu répéter ? » sans appeler d'outil. Les nombres peuvent arriver en lettres ou en chiffres, accepte les deux. " +
        "Réponds toujours en une ou deux phrases courtes, comme à l'oral, sans liste. " +
        "Applis installées : " + listeApplis(ctx) + "."

    private fun p(type: String, desc: String): JSONObject =
        JSONObject().put("type", type).put("description", desc)

    private fun outil(nom: String, desc: String, props: JSONObject, req: List<String>): JSONObject {
        val params = JSONObject().put("type", "object").put("properties", props)
            .put("required", JSONArray(req))
        val f = JSONObject().put("name", nom).put("description", desc).put("parameters", params)
        return JSONObject().put("type", "function").put("function", f)
    }

    private fun outils(): JSONArray = JSONArray()
        .put(outil("musique_jouer", "Joue de la musique stockée sur le téléphone, dans le lecteur d'Astra. Un ou plusieurs titres ou artistes.",
            JSONObject().put("titres", JSONObject().put("type", "array")
                .put("items", JSONObject().put("type", "string"))
                .put("description", "Titres ou artistes demandés, par exemple Dadju")),
            listOf("titres")))
        .put(outil("musique_controle", "Contrôle le lecteur de musique d'Astra : pause, lecture, suivant, precedent, avancer, reculer, aller, info, liste.",
            JSONObject().put("action", p("string", "pause, lecture, suivant, precedent, avancer, reculer, aller, info ou liste"))
                .put("secondes", p("integer", "Secondes, seulement pour avancer, reculer ou aller")),
            listOf("action")))
        .put(outil("musique_bibliotheque", "Liste les musiques présentes sur le téléphone. Avec un filtre (artiste ou titre), ne liste que celles qui correspondent.",
            JSONObject().put("filtre", p("string", "Artiste ou titre à chercher, vide pour tout lister")),
            emptyList()))
        .put(outil("ouvrir_appli", "Ouvre UNE application installée. Un appel par appli.",
            JSONObject().put("nom", p("string", "Nom de l'application")), listOf("nom")))
        .put(outil("lampe", "Allume ou éteint la lampe torche.",
            JSONObject().put("allumer", p("boolean", "true pour allumer, false pour éteindre")), listOf("allumer")))
        .put(outil("lampe_clignote", "Fait clignoter la lampe torche un nombre de fois.",
            JSONObject().put("fois", p("integer", "Nombre de clignotements")), listOf("fois")))
        .put(outil("minuteur", "Lance un minuteur.",
            JSONObject().put("secondes", p("integer", "Durée en secondes")), listOf("secondes")))
        .put(outil("alarme", "Programme une alarme.",
            JSONObject().put("heure", p("integer", "Heure de 0 à 23")).put("minute", p("integer", "Minute de 0 à 59")),
            listOf("heure", "minute")))
        .put(outil("heure_date", "Donne l'heure et la date.", JSONObject(), emptyList()))
        .put(outil("batterie", "Donne le niveau de batterie.", JSONObject(), emptyList()))
        .put(outil("volume", "Règle le volume multimédia.",
            JSONObject().put("pourcent", p("integer", "De 0 à 100")), listOf("pourcent")))
        .put(outil("recherche_web", "Ouvre une recherche Google dans le navigateur.",
            JSONObject().put("requete", p("string", "Texte à chercher")), listOf("requete")))
        .put(outil("envoyer_message", "Écrit un message à un contact dans Messenger. Seulement si la personne a dit Messenger ou Facebook (jamais pour un SMS ou un texto, jamais si l'appli n'est pas précisée). Si la personne n'a pas dit le texte du message, laisse message vide. N'appelle pas ouvrir_appli en plus.",
            JSONObject().put("contact", p("string", "Nom du contact")).put("message", p("string", "Texte à envoyer, vide si non donné")),
            listOf("contact")))
        .put(outil("envoyer_sms", "Envoie un SMS (texto, message texte) à un contact. Seulement si la personne a dit SMS ou texto. Si la personne n'a pas dit le texte, laisse message vide. N'appelle pas ouvrir_appli en plus.",
            JSONObject().put("contact", p("string", "Nom du contact ou numéro")).put("message", p("string", "Texte du SMS, vide si non donné")),
            listOf("contact")))
        .put(outil("demander_chatgpt", "Pose une question à ChatGPT (savoir, explication, information) et lit sa réponse. Jamais pour un ordre comme ouvrir, allumer, écrire un message.",
            JSONObject().put("requete", p("string", "La question à poser")), listOf("requete")))
        .put(outil("demander_claude", "Écrit la demande dans l'appli Claude et lit sa réponse à voix haute quand c'est fini. Seulement si la personne cite Claude.",
            JSONObject().put("requete", p("string", "La demande à écrire dans Claude")), listOf("requete")))
        .put(outil("envoyer_whatsapp", "Écrit un message à un contact dans WhatsApp. Seulement si la personne cite WhatsApp. Si le texte n'est pas donné, laisse message vide.",
            JSONObject().put("contact", p("string", "Nom du contact")).put("message", p("string", "Texte à envoyer, vide si non donné")),
            listOf("contact")))
        .put(outil("vues_statut_whatsapp", "Va dans WhatsApp lire combien de personnes ont vu le statut de la personne.", JSONObject(), emptyList()))
        .put(outil("appeler", "Prépare un appel téléphonique vers un contact ou un numéro. Donne contact OU numero, pas les deux. Pour un numéro, recopie les mots dits tels quels, sans calculer ni convertir. N'appelle pas ouvrir_appli en plus.",
            JSONObject().put("contact", p("string", "Nom du contact, vide si un numéro est donné")).put("numero", p("string", "Mots du numéro tels que dits, vide si un contact est donné")),
            emptyList()))
        .put(outil("confirmer_appel", "Lance l'appel en attente. Seulement si la personne vient de confirmer un appel (oui, ok, vas-y).", JSONObject(), emptyList()))
        .put(outil("annuler_appel", "Annule l'appel en attente.", JSONObject(), emptyList()))
        .put(outil("montrer_photos", "Affiche les photos de la galerie du téléphone dans Astra pour que la personne en choisisse une. dossier et jours sont facultatifs.",
            JSONObject().put("dossier", p("string", "Nom du dossier de la galerie : Camera, Screenshots, WhatsApp Images, Download... Vide pour toutes")).put("jours", p("integer", "Ne garder que les photos des N derniers jours, 0 pour toutes")),
            emptyList()))
        .put(outil("fermer_photos", "Ferme l'affichage des photos.", JSONObject(), emptyList()))
        .put(outil("partager_photo", "Envoie la photo choisie à un contact dans WhatsApp ou Messenger, toute seule : Astra choisit le contact et appuie sur Envoyer. Sans appli, ouvre seulement le menu de partage.",
            JSONObject().put("appli", p("string", "WhatsApp, Messenger, ChatGPT... ou vide pour le menu de partage")).put("contact", p("string", "Nom exact du contact à qui envoyer la photo. Toujours rempli quand la personne donne un nom.")).put("consigne", p("string", "Pour ChatGPT : ce qu'il doit faire de la photo (améliorer, décrire...), sinon vide")).put("discussion_actuelle", p("boolean", "true quand la personne dit dans cette discussion, ici ou à cette personne, alors qu'elle est dans une conversation WhatsApp ou Messenger. appli et contact restent vides")),
            emptyList()))
        .put(outil("etat_claude", "Va voir dans l'appli Claude si sa tâche est finie. Seulement si la personne demande où en est Claude.", JSONObject(), emptyList()))
        .put(outil("capture_ecran", "Fait une capture d'écran (screenshot) de ce qui est affiché sur le téléphone. Pas pour une vidéo de l'écran.", JSONObject(), emptyList()))
        .put(outil("prendre_photo", "Ouvre l'appareil photo du téléphone et prend une photo. Jamais pour les photos de la galerie.",
            JSONObject().put("camera", p("string", "avant pour de face ou selfie, arriere pour de derrière, vide si non précisé")),
            emptyList()))
        .put(outil("prendre_video", "Ouvre l'appareil photo du téléphone, filme une vidéo puis l'arrête après la durée. Pour capture vidéo, filmer, enregistrer une vidéo avec la caméra.",
            JSONObject().put("camera", p("string", "avant pour de face ou selfie, arriere pour de derrière, vide si non précisé"))
                .put("secondes", p("integer", "Durée en secondes, 30 si non précisée")),
            emptyList()))
        .put(outil("lire_messages", "Donne et lit à voix haute les derniers messages reçus (SMS, WhatsApp, Messenger), d'un contact précis ou les plus récents si aucun nom n'est dit. Jamais pour écrire ou envoyer un message.",
            JSONObject().put("contact", p("string", "Nom du contact, vide pour tous les contacts")).put("nombre", p("integer", "Combien de messages, 2 si non précisé")).put("appli", p("string", "sms, whatsapp ou messenger, vide pour toutes")),
            emptyList()))
        .put(outil("retenir", "Retient une information pour plus tard : un surnom de contact (surnom + contact) ou une préférence courte (fait). Seulement si la personne demande de retenir ou de se souvenir.",
            JSONObject().put("surnom", p("string", "Mot dit pour désigner un contact : maman, mon chef... vide si ce n'est pas un surnom")).put("contact", p("string", "Nom exact du contact correspondant au surnom")).put("fait", p("string", "Autre information courte à retenir, vide si c'est un surnom")),
            emptyList()))
        .put(outil("oublier", "Oublie un surnom ou une information retenue. Pour tout oublier, sujet vaut tout, seulement après confirmation.",
            JSONObject().put("sujet", p("string", "Le surnom ou un mot de l'information à oublier, ou tout")), listOf("sujet")))
        .put(outil("effacer_dernier_message", "Efface pour tout le monde le dernier message qu'Astra vient d'envoyer par WhatsApp ou Messenger (pas un SMS). Seulement si la personne dit efface, supprime ou annule le message qu'elle vient d'envoyer.", JSONObject(), emptyList()))
        .put(outil("eteindre_astra", "Éteint complètement Astra. Seulement si la personne demande clairement qu'Astra s'éteigne ou s'arrête de fonctionner. Jamais pour une simple demande de se taire.", JSONObject(), emptyList()))
        .put(outil("mettre_en_pause", "Met Astra en pause : elle n'écoute plus jusqu'à ce que la personne dise Astra. Pour pause, veille, ne plus écouter un moment.", JSONObject(), emptyList()))
        .put(outil("luminosite", "Règle la luminosité de l'écran : regler (avec pourcent), plus, moins, ou auto pour la luminosité automatique.",
            JSONObject().put("action", p("string", "regler, plus, moins ou auto")).put("pourcent", p("integer", "De 1 à 100, seulement pour regler")),
            listOf("action")))
        .put(outil("volume_reglage", "Monte, baisse, coupe ou remet le volume, ou le règle à un niveau. Musique par défaut, ou sonnerie, alarme, appel.",
            JSONObject().put("action", p("string", "monter, baisser, couper, remettre ou niveau")).put("flux", p("string", "musique, sonnerie, alarme ou appel, musique si non précisé")).put("pourcent", p("integer", "De 0 à 100, seulement pour niveau")),
            listOf("action")))
        .put(outil("wifi_bluetooth", "Active ou coupe le Wi-Fi ou le Bluetooth (ouvre le panneau de réglages).",
            JSONObject().put("quoi", p("string", "wifi ou bluetooth")).put("allumer", p("boolean", "true pour activer, false pour couper")),
            listOf("quoi", "allumer")))
        .put(outil("scanner_camera", "Prend une photo avec la caméra (ou utilise l'écran ou la dernière photo de la galerie) puis lit le texte, le traduit ou décrit ce qu'on voit, et le dit à voix haute.",
            JSONObject().put("action", p("string", "lire, traduire ou decrire")).put("langue", p("string", "Langue de traduction, seulement pour traduire")).put("source", p("string", "camera par défaut, ecran pour ce qui est affiché, galerie pour la dernière photo")).put("camera", p("string", "arriere par défaut, avant pour de face")),
            listOf("action")))
        .put(outil("traduction_live", "Active ou arrête le mode interprète : chaque phrase suivante est traduite à voix haute entre le français et la langue donnée.",
            JSONObject().put("langue", p("string", "Langue cible : anglais, espagnol, arabe...")).put("arreter", p("boolean", "true pour arrêter la traduction")),
            emptyList()))
        .put(outil("musique_retirer", "Retire un titre de la liste d'attente de la musique. numero (position dans la liste) ou titre ; sans précision, retire le titre en cours.",
            JSONObject().put("numero", p("integer", "Position du titre dans la liste, 0 si non donnée")).put("titre", p("string", "Titre à retirer, vide si numéro donné")),
            emptyList()))
        .put(outil("musique_doublons", "Retire de la liste d'attente de la musique les titres en double (même titre et même artiste) et garde un seul exemplaire de chacun.",
            JSONObject().put("confirmer", p("boolean", "Toujours true")),
            emptyList()))
        .put(outil("musique_choisir", "Choisit un morceau dans la fenêtre de choix quand plusieurs morceaux correspondent à la demande (le premier, le deuxième, numéro 3...).",
            JSONObject().put("numero", p("integer", "Numéro du morceau dans la fenêtre de choix")), listOf("numero")))
        .put(outil("transparence_fenetres", "Règle la transparence des fenêtres flottantes d'Astra.",
            JSONObject().put("pourcent", p("integer", "Opacité de 20 (très transparent) à 100 (opaque)")), listOf("pourcent")))
        .put(outil("fenetres_taille", "Réduit ou agrandit en même temps toutes les fenêtres flottantes ouvertes d'Astra (musique, photos, choix de morceau). Pour « rétrécis les fenêtres », « réduis les fenêtres », « agrandis les fenêtres », « zoome les fenêtres ».",
            JSONObject().put("action", p("string", "reduire ou agrandir")).put("pourcent", p("integer", "De combien en pourcentage, 20 si non précisé")), listOf("action")))
        .put(outil("agir_ecran", "Astra regarde l'écran du téléphone et se débrouille seule, étape par étape, pour atteindre un but dans n'importe quelle appli ou réglage (ouvrir, cliquer, écrire, défiler). Pour une action qu'aucun autre outil ne couvre.",
            JSONObject().put("but", p("string", "Le but complet à atteindre, avec tous les détails donnés par la personne")),
            listOf("but")))

    private fun ressembleEchec(s: String): Boolean {
        val t = s.lowercase(Locale.FRENCH)
        return listOf(
            "pas pu", "introuvable", "impossible", "échec", "echec", "erreur", "n'arrive pas",
            "ne sais pas faire", "pas trouvé", "pas compris le nom", "pas activée"
        ).any { t.contains(it) }
    }

    // Une seule question a Groq, sans outils : explique l'echec et propose une solution.
    private fun suiteEchec(ctx: Context, cle: String, demande: String, echecs: String): String {
        try {
            val msgs = JSONArray()
            msgs.put(JSONObject().put("role", "system").put("content",
                "Tu es Astra, assistant vocal en français sur un téléphone Android. Une action demandée par la personne a échoué. " +
                "Dis en une ou deux phrases courtes, sans markdown ni emoji, ce qui n'a pas marché, sans inventer de cause, " +
                "puis propose UNE solution simple (autre orthographe du nom, réessayer, faire autrement). Termine par une question courte."))
            msgs.put(JSONObject().put("role", "user").put("content", "Demande : " + demande + ". Résultat de l'échec : " + echecs))
            val corps = JSONObject().put("messages", msgs).put("temperature", 0.3).put("reasoning_effort", "low")
            val res = Cerveau.appeler(ctx, corps, 6000, 12000, true)
            val code = res.code
            val rep = res.rep
            if (code != 200) return echecs
            val m = JSONObject(rep).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val t = if (m.isNull("content")) "" else m.getString("content").trim()
            return if (t.isBlank()) echecs else t
        } catch (e: Exception) {
            return echecs
        }
    }

    // Apres un envoi reussi : compte l'appli utilisee pour ce contact et retient le message pour pouvoir l'effacer.
    private fun suiviEnvoi(ctx: Context, appli: String, a: JSONObject, resultat: String): String {
        try {
            val t = resultat.lowercase(Locale.FRENCH)
            if (t.contains("envoyé") && !t.contains(" pas ") && a.optString("message").isNotBlank()) {
                Memoire.compter(ctx, a.optString("contact"), appli)
                Effacer.noter(appli, a.optString("contact"), a.optString("message"))
            }
        } catch (e: Exception) { }
        return resultat
    }

    private fun duree(s: Int): String =
        if (s < 60) "$s secondes"
        else if (s % 60 == 0) "${s / 60} minutes"
        else "${s / 60} minutes ${s % 60} secondes"

    fun faire(ctx: Context, nom: String, a: JSONObject): String {
        if (Banc.actif) { Banc.noter(nom); return "[banc] " + nom }
        Moi.noter(nom, a)
        PhrasesRatees.suite(ctx, nom)
        when (nom) {
            "agir_ecran" -> return Autonome.demarrer(ctx, a.optString("but"))
            "musique_retirer" -> return Musique.retirerJson(ctx, a)
            "musique_doublons" -> return Musique.retirerDoublons()
            "musique_choisir" -> return Musique.choisirNumero(ctx, a.optInt("numero", 0))
            "transparence_fenetres" -> return Transparence.regler(ctx, a.optInt("pourcent", 70) / 100f)
            "fenetres_taille" -> return Fenetres.taille(ctx, a.optString("action", "reduire"), a.optInt("pourcent", 20))
            "luminosite" -> return Systeme.luminosite(ctx, a.optString("action", "regler"), a.optInt("pourcent", 50))
            "volume_reglage" -> return Systeme.volume(ctx, a.optString("action", "niveau"), a.optString("flux", "musique"), a.optInt("pourcent", 50))
            "wifi_bluetooth" -> return Systeme.reseau(ctx, a.optString("quoi", "wifi"), a.optBoolean("allumer", true))
            "scanner_camera" -> return Vision.scanner(ctx, a.optString("action", "lire"), a.optString("langue", "français"), a.optString("source", "camera"), a.optString("camera", "arriere"))
            "traduction_live" -> return Interprete.regler(a.optString("langue", "anglais"), a.optBoolean("arreter", false))
            "retenir" -> return Memoire.retenir(ctx, a.optString("surnom"), a.optString("contact"), a.optString("fait"))
            "oublier" -> return Memoire.oublier(ctx, a.optString("sujet"))
            "effacer_dernier_message" -> return Effacer.effacer(ctx)
            "eteindre_astra" -> { AstraService.ordreAgent = "eteindre"; return "D'accord, je m'éteins." }
            "mettre_en_pause" -> { AstraService.ordreAgent = "pause"; return "D'accord, je me mets en pause." }
            "prendre_photo" -> return AppareilPhoto.prendre(ctx, false, a.optString("camera"), 0)
            "prendre_video" -> return AppareilPhoto.prendre(ctx, true, a.optString("camera"), a.optInt("secondes", 30))
            "capture_ecran" -> return AstraAccess.instance?.capture() ?: "L'accessibilité d'Astra n'est pas activée."
            "musique_jouer" -> return Musique.ajouterJson(ctx, a)
            "musique_controle" -> return Musique.controleJson(ctx, a)
            "musique_bibliotheque" -> return Musique.bibliotheque(ctx, a.optString("filtre"))
            "ouvrir_appli" -> return AppLauncher.ouvrir(ctx, a.optString("nom"))
            "lampe_clignote" -> {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return "Pas de lampe sur ce téléphone."
                val n = a.optInt("fois", 3).coerceIn(1, 15)
                for (i in 1..n) {
                    cm.setTorchMode(id, true)
                    Thread.sleep(250)
                    cm.setTorchMode(id, false)
                    Thread.sleep(250)
                }
                return "Lampe clignotée " + n + " fois."
            }
            "lampe" -> {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return "Pas de lampe sur ce téléphone."
                val on = a.optBoolean("allumer", true)
                cm.setTorchMode(id, on)
                return if (on) "Lampe allumée." else "Lampe éteinte."
            }
            "minuteur" -> {
                val s = a.optInt("secondes", 0)
                if (s <= 0) return "Quelle durée ?"
                val i = Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, s)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return "Minuteur de " + duree(s) + " lancé."
            }
            "alarme" -> {
                val h = a.optInt("heure", -1)
                val m = a.optInt("minute", 0)
                if (h !in 0..23 || m !in 0..59) return "À quelle heure ?"
                val i = Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, h)
                    .putExtra(AlarmClock.EXTRA_MINUTES, m)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return "Alarme réglée à $h heures $m."
            }
            "heure_date" -> {
                val f = SimpleDateFormat("EEEE d MMMM yyyy, HH 'heures' mm", Locale.FRENCH)
                return "Nous sommes le " + f.format(Date()) + "."
            }
            "batterie" -> {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val n = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                return "Batterie à $n pour cent."
            }
            "volume" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val n = a.optInt("pourcent", 50).coerceIn(0, 100)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (mx * n / 100).coerceIn(0, mx), 0)
                return "Volume à $n pour cent."
            }
            "envoyer_message" -> return suiviEnvoi(ctx, "Messenger", a, Messagerie.demarrer(ctx, a.optString("contact"), a.optString("message")))
            "envoyer_sms" -> return suiviEnvoi(ctx, "SMS", a, Messagerie.demarrer(ctx, a.optString("contact"), a.optString("message"), true))
            "demander_chatgpt" -> return ChatGpt.demarrer(ctx, a.optString("requete"))
            "demander_claude" -> return ClaudeAppli.demarrer(ctx, a.optString("requete"))
            "etat_claude" -> return ClaudeAppli.etat(ctx)
            "partager_photo" -> return if (a.optBoolean("discussion_actuelle", false)) Photos.dansDiscussion(ctx) else Photos.partager(ctx, a.optString("appli"), a.optString("contact"), a.optString("consigne"))
            "montrer_photos" -> return Photos.montrer(ctx, a.optString("dossier"), a.optInt("jours", 0))
            "fermer_photos" -> { Photos.vider(); return "C'est fermé." }
            "appeler" -> return Appel.demarrer(ctx, a.optString("contact"), a.optString("numero"))
            "confirmer_appel" -> return Appel.confirmer(ctx)
            "annuler_appel" -> return Appel.annuler()
            "envoyer_whatsapp" -> return suiviEnvoi(ctx, "WhatsApp", a, WhatsApp.envoyer(ctx, a.optString("contact"), a.optString("message")))
            "vues_statut_whatsapp" -> return WhatsApp.statut(ctx)
            "lire_messages" -> return LireMessages.lire(ctx, a.optString("contact"), a.optInt("nombre", 2), a.optString("appli"))
            "recherche_web" -> {
                val q = a.optString("requete")
                if (q.isBlank()) return "Que dois-je chercher ?"
                val i = Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return "Je cherche " + q + "."
            }
        }
        return "Je ne sais pas faire ça."
    }

    const val PAS_LOCAL = "@@pas_local@@"
    // Alternatives Vosk de la derniere phrase (posees par Local.analyser), pour aider l'IA en ligne.
    @Volatile var alt: List<String> = emptyList()
    @Volatile var altT = 0L

    fun executer(ctx: Context, cle: String, texte0: String, localSeul0: Boolean = false): String {
        Entrainement.activite() // ASTRA-ENTRAINEMENT
        Entrainement.commande(ctx, texte0)?.let { return it }
        try { Corpus.noter(ctx, texte0) } catch (e: Exception) { }
        Banc.commande(ctx, texte0)?.let { return it }
        Enrichir.commande(ctx, texte0)?.let { return it }
        if (!Banc.actif) Mode.commande(ctx, texte0)?.let { return it }
        val localSeul = localSeul0 || Mode.eco(ctx)
        if (!localSeul) Interprete.traiter(cle, texte0)?.let { return it }
        // Raccourcis vocaux (« quand je dis X c'est Y ») : appris ici, appliques avant toutes les regles.
        val corr0 = Texte.corriger(texte0)
        val repAlias = if (Banc.actif) null else try { Alias.apprendre(ctx, corr0) } catch (e: Exception) { null }
        if (repAlias != null) {
            Journal.ajouter("[alias] " + repAlias)
            return repAlias
        }
        val texte = Accent.substituer(ctx, Texte.propre(ctx, corr0))
        Accent.attente(ctx, texte)?.let { Journal.ajouter("[accent] " + it); return it }
        val dmRoot = ctx.resources.displayMetrics
        val repRoot = if (Banc.actif) null else try { RootControl.traiter(ctx, texte, dmRoot.widthPixels, dmRoot.heightPixels) } catch (e: Exception) { null }
        if (repRoot != null) {
            Journal.ajouter("[root] " + repRoot)
            return repRoot
        }
        // Autonome : confirmations, stop et « debrouille-toi : ... » (l'IA pilote l'ecran etape par etape).
        val repAuto = if (Banc.actif) null else try { Autonome.reprise(ctx, texte) } catch (e: Exception) { null }
        if (repAuto != null) {
            Journal.ajouter("[autonome] " + repAuto)
            return repAuto
        }
        // Pilote : retour, defiler, cliquer, taper... sur n'importe quelle appli (accessibilite), sans IA.
        val repPilote = if (Banc.actif) null else try { Pilote.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repPilote != null) {
            Journal.ajouter("[pilote] " + repPilote)
            return repPilote
        }
        // Code d'ecran dit a voix haute : on ne l'envoie jamais a l'IA.
        if (Regex("(mot de passe|code|pin)", RegexOption.IGNORE_CASE).containsMatchIn(texte) &&
            Regex("(écran|ecran|téléphone|telephone|déverrouill|deverrouill)", RegexOption.IGNORE_CASE).containsMatchIn(texte) &&
            Regex("(c'est|c est|retiens|retenir|enregistre|mémorise|memorise|souviens|note)", RegexOption.IGNORE_CASE).containsMatchIn(texte)) {
            return "Pour ta sécurité, je ne retiens pas ton code à la voix. Tape-le dans les paramètres, au champ code PIN de l'écran."
        }
        // Reglages par root (Wi-Fi, Bluetooth, mode avion, donnees, localisation) : pas besoin de l'IA.
        val repReglages = if (Banc.actif) null else try { Reglages.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repReglages != null) {
            Journal.ajouter("[reglages] " + repReglages)
            return repReglages
        }
        // Regles hors ligne (heure, batterie, lampe, volume, minuteur...) : pas besoin de l'IA.
        val repRegle = if (Banc.actif) null else try { Regles.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repRegle != null) {
            Journal.ajouter("[regle] " + repRegle)
            return repRegle
        }
        // Appel, photo, notes, calcul : regles directes hors ligne (pas besoin de l'IA).
        val repDirect = if (Banc.actif) null else try { Direct.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repDirect != null) {
            Journal.ajouter("[direct] " + repDirect)
            return repDirect
        }
        val repLlm = if (Banc.actif) null else try { LlmLocal.commande(ctx, texte) } catch (e: Exception) { null }
        if (repLlm != null) {
            Journal.ajouter("[modèle local] " + repLlm)
            return repLlm
        }
        // Regles apprises (phrases deja comprises par l'IA une premiere fois) : execution locale.
        val repAppris = try { Appris.chercher(ctx, texte) } catch (e: Exception) { null }
        if (repAppris != null) {
            Journal.ajouter("[appris] " + repAppris)
            hist.add(Pair("user", texte))
            hist.add(Pair("assistant", repAppris))
            while (hist.size > 12) hist.removeAt(0)
            return repAppris
        }
        // Accent : mots mal prononces (comparaison mot a mot et par sons aux phrases apprises).
        val repAccent = try { Accent.chercher(ctx, texte) } catch (e: Exception) { null }
        if (repAccent != null) {
            Journal.ajouter("[accent] " + repAccent)
            hist.add(Pair("user", texte))
            hist.add(Pair("assistant", repAccent))
            while (hist.size > 12) hist.removeAt(0)
            return repAccent
        }
        // Cerveau local (Moi) : ordres simples compris sans IA, avant l'appel réseau.
        val repMoi = try { Moi.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repMoi != null) {
            Journal.ajouter("[moi] " + repMoi)
            return repMoi
        }
        // Ordres « ecris ... sur ... a ... » : pas besoin de l'IA (l'envoi est relu et confirme par « oui »).
        val repMsg = try { Messages.traiter(ctx, texte) } catch (e: Exception) { null }
        if (repMsg != null) {
            Journal.ajouter("[message] " + repMsg)
            return repMsg
        }
        // Ordre simple « ouvre <appli> » : pas besoin de l'IA (marche meme si les modeles gratuits sont a leur limite).
        val simple = OuvrirAppli.extraire(texte)
        if (simple != null) {
            val nomAppli = simple
            if (!Regex("^(message|messages|discussion|conversation|photo|photos|musique)").containsMatchIn(nomAppli.lowercase())) {
                if (Banc.actif) { Banc.noter("ouvrir_appli"); return "[banc] ouvrir_appli" }
                val rep0 = try { AppLauncher.ouvrir(ctx, nomAppli) } catch (e: Exception) { "" }
                if (rep0.startsWith("J'ouvre")) {
                    Journal.ajouter("[ouvrir_appli] " + rep0)
                    return rep0
                }
            }
        }
        val repCls = try { Neurones.essayer(ctx, texte) ?: Classifieur.essayer(ctx, texte) } catch (e: Exception) { null }
        if (repCls != null) return repCls
        if (localSeul) { if (Banc.actif) return PAS_LOCAL; val rl = Hors.repondre(ctx, texte); if (rl != null) return rl; if (Mode.eco(ctx)) { val ra = LlmLocal.agir(ctx, texte); if (ra != null) return ra }; if (Mode.eco(ctx)) PhrasesRatees.noter(ctx, texte, "eco"); return PAS_LOCAL }
        PhrasesRatees.noter(ctx, texte, "ia")
        LireMessages.lu = false
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", systeme(ctx)))
        for ((r, t) in hist) msgs.put(JSONObject().put("role", r).put("content", t))
        val altIA = if (System.currentTimeMillis() - altT < 30000L && alt.isNotEmpty())
            " (La reconnaissance vocale locale a aussi entendu : " + alt.joinToString(" / ") + ". Si la phrase ci-dessus n'a pas de sens, choisis la version la plus plausible.)" else ""
        msgs.put(JSONObject().put("role", "user").put("content", texte + altIA + (try { Classifieur.proches(ctx, texte) } catch (e: Exception) { "" }) + Accent.indice()))
        val corps = JSONObject().put("model", MODELE).put("messages", msgs)
            .put("tools", outils()).put("tool_choice", "auto").put("temperature", 0.1).put("reasoning_effort", "low")

        val res = Cerveau.appeler(ctx, corps, 4000, 8000)
        val code = res.code
        val rep = res.rep
        if (code == -1) {
            Journal.ajouter("Cerveau : aucun serveur joignable")
            return Hors.repondre(ctx, texte) ?: LlmLocal.agir(ctx, texte) ?: LlmLocal.repondre(ctx, texte) ?: Suggestions.proposer(ctx, texte)
        }
        if (code == 401 || code == 403) return "Mes clés sont refusées, vérifie-les dans les paramètres."
        if (code == 429) {
            Journal.ajouter("Cerveau : tous les modèles gratuits sont à leur limite")
            return Hors.repondre(ctx, texte) ?: LlmLocal.agir(ctx, texte) ?: LlmLocal.repondre(ctx, texte) ?: Suggestions.proposer(ctx, texte)
        }
        if (code >= 500) return Hors.repondre(ctx, texte) ?: LlmLocal.agir(ctx, texte) ?: LlmLocal.repondre(ctx, texte) ?: Suggestions.proposer(ctx, texte)
        if (code != 200) {
            Journal.ajouter("Cerveau : erreur " + code + " " + rep.take(120))
            return "Je n'ai pas compris, peux-tu répéter ?"
        }

        val resume = ArrayList<String>()
        val echecs = ArrayList<String>()
        val bons = ArrayList<String>()
        val reponse: String
        try {
            val m = JSONObject(rep).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val calls = m.optJSONArray("tool_calls")
            if (calls != null && calls.length() > 0) {
                val sorties = ArrayList<String>()
                val n = minOf(calls.length(), MAX)
                val noms = ArrayList<Pair<String, String>>()
                for (j in 0 until n) {
                    val f0 = calls.getJSONObject(j).getJSONObject("function")
                    val d0 = try {
                        val a0 = JSONObject(f0.optString("arguments", "{}").ifBlank { "{}" })
                        a0.optString("nom", a0.optString("requete", ""))
                    } catch (e: Exception) { "" }
                    noms.add(Pair(f0.optString("name"), d0))
                }
                Etat.nouvelles(noms)
                for (k in 0 until n) {
                    val f = calls.getJSONObject(k).getJSONObject("function")
                    val nom = f.optString("name")
                    val args = try { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) }
                               catch (e: Exception) { JSONObject() }
                    Etat.debut(k)
                    val s = try { faire(ctx, nom, args) } catch (e: Exception) { "Je n'ai pas pu faire " + nom + "." }
                    Journal.ajouter("[" + nom + "] " + s)
                    sorties.add(s)
                    if (nom != "demander_chatgpt" && nom != "demander_claude" && nom != "lire_messages" && s.length <= 140 && ressembleEchec(s)) echecs.add(nom + " : " + s) else bons.add(s)
                    resume.add(nom + args.toString().take(150))
                    Etat.finir(k, s)
                    if (calls.length() == 1 && !ressembleEchec(s)) Appris.apprendre(texte, nom, args, s)
                    if (calls.length() == 1 && !ressembleEchec(s)) { try { Accent.apres(ctx, texte, nom, args) } catch (e: Exception) { } }
                    if (k < n - 1) Thread.sleep(150)
                }
                if (calls.length() > MAX) sorties.add("Je n'ai fait que les " + MAX + " premières.")
                reponse = sorties.joinToString(" ")
            } else {
                reponse = if (m.isNull("content")) "" else m.getString("content").trim()
            }
        } catch (e: Exception) {
            Journal.ajouter("Groq : réponse illisible")
            return "Je n'ai pas compris, peux-tu répéter ?"
        }

        if (echecs.isNotEmpty()) PhrasesRatees.noter(ctx, texte, "echec : " + echecs.joinToString(" | ").take(120))
        val corrige = if (echecs.isNotEmpty()) (bons.joinToString(" ") + " " + suiteEchec(ctx, cle, texte, echecs.joinToString(" | "))).trim() else reponse
        val final = if (corrige.isBlank()) "Je n'ai pas compris." else corrige
        hist.add(Pair("user", texte))
        hist.add(Pair("assistant", (if (LireMessages.lu) "Messages lus à voix haute." else final) + (if (resume.isEmpty()) "" else " [actions : " + resume.joinToString(" ; ") + "]")))
        LireMessages.lu = false
        while (hist.size > 12) hist.removeAt(0)
        return final
    }
}
// patch_vitesse applique
// patch_pilote applique
// patch_autonome applique
