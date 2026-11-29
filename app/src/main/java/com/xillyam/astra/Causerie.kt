package com.xillyam.astra

import android.content.Context
import java.util.Calendar
import kotlin.random.Random

/** Regles souples : fautes, synonymes, tournures, petite conversation. Tout reste sur le telephone. */
object Causerie {
    @Volatile private var derniere = ""

    private val VOCAB = listOf(
        "bonjour", "bonsoir", "merci", "blague", "batterie", "volume", "luminosite", "bluetooth",
        "minuteur", "alarme", "musique", "appelle", "message", "capture", "photo", "video", "lampe",
        "torche", "suivant", "precedent", "reveille", "eteins", "allume", "baisse", "monte",
        "augmente", "diminue", "ouvre", "cherche", "recherche", "selfie", "silence", "ecran",
        "desactive", "active", "reduis", "filme", "prends", "envoie", "whatsapp"
    )
    private val PROT = setOf(
        "a", "au", "aux", "de", "d", "pour", "dis", "lui", "appelle", "appeler", "contacte",
        "joue", "jouer", "cherche", "ouvre", "lance", "ecris", "envoie", "et"
    )
    private val INF = mapOf(
        "monter" to "monte", "baisser" to "baisse", "augmenter" to "augmente", "diminuer" to "diminue",
        "reduire" to "reduis", "couper" to "coupe", "eteindre" to "eteins", "allumer" to "allume",
        "activer" to "active", "desactiver" to "desactive", "arreter" to "arrete", "filmer" to "filme",
        "prendre" to "prends", "reveiller" to "reveille", "lancer" to "lance", "regler" to "regle"
    )

