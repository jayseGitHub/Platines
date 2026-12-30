package com.platines.desktop;

import com.platines.core.Decoder;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Track;

/**
 * Lit un morceau depuis son fichier d'origine, ou depuis ses quatre pistes quand une vue le
 * demande. Passe de l'un à l'autre en cours de lecture sans trou : le nouveau flux s'ouvre un peu
 * en arrière, se cale sur ce qu'on vient d'entendre, puis prend la place en un fondu d'un tampon.
 * Le calage compte : dans un OGG Vorbis, ffmpeg saute parfois à plus de 100 ms de l'endroit
 * demandé.
 */
public final class StemDecoder implements Decoder {
  /** Un flux qui dit ce qu'il a d'avance. Celui des pistes a huit canaux, les autres deux. */
  interface Feed extends PcmSource {
    /** Les trames prêtes à lire. */
    int available();

    /** Plus rien ne viendra que ce qui est prêt. */
    boolean ended();

    /** Comme {@link #read}, sans avancer. */
    int peek(float[] dst, int frames);
  }

  interface Opener {
    Feed open(Track track, double fromSeconds, boolean stems);
  }

  // Un volume met 10 ms à changer : d'un coup, on entendrait un clic.
  private static final float STEP = 1f / (Mixer.RATE / 100);
  private static final int STEM_CHANNELS = StemMix.LANES * 2;
  // Pour caler : on cherche les 93 ms qu'on vient d'entendre, à 186 ms près, d'abord à gros grain.
  private static final int HEARD = 4096, REACH = 8192, GRAIN = 8;
  // Le nouveau flux s'ouvre d'autant en arrière.
  private static final int BEHIND = HEARD + REACH;

  private final Opener opener;
  private final StemMix mix;

  public StemDecoder(Ffmpeg original, StemMix mix) {
    this(
        (track, from, stems) ->
            stems ? Ffmpeg.stems(Stems.file(track.id()), from) : original.open(track, from),
        mix);
  }

  StemDecoder(Opener opener, StemMix mix) {
    this.opener = opener;
    this.mix = mix;
  }

  @Override
  public PcmSource open(Track track, double fromSeconds) {
    return new Source(track, fromSeconds);
  }

  private final class Source implements PcmSource {
    private final Track track;
    private final double from;
    private final float[] applied = new float[StemMix.LANES];
    private Feed current, next;
    private boolean stems;
    // L'autre flux n'a pas voulu se lire : on ne change plus, plutôt que de le rouvrir sans fin.
    private boolean broken;
    // En trames depuis « from » : ce qui a été lu, et où en est le flux qu'on prépare.
    private long position, nextPosition;
    private float[] eight = new float[0], other = new float[0];
    // Les derniers instants entendus, en mono, avant les volumes.
    private final float[] heard = new float[HEARD];
    private int heardCount;

    Source(Track track, double from) {
      this.track = track;
      this.from = from;
      stems = mix.plays(track.id());
      System.arraycopy(mix.gains(), 0, applied, 0, applied.length);
      current = opener.open(track, from, stems);
    }

    @Override
    public int read(float[] dst, int frames) {
      prepare();
      if (next != null && catchUp(frames)) return swap(dst, frames);
      int got = pull(current, stems, dst, frames);
      if (got > 0) {
        position += got;
        remember(dst, got);
      } else if (got < 0 && stems && position == 0) {
        // Fichier des pistes illisible : on revient à l'original au lieu de finir le morceau.
        broken = true;
        current.close();
        current = opener.open(track, from, false);
        stems = false;
        return 0;
      }
      return got;
    }

    // Ce que joue le flux en cours, sans les volumes des lignes : de quoi reconnaître l'endroit.
    private void remember(float[] dst, int got) {
      for (int i = Math.max(0, got - HEARD); i < got; i++) {
        float value = stems ? mono(eight, i, STEM_CHANNELS) : dst[2 * i] + dst[2 * i + 1];
        heard[heardCount++ % HEARD] = value;
      }
    }

    private static float mono(float[] frames, int i, int channels) {
      float sum = 0;
      for (int c = 0; c < channels; c++) sum += frames[i * channels + c];
      return sum;
    }

    /** Ouvre, ou abandonne, le flux de l'autre sorte. */
    private void prepare() {
      if (broken) return;
      boolean want = mix.plays(track.id());
      if (next != null && want == stems) drop();
      if (next == null && want != stems) {
        nextPosition = Math.max(0, position - BEHIND);
        next = opener.open(track, from + (double) nextPosition / Mixer.RATE, want);
      }
    }

    /** Vrai quand le nouveau flux a assez d'avance pour se caler et prendre la suite. */
    private boolean catchUp(int frames) {
      // Ce qui est trop vieux pour servir au calage est jeté à mesure.
      skip(position - nextPosition - BEHIND, frames);
      long lag = position - nextPosition;
      long needed = lag + (canAlign(lag) ? REACH : 0) + frames;
      if (next.available() >= needed) return true;
      if (next.ended()) {
        broken = true;
        drop();
      }
      return false;
    }

