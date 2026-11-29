#!/usr/bin/env python3
# patch_traduction.py - Astra : traduction en direct vraiment utilisable
#  - Whisper en detection automatique de langue pendant la traduction
#  - la voix parle dans la langue de la traduction
# A lancer APRES patch_systeme.py
# Usage (depuis la racine du projet) : python patch_traduction.py
import os, re, sys, shutil

RACINE = sys.argv[1] if len(sys.argv) > 1 else "."

INTERPRETE = '''object Interprete {
    @Volatile var langue: String? = null
    @Volatile var parleCible = false

    fun locale(): Locale {
        val l = (langue ?: "").lowercase(Locale.FRENCH)
        return when {
            l.startsWith("angl") -> Locale.ENGLISH
            l.startsWith("espag") -> Locale("es")
            l.startsWith("arabe") -> Locale("ar")
            l.startsWith("allem") -> Locale.GERMAN
            l.startsWith("ital") -> Locale.ITALIAN
            l.startsWith("portu") -> Locale("pt")
            l.startsWith("chin") -> Locale.CHINESE
            l.startsWith("japon") -> Locale.JAPANESE
            l.startsWith("cor") -> Locale.KOREAN
            l.startsWith("russe") -> Locale("ru")
            l.startsWith("turc") -> Locale("tr")
            l.startsWith("néerl") || l.startsWith("neerl") -> Locale("nl")
            else -> Locale.ENGLISH
        }
    }

    fun regler(l: String, arreter: Boolean): String {
        parleCible = false
        if (arreter) {
            langue = null
            return "Traduction arrêtée."
        }
        langue = if (l.isBlank()) "anglais" else l
        return "Mode traduction en " + langue + " activé. Dis arrête la traduction pour finir."
    }

    // Appelé au début de Agent.executer : renvoie la traduction, ou null si le mode est inactif.
    fun traiter(cle: String, texte: String): String? {
        val l = langue ?: return null
        val t = texte.trim().replace(Regex("^(astra|astre)[ ,.!]*", RegexOption.IGNORE_CASE), "")
        if (t.isBlank()) return null
        val bas = t.lowercase(Locale.FRENCH)
        if (bas.contains("arrête la traduction") || bas.contains("arrete la traduction") ||
            bas.contains("fin de la traduction") || bas.contains("arrête l'interprète")) {
            langue = null
            parleCible = false
            return "Traduction arrêtée."
        }
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "Tu es un interprète entre le français et " + l + ". " +
                "Si le texte est en français, traduis-le en " + l + " et commence ta réponse par CIBLE: . " +
                "Sinon, traduis-le en français et commence ta réponse par FR: . " +
                "Après ce préfixe, écris uniquement la traduction, sans commentaire, sans markdown ni emoji."))
            .put(JSONObject().put("role", "user").put("content", t))
        val corps = JSONObject().put("model", "openai/gpt-oss-20b").put("messages", msgs)
            .put("temperature", 0.2).put("reasoning_effort", "low")
        val (code, rep) = VisionHttp.post(cle, corps)
        parleCible = false
        if (code != 200) return "Je n'ai pas pu traduire."
        var r = VisionHttp.texte(rep)
        if (r.isBlank()) return "Je n'ai pas pu traduire."
        if (r.startsWith("CIBLE:", ignoreCase = true)) {
            parleCible = true
            r = r.substring(6).trim()
        } else if (r.startsWith("FR:", ignoreCase = true)) {
            r = r.substring(3).trim()
        }
        return if (r.isBlank()) "Je n'ai pas pu traduire." else r
    }
}
'''


def lire(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def ecrire(p, t):
    with open(p, "w", encoding="utf-8") as f:
        f.write(t)


def trouver(nom):
    for d, dirs, files in os.walk(RACINE):
        dirs[:] = [x for x in dirs if x not in (".git", "build", ".gradle")]
        if nom in files:
            return os.path.join(d, nom)
    return None


vis = trouver("VisionAstra.kt")
svc = trouver("AstraService.kt")
if not vis:
    sys.exit("ERREUR : VisionAstra.kt introuvable. Lance d'abord patch_systeme.py.")
if not svc:
    sys.exit("ERREUR : AstraService.kt introuvable.")

# 1. Interprete (remplace la version de patch_systeme.py)
v = lire(vis)
i = v.find("object Interprete {")
if i < 0:
    sys.exit("ERREUR : 'object Interprete' absent de VisionAstra.kt.")
shutil.copy(vis, vis + ".bak_trad")
ecrire(vis, v[:i] + INTERPRETE)
print("VisionAstra.kt : mode interprete mis a jour.")

# 2. AstraService.kt
s = lire(svc)
if "Interprete.parleCible" in s:
    print("AstraService.kt : deja patche.")
    sys.exit(0)
shutil.copy(svc, svc + ".bak_trad")
liste = [
    ('        champ("language", "fr")\n',
     '        if (Interprete.langue == null) champ("language", "fr")\n', "whisper langue"),
    ('        champ("prompt", Vocab.prompt(this))\n',
     '        if (Interprete.langue == null) champ("prompt", Vocab.prompt(this))\n', "whisper prompt"),
    ('        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "astra")',
     '        tts?.setLanguage(if (Interprete.parleCible) Interprete.locale() else Locale.FRENCH)\n'
     '        Interprete.parleCible = false\n'
     '        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "astra")', "voix"),
]
manque = []
for ancre, nouveau, nom in liste:
    if s.count(ancre) != 1:
        manque.append(nom)
    else:
        s = s.replace(ancre, nouveau, 1)
if manque:
    sys.exit("ATTENTION : ancres introuvables (%s). AstraService.kt non modifie." % ", ".join(manque))
ecrire(svc, s)
print("AstraService.kt : detection de langue + voix dans la langue cible.")
print("\nTermine. Pousse sur GitHub pour compiler.")
print("Pour finir la traduction, dis : « arrête la traduction » (pas juste « stop » : ca eteint Astra).")