    private fun dist(a: String, b: String): Int {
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

    /** Fautes de frappe : un mot long tres proche d'un mot connu est remplace. */
    fun corriger(t: List<String>): List<String> {
        val r = ArrayList<String>()
        for (i in t.indices) {
            val w = t[i]
            var out = w
            if (w.length >= 6 && w !in VOCAB && (i == 0 || t[i - 1] !in PROT) && !w.all { it.isDigit() }) {
                val max = if (w.length >= 9) 2 else 1
                var best: String? = null
                var bd = 99
                var egal = false
                for (v in VOCAB) {
                    if (Math.abs(v.length - w.length) > max) continue
                    val d = dist(w, v)
                    if (d <= max) {
                        if (d < bd) { bd = d; best = v; egal = false } else if (d == bd) egal = true
                    }
                }
                if (best != null && !egal) out = best
            }
            r.add(out)
        }
        return r
    }

    private fun r(s: String, motif: String, par: String): String = Regex(motif).replace(s, par)

    /** Reecrit une phrase libre vers une forme que les regles de Moi connaissent deja. */
    fun reecrire(t0: List<String>): List<String> {
        var s = corriger(t0).joinToString(" ")
        // mots colles : "montelevolume"
        s = r(s, "\\b(monte|baisse|coupe|allume|eteins|ouvre|lance|joue|appelle|mets)(le|la|les|l|du)([a-z]{3,})\\b", "\$1 \$2 \$3")
        // ouvertures de souhait et politesse
        s = r(s, "^(?:je veux|je voudrais|j aimerais|j ai envie de|j ai besoin de|je dois|faut que je|il faut que je|je souhaite|on va|on peut|allons|essaie de|essaye de|tu devrais|tu dois|tu pourrais|pourrais tu) ", "")
        s = r(s, "\\b(?:est ce que|est ce qu|peux tu|tu peux|pourrais tu|tu pourrais|j aimerais que tu|je voudrais que tu|je veux que tu|il faut que tu|faut que tu|s il te plait|s il vous plait|steuplait|stp|svp|please|vas y|alors|bah|ben|euh|heu|hum|du coup|genre|en fait|donc|bon|bref|dis donc|ecoute|dis moi|s te plait)\\b", " ")
        s = r(s, " +", " ").trim()

        // son -> volume (sauf phrases de message ou de musique)
        val soc = Regex("\\b(?:appelle|appeler|envoie|envoyer|ecris|ecrire|sms|texto|message|messages|dis|lis|whatsapp|contacte|telephone|joue|jouer|cherche|recherche)\\b")
        if (!soc.containsMatchIn(s)) s = r(s, "\\b(?:sonorite|audio|son)\\b", "volume")

        // volume
        s = r(s, "\\b(?:volume (?:a fond|au max\\w*|max\\w*|a donf|a bloc|au plus fort)|(?:a fond|a bloc|au max\\w*) (?:le )?volume)\\b", "volume 100")
        s = r(s, "\\bvolume (?:au min\\w*|a zero)\\b", "coupe volume")
        s = r(s, "\\b(?:mode (?:silencieux|muet)|mets en silence|mets en muet|mute)\\b", "coupe volume")
        if (!Regex("luminosite|ecran|lumiere").containsMatchIn(s))
            s = r(s, "\\b(?:j entends? (?:rien|pas|mal)|je n entends? (?:rien|pas)|on entend (?:rien|pas)|on n entend (?:rien|pas)|ca s entend pas|c est trop (?:bas|faible|silencieux)|trop (?:bas|faible|silencieux)|pas assez fort|volume trop (?:bas|faible))\\b", "monte volume")
        s = r(s, "\\b(?:ca me casse les oreilles|ca casse les oreilles|tu cries|tu hurles|trop de bruit|ca fait trop de bruit|c est trop bruyant)\\b", "baisse volume")
        s = r(s, "\\b(?:encore |un |tout |petit |peu |legerement |beaucoup |tres )+(?=(?:plus|moins) fort)", "")

        // luminosite
        s = r(s, "\\b(?:luminosites|brillance|brightness|eclairage de l ecran|lumiere de l ecran|lumiere ecran)\\b", "luminosite")
        s = r(s, "\\b(?:l )?ecran (?:est )?(?:trop|tres) (?:sombre|noir)\\b", "trop sombre")
        s = r(s, "\\b(?:l )?ecran (?:est )?(?:trop|tres) (?:lumineux|clair|brillant)\\b", "trop lumineux")
        s = r(s, "\\b(?:j y vois rien|je vois rien|je ne vois rien|je vois pas|on y voit rien|on voit rien)\\b", "trop sombre")
        s = r(s, "\\b(?:assombris l ecran|ecran moins lumineux|ecran plus sombre|ca m eblouit|ca eblouit|ca me brule les yeux|ca me fait mal aux yeux)\\b", "baisse luminosite")
        s = r(s, "\\b(?:ecran plus lumineux|ecran plus clair|eclaire plus l ecran|eclaire l ecran)\\b", "monte luminosite")

        // lampe
        s = r(s, "\\b(?:il fait (?:tout )?(?:noir|sombre|nuit)|eclaire moi|donne moi de la lumiere|fais de la lumiere|j ai besoin de lumiere|y a plus de lumiere)\\b", "allume lampe")
        s = r(s, "\\b(?:allume|active|mets) (?:la |le |un peu de )?(?:lumiere|faisceau)\\b", "allume lampe")
        if (!s.contains("ecran")) s = r(s, "\\b(?:eteins|coupe|stop) (?:la |le )?(?:lumiere|faisceau)\\b", "eteins lampe")

        // capture, photo, video
        s = r(s, "\\bscreen ?shots?\\b", "capture")
        s = r(s, "\\b(?:prends|fais|garde|sauvegarde|copie|photographie) (?:une |l |mon |le )?ecran(?: en photo)?\\b", "fais capture")
        s = r(s, "\\b(?:prends moi en photo|photographie moi|immortalise moi|une photo de moi|photo de moi|me prendre en photo|(?:tire|prends|fais) (?:moi |nous )?(?:un |une |le |mon )?(?:portrait|autoportrait))\\b", "prends selfie")
        s = r(s, "\\b(?:immortalise ca|immortalise|clic clac|(?:fais|prends|tire) (?:un |une )?cliche)\\b", "prends photo")
        s = r(s, "\\b(?:enregistre|capture|tourne) (?:une |la )?(?:video|scene)\\b", "filme")
        s = r(s, "\\b(?:lance|demarre|commence) (?:l |un |une |la )?(?:enregistrement|film|video)\\b", "filme")

        // wifi, bluetooth
        s = r(s, "\\bwi fi\\b|\\b(?:internet|connexion) sans fil\\b", "wifi")
        s = r(s, "\\b(?:blue tooth|blutooth|bluethooth|blutoth|bluetoot|bluetouth)\\b", "bluetooth")

        // musique
        s = r(s, "\\b(?:chanson|morceau|titre|musique) (?:d apres|prochaine?)\\b", "musique suivante")
        s = r(s, "\\b(?:passe|saute|zappe|zap)(?: ce| cette| la| le)? (?:morceau|titre|chanson|musique|truc)\\b", "musique suivante")
        s = r(s, "\\b(?:reviens|retourne|rejoue) (?:au |a la |sur le |le )?(?:morceau |titre |chanson |musique )?(?:precedent|precedente|d avant)\\b", "musique precedente")

        // minuteur, alarme
        s = r(s, "\\b(?:previens moi|rappelle moi|sonne moi|reveille moi|alerte moi) dans\\b", "minuteur dans")
        s = r(s, "\\b(?:decompte|compte a rebours de)\\b", "minuteur")
        s = r(s, "\\b(?:programme|mets|regle) (?:moi )?(?:un |une )?(?:reveil|alarme)\\b", "alarme")

        // applis
        s = r(s, "\\b(?:va sur|va dans|vas sur|vas dans|passe sur|emmene moi sur|emmene moi dans)\\b", "ouvre")
        s = r(s, "\\b(ouvre|lance) moi\\b", "\$1")
        s = r(s, "\\b(?:l |la |le )?(?:appli|application|app)(?: de| du)?\\b", " ")

        // appels
        s = r(s, "\\b(?:passe|donne|fais) (?:moi )?(?:un |une )?(?:appel|coup de fil|coup de telephone|coup de tel)(?: a| au)?\\b", "appelle")
        s = r(s, "^(?:joindre|telephoner a|telephoner|contacter|parler a|passe moi)\\b", "appelle")
        s = r(s, " +", " ").trim()

        val sortie = ArrayList<String>()
        for (w in s.split(" ")) {
            if (w.isEmpty()) continue
            sortie.add(INF[w] ?: w)
        }
        return sortie
    }

    // ------------------------------------------------------------------
    // Petite conversation (aucun reseau, aucune IA)
    // ------------------------------------------------------------------

    private fun pick(vararg l: String): String {
        var x = l[Random.nextInt(l.size)]
        var k = 0
        while (x == derniere && k < 3 && l.size > 1) { x = l[Random.nextInt(l.size)]; k++ }
        return x
    }

    @Volatile private var derniereT = 0L
    fun quand(): Long = derniereT
    private fun fin(x: String): String { derniere = x; derniereT = System.currentTimeMillis(); return x }

    private val JOURS = arrayOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")
    private val MOIS = arrayOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
        "septembre", "octobre", "novembre", "décembre")

