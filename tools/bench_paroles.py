r"""Compare des réglages de la transcription (vitesse et texte obtenu) sur de vrais morceaux.

À lancer quand Platines ne transcrit plus : le script refuse sinon, les mesures seraient
fausses et la transcription en cours ralentie. Ne modifie ni la base ni les morceaux.

    $py = "$env:LOCALAPPDATA\Platines\paroles\venv\Scripts\python.exe"
    & $py tools\bench_paroles.py "morceau 1.mp3" "morceau 2.mp3"      # 30 s de chaque morceau
    & $py tools\bench_paroles.py --secondes 90 "morceau.mp3"

Pour chaque réglage : secondes de calcul par minute de musique, et ressemblance du texte avec
celui du réglage actuel (100 % = mots identiques). Un réglage plus rapide ne vaut que si la
ressemblance reste haute ; relire les écarts affichés avant de changer worker.py.
"""

import argparse
import difflib
import os
import subprocess
import sys
import time
from pathlib import Path

BASE = Path(os.environ.get("LOCALAPPDATA", "")) / "Platines" / "paroles"
WORKER_DIR = Path(__file__).resolve().parents[1] / "desktop/src/main/resources/paroles"

# (nom, fils de calcul, options de transcribe) ; le premier est le réglage actuel de worker.py.
# Rangés par nombre de fils : le modèle n'est rechargé que quand il change.
SETTINGS = [
    ("actuel : 3 fils, beam 5", 3, dict(beam_size=5)),
    ("3 fils, beam 2", 3, dict(beam_size=2)),
    ("3 fils, beam 1", 3, dict(beam_size=1)),
    ("3 fils, beam 5, sans nouvel essai", 3, dict(beam_size=5, temperature=0.0)),
    ("2 fils, beam 5", 2, dict(beam_size=5)),
    ("4 fils, beam 5", 4, dict(beam_size=5)),
]


def transcribing():
    """Une transcription de Platines tourne-t-elle ?"""
    query = (
        "@(Get-CimInstance Win32_Process -Filter \"Name like 'python%'\" | "
        "Where-Object { $_.CommandLine -match 'paroles.+worker\\.py' }).Count"
    )
    r = subprocess.run(["powershell", "-NoProfile", "-Command", query], capture_output=True, text=True)
    if r.returncode != 0 or not r.stdout.strip().isdigit():
        raise SystemExit(f"Impossible de savoir si une transcription tourne : {r.stderr.strip()}")
    return int(r.stdout) > 0


def similarity(a, b):
    return difflib.SequenceMatcher(None, a.lower().split(), b.lower().split(), autojunk=False).ratio()


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="+", type=Path)
    ap.add_argument("--secondes", type=int, default=30, help="durée prise au milieu de chaque morceau")
    a = ap.parse_args()
    if os.name == "nt" and transcribing():
        raise SystemExit("Platines transcrit en ce moment : relancer quand ce sera fini.")

    os.environ.setdefault("HF_HOME", str(BASE / "hf"))  # avant l'import : le modèle est déjà là
    sys.path.insert(0, str(WORKER_DIR))
    sys.dont_write_bytecode = True
    import worker

    worker.lower_priority()
    clips = []
    for path in a.files:
        audio = worker.decode(str(path))
        size = a.secondes * worker.RATE
        start = max(0, (len(audio) - size) // 2)
        clips.append(audio[start : start + size].copy())
    minutes = sum(len(c) for c in clips) / worker.RATE / 60

    reference, model, loaded = None, None, None
    for name, threads, options in SETTINGS:
        if threads != loaded:
            model, worker.THREADS, loaded = None, threads, threads  # un seul modèle en mémoire
            model = worker.load()
        begin = time.perf_counter()
        texts = []
        for clip in clips:
            segments, _ = model.transcribe(
                clip, vad_filter=False, condition_on_previous_text=False, word_timestamps=True, **options
            )
            texts.append(" ".join(s.text.strip() for s in segments))
        spent = time.perf_counter() - begin
        reference = reference or texts
        same = [similarity(r, t) for r, t in zip(reference, texts)]
        print(f"{name:36} {spent / minutes:6.1f} s par minute   ressemblance {sum(same) / len(same):4.0%}", flush=True)
        for score, r, t, path in zip(same, reference, texts, a.files):
            if score < 0.9:
                print(f"    {path.name}\n      actuel : {r[:160]}\n      ici    : {t[:160]}", flush=True)


if __name__ == "__main__":
    main()
