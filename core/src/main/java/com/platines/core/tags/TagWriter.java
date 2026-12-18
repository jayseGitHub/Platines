package com.platines.core.tags;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Écrit le BPM, la tonalité et le volume dans un MP3 (ID3v2.3) ou un Ogg Vorbis. Seuls ces trois
 * champs changent : les autres cadres et commentaires, l'audio et l'ID3v1 sont recopiés octet pour
 * octet. Devant un fichier d'une forme qu'on ne connaît pas, on refuse plutôt que de deviner.
 */
public final class TagWriter {
  private TagWriter() {}

  public static boolean supports(String path) {
    String p = path.toLowerCase(java.util.Locale.ROOT);
    return p.endsWith(".mp3") || p.endsWith(".ogg");
  }

  /** Le nouveau contenu du fichier, ou null s'il porte déjà ces valeurs. */
  public static byte[] rewrite(String path, byte[] file, TagValues values) throws IOException {
    if (!supports(path)) throw new IOException("Format non géré : " + path);
    if (values.isEmpty()) return null;
    try {
      return path.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3")
          ? Id3.rewrite(file, values)
          : Vorbis.rewrite(file, values);
    } catch (IndexOutOfBoundsException | NegativeArraySizeException e) {
      throw new IOException("Fichier tronqué ou mal formé", e);
    }
  }

  /** Vrai si les champs à remplacer sont déjà exactement ceux qu'on écrirait. */
  static boolean same(List<byte[]> old, List<byte[]> fresh) {
    if (old.size() != fresh.size()) return false;
    List<byte[]> left = new ArrayList<>(old);
    for (byte[] one : fresh) if (!left.removeIf(o -> java.util.Arrays.equals(o, one))) return false;
    return true;
  }
}