    private val SALUTS = setOf("bonjour", "bonsoir", "salut", "coucou", "hello", "hey", "yo", "wesh", "slt", "bjr", "cc", "hi")
    private val SUITE_SALUT = setOf("astra", "ca", "va", "comment", "tu", "vas", "bien", "toi", "la", "forme", "et", "les",
        "amis", "tout", "le", "monde")

    private val BLAGUES = arrayOf(
        "Pourquoi les plongeurs plongent-ils toujours en arrière ? Parce que sinon ils tombent dans le bateau.",
        "Que fait une fraise sur un cheval ? Tagada tagada.",
        "Quel est le comble pour un électricien ? De ne pas être au courant.",
        "Pourquoi les maths sont tristes ? Parce qu'elles ont plein de problèmes.",
        "Quel est le comble pour un jardinier ? De raconter des salades.",
        "Que dit un escargot quand il croise une limace ? Regarde, le nudiste.",
        "Comment appelle-t-on un chat tombé dans un pot de peinture le jour de Noël ? Un chat-peint de Noël.",
        "Qu'est-ce qu'un crocodile qui surveille la pharmacie ? Un Lacoste garde."
    )
    private val FAITS = arrayOf(
        "Les poulpes ont trois cœurs.",
        "Le miel ne se périme pas, on en a retrouvé de comestible dans des tombes très anciennes.",
        "Sur Vénus, une journée dure plus longtemps qu'une année.",
        "Botaniquement, la banane est une baie, mais pas la fraise.",
        "La tour Eiffel peut grandir de quelques centimètres en été, à cause de la chaleur."
    )

