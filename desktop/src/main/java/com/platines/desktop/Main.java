package com.platines.desktop;

import com.platines.core.Keys;
import com.platines.core.Track;
import com.platines.core.analysis.Analyzer;
import com.platines.desktop.ui.App;
import com.platines.desktop.ui.Texts;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * {@code Platines} ouvre la fenêtre. Options : {@code --db fichier}, {@code --music dossier},
 * {@code --import}, {@code --scan}, {@code --bench n} (compare l'analyse maison à celle de Mixxx
 * sur n morceaux), {@code --shot fichier.png} (avec {@code --size 1366x768}), {@code --lang fr|en}
 * (sans toucher au réglage).
 */
public final class Main {
  private Main() {}

  public static void main(String[] args) throws Exception {
    String local = System.getenv("LOCALAPPDATA");
    Path db =
        Path.of(local == null ? System.getProperty("user.home") : local, "Platines", "platines.db");
    Path music = Path.of(System.getProperty("user.home"), "Music");
    boolean importMixxx = false, scan = false;
    int bench = 0;
    File shot = null;
    for (int i = 0; i < args.length; i++)
      switch (args[i]) {
        case "--db" -> db = Path.of(args[++i]);
        case "--music" -> music = Path.of(args[++i]);
        case "--import" -> importMixxx = true;
        case "--scan" -> scan = true;
        case "--bench" -> bench = Integer.parseInt(args[++i]);
        case "--shot" -> shot = new File(args[++i]);
        case "--lang" -> System.setProperty("platines.lang", args[++i]);
        case "--history" -> System.setProperty("platines.history", "true");
        case "--size" -> System.setProperty("platines.size", args[++i]);
        default -> throw new IllegalArgumentException("Option inconnue : " + args[i]);
      }
    SqliteStore store = new SqliteStore(db);
    if (!importMixxx && !scan && bench == 0 && shot == null) {
      App.open(store, music);
      return;
    }
    try (store) {
      if (importMixxx)
        System.out.println(MixxxImport.run(MixxxImport.defaultDatabase(), music, store));
      if (scan) Scanner.scan(music, store, p -> System.out.println(Texts.describe(p)));
      if (bench > 0) bench(store, music, bench);
      if (shot != null) App.screenshot(store, music, shot);
    }
    System.exit(0);
  }

  private static void bench(SqliteStore store, Path music, int n) throws Exception {
    List<Track> pool =
        new ArrayList<>(
            store.tracks().stream()
                .filter(t -> t.analysis().equals("mixxx") && t.bpm() > 0 && t.keyId() > 0)
                .filter(t -> t.duration() > 90 && t.duration() < 420)
                .toList());
    Collections.shuffle(pool, new Random(42));
    int done = 0, bpmExact = 0, bpmOctave = 0, keyExact = 0, keyRelative = 0, silence = 0;
    double gainError = 0;
    long t0 = System.nanoTime();
    for (Track t : pool.subList(0, Math.min(n, pool.size()))) {
      Analyzer.Result r = AnalysisJob.analyse(music.resolve(t.path()));
      if (r == null) continue;
      done++;
      double ratio = r.bpm() / t.bpm();
      if (Math.abs(ratio - 1) < 0.02) bpmExact++;
      else if (Math.abs(ratio - 2) < 0.04 || Math.abs(ratio - 0.5) < 0.01) bpmOctave++;
      if (r.keyId() == t.keyId()) keyExact++;
      else if (r.keyId() == Keys.relative(t.keyId())) keyRelative++;
      if (Math.abs(r.soundStart() - t.soundStart()) < 0.5 && Math.abs(r.soundEnd() - t.end()) < 1)
        silence++;
      gainError += Math.abs(20 * Math.log10(r.gain() / t.gain()));
    }
    System.out.printf(
        "%d morceaux en %.0f s%n"
            + "BPM      : %d identiques (±2 %%), %d à l'octave près, %d différents%n"
            + "Tonalité : %d identiques, %d relatives, %d différentes%n"
            + "Silences : %d d'accord (début ±0,5 s, fin ±1 s)%n"
            + "Volume   : écart moyen %.2f dB%n",
        done,
        (System.nanoTime() - t0) / 1e9,
        bpmExact,
        bpmOctave,
        done - bpmExact - bpmOctave,
        keyExact,
        keyRelative,
        done - keyExact - keyRelative,
        silence,
        gainError / Math.max(1, done));
  }
}
