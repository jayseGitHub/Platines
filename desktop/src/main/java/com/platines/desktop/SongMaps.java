package com.platines.desktop;

import com.platines.core.analysis.NoteFinder;
import com.platines.core.game.SongMap;
import java.io.IOException;
import java.nio.file.Path;

/** Cherche les notes d'un fichier sur PC : ffmpeg décode, le core analyse. */
public final class SongMaps {
  private SongMaps() {}

  /**
   * @param bpm le BPM de la bibliothèque, ou 0 pour l'estimer
   */
  public static SongMap compute(Path file, double bpm) throws IOException {
    NoteFinder finder = new NoteFinder();
    Ffmpeg.mono(file, NoteFinder.RATE, finder::feed);
    return finder.finish(bpm);
  }
}
