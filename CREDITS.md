# Crédits

- [Mixxx](https://mixxx.org) (GPLv2+) : inspiration pour l'interface et le fonctionnement, format de
  sa base pour l'import. Aucun code repris.
- [FFmpeg](https://ffmpeg.org) : décodage, appelé comme programme externe.
- [faster-whisper](https://github.com/SYSTRAN/faster-whisper) (MIT) et le modèle Whisper `small`
  d'OpenAI (MIT) : paroles, installés à part.
- [Demucs](https://github.com/adefossez/demucs) (MIT), modèle `htdemucs` de Meta : pistes séparées.
  La conversion ONNX est celle de [StemSplit](https://huggingface.co/StemSplitio/htdemucs-onnx)
  (dépôt annoncé MIT), installée à part ; le découpage en tranches de `stems.py` suit leur script de
  référence.
- [sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) (Apache 2.0)
- [FlatLaf](https://github.com/JFormDesigner/FlatLaf) (Apache 2.0)
- Méthodes publiées : ITU-R BS.1770-4 (volume), profils de tonalité de Temperley.
