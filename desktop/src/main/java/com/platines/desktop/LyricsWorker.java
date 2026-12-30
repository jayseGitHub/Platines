package com.platines.desktop;

import com.platines.core.Lyrics;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * faster-whisper dans un processus Python qui garde son modèle chargé d'un morceau à l'autre. Il
 * reçoit par ligne une langue (vide : détectée) et un chemin, et répond des lignes {@code S début
 * fin texte}, puis {@code OK}, ou {@code ERR message}, avec en route des lignes {@code P fraction}.
 * Python et ses paquets sont installés à part, dans {@link #home()}.
 */
public final class LyricsWorker extends PythonWorker {
  public LyricsWorker() {
    super(home(), "/paroles/worker.py");
  }

  static Path home() {
    String set = System.getProperty("platines.paroles");
    return set != null ? Path.of(set) : Places.data().resolve("paroles");
  }

  public static boolean available() {
    return Files.isRegularFile(python());
  }

  /** Les paroles du morceau ; {@link Lyrics#FAILED} s'il ne se laisse pas transcrire. */
  Lyrics transcribe(Path file, String language, DoubleConsumer progress) throws IOException {
    start();
    try {
      return read(send(language + "\t" + file), progress);
    } catch (IOException e) {
      if (isClosed()) throw e;
      // Mort sur ce morceau (mémoire, fichier tordu) : on le marque, le suivant repart à neuf.
      rest();
      return Lyrics.FAILED;
    }
  }

  static Lyrics read(BufferedReader in, DoubleConsumer progress) throws IOException {
    List<Lyrics.Line> lines = new ArrayList<>();
    for (String row = in.readLine(); row != null; row = in.readLine()) {
      if (row.equals("OK")) return new Lyrics(false, List.copyOf(lines));
      if (row.startsWith("ERR")) return Lyrics.FAILED;
      if (row.startsWith("P\t")) {
        progress.accept(Double.parseDouble(row.substring(2)));
        continue;
      }
      String[] part = row.split("\t", 4);
      if (part.length == 4 && part[0].equals("S"))
        lines.add(
            new Lyrics.Line(Double.parseDouble(part[1]), Double.parseDouble(part[2]), part[3]));
    }
    throw new IOException("Le transcripteur s'est arrêté");
  }
}
