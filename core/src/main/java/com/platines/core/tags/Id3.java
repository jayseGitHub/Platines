package com.platines.core.tags;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** ID3v2.3, l'en-tête de tags d'un MP3. */
final class Id3 {
  private static final int PADDING = 2048;

  private Id3() {}

  static byte[] rewrite(byte[] f, TagValues v) throws IOException {
    List<byte[]> keep = new ArrayList<>(), old = new ArrayList<>();
    int audio = 0, oldSize = 0;
    if (f.length >= 10 && f[0] == 'I' && f[1] == 'D' && f[2] == '3') {
      if (f[3] != 3 || f[5] != 0) throw new IOException("En-tête ID3 non géré : 2." + f[3]);
      oldSize = f[6] << 21 | f[7] << 14 | f[8] << 7 | f[9];
      audio = 10 + oldSize;
      if (audio > f.length) throw new IOException("Tag ID3 plus long que le fichier");
      int i = 10;
      while (i + 10 <= audio && f[i] != 0) {
        for (int k = 0; k < 4; k++)
          if (!(f[i + k] >= 'A' && f[i + k] <= 'Z' || f[i + k] >= '0' && f[i + k] <= '9'))
            throw new IOException("Cadre ID3 illisible");
        long n = int32(f, i + 4) & 0xffffffffL;
        if (n > audio - i - 10) throw new IOException("Cadre ID3 trop long");
        byte[] frame = java.util.Arrays.copyOfRange(f, i, i + 10 + (int) n);
        (replaced(frame, v) ? old : keep).add(frame);
        i += frame.length;
      }
      for (; i < audio; i++) if (f[i] != 0) throw new IOException("Octets inattendus dans le tag");
    } else if (f.length < 2 || (f[0] & 0xff) != 0xff || (f[1] & 0xe0) != 0xe0) {
      throw new IOException("Ce n'est pas un MP3 reconnu");
    }

    List<byte[]> fresh = new ArrayList<>();
    if (v.bpm() != null) fresh.add(frame("TBPM", "\0" + v.bpm()));
    if (v.key() != null) fresh.add(frame("TKEY", "\0" + v.key()));
    if (v.gainDb() != null) fresh.add(frame("TXXX", "\0REPLAYGAIN_TRACK_GAIN\0" + v.gainText()));
    if (TagWriter.same(old, fresh)) return null;

    ByteArrayOutputStream frames = new ByteArrayOutputStream();
    keep.forEach(frames::writeBytes);
    fresh.forEach(frames::writeBytes);
    // Si tout tient dans l'ancien tag, il garde sa taille et l'audio ne bouge pas.
    int size = frames.size() <= oldSize ? oldSize : frames.size() + PADDING;
    ByteArrayOutputStream out = new ByteArrayOutputStream(f.length + PADDING);
    out.writeBytes(new byte[] {'I', 'D', '3', 3, 0, 0});
    for (int shift = 21; shift >= 0; shift -= 7) out.write(size >> shift & 0x7f);
    out.writeBytes(frames.toByteArray());
    out.writeBytes(new byte[size - frames.size()]);
    out.write(f, audio, f.length - audio);
    return out.toByteArray();
  }

  private static boolean replaced(byte[] frame, TagValues v) {
    String id = new String(frame, 0, 4, ISO_8859_1);
    if (id.equals("TBPM")) return v.bpm() != null;
    if (id.equals("TKEY")) return v.key() != null;
    if (!id.equals("TXXX") || v.gainDb() == null || frame.length < 12) return false;
    String body = new String(frame, 11, frame.length - 11, frame[10] == 1 ? UTF_16 : ISO_8859_1);
    int end = body.indexOf('\0');
    return end >= 0 && body.substring(0, end).equalsIgnoreCase("REPLAYGAIN_TRACK_GAIN");
  }

  private static byte[] frame(String id, String body) {
    byte[] data = body.getBytes(ISO_8859_1);
    byte[] out = new byte[10 + data.length];
    System.arraycopy(id.getBytes(ISO_8859_1), 0, out, 0, 4);
    for (int i = 0; i < 4; i++) out[4 + i] = (byte) (data.length >> (24 - 8 * i));
    System.arraycopy(data, 0, out, 10, data.length);
    return out;
  }

  private static int int32(byte[] b, int at) {
    return (b[at] & 0xff) << 24
        | (b[at + 1] & 0xff) << 16
        | (b[at + 2] & 0xff) << 8
        | (b[at + 3] & 0xff);
  }
}
