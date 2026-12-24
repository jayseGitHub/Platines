package com.platines.android;

import com.platines.core.Resampler;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/** Tout un fichier en mono à la fréquence voulue, échantillon par échantillon. */
final class Mono {
  interface Sink {
    void feed(float sample);
  }

  private record Chunk(float[] samples, int rate) {}

  private static final Chunk END = new Chunk(new float[0], 0);

  private Mono() {}

  /** Décode sur un fil à part pendant que l'appelant calcule : presque deux fois plus vite. */
  static void read(String path, int wanted, Sink sink) throws IOException {
    BlockingQueue<Chunk> queue = new ArrayBlockingQueue<>(16);
    Exception[] failed = new Exception[1];
    Thread decoder = new Thread(() -> decode(path, queue, failed), "platines-analyse");
    decoder.start();
    try {
      Resampler resampler = null;
      int rate = 0;
      for (Chunk chunk = queue.take(); chunk != END; chunk = queue.take()) {
        if (chunk.rate != rate) {
          rate = chunk.rate;
          resampler = new Resampler(rate, wanted, 1);
        }
        for (float x : resampler.process(chunk.samples, chunk.samples.length)) sink.feed(x);
      }
      if (resampler != null) for (float x : resampler.flush()) sink.feed(x);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrompu", e);
    } finally {
      decoder.interrupt();
    }
    if (failed[0] != null) throw new IOException("Décodage impossible : " + path, failed[0]);
  }

  private static void decode(String path, BlockingQueue<Chunk> queue, Exception[] failed) {
    try {
      try (AudioFileReader reader = new AudioFileReader(path, 0)) {
        int got;
        while ((got = reader.read()) >= 0) {
          if (got == 0) continue;
          float[] stereo = reader.samples(), mono = new float[got];
          for (int i = 0; i < got; i++) mono[i] = (stereo[2 * i] + stereo[2 * i + 1]) / 2;
          queue.put(new Chunk(mono, reader.rate()));
        }
      } catch (IOException | RuntimeException e) {
        failed[0] = e;
      }
      queue.put(END);
    } catch (InterruptedException e) {
      // L'appelant a abandonné.
    }
  }
}
