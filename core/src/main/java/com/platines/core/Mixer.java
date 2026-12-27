package com.platines.core;

/**
 * Deux platines, un crossfader, une sortie principale et une sortie casque. {@link #render} est
 * appelé par le fil audio ; tout le reste par l'interface. L'état est protégé par le moniteur.
 */
public final class Mixer {
  public static final int RATE = 44100;

  private final Decoder decoder;
  private final Deck left = new Deck();
  private final Deck right = new Deck();
  private final Deck preview = new Deck();
  private double crossfader; // -1 = gauche, +1 = droite
  private double master = 0.8, headphones = 0.8, headMix;
  private float[] scratch = new float[0];

  public Mixer(Decoder decoder) {
    this.decoder = decoder;
  }

  public Deck deck(Side side) {
    return side == Side.LEFT ? left : right;
  }

  /** Préécoute d'un morceau de la liste : ne sort que dans le casque. */
  public Deck preview() {
    return preview;
  }

  /** Vrai si une platine ou la préécoute joue. */
  public synchronized boolean sounding() {
    return deck(Side.LEFT).playing() || deck(Side.RIGHT).playing() || preview.playing();
  }

  public synchronized double crossfader() {
    return crossfader;
  }

  public synchronized void setCrossfader(double x) {
    crossfader = Math.max(-1, Math.min(1, x));
  }

  public synchronized double master() {
    return master;
  }

  public synchronized void setMaster(double v) {
    master = v;
  }

  public synchronized double headphones() {
    return headphones;
  }

  public synchronized void setHeadphones(double v) {
    headphones = v;
  }

  public synchronized double headMix() {
    return headMix;
  }

  /** 0 = le casque n'entend que les platines cochées, 1 = il n'entend que la sortie principale. */
  public synchronized void setHeadMix(double v) {
    headMix = v;
  }

  /** Gain du crossfader pour un côté, courbe à puissance constante. */
  public static double fadeGain(double crossfader, Side side) {
    double t = (crossfader + 1) / 2;
    if (side == Side.LEFT) t = 1 - t;
    return t <= 0 ? 0 : Math.sin(t * Math.PI / 2);
  }

  public synchronized void load(Deck deck, Track track) {
    deck.unload();
    deck.track = track;
    deck.seekTo(decoder, track.start());
  }

  public synchronized void eject(Deck deck) {
    deck.unload();
  }

  public synchronized void seek(Deck deck, double seconds) {
    if (deck.track == null) return;
    deck.seekTo(decoder, Math.max(0, Math.min(seconds, deck.track.duration())));
  }

  public synchronized void setPlaying(Deck deck, boolean playing) {
    if (deck.track == null) return;
    if (playing && deck.ended) deck.seekTo(decoder, deck.track.start());
    deck.playing = playing;
  }

  /** Remplit {@code out} et {@code cue} (stéréo entrelacée) avec {@code frames} trames. */
  public synchronized void render(float[] out, float[] cue, int frames) {
    render(out, cue, null, null, frames);
  }

  /**
   * Comme {@link #render(float[], float[], int)}, mais une platine qui a une sortie à elle ({@link
   * Deck#route}) est écrite dans {@code left} ou {@code right} au lieu de {@code out}.
   */
  public synchronized void render(
      float[] out, float[] cue, float[] left, float[] right, int frames) {
    int n = frames * 2;
    if (scratch.length < n) scratch = new float[n];
    java.util.Arrays.fill(out, 0, n, 0f);
    java.util.Arrays.fill(cue, 0, n, 0f);
    if (left != null) java.util.Arrays.fill(left, 0, n, 0f);
    if (right != null) java.util.Arrays.fill(right, 0, n, 0f);
    for (Side side : Side.values()) {
      Deck d = deck(side);
      float[] own = side == Side.LEFT ? left : right;
      double onAir = d.volume * fadeGain(crossfader, side);
      int got = d.pull(scratch, frames);
      if (got > 0 && onAir * master > 0.02) d.heardFrames += got;
      mix(d, got, frames, onAir, own != null && !d.route.isEmpty() ? own : out, cue);
    }
    for (int i = 0; i < n; i++) {
      out[i] = clip((float) (out[i] * master));
      // « Le public » pour le casque : tout ce qui sort, quelle que soit la sortie.
      float audience = out[i];
      if (left != null) audience += left[i] = clip((float) (left[i] * master));
      if (right != null) audience += right[i] = clip((float) (right[i] * master));
      cue[i] = (float) (cue[i] * (1 - headMix) + audience * headMix);
    }
    int got = preview.pull(scratch, frames);
    float g = preview.replayGain();
    for (int i = 0; i < got * 2; i++) cue[i] += scratch[i] * g;
    for (int i = 0; i < n; i++) cue[i] = clip((float) (cue[i] * headphones));
  }

  private void mix(Deck d, int got, int frames, double onAir, float[] out, float[] cue) {
    // Rampe de gain sur le bloc : pas de clic quand un curseur bouge.
    float from = d.lastGain, to = (float) (onAir * d.replayGain());
    float pfl = d.pfl ? d.replayGain() : 0f;
    float peakLeft = 0, peakRight = 0;
    for (int f = 0; f < got; f++) {
      float g = from + (to - from) * f / frames;
      float l = scratch[2 * f], r = scratch[2 * f + 1];
      out[2 * f] += l * g;
      out[2 * f + 1] += r * g;
      cue[2 * f] += l * pfl;
      cue[2 * f + 1] += r * pfl;
      peakLeft = Math.max(peakLeft, Math.abs(l));
      peakRight = Math.max(peakRight, Math.abs(r));
    }
    d.lastGain = to;
    // Avant le crossfader : on voit aussi le niveau d'une platine qu'on prépare. La descente
    // (20 dB/s) se fait ici, sinon l'interface raterait les crêtes entre deux images.
    float meter = (float) d.volume * d.replayGain();
    float fall = (float) Math.pow(10, -(double) frames / RATE);
    d.levelLeft = Math.max(peakLeft * meter, d.levelLeft * fall);
    d.levelRight = Math.max(peakRight * meter, d.levelRight * fall);
  }

  /** Limiteur doux : transparent sous 0,9, ne dépasse jamais 1. */
  static float clip(float x) {
    float a = Math.abs(x);
    if (a <= 0.9f) return x;
    float y = 0.9f + 0.1f * (float) Math.tanh((a - 0.9f) / 0.1f);
    return x < 0 ? -y : y;
  }
}
