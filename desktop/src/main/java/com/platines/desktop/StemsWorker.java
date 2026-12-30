package com.platines.desktop;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.DoubleConsumer;

/**
 * Demucs (le modèle htdemucs au format ONNX) dans un processus Python qui garde son modèle chargé
 * d'un morceau à l'autre. Le modèle est installé à part, dans {@link #home()}, et le script tourne
 * avec le Python des paroles.
 */
public class StemsWorker extends PythonWorker {
  static final String MODEL = "htdemucs_fp16weights.onnx";

  public StemsWorker() {
    super(home(), "/pistes/stems.py", home().resolve(MODEL).toString());
  }

  /** Là où sont le modèle et les pistes séparées. */
  static Path home() {
    String set = System.getProperty("platines.pistes");
    return set != null ? Path.of(set) : Places.data().resolve("pistes");
  }

  public static boolean available() {
    return Files.isRegularFile(python()) && Files.isRegularFile(home().resolve(MODEL));
  }

  /**
   * Écrit les pistes de {@code source} dans {@code target}.
   *
   * @param seconds la durée connue du morceau, pour dire où on en est
   * @return faux si ce morceau ne se laisse pas séparer
   * @throws IOException si la séparation a été arrêtée ou ne peut pas se lancer
   */
  boolean separate(Path source, Path target, double seconds, DoubleConsumer progress)
      throws IOException {
    start();
    try {
      return read(send(source + "\t" + target + "\t" + seconds), progress);
    } catch (IOException e) {
      if (isClosed()) throw e;
      // Mort sur ce morceau (mémoire, fichier tordu) : on le marque, le suivant repart à neuf.
      rest();
      return false;
    }
  }

  static boolean read(BufferedReader in, DoubleConsumer progress) throws IOException {
    for (String row = in.readLine(); row != null; row = in.readLine()) {
      if (row.equals("OK")) return true;
      if (row.startsWith("ERR")) return false;
      if (row.startsWith("P\t")) progress.accept(Double.parseDouble(row.substring(2)));
    }
    throw new IOException("La séparation s'est arrêtée");
  }
}
