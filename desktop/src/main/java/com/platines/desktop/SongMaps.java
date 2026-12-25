package com.platines.desktop;

import com.platines.core.Store;
import com.platines.core.Track;
import com.platines.core.analysis.NoteFinder;
import com.platines.core.game.FourLanes;
import com.platines.core.game.SongMap;
import java.io.IOException;
import java.nio.file.Path;

/** Cherche les notes d'un fichier sur PC : ffmpeg décode, le core analyse. */
public final class SongMaps {
  private SongMaps() {}

  /** Les notes gardées dans la base ; sinon calculées, puis gardées si tout le fichier a été lu. */
  public static SongMap of(Store store, Path file, Track t) throws IOException {
    SongMap saved = FourLanes.saved(store, t);
    if (saved != null) return saved;
    NoteFinder finder = new NoteFinder();
    boolean whole = Ffmpeg.mono(file, NoteFinder.RATE, finder::feed);
    SongMap map = finder.finish(t.bpm());
    if (whole && map.levels()[0].length > 0) FourLanes.keep(store, t, map);
    return map;
  }
}