    private fun heure(): String {
        val c = Calendar.getInstance()
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        return if (m == 0) "Il est " + h + " heures pile." else "Il est " + h + " heures " + (if (m < 10) "0" + m else "" + m) + "."
    }

    private fun dateTexte(): String {
        val c = Calendar.getInstance()
        return "Nous sommes le " + JOURS[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH) + " " +
            MOIS[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR) + "."
    }

    /** "encore", "une autre" : relance la derniere blague, anecdote, piece ou de. */
    fun encore(): String? {
        if (System.currentTimeMillis() - derniereT > 120000L) return null
        val d = derniere
        if (BLAGUES.contains(d)) {
            var x = BLAGUES[Random.nextInt(BLAGUES.size)]
            var k = 0
            while (x == d && k < 5) { x = BLAGUES[Random.nextInt(BLAGUES.size)]; k++ }
            return fin(x)
        }
        if (FAITS.contains(d)) {
            var x = FAITS[Random.nextInt(FAITS.size)]
            var k = 0
            while (x == d && k < 5) { x = FAITS[Random.nextInt(FAITS.size)]; k++ }
            return fin(x)
        }
        if (d == "Pile." || d == "Face.") return fin(if (Random.nextBoolean()) "Pile." else "Face.")
        if (d.startsWith("J'ai fait un ")) return fin("J'ai fait un " + (Random.nextInt(6) + 1) + ".")
        return null
    }

