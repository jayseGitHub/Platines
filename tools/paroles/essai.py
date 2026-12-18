"""Essai de transcription des paroles d'un morceau avec faster-whisper.

    python essai.py MORCEAU SORTIE [--modele small] [--sans-vad]

Écrit SORTIE/<morceau>.<essai>.json (mesures, mots horodatés) et .lrc (texte lisible).
Ne recalcule pas un essai déjà fait. La console ne montre que des chiffres.
"""

import argparse
import json
import os
import re
import subprocess
import time
import warnings
from pathlib import Path

BASE = Path(os.environ["LOCALAPPDATA"]) / "Platines" / "paroles"
os.environ.setdefault("HF_HOME", str(BASE / "hf"))
os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
os.environ["HF_HUB_DISABLE_SYMLINKS_WARNING"] = "1"
warnings.filterwarnings("ignore")

import numpy as np  # noqa: E402
import psutil  # noqa: E402

THREADS = 3


def decode(path, rate, channels):
    raw = subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-i", str(path), "-vn", "-f", "f32le",
         "-ac", str(channels), "-ar", str(rate), "-"],
        check=True, capture_output=True,
    ).stdout
    return np.frombuffer(raw, dtype=np.float32).reshape(-1, channels).T.copy()


def stamp(seconds):
    return f"[{int(seconds // 60):02d}:{seconds % 60:05.2f}]"


def main():
    args = argparse.ArgumentParser()
    args.add_argument("track", type=Path)
    args.add_argument("out", type=Path)
    args.add_argument("--modele", default="small")
    args.add_argument("--sans-vad", action="store_true")
    args.add_argument("--langue", help="impose la langue au lieu de la détecter")
    args.add_argument("--multilingue", action="store_true", help="détecte la langue à chaque passage")
    a = args.parse_args()

    name = "mix" + ("" if a.modele == "small" else "-" + a.modele) + ("-sansvad" if a.sans_vad else "") + ("-" + a.langue if a.langue else "") + ("-multi" if a.multilingue else "")
    stem = re.sub(r"[^\w-]+", "_", a.track.stem).strip("_")
    target = a.out / f"{stem}.{name}.json"
    if target.exists():
        print(f"déjà fait : {target.name}")
        return
    a.out.mkdir(parents=True, exist_ok=True)
    me = psutil.Process()
    me.nice(psutil.BELOW_NORMAL_PRIORITY_CLASS)

    result = {"track": a.track.name, "essai": name}
    start = time.perf_counter()
    audio = decode(a.track, 16000, 1)[0]
    result["duree_s"] = round(len(audio) / 16000, 1)

    from faster_whisper import WhisperModel

    loaded = time.perf_counter()
    model = WhisperModel(a.modele, device="cpu", compute_type="int8", cpu_threads=THREADS)
    segments, info = model.transcribe(
        audio, vad_filter=not a.sans_vad, condition_on_previous_text=False,
        word_timestamps=True, beam_size=5, language=a.langue, multilingual=a.multilingue,
        hallucination_silence_threshold=2.0 if a.multilingue else None,
    )
    segments = list(segments)
    result["whisper_s"] = round(time.perf_counter() - loaded, 1)
    result["total_s"] = round(time.perf_counter() - start, 1)
    result["pic_ram_mo"] = round(me.memory_info().peak_wset / 1e6)
    result["langue"] = info.language
    result["langue_proba"] = round(info.language_probability, 2)
    result["segments"] = len(segments)
    result["logprob"] = round(float(np.mean([s.avg_logprob for s in segments])), 2) if segments else None
    result["mots"] = [[round(w.start, 2), round(w.end, 2), w.word.strip(), round(w.probability, 2)]
                      for s in segments for w in (s.words or [])]
    target.write_text(json.dumps(result, ensure_ascii=False), encoding="utf-8")
    (a.out / f"{stem}.{name}.lrc").write_text(
        "".join(f"{stamp(s.start)} {s.text.strip()}\n" for s in segments), encoding="utf-8")
    shown = {k: v for k, v in result.items() if k not in ("mots", "track")}
    shown["nb_mots"] = len(result["mots"])
    print(stem[:30], json.dumps(shown, ensure_ascii=False))


if __name__ == "__main__":
    main()
