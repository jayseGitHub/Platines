package com.platines.android;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Process;
import com.platines.core.Mixer;
import com.platines.core.Side;

/** Envoie le mixer vers la sortie du téléphone, et mesure le retard entre les deux. */
final class AudioOutput {
  private static final int BLOCK = 256;

  private final Mixer mixer;
  private final AudioTrack track;
  private volatile long written;
  private volatile double latency;
  private volatile boolean run = true;

  AudioOutput(Mixer mixer) {
    this.mixer = mixer;
    AudioFormat format =
        new AudioFormat.Builder()
            .setSampleRate(Mixer.RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build();
    int smallest =
        AudioTrack.getMinBufferSize(
            Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
    track =
        new AudioTrack.Builder()
            .setAudioAttributes(
                new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(Math.max(smallest, BLOCK * 8 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            // Le jeu a besoin que le son suive le geste de près.
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build();
    Thread thread = new Thread(this::loop, "platines-mix");
    thread.setDaemon(true);
    thread.start();
  }

  /** Secondes entre le moment où le mixer rend un son et celui où il sort du téléphone. */
  double latency(Side side) {
    return latency;
  }

  /** Les trous dans le son depuis le lancement. */
  int underruns() {
    return track.getUnderrunCount();
  }

  private void loop() {
    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
    float[] out = new float[BLOCK * 2], cue = new float[BLOCK * 2];
    AudioTimestamp stamp = new AudioTimestamp();
    long idle = 0;
    boolean sounding = false;
    while (run) {
      boolean playing = mixer.deck(Side.LEFT).playing() || mixer.deck(Side.RIGHT).playing();
      // Après une seconde de silence, la sortie s'arrête : la batterie n'a rien à y gagner.
      idle = playing ? 0 : idle + BLOCK;
      if (idle > Mixer.RATE) {
        if (sounding) {
          track.pause();
          sounding = false;
        }
        try {
          Thread.sleep(15);
        } catch (InterruptedException e) {
          return;
        }
        continue;
      }
      if (!sounding) {
        track.play();
        sounding = true;
      }
      mixer.render(out, cue, BLOCK);
      int done = track.write(out, 0, BLOCK * 2, AudioTrack.WRITE_BLOCKING);
      if (done < 0) return;
      written += done / 2;
      measure(stamp);
    }
  }

  private void measure(AudioTimestamp stamp) {
    double now;
    if (track.getTimestamp(stamp)) {
      double heard = stamp.framePosition + (System.nanoTime() - stamp.nanoTime) * 1e-9 * Mixer.RATE;
      now = (written - heard) / Mixer.RATE;
    } else {
      long head = track.getPlaybackHeadPosition() & 0xffffffffL;
      now = (double) (written - head) / Mixer.RATE;
    }
    // Juste après une reprise, la mesure peut être absurde.
    if (now >= 0 && now < 1) latency = latency == 0 ? now : latency + (now - latency) * 0.05;
  }

  void close() {
    run = false;
    track.release();
  }
}
