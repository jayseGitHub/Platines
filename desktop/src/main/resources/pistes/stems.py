"""Séparation des pistes de Platines : htdemucs au format ONNX, sur processeur, sans torch.

Lancé avec le chemin du modèle. Lit par ligne « source<tab>cible<tab>secondes » sur l'entrée ;
répond des lignes « P<tab>fraction », puis « OK », ou « ERR<tab>message ». La cible est un OGG à
quatre flux Opus : batterie, basse, autre, voix. Platines recopie ce fichier à côté du modèle et
l'y lance, avec le Python du transcripteur de paroles.

Le découpage en tranches suit le script de référence de StemSplitio/htdemucs-onnx (MIT).
"""

import ctypes
import os
import subprocess
import sys

import numpy as np
import onnxruntime as ort

RATE = 44100
CHUNK = int(7.8 * RATE)  # la longueur que le modèle attend
OVERLAP = CHUNK // 4
STRIDE = CHUNK - OVERLAP
STEMS = ("batterie", "basse", "autre", "voix")
THREADS = 3
FFMPEG = os.environ.get("PLATINES_FFMPEG", "ffmpeg")
HIDDEN = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0


def lower_priority():
    """La musique passe avant la séparation ; les ffmpeg lancés ensuite en héritent."""
    if os.name != "nt":
        os.nice(10)
        return
    kernel = ctypes.windll.kernel32
    kernel.GetCurrentProcess.restype = ctypes.c_void_p
    kernel.SetPriorityClass.argtypes = [ctypes.c_void_p, ctypes.c_uint32]
    kernel.SetPriorityClass(kernel.GetCurrentProcess(), 0x4000)  # BELOW_NORMAL


def load(model):
    options = ort.SessionOptions()
    options.intra_op_num_threads = THREADS
    options.enable_cpu_mem_arena = False
    return ort.InferenceSession(model, sess_options=options, providers=["CPUExecutionProvider"])


def decoder(source):
    return subprocess.Popen(
        [FFMPEG, "-nostdin", "-v", "error", "-i", source,
         "-vn", "-f", "f32le", "-ac", "2", "-ar", str(RATE), "-"],
        stdout=subprocess.PIPE, creationflags=HIDDEN,
    )


def encoder(target):
    """Huit canaux en entrée, quatre flux stéréo Opus en sortie."""
    tags = "abcd"
    split = "[0:a]asplit=4" + "".join(f"[{t}]" for t in tags) + ";" + ";".join(
        f"[{t}]pan=stereo|c0=c{2 * i}|c1=c{2 * i + 1}[s{i}]" for i, t in enumerate(tags))
    command = [FFMPEG, "-nostdin", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
               "-ac", "8", "-i", "pipe:0", "-filter_complex", split]
    for i, name in enumerate(STEMS):
        command += ["-map", f"[s{i}]", f"-metadata:s:a:{i}", f"title={name}"]
    command += ["-c:a", "libopus", "-b:a", "160k", "-f", "ogg", target]
    return subprocess.Popen(command, stdin=subprocess.PIPE, creationflags=HIDDEN)


def separate(session, read, write, progress):
    """Sépare au fil de l'eau : seule la tranche en cours reste en mémoire.

    read(n) rend au plus n échantillons stéréo (moins seulement à la fin) ; write reçoit des blocs
    de huit canaux, dans l'ordre ; progress reçoit le nombre d'échantillons faits.
    """
    mix = read(CHUNK + 1)
    if not len(mix):
        raise ValueError("aucun son")
    out = np.zeros((4, 2, CHUNK), dtype=np.float32)
    weight = np.zeros(CHUNK, dtype=np.float32)
    ramp = np.linspace(0, 1, OVERLAP + 2, dtype=np.float32)[1:-1]
    done = 0
    while True:
        last = len(mix) <= CHUNK
        size = min(CHUNK, len(mix))
        chunk = np.zeros((1, 2, CHUNK), dtype=np.float32)
        chunk[0, :, :size] = mix[:size].T
        stems = session.run(["stems"], {"mix": chunk})[0][0]
        # Fondu avec les tranches voisines, sauf au tout début et à la toute fin.
        window = np.ones(size, dtype=np.float32)
        if done:
            window[: min(OVERLAP, size)] *= ramp[: min(OVERLAP, size)]
        if not last:
            window[-OVERLAP:] *= ramp[::-1]
        out[:, :, :size] += stems[:, :, :size] * window
        weight[:size] += window
        ready = size if last else STRIDE
        block = out[:, :, :ready] / np.maximum(weight[:ready], 1e-8)
        write(block.transpose(2, 0, 1).reshape(ready, 8).astype("<f4").tobytes())
        done += ready
        progress(done)
        if last:
            return
        out[:, :, :OVERLAP] = out[:, :, STRIDE:]
        out[:, :, OVERLAP:] = 0
        weight[:OVERLAP] = weight[STRIDE:]
        weight[OVERLAP:] = 0
        mix = np.concatenate((mix[STRIDE:], read(STRIDE)))


def process(session, source, target, seconds):
    partial = target + ".partiel"
    decode = decoder(source)
    encode = encoder(partial)
    try:
        def read(count):
            raw = decode.stdout.read(count * 8)
            return np.frombuffer(raw[: len(raw) // 8 * 8], dtype="<f4").reshape(-1, 2)

        def progress(done):
            if seconds > 0:
                print(f"P\t{min(1.0, done / (seconds * RATE)):.3f}", flush=True)

        separate(session, read, encode.stdin.write, progress)
        encode.stdin.close()
        if encode.wait() != 0 or decode.wait() != 0:
            raise RuntimeError("ffmpeg a échoué")
        os.replace(partial, target)
    finally:
        for p in (decode, encode):
            if p.poll() is None:
                p.kill()
                p.wait()
        if os.path.exists(partial):
            os.remove(partial)


def main():
    lower_priority()
    session = load(sys.argv[1])
    for request in sys.stdin:
        source, target, seconds = request.rstrip("\n").split("\t")
        try:
            process(session, source, target, float(seconds))
            print("OK", flush=True)
        except Exception as error:
            print("ERR\t" + " ".join(str(error).split())[:200], flush=True)


if __name__ == "__main__":
    main()
