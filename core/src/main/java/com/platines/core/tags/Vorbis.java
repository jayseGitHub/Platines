package com.platines.core.tags;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Commentaires d'un Ogg Vorbis. Ils sont dans le deuxième paquet, sur des pages numérotées et
 * signées d'un CRC : on refait les pages d'en-tête, puis on renumérote les suivantes s'il en faut
 * plus ou moins qu'avant. Les paquets audio ne changent pas.
 */
final class Vorbis {
  private static final int[] CRC = new int[256];

  static {
    for (int i = 0; i < 256; i++) {
      int r = i << 24;
      for (int bit = 0; bit < 8; bit++) r = r < 0 ? (r << 1) ^ 0x04c11db7 : r << 1;
      CRC[i] = r;
    }
  }

  private Vorbis() {}

  /** Une page : où elle commence, sa longueur et son nombre de segments. */
  private record Page(int at, int segments, int length) {
    static Page at(byte[] f, int at) throws IOException {
      if (at + 27 > f.length
          || f[at] != 'O'
          || f[at + 1] != 'g'
          || f[at + 2] != 'g'
          || f[at + 3] != 'S'
          || f[at + 4] != 0) throw new IOException("Page Ogg attendue");
      int segments = f[at + 26] & 0xff, length = 27 + segments;
      for (int i = 0; i < segments; i++) length += f[at + 27 + i] & 0xff;
      if (at + length > f.length) throw new IOException("Page Ogg coupée");
      Page page = new Page(at, segments, length);
      if (little(f, at + 22) != crc(page.copy(f))) throw new IOException("Page Ogg abîmée");
      return page;
    }

    /** La page seule, le champ du CRC à zéro. */
    byte[] copy(byte[] f) {
      byte[] out = java.util.Arrays.copyOfRange(f, at, at + length);
      for (int i = 22; i < 26; i++) out[i] = 0;
      return out;
    }
  }

  static byte[] rewrite(byte[] f, TagValues v) throws IOException {
    Page first = Page.at(f, 0);
    if ((f[5] & 2) == 0 || !starts(f, 27 + first.segments, 1))
      throw new IOException("Pas un Ogg Vorbis");
    int serial = little(f, 14);

    List<byte[]> packets = new ArrayList<>();
    ByteArrayOutputStream packet = new ByteArrayOutputStream();
    int at = first.length, headerPages = 0;
    while (packets.size() < 2) {
      Page page = Page.at(f, at);
      if (little(f, at + 14) != serial) throw new IOException("Plusieurs flux mêlés");
      int data = at + 27 + page.segments;
      for (int i = 0; i < page.segments; i++) {
        if (packets.size() == 2) throw new IOException("De l'audio dans la page d'en-tête");
        int n = f[at + 27 + i] & 0xff;
        packet.write(f, data, n);
        data += n;
        if (n < 255) {
          packets.add(packet.toByteArray());
          packet.reset();
        }
      }
      at += page.length;
      headerPages++;
    }
    byte[] comments = packets.get(0), setup = packets.get(1);
    if (!starts(comments, 0, 3) || !starts(setup, 0, 5))
      throw new IOException("En-têtes Vorbis inattendus");

    byte[] changed = comments(comments, v);
    if (changed == null) return null;

    ByteArrayOutputStream out = new ByteArrayOutputStream(f.length + 4096);
    out.write(f, 0, first.length);
    int pages = paginate(out, serial, List.of(changed, setup));
    int shift = pages - headerPages;
    if (shift == 0) out.write(f, at, f.length - at);
    else {
      while (at + 4 <= f.length && f[at] == 'O' && f[at + 1] == 'g' && f[at + 2] == 'g') {
        Page page = Page.at(f, at);
        if (little(f, at + 14) != serial) throw new IOException("Plusieurs flux à la suite");
        byte[] copy = page.copy(f);
        little(copy, 18, little(f, at + 18) + shift);
        little(copy, 22, crc(copy));
        out.writeBytes(copy);
        at += page.length;
      }
      out.write(f, at, f.length - at);
    }
    return out.toByteArray();
  }

