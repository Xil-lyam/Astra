#!/usr/bin/env python3
"""Outils du banc d'essai Astra (Termux ou PC).

  python banc.py creer phrases_ratees.txt [banc.txt]
      Construit banc.txt (« outil | phrase ») depuis phrases_ratees.txt : seules les phrases dont l'IA a
      finalement choisi un outil (raison « ia->outil ») sont gardees. Les lignes deja presentes dans banc.txt
      (etiquetees a la main) ne sont jamais ecrasees. Les phrases sans outil connu vont dans
      banc_a_etiqueter.txt (« ? | phrase ») : mets l'outil a la place du « ? » puis recopie-les dans banc.txt.

  python banc.py comparer ancien_resultats.txt nouveau_resultats.txt
      Compare deux banc_resultats.txt : regressions (OK -> autre chose), gains, et nouveaux mauvais outils.
      Code de sortie 1 s'il y a une regression.
"""
import re
import sys
import unicodedata


def cle(texte):
    s = unicodedata.normalize("NFD", texte.lower())
    s = re.sub(r"[\u0300-\u036f]", "", s)
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def lire(chemin):
    with open(chemin, encoding="utf-8") as f:
        return f.read().splitlines()


def creer(source, sortie="banc.txt"):
    outils, vues, compte = {}, {}, {}
    for l in lire(source):
        parts = l.split(" | ", 2)
        if len(parts) != 3:
            continue
        _, raison, texte = parts
        k = cle(texte)
        if not k:
            continue
        vues.setdefault(k, texte.strip())
        compte[k] = compte.get(k, 0) + (0 if raison.startswith("ia->") else 1)
        if raison.startswith("ia->"):
            outils[k] = raison[4:].strip()

    existant = {}
    try:
        for l in lire(sortie):
            if l.startswith("#") or " | " not in l:
                continue
            o, t = l.split(" | ", 1)
            existant[cle(t)] = (o.strip(), t.strip())
    except FileNotFoundError:
        pass

    banc = dict(existant)
    nouveaux = 0
    for k, o in outils.items():
        if k not in banc:
            banc[k] = (o, vues[k])
            nouveaux += 1
    a_etiqueter = sorted(((compte[k], vues[k]) for k in vues if k not in outils and k not in banc), reverse=True)

    with open(sortie, "w", encoding="utf-8") as f:
        f.write("# outil_attendu | phrase\n")
        for o, t in sorted(banc.values()):
            f.write(o + " | " + t + "\n")
    with open("banc_a_etiqueter.txt", "w", encoding="utf-8") as f:
        for n, t in a_etiqueter:
            f.write("? | " + t + "\n")
    print("%s : %d phrases (%d nouvelles). banc_a_etiqueter.txt : %d phrases sans outil connu."
          % (sortie, len(banc), nouveaux, len(a_etiqueter)))


def resultats(chemin):
    r = {}
    for l in lire(chemin):
        if l.startswith("#"):
            continue
        parts = l.split(" | ", 3)
        if len(parts) == 4:
            r[cle(parts[3])] = (parts[0], parts[1], parts[2], parts[3])
    return r


def comparer(ancien, nouveau):
    a, n = resultats(ancien), resultats(nouveau)
    regress, gains, mauvais = [], [], []
    for k, (st, att, obt, ph) in n.items():
        avant = a.get(k, (None,))[0]
        if avant == "OK" and st != "OK":
            regress.append((ph, att, obt))
        elif avant not in (None, "OK") and st == "OK":
            gains.append((ph, att, obt))
        if st == "AUTRE" and avant != "AUTRE":
            mauvais.append((ph, att, obt))
    def total(d):
        return sum(1 for v in d.values() if v[0] == "OK"), len(d)
    print("Avant : %d/%d OK   Apres : %d/%d OK" % (total(a) + total(n)))
    for titre, liste in (("REGRESSIONS", regress), ("GAINS", gains), ("NOUVEAUX MAUVAIS OUTILS", mauvais)):
        print("\n%s (%d)" % (titre, len(liste)))
        for ph, att, obt in liste:
            print("  %s  [attendu %s, obtenu %s]" % (ph, att, obt))
    return 1 if regress else 0


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) >= 2 and args[0] == "creer":
        creer(args[1], args[2] if len(args) > 2 else "banc.txt")
    elif len(args) == 3 and args[0] == "comparer":
        sys.exit(comparer(args[1], args[2]))
    else:
        print(__doc__)
        sys.exit(2)
