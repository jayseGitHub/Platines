package com.platines.android;

import android.util.Log;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Resampler;
import java.io.IOException;

/**
 * La lecture d'un morceau : un fil décode en avance dans un tampon, {@link #read} n'attend jamais.
 */
final class MediaPcm implements PcmSource {
  private static final int FRAMES = Mixer.RATE; // une seconde d'avance

  private final float[] ring = new float[FRAMES * 2];
  private int start, size;
  private boolean finished, closed;

  MediaPcm(String path, double fromSeconds) {
    Thread thread = new Thread(() -> decode(path, fromSeconds), "platines-decode");
    thread.setDaemon(true);
    thread.start();
  }

  private void decode(String path, double from) {
    try (AudioFileReader reader = new AudioFileReader(path, from)) {
      Resampler resampler = null;
      int rate = 0, got;
      while ((got = reader.read()) >= 0) {
        synchronized (this) {
          if (closed) return;
        }
        if (got == 0) continue;
        if (reader.rate() != rate) {
          rate = reader.rate();
          resampler = new Resampler(rate, Mixer.RATE, 2);
        }
        put(resampler.process(reader.samples(), got));
      }
      if (resampler != null) put(resampler.flush());
    } catch (IOException | RuntimeException e) {
      Log.w("Platines", "Lecture impossible : " + path, e);
    } finally {
      synchronized (this) {
        finished = true;
      }
    }
  }

  /** Attend qu'il y ait de la place : c'est le décodeur qui patiente, pas le son. */
  private synchronized void put(float[] samples) {
    int done = 0, total = samples.length / 2;
    while (done < total && !closed) {
      int free = FRAMES - size;
      if (free == 0) {
        try {
          wait();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
        continue;
      }
      int at = (start + size) % FRAMES;
      int n = Math.min(Math.min(free, total - done), FRAMES - at);
      System.arraycopy(samples, done * 2, ring, at * 2, n * 2);
      size += n;
      done += n;
    }
  }

  @Override
  public synchronized int read(float[] dst, int frames) {
    if (size == 0) return finished ? -1 : 0;
    int n = Math.min(frames, size);
    int first = Math.min(n, FRAMES - start);
    System.arraycopy(ring, start * 2, dst, 0, first * 2);
    System.arraycopy(ring, 0, dst, first * 2, (n - first) * 2);
    start = (start + n) % FRAMES;
    size -= n;
    notifyAll();
    return n;
  }

  @Override
  public synchronized void close() {
    closed = true;
    notifyAll();
  }
}
