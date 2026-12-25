package com.platines.core.tags;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

public class TagWriterTest {
  private final TagValues values = new TagValues(124, "F#m", -6.5);
  private static final String AUDIO = "\u00ff\u00fb\u0090 audio puis id3v1 TAG";

  private static byte[] bytes(String s) {
    return s.getBytes(ISO_8859_1);
  }

  private static String text(byte[] b) {
    return new String(b, ISO_8859_1);
  }

  private static String frame(String id, String body) {
    return id + "\0\0\0" + (char) body.length() + "\0\0" + body;
  }

  private static byte[] mp3(String frames, int padding) {
    int size = frames.length() + padding;
    return bytes(
        "ID3\3\0\0\0\0"
            + (char) (size >> 7)
            + (char) (size & 0x7f)
            + frames
            + "\0".repeat(padding)
            + AUDIO);
  }

  @Test
  public void mp3KeepsEverythingElseByteForByte() throws IOException {
    String priv = frame("PRIV", "outil\0\u0001\u0002");
    String other = frame("TXXX", "\0AUTRE\0x");
    byte[] before = mp3(priv + frame("TBPM", "\u000099") + other, 300);
    byte[] after = TagWriter.rewrite("a.mp3", before, values);
    assertEquals(before.length, after.length, "même taille : l'audio ne bouge pas");
    assertTrue(text(after).endsWith(AUDIO));
    assertTrue(text(after).contains(priv + other + frame("TBPM", "\u0000124")));
    assertTrue(text(after).contains(frame("TXXX", "\0REPLAYGAIN_TRACK_GAIN\0-6.50 dB")));
    assertFalse(text(after).contains("99"));
    assertNull(TagWriter.rewrite("a.mp3", after, values), "rien à refaire");
  }

  @Test
  public void mp3WithoutRoomGetsALongerTag() throws IOException {
    byte[] after = TagWriter.rewrite("a.mp3", mp3(frame("TIT2", "\0t"), 0), values);
    assertTrue(text(after).endsWith(AUDIO));
    assertNull(TagWriter.rewrite("a.mp3", after, values));
    byte[] bare = TagWriter.rewrite("a.mp3", bytes(AUDIO), values);
    assertTrue(text(bare).startsWith("ID3") && text(bare).endsWith(AUDIO));
  }

  @Test
  public void refusesWhatItDoesNotUnderstand() {
    byte[] newer = mp3(frame("TIT2", "\0t"), 10);
    newer[3] = 4;
    assertThrows(IOException.class, () -> TagWriter.rewrite("a.mp3", newer, values));
    assertThrows(IOException.class, () -> TagWriter.rewrite("a.mp3", bytes("RIFF...."), values));
    assertThrows(IOException.class, () -> TagWriter.rewrite("a.ogg", bytes("OggS"), values));
    assertThrows(IOException.class, () -> TagWriter.rewrite("a.flac", bytes("fLaC"), values));
  }

  private static byte[] ogg(int commentSize) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream first = new ByteArrayOutputStream();
    Vorbis.paginate(first, 7, List.of(bytes("\1vorbis identification")));
    byte[] head = first.toByteArray();
    head[5] = 2;
    Vorbis.little(head, 18, 0);
    Vorbis.little(head, 22, 0);
    Vorbis.little(head, 22, Vorbis.crc(head));
    out.writeBytes(head);
    String note = "NOTE=" + "n".repeat(commentSize);
    ByteArrayOutputStream comments = new ByteArrayOutputStream();
    comments.writeBytes(bytes("\3vorbis"));
    for (String s : new String[] {"outil"}) length(comments, s);
    comments.writeBytes(new byte[] {2, 0, 0, 0});
    length(comments, note);
    length(comments, "BPM=99");
    comments.write(1);
    Vorbis.paginate(out, 7, List.of(comments.toByteArray(), bytes("\5vorbis réglages")));
    ByteArrayOutputStream audio = new ByteArrayOutputStream();
    Vorbis.paginate(audio, 7, List.of(bytes("paquet audio")));
    byte[] page = audio.toByteArray();
    Vorbis.little(page, 18, 2);
    Vorbis.little(page, 22, 0);
    Vorbis.little(page, 22, Vorbis.crc(page));
    out.writeBytes(page);
    return out.toByteArray();
  }

  private static void length(ByteArrayOutputStream out, String s) {
    int n = s.length();
    out.writeBytes(new byte[] {(byte) n, (byte) (n >> 8), (byte) (n >> 16), 0});
    out.writeBytes(bytes(s));
  }

  @Test
  public void oggReplacesOnlyItsComments() throws IOException {
    byte[] before = ogg(20);
    byte[] after = TagWriter.rewrite("a.ogg", before, values);
    String s = text(after);
    assertTrue(s.contains("NOTE=nnnn") && s.contains("BPM=124") && s.contains("INITIALKEY=F#m"));
    assertTrue(s.contains("REPLAYGAIN_TRACK_GAIN=-6.50 dB"));
    assertFalse(s.contains("BPM=99"));
    assertTrue(s.endsWith("paquet audio"));
    assertNull(TagWriter.rewrite("a.ogg", after, values));
  }

  @Test
  public void oggPagesAreRenumberedWhenTheHeaderGrows() throws IOException {
    // Juste sous la limite d'une page : les nouveaux commentaires en demandent une de plus.
    byte[] before = ogg(254 * 255 - 70);
    assertEquals(2, Vorbis.little(before, before.length - (27 + 1 + 12) + 18));
    byte[] after = TagWriter.rewrite("a.ogg", before, values);
    assertNull(TagWriter.rewrite("a.ogg", after, values), "se relit, CRC compris");
    assertEquals(3, Vorbis.little(after, after.length - (27 + 1 + 12) + 18));
  }
}
