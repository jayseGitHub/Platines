package com.platines.desktop;

import com.platines.core.Decoder;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Track;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Décodage par sous-processus ffmpeg, en flux : un morceau n'est jamais entier en mémoire. */
public final class Ffmpeg implements Decoder {
  private static final Set<Process> running = ConcurrentHashMap.newKeySet();

  static {
    Runtime.getRuntime()
        .addShutdownHook(new Thread(() -> running.forEach(Process::destroyForcibly)));
  }

  private final Path root;

  public Ffmpeg(Path root) {
    this.root = root;
  }

  static Process start(Path file, double from) throws IOException {
    Process p =
        new ProcessBuilder(
                List.of(
                    System.getProperty("platines.ffmpeg", "ffmpeg"),
                    "-nostdin",
                    "-v",
                    "error",
                    "-ss",
                    Double.toString(from),
                    "-i",
                    file.toString(),
                    "-vn",
                    "-f",
                    "f32le",
                    "-ac",
                    "2",
                    "-ar",
                    Integer.toString(Mixer.RATE),
                    "-"))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    running.add(p);
    p.onExit().thenAccept(running::remove);
    return p;
  }

  /** Décode tout un fichier en mono à {@code rate} Hz et donne les échantillons un à un. */
  static boolean mono(Path file, int rate, Sample sink) throws IOException {
    Process p =
        new ProcessBuilder(
                List.of(
                    System.getProperty("platines.ffmpeg", "ffmpeg"),
                    "-nostdin",
                    "-v",
                    "error",
                    "-i",
                    file.toString(),
                    "-vn",
                    "-f",
                    "s16le",
                    "-ac",
                    "1",
                    "-ar",
                    Integer.toString(rate),
                    "-"))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    running.add(p);
    p.onExit().thenAccept(running::remove);
    try (InputStream in = p.getInputStream()) {
      byte[] buf = new byte[16384];
      int n;
      while ((n = in.readNBytes(buf, 0, buf.length)) >= 2)
        for (int i = 0; i + 1 < n; i += 2)
          sink.accept((short) ((buf[i] & 0xff) | buf[i + 1] << 8) / 32768f);
      return p.waitFor() == 0;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } finally {
      p.destroyForcibly();
    }
  }

  interface Sample {
    void accept(float value);
  }

  interface Sink {
    /** Reçoit {@code floats} échantillons entrelacés ; renvoie false pour arrêter. */
    boolean accept(float[] chunk, int floats) throws InterruptedException;
  }

  /** Lit tout le flux d'un processus ffmpeg et le passe à {@code sink}. */
  static void drain(Process p, Sink sink) throws IOException, InterruptedException {
    byte[] bytes = new byte[8192 * 8];
    float[] chunk = new float[bytes.length / 4];
    try (InputStream in = p.getInputStream()) {
      int n;
      while ((n = in.readNBytes(bytes, 0, bytes.length)) >= 8) {
        int floats = n / 8 * 2;
        ByteBuffer.wrap(bytes, 0, floats * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asFloatBuffer()
            .get(chunk, 0, floats);
        if (!sink.accept(chunk, floats)) return;
      }
    } finally {
      p.destroyForcibly();
    }
  }

  @Override
  public PcmSource open(Track track, double fromSeconds) {
    return new Stream(root.resolve(track.path()), fromSeconds);
  }

  /** Tampon circulaire d'environ 3 s rempli par un fil de lecture. */
  private static final class Stream implements PcmSource {
    private final float[] ring = new float[Mixer.RATE * 2 * 3];
    private int head, size;
    private boolean eof, closed;
    private Process process;

    Stream(Path file, double from) {
      Thread t = new Thread(() -> pump(file, from), "ffmpeg-" + file.getFileName());
      t.setDaemon(true);
      t.start();
    }

    private void pump(Path file, double from) {
      try {
        Process p = start(file, from);
        synchronized (this) {
          process = p;
          if (closed) p.destroyForcibly();
        }
        drain(p, this::push);
      } catch (IOException | InterruptedException e) {
        // Fichier illisible ou lecture interrompue : traité comme une fin de flux.
      } finally {
        synchronized (this) {
          eof = true;
        }
      }
    }

    private synchronized boolean push(float[] src, int n) throws InterruptedException {
      while (!closed && ring.length - size < n) wait();
      if (closed) return false;
      int tail = (head + size) % ring.length;
      int first = Math.min(n, ring.length - tail);
      System.arraycopy(src, 0, ring, tail, first);
      System.arraycopy(src, first, ring, 0, n - first);
      size += n;
      return true;
    }

    @Override
    public synchronized int read(float[] dst, int frames) {
      int n = Math.min(frames * 2, size);
      if (n == 0) return eof || closed ? -1 : 0;
      int first = Math.min(n, ring.length - head);
      System.arraycopy(ring, head, dst, 0, first);
      System.arraycopy(ring, 0, dst, first, n - first);
      head = (head + n) % ring.length;
      size -= n;
      notifyAll();
      return n / 2;
    }

    @Override
    public synchronized void close() {
      closed = true;
      if (process != null) process.destroyForcibly();
      notifyAll();
    }
  }
}
