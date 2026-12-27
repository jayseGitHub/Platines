package com.platines.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Files d'attente gauche/droite, enchaînement automatique et comptage des écoutes. {@link #tick}
 * est appelé régulièrement depuis le même fil que les autres méthodes (l'EDT sur PC).
 */
public final class Session {
  /** Part du morceau qu'il faut avoir atteinte, et part entendue, pour compter « en entier ». */
  static final double REACHED = 0.90, HEARD = 0.75;

  private final Mixer mixer;
  private final Store store;
  private final Map<Side, List<Track>> queues = new EnumMap<>(Side.class);
  private final Map<Side, Long> plays = new EnumMap<>(Side.class);
  // Avis à jour : le Track posé sur une platine date de son chargement.
  private final Map<Long, Integer> thumbs = new HashMap<>();
  private boolean auto;
  // La personne a arrêté la lecture (pause, éjection) : Auto DJ attend qu'elle la relance.
  private boolean held;
  // Fondu automatique repris à la main : côté sortant, qu'Auto DJ laisse finir sans y toucher.
  private Side manualUntilEndOf;
  private double fadeSeconds = 8;
  // Fondu en cours : côté d'arrivée, valeur de départ du crossfader, temps écoulé, durée.
  private Side fadingTo;
  private double fadeFrom, fadeElapsed, fadeLength;
  // Vrai pour le fondu de fin de morceau d'Auto DJ. Le bouton Fondu, lui, garde la platine quittée.
  private boolean ejectAfterFade;
  // Platines qui jouaient à la fermeture : le premier « Lecture » les relance ensemble.
  private final Set<Side> resumeTogether = EnumSet.noneOf(Side.class);
  private final Map<String, String> saved = new HashMap<>();

  public Session(Mixer mixer, Store store) {
    this.mixer = mixer;
    this.store = store;
    for (Side s : Side.values()) queues.put(s, new ArrayList<>());
    reload();
  }

  /** Relit les files depuis la base (après un scan, un import ou une analyse). */
  public void reload() {
    Map<Long, Track> byId = new HashMap<>();
    thumbs.clear();
    for (Track t : store.tracks()) {
      byId.put(t.id(), t);
      thumbs.put(t.id(), t.thumbs());
    }
    for (Side s : Side.values()) {
      List<Track> q = queues.get(s);
      q.clear();
      for (long id : store.queue(s)) if (byId.containsKey(id)) q.add(byId.get(id));
    }
  }

  /** Avis sur le morceau de la platine : 1, -1, ou 0 (sans avis ou platine vide). */
  public int thumbs(Side side) {
    Track t = mixer.deck(side).track();
    return t == null ? 0 : thumbs(t);
  }

  /** Appui sur un pouce (1 ou -1). Réappuyer sur le même retire l'avis. */
  public void vote(Side side, int thumb) {
    Track t = mixer.deck(side).track();
    if (t != null) vote(List.of(t), thumb);
  }

  /** Avis connu sur un morceau : celui donné pendant cette session, sinon celui de la base. */
  public int thumbs(Track t) {
    return thumbs.getOrDefault(t.id(), t.thumbs());
  }

  /**
   * Pouce sur plusieurs morceaux à la fois (la sélection de la liste). Si tous l'ont déjà, on le
   * retire ; sinon tous le prennent.
   */
  public void vote(List<Track> tracks, int thumb) {
    if (tracks.isEmpty()) return;
    int now = tracks.stream().allMatch(t -> thumbs(t) == thumb) ? 0 : thumb;
    for (Track t : tracks) {
      store.setThumbs(t.id(), now);
      thumbs.put(t.id(), now);
    }
  }

  /**
   * Enregistre ce que portent les platines (morceau, position, casque, écoute en cours), le
   * crossfader et Auto DJ. À appeler régulièrement et à la fermeture ; n'écrit que ce qui a changé.
   */
  public void saveState() {
    for (Side s : Side.values()) {
      Deck d = mixer.deck(s);
      Track t = d.track();
      Long play = plays.get(s);
      put(
          "deck." + s.name(),
          t == null
              ? ""
              : String.join(
                  "|",
                  Long.toString(t.id()),
                  Long.toString(d.frame),
                  Long.toString(d.heardFrames),
                  Long.toString(play == null ? -1 : play),
                  Boolean.toString(d.pfl()),
                  Boolean.toString(d.playing() || resumeTogether.contains(s)),
                  Boolean.toString(d.ended())));
    }
    put("crossfader", Double.toString(mixer.crossfader()));
    put("auto", Boolean.toString(auto));
  }

  private void put(String key, String value) {
    if (!value.equals(saved.put(key, value))) store.setSetting(key, value);
  }

  /**
   * Remet les platines comme au dernier {@link #saveState}, à l'arrêt : rien ne joue avant qu'on
   * appuie sur Lecture, Auto DJ compris. Une écoute commencée avant la fermeture continue d'être la
   * même écoute.
   */
  public void restoreState() {
    Map<Long, Track> byId = new HashMap<>();
    for (Track t : store.tracks()) byId.put(t.id(), t);
    for (Side s : Side.values()) {
      String[] p = store.setting("deck." + s.name(), "").split("\\|");
      if (p.length != 7) continue;
      long play = Long.parseLong(p[3]);
      Track t = byId.get(Long.parseLong(p[0]));
      if (t == null) {
        if (play >= 0) store.playFinished(play, false);
        continue;
      }
      Deck d = mixer.deck(s);
      mixer.load(d, t);
      d.setPfl(Boolean.parseBoolean(p[4]));
      d.heardFrames = Long.parseLong(p[2]);
      if (play >= 0) plays.put(s, play);
      if (Boolean.parseBoolean(p[6])) {
        // Le morceau était fini : l'écoute est close, il attend à son début.
        if (play >= 0) store.playFinished(play, d.heardSeconds() >= HEARD * (t.end() - t.start()));
        plays.remove(s);
        d.heardFrames = 0;
        continue;
      }
      mixer.seek(d, (double) Long.parseLong(p[1]) / Mixer.RATE);
      if (Boolean.parseBoolean(p[5])) resumeTogether.add(s);
    }
    mixer.setCrossfader(Double.parseDouble(store.setting("crossfader", "0")));
    auto = Boolean.parseBoolean(store.setting("auto", "false"));
    held = auto;
  }

  public List<Track> queue(Side side) {
    return List.copyOf(queues.get(side));
  }

  public void enqueue(Side side, List<Track> tracks) {
    queues.get(side).addAll(tracks);
    save(side);
  }

  /** Répartit les morceaux un sur deux : le premier à gauche, le suivant à droite. */
  public void split(List<Track> tracks) {
    for (int i = 0; i < tracks.size(); i++)
      queues.get(i % 2 == 0 ? Side.LEFT : Side.RIGHT).add(tracks.get(i));
    save(Side.LEFT);
    save(Side.RIGHT);
  }

  public void remove(Side side, int index) {
    queues.get(side).remove(index);
    save(side);
  }

  public void move(Side side, int from, int to) {
    List<Track> q = queues.get(side);
    if (to < 0 || to >= q.size()) return;
    q.add(to, q.remove(from));
    save(side);
  }

  public void clear(Side side) {
    queues.get(side).clear();
    save(side);
  }

  private void save(Side side) {
    store.saveQueue(side, queues.get(side).stream().map(Track::id).toList());
  }

  public boolean auto() {
    return auto;
  }

  public void setAuto(boolean on) {
    auto = on;
    held = false;
    resumeTogether.clear();
    manualUntilEndOf = null;
  }

  public double fadeSeconds() {
    return fadeSeconds;
  }

  public void setFadeSeconds(double s) {
    fadeSeconds = Math.max(0.5, s);
  }

  public boolean fading() {
    return fadingTo != null;
  }

  /** Mouvement du crossfader à la main : il reprend la main sur un fondu en cours. */
  public void manualCrossfader(double x) {
    if (fadingTo != null && auto && ejectAfterFade) manualUntilEndOf = fadingTo.other();
    fadingTo = null;
    mixer.setCrossfader(x);
    for (Side s : Side.values()) if (audible(s)) held = false;
  }

  /**
   * La platine « en cours », celle que vise un raccourci sans côté (la barre d'espace) : celle qui
   * joue ; si les deux jouent, celle qu'on entend le plus ; si aucune ne joue, celle du côté du
   * crossfader (la gauche au milieu), ou l'autre si la première est vide.
   */
  public Side currentSide() {
    Deck l = mixer.deck(Side.LEFT), r = mixer.deck(Side.RIGHT);
    if (l.playing() != r.playing()) return l.playing() ? Side.LEFT : Side.RIGHT;
    if (l.playing()) {
      double left = l.volume() * Mixer.fadeGain(mixer.crossfader(), Side.LEFT);
      double right = r.volume() * Mixer.fadeGain(mixer.crossfader(), Side.RIGHT);
      return left >= right ? Side.LEFT : Side.RIGHT;
    }
    Side favoured = mixer.crossfader() > 0 ? Side.RIGHT : Side.LEFT;
    if (mixer.deck(favoured).track() == null && mixer.deck(favoured.other()).track() != null)
      return favoured.other();
    return favoured;
  }

  /** La platine joue et le crossfader la laisse passer. */
  private boolean audible(Side side) {
    return mixer.deck(side).playing() && Mixer.fadeGain(mixer.crossfader(), side) > 0.05;
  }

  private void completeFade() {
    Side out = fadingTo.other();
    mixer.setCrossfader(position(fadingTo));
    fadingTo = null;
    if (ejectAfterFade) {
      finishPlay(out);
      mixer.eject(mixer.deck(out));
    }
  }

  private static double position(Side side) {
    return side == Side.LEFT ? -1 : 1;
  }

  /**
   * Charge un morceau. Sur une platine qui joue, le nouveau morceau enchaîne ; sur une platine à
   * l'arrêt, il attend. Charger sur la platine sortante d'un fondu termine d'abord le fondu.
   */
  public void load(Side side, Track track) {
    Deck d = mixer.deck(side);
    resumeTogether.remove(side);
    if (fadingTo == side.other()) completeFade();
    boolean resume = d.playing();
    finishPlay(side);
    if (manualUntilEndOf == side) manualUntilEndOf = null;
    mixer.load(d, track);
    if (resume) mixer.setPlaying(d, true);
  }

  public void loadNext(Side side) {
    List<Track> q = queues.get(side);
    if (q.isEmpty()) return;
    Track t = q.remove(0);
    save(side);
    load(side, t);
  }

  public void eject(Side side) {
    resumeTogether.remove(side);
    if (fadingTo == side.other()) {
      completeFade();
      if (ejectAfterFade) return;
    }
    if (fadingTo == side) {
      fadingTo = null;
      mixer.setCrossfader(position(side.other()));
    }
    Deck d = mixer.deck(side);
    if (d.playing() && !audible(side.other())) held = true;
    finishPlay(side);
    mixer.eject(d);
  }

  public void togglePlay(Side side) {
    Deck d = mixer.deck(side), o = mixer.deck(side.other());
    if (d.track() == null) {
      loadNext(side);
      if (d.track() == null) return;
    }
    if (d.playing()) {
      mixer.setPlaying(d, false);
      // Pendant un fondu, la pause arrête les deux platines et fige le fondu.
      if (fadingTo != null) mixer.setPlaying(o, false);
      if (!audible(side.other())) held = true;
      return;
    }
    // Rejouer un morceau terminé est un nouveau lancement.
    if (d.ended()) {
      finishPlay(side);
      d.heardFrames = 0;
    }
    held = false;
    // Avant le test du crossfader plus bas : l'autre platine doit déjà compter comme en lecture.
    if (resumeTogether.contains(side) && resumeTogether.contains(side.other()))
      mixer.setPlaying(o, true);
    resumeTogether.clear();
    mixer.setPlaying(d, true);
    if (fadingTo != null) mixer.setPlaying(o, true);
    else if (!o.playing() && !d.pfl() && Mixer.fadeGain(mixer.crossfader(), side) < 0.05)
      mixer.setCrossfader(position(side));
  }

  // Les gestes d'une télécommande : écouteurs, écran verrouillé, touches multimédia.

  /** Relance la platine du moment, si rien ne joue. */
  public void play() {
    if (!mixer.deck(Side.LEFT).playing() && !mixer.deck(Side.RIGHT).playing())
      togglePlay(currentSide());
  }

  /** Arrête tout ce qui joue. */
  public void pause() {
    for (Side side : Side.values()) if (mixer.deck(side).playing()) togglePlay(side);
  }

  /** Le morceau suivant de la file, comme le bouton Suivant ; rien si elle est vide. */
  public void next() {
    loadNext(currentSide());
  }

  /** Revient au début du morceau. */
  public void previous() {
    Deck deck = mixer.deck(currentSide());
    if (deck.track() != null) mixer.seek(deck, deck.track().start());
  }

  /** Lance le fondu vers l'autre platine tout de suite, en la chargeant au besoin. */
  public void fadeNow() {
    if (fadingTo != null) return;
    Side from = mixer.crossfader() <= 0 ? Side.LEFT : Side.RIGHT;
    if (!mixer.deck(from).playing() && mixer.deck(from.other()).playing()) from = from.other();
    if (startFade(from.other(), fadeSeconds, false)) {
      held = false;
      resumeTogether.clear();
      manualUntilEndOf = null;
    }
  }

  private boolean startFade(Side to, double length, boolean ejectAfter) {
    Deck next = mixer.deck(to);
    if (next.track() == null || next.ended()) {
      Side source = !queues.get(to).isEmpty() ? to : to.other();
      List<Track> q = queues.get(source);
      if (q.isEmpty()) return false;
      Track t = q.remove(0);
      save(source);
      finishPlay(to);
      mixer.load(next, t);
    }
    mixer.setPlaying(next, true);
    ejectAfterFade = ejectAfter;
    fadingTo = to;
    fadeFrom = mixer.crossfader();
    fadeElapsed = 0;
    fadeLength = length;
    return true;
  }

  public void tick(double dt) {
    for (Side s : Side.values()) {
      Deck d = mixer.deck(s);
      if (!plays.containsKey(s) && d.track() != null && d.heardSeconds() > 0.2)
        plays.put(s, store.playStarted(d.track().id()));
    }
    if (fadingTo != null) {
      if (held) return;
      fadeElapsed += dt;
      double t = Math.min(1, fadeElapsed / fadeLength);
      mixer.setCrossfader(fadeFrom + (position(fadingTo) - fadeFrom) * t);
      if (t >= 1) completeFade();
      return;
    }
    if (!auto || held) return;
    Deck l = mixer.deck(Side.LEFT), r = mixer.deck(Side.RIGHT);
    if (manualUntilEndOf != null) {
      Deck out = mixer.deck(manualUntilEndOf);
      if (out.playing()) return;
      Side to = manualUntilEndOf.other();
      manualUntilEndOf = null;
      if (mixer.deck(to).playing()) {
        startFade(to, 1, true);
        return;
      }
    }
    if (!l.playing() && !r.playing()) {
      // Rien ne joue : on part du côté où est le crossfader, puis de l'autre.
      Side first = mixer.crossfader() > 0 ? Side.RIGHT : Side.LEFT;
      for (Side s : List.of(first, first.other())) {
        Deck d = mixer.deck(s);
        if (d.ended()) {
          finishPlay(s);
          mixer.eject(d);
        }
        if (d.track() == null && !queues.get(s).isEmpty()) loadNext(s);
        if (d.track() != null) {
          mixer.setCrossfader(position(s));
          mixer.setPlaying(d, true);
          return;
        }
      }
      return;
    }
    Side live = l.playing() && (!r.playing() || mixer.crossfader() <= 0) ? Side.LEFT : Side.RIGHT;
    Deck d = mixer.deck(live), o = mixer.deck(live.other());
    if ((o.track() == null || o.ended()) && !queues.get(live.other()).isEmpty())
      loadNext(live.other());
    Track t = d.track();
    if (t == null) return;
    double fade = Math.min(fadeSeconds, (t.end() - t.start()) / 3);
    double remaining = t.end() - d.position();
    if (remaining <= fade) startFade(live.other(), Math.max(0.5, remaining), true);
  }

  /** Clôt le comptage de la platine. */
  public void finishPlay(Side side) {
    Deck d = mixer.deck(side);
    Long id = plays.remove(side);
    Track t = d.track();
    if (id == null || t == null) return;
    double length = t.end() - t.start();
    boolean reached = d.ended() || d.position() - t.start() >= REACHED * length;
    store.playFinished(id, reached && d.heardSeconds() >= HEARD * length);
    d.heardFrames = 0;
  }
}
