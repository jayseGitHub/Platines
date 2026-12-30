package com.platines.desktop;

import com.platines.core.Decoder;
import com.platines.core.Mixer;
import com.platines.core.Track;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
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
    return decode(file, from, List.of("-vn"), 2, Mixer.RATE);
  }

  /** Les quatre flux stéréo d'un fichier de pistes, côte à côte sur huit canaux. */
  static Process startStems(Path file, double from, int rate) throws IOException {
    return decode(
        file,
        from,
        List.of("-filter_complex", "[0:a:0][0:a:1][0:a:2][0:a:3]amerge=inputs=4"),
        2 * StemMix.LANES,
        rate);
  }

  private static Process decode(Path file, double from, List<String> what, int channels, int rate)
      throws IOException {
    List<String> command =
        new ArrayList<>(
            List.of(
                Places.ffmpeg(),
                "-nostdin",
                "-v",
                "error",
                "-ss",
                Double.toString(from),
                "-i",
                file.toString()));
    command.addAll(what);
    command.addAll(
        List.of(
            "-f", "f32le", "-ac", Integer.toString(channels), "-ar", Integer.toString(rate), "-"));
    Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    running.add(p);
    p.onExit().thenAccept(running::remove);
    return p;
  }

  /** Décode tout un fichier en mono à {@code rate} Hz et donne les échantillons un à un. */
  static boolean mono(Path file, int rate, Sample sink) throws IOException {
    Process p =
        new ProcessBuilder(
                List.of(
                    Places.ffmpeg(),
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

  /** Lit tout le flux stéréo d'un processus ffmpeg et le passe à {@code sink}. */
  static void drain(Process p, Sink sink) throws IOException, InterruptedException {
    drain(p, 2, sink);
  }

  /** Comme {@link #drain(Process, Sink)}, avec {@code channels} canaux : jamais de trame coupée. */
  static void drain(Process p, int channels, Sink sink) throws IOException, InterruptedException {
    byte[] bytes = new byte[8192 * 8];
    float[] chunk = new float[bytes.length / 4];
    try (InputStream in = p.getInputStream()) {
      int n;
      while ((n = in.readNBytes(bytes, 0, bytes.length)) >= 4 * channels) {
        int floats = n / (4 * channels) * channels;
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
  public Stream open(Track track, double fromSeconds) {
    Path file = root.resolve(track.path());
    return new Stream(file, 2, () -> start(file, fromSeconds));
  }

  static Stream stems(Path file, double from) {
    return new Stream(file, 2 * StemMix.LANES, () -> startStems(file, from, Mixer.RATE));
  }

  private interface Launch {
    Process process() throws IOException;
  }

  /** Tampon circulaire d'environ 3 s rempli par un fil de lecture. */
  static final class Stream implements StemDecoder.Feed {
    private final int channels;
    private final float[] ring;
    private int head, size;
    private boolean eof, closed;
    private Process process;

    private Stream(Path file, int channels, Launch launch) {
      this.channels = channels;
      ring = new float[Mixer.RATE * channels * 3];
      Thread t = new Thread(() -> pump(launch), "ffmpeg-" + file.getFileName());
      t.setDaemon(true);
      t.start();
    }

    private void pump(Launch launch) {
      try {
        Process p = launch.process();
        synchronized (this) {
          process = p;
          if (closed) p.destroyForcibly();
        }
        drain(p, channels, this::push);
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
      int got = peek(dst, frames);
      if (got > 0) {
        head = (head + got * channels) % ring.length;
        size -= got * channels;
        notifyAll();
      }
      return got;
    }

    @Override
    public synchronized int peek(float[] dst, int frames) {
      int n = Math.min(frames * channels, size);
      if (n == 0) return eof || closed ? -1 : 0;
      int first = Math.min(n, ring.length - head);
      System.arraycopy(ring, head, dst, 0, first);
      System.arraycopy(ring, 0, dst, first, n - first);
      return n / channels;
    }

    @Override
    public synchronized int available() {
      return size / channels;
    }

    @Override
    public synchronized boolean ended() {
      return eof || closed;
    }

    @Override
    public synchronized void close() {
      closed = true;
      if (process != null) process.destroyForcibly();
      notifyAll();
    }
  }
}