    private boolean canAlign(long lag) {
      return lag >= BEHIND && heardCount >= HEARD;
    }

    private void skip(long count, int atOnce) {
      int channels = stems ? 2 : STEM_CHANNELS;
      while (count > 0 && next.available() > 0) {
        int step = (int) Math.min(Math.min(count, next.available()), atOnce);
        if (other.length < step * channels) other = new float[step * channels];
        int got = next.read(other, step);
        if (got <= 0) return;
        nextPosition += got;
        count -= got;
      }
    }

    private int swap(float[] dst, int frames) {
      int got = pull(current, stems, dst, frames);
      if (got <= 0) return got;
      long lag = position - nextPosition;
      skip(canAlign(lag) ? align((int) lag) : lag, frames);
      // Le nouveau flux part aux volumes voulus : le fondu suffit.
      System.arraycopy(mix.gains(), 0, applied, 0, applied.length);
      float[] incoming = new float[got * 2];
      pull(next, !stems, incoming, got);
      for (int i = 0; i < got; i++) {
        float t = (i + 1f) / got;
        dst[2 * i] += (incoming[2 * i] - dst[2 * i]) * t;
        dst[2 * i + 1] += (incoming[2 * i + 1] - dst[2 * i + 1]) * t;
      }
      current.close();
      current = next;
      next = null;
      stems = !stems;
      position += got;
      heardCount = 0;
      return got;
    }

    /**
     * Où, dans le nouveau flux, finit ce qu'on vient d'entendre : le nombre de trames à passer.
     * {@code expected} s'il n'y a rien de reconnaissable.
     */
    private int align(int expected) {
      int channels = stems ? 2 : STEM_CHANNELS;
      int length = expected + REACH;
      float[] raw = new float[length * channels];
      length = next.peek(raw, length);
      float[] ahead = new float[Math.max(0, length)];
      for (int i = 0; i < ahead.length; i++) ahead[i] = mono(raw, i, channels);
      float[] last = new float[HEARD];
      for (int i = 0; i < HEARD; i++) last[i] = heard[(heardCount + i) % HEARD];

      int lowest = Math.max(0, expected - REACH - HEARD);
      int highest = Math.min(ahead.length, expected + REACH) - HEARD;
      // À gros grain : des moyennes de huit trames, tirées de cumuls, tous les quatre.
      double[] sums = new double[ahead.length + 1];
      for (int i = 0; i < ahead.length; i++) sums[i + 1] = sums[i] + ahead[i];
      double[] seen = new double[HEARD / GRAIN];
      for (int i = 0; i < HEARD; i++) seen[i / GRAIN] += last[i];
      int rough = -1;
      double best = 0;
      for (int start = lowest; start <= highest; start += GRAIN / 2) {
        double both = 0, one = 0, two = 0;
        for (int i = 0; i < seen.length; i++) {
          double x = seen[i], y = sums[start + (i + 1) * GRAIN] - sums[start + i * GRAIN];
          both += x * y;
          one += x * x;
          two += y * y;
        }
        // À ressemblance égale, le plus près de l'endroit attendu.
        double score =
            one > 0 && two > 0
                ? both
                    / Math.sqrt(one * two)
                    * (1 - 0.1 * Math.abs(start + HEARD - expected) / REACH)
                : 0;
        if (score > best) {
          best = score;
          rough = start;
        }
      }
      if (rough < 0 || best < 0.4) return expected;
      // Puis à la trame près.
      int found = rough;
      best = 0;
      for (int start = Math.max(lowest, rough - GRAIN);
          start <= Math.min(highest, rough + GRAIN);
          start++) {
        double both = 0, one = 0, two = 0;
        for (int i = 0; i < HEARD; i++) {
          double x = last[i], y = ahead[start + i];
          both += x * y;
          one += x * x;
          two += y * y;
        }
        double score = one > 0 && two > 0 ? both / Math.sqrt(one * two) : 0;
        if (score > best) {
          best = score;
          found = start;
        }
      }
      return found + HEARD;
    }

    private int pull(Feed feed, boolean fromStems, float[] dst, int frames) {
      if (!fromStems) return feed.read(dst, frames);
      if (eight.length < frames * STEM_CHANNELS) eight = new float[frames * STEM_CHANNELS];
      int got = feed.read(eight, frames);
      float[] wanted = mix.gains();
      for (int i = 0; i < got; i++) {
        float left = 0, right = 0;
        for (int lane = 0; lane < StemMix.LANES; lane++) {
          float gain = applied[lane];
          gain += Math.max(-STEP, Math.min(STEP, wanted[lane] - gain));
          applied[lane] = gain;
          left += gain * eight[i * STEM_CHANNELS + 2 * lane];
          right += gain * eight[i * STEM_CHANNELS + 2 * lane + 1];
        }
        dst[2 * i] = left;
        dst[2 * i + 1] = right;
      }
      return got;
    }

    private void drop() {
      next.close();
      next = null;
    }

    @Override
    public void close() {
      current.close();
      if (next != null) drop();
    }
  }
}
