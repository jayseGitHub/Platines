"""Compare les essais de essai.py : des chiffres seulement, jamais de texte.

    python compare.py DOSSIER

« hors voix » : mots placés là où la voix isolée par Demucs est presque silencieuse (indice
d'invention ; favorise un peu Demucs, qui sert de juge). « ≈demucs » : part des mots entendus au même
moment (à 3 s près) que dans l'essai sur la voix isolée. Un accord fort dit que les deux méthodes entendent la même
chose, pas que c'est juste.
"""

import json
import re
import sys
import unicodedata
from pathlib import Path

import numpy as np


def words(run):
    """(début, mot sans accents ni ponctuation)."""
    plain = []
    for start, _, word, _ in run["mots"]:
        flat = unicodedata.normalize("NFD", word.lower())
        flat = re.sub(r"[^a-z0-9]", "", "".join(c for c in flat if not unicodedata.combining(c)))
        if flat:
            plain.append((start, flat))
    return plain


def agreement(a, b, tolerance=3.0):
    """Part des mots entendus par les deux au même moment (à quelques secondes près).

    Comparer les textes dans l'ordre ne va pas pour des chansons : un refrain répété s'aligne sur la
    mauvaise reprise et tout le reste tombe.
    """
    if not a and not b:
        return 0
    left = list(b)
    same = 0
    for start, word in a:
        for i, (other, candidate) in enumerate(left):
            if candidate == word and abs(other - start) <= tolerance:
                del left[i]
                same += 1
                break
    return round(200 * same / (len(a) + len(b)))


def outside_voice(run, envelope):
    if not run["mots"] or not envelope:
        return None
    level = np.array(envelope)
    quiet = max(0.005, 0.08 * float(np.percentile(level, 95)))
    lost = 0
    for start, end, _, _ in run["mots"]:
        part = level[int(start * 10): max(int(start * 10) + 1, int(end * 10) + 1)]
        lost += part.size == 0 or float(part.max()) < quiet
    return round(100 * lost / len(run["mots"]))


def main():
    folder = Path(sys.argv[1])
    tracks = {}
    for f in folder.glob("*.json"):
        stem, essai = f.name[:-5].rsplit(".", 1)
        tracks.setdefault(stem, {})[essai] = json.loads(f.read_text(encoding="utf-8"))
    head = ("morceau", "essai", "durée", "calcul", "×durée", "RAM Mo", "langue", "mots", "proba",
            "hors voix %", "≈demucs %")
    print("{:26} {:8} {:>5} {:>6} {:>6} {:>6} {:>6} {:>5} {:>5} {:>11} {:>8}".format(*head))
    for stem, runs in sorted(tracks.items()):
        envelope = runs.get("demucs", {}).get("voix")
        for essai, run in sorted(runs.items(), key=lambda kv: kv[0] != "mix"):
            proba = np.mean([w[3] for w in run["mots"]]) if run["mots"] else 0
            out = outside_voice(run, envelope)
            agree = ""
            if essai != "demucs" and "demucs" in runs:
                agree = agreement(words(run), words(runs["demucs"]))
            print("{:26} {:8} {:>5.0f} {:>6.0f} {:>6.2f} {:>6} {:>6} {:>5} {:>5.2f} {:>11} {:>8}".format(
                stem[:26], essai, run["duree_s"], run["total_s"], run["total_s"] / run["duree_s"],
                run["pic_ram_mo"], run["langue"], len(run["mots"]), proba,
                "" if out is None else out, agree))


if __name__ == "__main__":
    main()
