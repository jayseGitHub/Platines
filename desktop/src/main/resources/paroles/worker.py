"""Transcripteur de paroles de Platines (faster-whisper, CPU).

Lit par ligne « langue<tab>chemin » sur l'entrée (langue vide = détectée) ; répond des lignes « S<tab>début<tab>fin<tab>texte »
puis « OK », ou « ERR<tab>message ». Pendant le travail, des lignes « P<tab>fraction » disent où il en est.
Platines recopie ce fichier à côté du venv et l'y lance.
"""

import ctypes
import os
import subprocess
import sys
import warnings
from pathlib import Path

os.environ.setdefault("HF_HOME", str(Path(__file__).resolve().parent / "hf"))
os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
os.environ["HF_HUB_DISABLE_SYMLINKS_WARNING"] = "1"
warnings.filterwarnings("ignore")

import numpy as np  # noqa: E402
from faster_whisper import WhisperModel  # noqa: E402

THREADS = 3
RATE = 16000


def lower_priority():
    """La musique passe avant la transcription."""
    if os.name != "nt":
        os.nice(10)
        return
    kernel = ctypes.windll.kernel32
    kernel.GetCurrentProcess.restype = ctypes.c_void_p
    kernel.SetPriorityClass.argtypes = [ctypes.c_void_p, ctypes.c_uint32]
    kernel.SetPriorityClass(kernel.GetCurrentProcess(), 0x4000)  # BELOW_NORMAL


def load():
    options = dict(device="cpu", compute_type="int8", cpu_threads=THREADS)
    try:
        return WhisperModel("small", local_files_only=True, **options)
    except Exception:  # premier lancement : le modèle se télécharge (environ 480 Mo)
        return WhisperModel("small", **options)


def decode(path):
    raw = subprocess.run(
        [os.environ.get("PLATINES_FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-i", path,
         "-vn", "-f", "f32le", "-ac", "1", "-ar", str(RATE), "-"],
        check=True, capture_output=True,
        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
    ).stdout
    return np.frombuffer(raw, dtype=np.float32)


def lines(segments):
    """Lignes à afficher : coupées aux silences, à la fin des phrases et avant d'être trop longues."""
    for segment in segments:
        words = []
        for word in segment.words or []:
            text = "".join(w.word for w in words)
            if words and (word.start - words[-1].end > 1.0 or len(text) + len(word.word) > 56
                          or (len(text) > 24 and text.rstrip().endswith((".", "!", "?")))):
                yield words
                words = []
            words.append(word)
        if words:
            yield words


def followed(segments, duration):
    """Passe les segments en disant, au fil de l'eau, quelle part du morceau est faite."""
    print("P\t0.000", flush=True)
    for segment in segments:
        if duration > 0:
            print(f"P\t{min(1.0, segment.end / duration):.3f}", flush=True)
        yield segment


def main():
    lower_priority()
    model = load()
    for request in sys.stdin:
        language, path = request.rstrip("\n").split("\t", 1)
        try:
            # Sans le filtre de voix, qui efface le chant. Sans langue imposée, elle est
            # détectée une fois, au début du morceau.
            segments, info = model.transcribe(
                decode(path), vad_filter=False, condition_on_previous_text=False,
                word_timestamps=True, beam_size=5,
                language=language or None,
            )
            out = [
                f"S\t{w[0].start:.2f}\t{w[-1].end:.2f}\t"
                + " ".join("".join(x.word for x in w).split())
                for w in lines(followed(segments, info.duration))
            ]
            print("\n".join(out + ["OK"]), flush=True)
        except Exception as error:
            print("ERR\t" + " ".join(str(error).split())[:200], flush=True)


if __name__ == "__main__":
    main()
