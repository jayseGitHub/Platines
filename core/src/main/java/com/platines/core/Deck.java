package com.platines.core;

/** État d'une platine. Modifié sous le moniteur de {@link Mixer}. */
public final class Deck {
  volatile Track track;
  PcmSource source;
  volatile boolean playing;
  volatile boolean ended;
  volatile long frame;
  volatile long heardFrames;
  volatile double volume = 1;
  volatile boolean pfl;
  volatile String route = "";
  float lastGain;
  volatile float levelLeft, levelRight;

  public Track track() {
    return track;
  }

  public boolean playing() {
    return playing;
  }

  public boolean ended() {
    return ended;
  }

  public double position() {
    return (double) frame / Mixer.RATE;
  }

  public double heardSeconds() {
    return (double) heardFrames / Mixer.RATE;
  }

  public double volume() {
    return volume;
  }

  public void setVolume(double v) {
    volume = Math.max(0, Math.min(1, v));
  }

  public boolean pfl() {
    return pfl;
  }

  public void setPfl(boolean on) {
    pfl = on;
  }

  /**
   * Sortie propre à cette platine ; vide = la sortie principale. Survit aux changements de morceau.
   */
  public String route() {
    return route;
  }

  public void setRoute(String route) {
    this.route = route;
  }

  /**
   * Niveau du canal gauche, pour les vu-mètres : crête après le volume de la platine et avant le
   * crossfader, qui redescend seule. 1 = le maximum.
   */
  public float levelLeft() {
    return levelLeft;
  }

  /** Comme {@link #levelLeft}, pour le canal droit. */
  public float levelRight() {
    return levelRight;
  }

  float replayGain() {
    Track t = track;
    return t == null || t.gain() <= 0 ? 1f : (float) Math.min(t.gain(), 4);
  }

  void seekTo(Decoder decoder, double seconds) {
    if (source != null) source.close();
    source = decoder.open(track, seconds);
    frame = Math.round(seconds * Mixer.RATE);
    ended = false;
  }

  void unload() {
    if (source != null) source.close();
    source = null;
    track = null;
    playing = false;
    ended = false;
    frame = 0;
    heardFrames = 0;
    lastGain = 0;
  }

  int pull(float[] dst, int frames) {
    if (!playing || source == null) return 0;
    int got = source.read(dst, frames);
    if (got < 0) {
      playing = false;
      ended = true;
      return 0;
    }
    frame += got;
    return got;
  }
}
