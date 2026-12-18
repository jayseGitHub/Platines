package com.platines.core.tags;

import com.platines.core.Keys;
import com.platines.core.Track;

/**
 * Ce que Platines sait écrire dans un fichier ; une valeur null n'est pas touchée. {@code gainDb}
 * est la correction ReplayGain, même référence de -18 LUFS que l'analyse.
 */
public record TagValues(Integer bpm, String key, Double gainDb) {
  public static TagValues of(Track t) {
    String key = Keys.name(t.keyId());
    return new TagValues(
        t.bpm() > 0 ? (Integer) (int) Math.round(t.bpm()) : null,
        key.isEmpty() ? null : key,
        t.gain() > 0 ? (Double) (20 * Math.log10(t.gain())) : null);
  }

  public boolean isEmpty() {
    return bpm == null && key == null && gainDb == null;
  }

  String gainText() {
    return String.format(java.util.Locale.ROOT, "%.2f dB", gainDb);
  }
}