  private static byte[] comments(byte[] p, TagValues v) throws IOException {
    int at = 7 + 4 + little(p, 7);
    int count = little(p, at);
    int listStart = at;
    at += 4;
    List<byte[]> keep = new ArrayList<>(), old = new ArrayList<>(), fresh = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int n = little(p, at);
      if (n < 0 || n > p.length - at - 4) throw new IOException("Commentaire trop long");
      byte[] entry = java.util.Arrays.copyOfRange(p, at + 4, at + 4 + n);
      at += 4 + n;
      String text = new String(entry, ISO_8859_1);
      String name = text.substring(0, Math.max(0, text.indexOf('='))).toUpperCase(Locale.ROOT);
      boolean replaced =
          name.equals("BPM") && v.bpm() != null
              || name.equals("INITIALKEY") && v.key() != null
              || name.equals("REPLAYGAIN_TRACK_GAIN") && v.gainDb() != null;
      (replaced ? old : keep).add(entry);
    }
    if (at >= p.length || (p[at] & 1) == 0) throw new IOException("Fin de commentaires absente");
    if (v.bpm() != null) fresh.add(("BPM=" + v.bpm()).getBytes(UTF_8));
    if (v.key() != null) fresh.add(("INITIALKEY=" + v.key()).getBytes(UTF_8));
    if (v.gainDb() != null) fresh.add(("REPLAYGAIN_TRACK_GAIN=" + v.gainText()).getBytes(UTF_8));
    if (TagWriter.same(old, fresh)) return null;

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(p, 0, listStart);
    keep.addAll(fresh);
    writeLittle(out, keep.size());
    for (byte[] entry : keep) {
      writeLittle(out, entry.length);
      out.writeBytes(entry);
    }
    out.write(p, at, p.length - at);
    return out.toByteArray();
  }

  /** Découpe les paquets en pages de 255 segments au plus, numérotées à partir de 1. */
  static int paginate(ByteArrayOutputStream out, int serial, List<byte[]> packets) {
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    List<Integer> lacing = new ArrayList<>();
    for (byte[] packet : packets) {
      data.writeBytes(packet);
      for (int i = 0; i < packet.length / 255; i++) lacing.add(255);
      lacing.add(packet.length % 255);
    }
    byte[] bytes = data.toByteArray();
    int sequence = 0, offset = 0;
    boolean continued = false;
    for (int from = 0; from < lacing.size(); from += 255) {
      List<Integer> part = lacing.subList(from, Math.min(from + 255, lacing.size()));
      int size = part.stream().mapToInt(Integer::intValue).sum();
      byte[] page = new byte[27 + part.size() + size];
      page[0] = 'O';
      page[1] = 'g';
      page[2] = 'g';
      page[3] = 'S';
      page[5] = (byte) (continued ? 1 : 0);
      // Position -1 : aucun paquet ne se termine sur cette page.
      if (part.stream().noneMatch(n -> n < 255)) java.util.Arrays.fill(page, 6, 14, (byte) 0xff);
      little(page, 14, serial);
      little(page, 18, ++sequence);
      page[26] = (byte) part.size();
      for (int i = 0; i < part.size(); i++) page[27 + i] = (byte) part.get(i).intValue();
      System.arraycopy(bytes, offset, page, 27 + part.size(), size);
      offset += size;
      continued = part.get(part.size() - 1) == 255;
      little(page, 22, crc(page));
      out.writeBytes(page);
    }
    return sequence;
  }

  private static boolean starts(byte[] b, int at, int type) {
    return b.length >= at + 7
        && b[at] == type
        && new String(b, at + 1, 6, ISO_8859_1).equals("vorbis");
  }

  static int crc(byte[] page) {
    int crc = 0;
    for (byte b : page) crc = (crc << 8) ^ CRC[((crc >>> 24) ^ b) & 0xff];
    return crc;
  }

  static int little(byte[] b, int at) {
    return (b[at] & 0xff)
        | (b[at + 1] & 0xff) << 8
        | (b[at + 2] & 0xff) << 16
        | (b[at + 3] & 0xff) << 24;
  }

  static void little(byte[] b, int at, int value) {
    for (int i = 0; i < 4; i++) b[at + i] = (byte) (value >> (8 * i));
  }

  private static void writeLittle(ByteArrayOutputStream out, int value) {
    for (int i = 0; i < 4; i++) out.write(value >> (8 * i));
  }
}
