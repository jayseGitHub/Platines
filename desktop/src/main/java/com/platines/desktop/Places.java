package com.platines.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Les dossiers qui changent d'un système à l'autre : données, musique, base de Mixxx. */
public final class Places {
  private Places() {}

  /** Là où Platines garde sa base et le transcripteur de paroles. */
  public static Path data() {
    return data(os(), System.getenv(), home());
  }

  /** Le dossier de musique de la personne. */
  public static Path music() {
    return music(os(), System.getenv(), home());
  }

  /** La commande ffmpeg : celle fournie avec Platines, sinon celle du système. */
  public static String ffmpeg() {
    String set = System.getProperty("platines.ffmpeg");
    return set != null ? set : ffmpeg(os(), Files::isExecutable);
  }

  // Sous macOS, une application ouverte depuis le Finder ne voit pas le PATH du terminal : on
  // regarde là où Homebrew et MacPorts installent ffmpeg.
  static String ffmpeg(String os, Predicate<Path> executable) {
    if (os.startsWith("Mac"))
      for (String folder : List.of("/opt/homebrew/bin", "/usr/local/bin", "/opt/local/bin")) {
        Path found = Path.of(folder, "ffmpeg");
        if (executable.test(found)) return found.toString();
      }
    return "ffmpeg";
  }

  static Path data(String os, Map<String, String> env, Path home) {
    if (os.startsWith("Windows")) {
      String local = env.get("LOCALAPPDATA");
      return (local == null ? home : Path.of(local)).resolve("Platines");
    }
    if (os.startsWith("Mac")) return home.resolve("Library/Application Support/Platines");
    return xdg(env, "XDG_DATA_HOME", home.resolve(".local/share")).resolve("Platines");
  }

  // Sous Linux, le dossier de musique porte souvent un nom traduit (~/Musique) : il est noté dans
  // user-dirs.dirs, à la ligne XDG_MUSIC_DIR="$HOME/Musique".
  static Path music(String os, Map<String, String> env, Path home) {
    Path usual = home.resolve("Music");
    if (os.startsWith("Windows") || os.startsWith("Mac")) return usual;
    Path dirs = xdg(env, "XDG_CONFIG_HOME", home.resolve(".config")).resolve("user-dirs.dirs");
    try {
      for (String line : Files.readAllLines(dirs)) {
        if (!line.startsWith("XDG_MUSIC_DIR=")) continue;
        String value = line.substring(line.indexOf('=') + 1).replace("\"", "").strip();
        Path found = value.startsWith("$HOME/") ? home.resolve(value.substring(6)) : Path.of(value);
        // « $HOME » tout seul veut dire « pas de dossier de musique » : on ne parcourt pas tout.
        if (!value.equals("$HOME") && !value.equals("$HOME/") && found.isAbsolute()) return found;
      }
    } catch (IOException e) {
      // Pas de fichier, ou illisible : le nom habituel.
    }
    return usual;
  }

  /** La base de Mixxx : la première trouvée, sinon l'emplacement habituel. */
  static Path mixxx(String os, Map<String, String> env, Path home) {
    List<Path> folders;
    if (os.startsWith("Windows")) {
      String local = env.get("LOCALAPPDATA");
      folders = List.of((local == null ? home : Path.of(local)).resolve("Mixxx"));
    } else if (os.startsWith("Mac")) {
      folders =
          List.of(
              home.resolve(
                  "Library/Containers/org.mixxx.mixxx/Data/Library/Application Support/Mixxx"),
              home.resolve("Library/Application Support/Mixxx"));
    } else {
      folders = List.of(home.resolve(".mixxx"), home.resolve(".var/app/org.mixxx.Mixxx/.mixxx"));
    }
    return folders.stream()
        .map(f -> f.resolve("mixxxdb.sqlite"))
        .filter(Files::isRegularFile)
        .findFirst()
        .orElse(folders.getFirst().resolve("mixxxdb.sqlite"));
  }

  static String os() {
    return System.getProperty("os.name", "");
  }

  static Path home() {
    return Path.of(System.getProperty("user.home"));
  }

  // La norme XDG demande d'ignorer une valeur vide ou relative.
  private static Path xdg(Map<String, String> env, String name, Path otherwise) {
    String value = env.get(name);
    return value != null && Path.of(value).isAbsolute() ? Path.of(value) : otherwise;
  }
}