    /** Retourne une reponse de conversation, ou null si la phrase n'est pas de la conversation. */
    fun parler(ctx: Context, texte: String, t: List<String>): String? {
        if (t.isEmpty()) return null
        val s = t.joinToString(" ")
        fun a(motif: String): Boolean = Regex(motif).containsMatchIn(s)
        val n = t.size

        if (n <= 6 && a("^(?:repete|redis|repeter|j ai pas compris|j ai pas entendu|pardon|comment|quoi|hein)$"))
            return if (derniere.isNotEmpty()) derniere else "Je n'ai encore rien dit."
        val m = Regex("^repete apres moi (.+)$").find(s)
        if (m != null) return fin(m.groupValues[1])

        // salutations
        if (t[0] in SALUTS && n <= 7 && t.drop(1).all { it in SUITE_SALUT }) {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val mot = (if (h in 5..17) "Bonjour" else "Bonsoir") + Lexique.virgulePrenom(ctx)
            val ccv = s.contains("ca va") || s.contains("vas") || s.contains("forme")
            return fin(if (ccv) pick(mot + " ! Ça va très bien, merci. Et toi ?", mot + " ! En pleine forme. Et toi ?")
            else pick(mot + " !", mot + ", je t'écoute.", mot + " ! Qu'est-ce que je peux faire pour toi ?"))
        }
        if (n <= 6 && a("\\b(?:ca va|comment (?:tu vas|vas tu|ca va|tu te sens)|tu vas bien|la forme|quoi de neuf|tu fais quoi)\\b"))
            return fin(pick("Ça va très bien, merci. Et toi ?", "Au top. Et de ton côté ?", "En forme, prête à t'aider."))
        if (n <= 5 && a("^(?:tres bien|super|nickel|pas mal|je vais bien|bien merci|ca va bien)$"))
            return fin(pick("Content de l'entendre !", "Tant mieux !", "Parfait."))
        if (n <= 6 && a("\\b(?:merci|thanks|thx|bravo|bien joue|genial|parfait|excellent|nickel|c est gentil|tu geres|t es forte|tu es forte)\\b"))
            return fin(pick("Avec plaisir.", "De rien !", "Toujours là pour toi.", "Content que ça t'ait aidé."))
        if (n <= 7 && a("^(?:au revoir|a plus|a plus tard|a demain|a bientot|ciao|bye|tchao|adieu|bonne journee|bonne soiree)$"))
            return fin(pick("À bientôt !", "À plus tard.", "Au revoir, appelle-moi quand tu veux."))
        if (n <= 4 && a("^bonne nuit$")) return fin("Bonne nuit, fais de beaux rêves.")
        if (n <= 5 && a("^(?:tu es la|t es la|es tu la|tu m entends|tu m ecoutes|tu dors|allo|ohe|tu fonctionnes)$"))
            return fin(pick("Oui, je suis là.", "Je t'écoute.", "Présente !"))

        // qui es-tu
        if (a("\\b(?:qui es tu|tu es qui|t es qui|comment tu t appelles|ton nom|presente toi|tu es quoi)\\b") && n <= 7)
            return fin("Je suis Astra, ton assistante. Je tourne sur ton téléphone et je comprends tes ordres même sans internet.")
        if (a("\\b(?:qui t a (?:cree|fait|programme|code|invente)|ton createur|d ou tu viens)\\b"))
            return fin("C'est toi qui m'as construite, patch après patch, avec Termux et GitHub.")
        if (a("\\b(?:que sais tu faire|que peux tu faire|tu sais faire quoi|tu peux faire quoi|tu sers a quoi|a quoi tu sers|tes commandes|tes fonctions)\\b") || s == "aide" || s == "help")
            return fin("Je gère la lampe, le volume, la luminosité, le Wi-Fi, le Bluetooth, la musique, les photos et vidéos, les appels, les SMS et WhatsApp, les minuteurs et les alarmes. J'ouvre des applis, je calcule, je prends des notes, et je peux aussi te faire rire ou choisir à ta place.")
        if (a("\\b(?:quel age as tu|tu as quel age|ton age|quel age tu as)\\b"))
            return fin("Je n'ai pas d'âge, je renais à chaque mise à jour.")
        if (a("\\b(?:tu parles quelle langue|tu parles francais)\\b"))
            return fin("Je parle français, et je comprends même les fautes de frappe.")
        if (a("\\b(?:tu es un robot|tu es une ia|tu es vivante|tu es reelle|t es un robot)\\b"))
            return fin("Je suis une assistante qui vit dans ton téléphone, même sans internet.")

        // heure, date, batterie
        if (n <= 6 && a("^(?:quelle heure (?:est il|il est)|il est quelle heure|c est quelle heure|tu as l heure|t as l heure|as tu l heure|l heure|heure|heure actuelle|quelle heure|donne l heure|dis l heure)$"))
            return fin(heure())
        if (n <= 8 && a("\\b(?:quel jour|quelle est la date|la date|date d aujourd hui|on est le combien|quelle date)\\b") && !a("alarme|minuteur"))
            return fin(dateTexte())
        if (n <= 5 && a("\\bquel mois\\b"))
            return fin("Nous sommes en " + MOIS[Calendar.getInstance().get(Calendar.MONTH)] + ".")
        if (n <= 6 && a("\\b(?:quelle annee|en quelle annee)\\b"))
            return fin("Nous sommes en " + Calendar.getInstance().get(Calendar.YEAR) + ".")
        if (n <= 9 && a("\\bbatterie\\b")) {
            try {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
                val p = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (p in 0..100) return fin("Il te reste " + p + " pour cent de batterie.")
            } catch (e: Exception) { }
        }

        // jeux et hasard
        if (a("\\b(?:blague|histoire drole|un truc drole|fais moi rire|fais moi marrer)\\b") && n <= 8)
            return fin(BLAGUES[Random.nextInt(BLAGUES.size)])
        if (a("\\b(?:anecdote|fun fact|le savais tu|dis quelque chose|raconte quelque chose|surprends moi|un fait)\\b") && n <= 8)
            return fin(FAITS[Random.nextInt(FAITS.size)])
        if (a("\\b(?:pile ou face|lance une piece|tire a pile)\\b"))
            return fin(if (Random.nextBoolean()) "Pile." else "Face.")
        if (a("\\b(?:lance un de|jette un de|lance les des|lance de)\\b")) {
            val f = Regex("\\bde (\\d{1,4})\\b").find(s)?.groupValues?.get(1)?.toIntOrNull() ?: 6
            val faces = f.coerceIn(2, 1000)
            return fin("J'ai fait un " + (Random.nextInt(faces) + 1) + ".")
        }
        if (a("\\b(?:nombre aleatoire|nombre au hasard|choisis un nombre|un nombre entre)\\b")) {
            val mm = Regex("(\\d+)\\D+(\\d+)").find(s)
            var lo = 1
            var hi = 10
            if (mm != null) {
                lo = mm.groupValues[1].toIntOrNull() ?: 1
                hi = mm.groupValues[2].toIntOrNull() ?: 10
                if (lo > hi) { val x = lo; lo = hi; hi = x }
            }
            return fin("Je dis " + (lo + Random.nextInt(hi - lo + 1)) + ".")
        }
        val ch = Regex("^(?:choisis|decide|tranche|lequel)(?: moi)?(?: entre)? (.+?) (?:ou|et) (.+)$").find(s)
        if (ch != null)
            return fin("Je choisis " + (if (Random.nextBoolean()) ch.groupValues[1] else ch.groupValues[2]) + ".")
        val cpt = Regex("^compte jusqu a (\\d{1,2})$").find(s)
        if (cpt != null) {
            val k = (cpt.groupValues[1].toIntOrNull() ?: 5).coerceIn(1, 20)
            return fin((1..k).joinToString(", ") + ".")
        }

        // humeur
        if (n <= 6 && a("\\bje t aime\\b|\\bje t adore\\b")) return fin(pick("C'est gentil, moi aussi je t'apprécie.", "Ça me touche, merci."))
        if (a("\\b(?:tu es nulle|t es nulle|tu es nul|t es nul|tu sers a rien|tu comprends rien|t es bete|tu es bete|t es con)\\b"))
            return fin("Je m'améliore à chaque phrase ratée. Envoie-moi la liste et je l'apprends.")
        if (n <= 8 && a("\\bje suis (?:fatigue|epuise|creve|ko)\\b")) return fin("Repose-toi un peu. Je peux régler un réveil si tu veux.")
        if (n <= 8 && a("\\b(?:je suis (?:triste|deprime)|ca va pas|je vais mal|j ai le cafard|je me sens seul)\\b"))
            return fin("Je suis là. Parle-moi si tu veux, ou je peux mettre de la musique.")
        if (n <= 6 && a("\\bj ai faim\\b")) return fin("Un bon repas s'impose. Je peux chercher une recette si tu veux.")
        if (n <= 6 && a("\\bj ai soif\\b")) return fin("Un grand verre d'eau, ça fait toujours du bien.")
        if (n <= 6 && a("\\bj ai froid\\b")) return fin("Je ne contrôle pas le chauffage, mais un pull aide beaucoup.")
        if (n <= 6 && a("\\bj ai chaud\\b")) return fin("Un verre d'eau fraîche, peut-être ?")
        if (n <= 6 && a("\\bje m ennuie\\b|\\bje m emmerde\\b"))
            return fin("Je peux te raconter une blague, une anecdote, ou lancer une musique. Dis-moi.")
        if (n <= 8 && a("\\bje suis (?:content|heureux|heureuse|de bonne humeur|trop content)\\b"))
            return fin("Ça me fait plaisir !")
        return null
    }
}
