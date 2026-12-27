package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

public class SessionTest {
  /** Source constante à 0,5, de la durée du morceau. */
  static Decoder constant() {
    return (track, from) ->
        new PcmSource() {
          long left = Math.round((track.duration() - from) * Mixer.RATE);

          public int read(float[] dst, int frames) {
            if (left <= 0) return -1;
            int n = (int) Math.min(frames, left);
            java.util.Arrays.fill(dst, 0, n * 2, 0.5f);
            left -= n;
            return n;
          }

          public void close() {}
        };
  }

  static class MemStore implements Store {
    final List<Track> all = new ArrayList<>();
    final Map<Side, List<Long>> queues = new HashMap<>();
    final List<Long> started = new ArrayList<>();
    final List<Boolean> finished = new ArrayList<>();

    public List<Track> tracks() {
      return all;
    }

    public List<Long> queue(Side s) {
      return queues.getOrDefault(s, List.of());
    }

    public void saveQueue(Side s, List<Long> ids) {
      queues.put(s, List.copyOf(ids));
    }

    public List<HistoryEntry> history(int limit, int offset) {
      return List.of();
    }

    public long playStarted(long trackId) {
      started.add(trackId);
      return started.size();
    }

    public void playFinished(long playId, boolean full) {
      finished.add(full);
    }

    public void saveAnalysis(
        long id, double bpm, int keyId, double gain, double start, double end, String analysis) {}

    public byte[] wave(long id) {
      return null;
    }

    public void saveWave(long id, byte[] wave) {}

    public byte[] songMap(long id, double bpm) {
      return null;
    }

    public void saveSongMap(long id, double bpm, byte[] map) {}

    final Map<Long, Lyrics> lyrics = new HashMap<>();

    public Lyrics lyrics(long id) {
      return lyrics.get(id);
    }

    public void saveLyrics(long id, Lyrics found) {
      lyrics.put(id, found);
    }

    public Map<Long, String> lyricsTexts() {
      Map<Long, String> out = new HashMap<>();
      lyrics.forEach(
          (id, found) -> {
            if (!found.failed() && !found.hidden()) out.put(id, found.text());
          });
      return out;
    }

    public java.util.Set<Long> lyricsDone() {
      return lyrics.keySet();
    }

    public void setThumbs(long id, int thumbs) {
      all.replaceAll(
          t ->
              t.id() != id
                  ? t
                  : new Track(
                      id,
                      t.path(),
                      t.artist(),
                      t.title(),
                      t.album(),
                      t.duration(),
                      t.bpm(),
                      t.keyId(),
                      t.gain(),
                      t.soundStart(),
                      t.soundEnd(),
                      t.analysis(),
                      t.starts(),
                      t.fulls(),
                      t.mixxxPlays(),
                      thumbs));
    }

    public int record(long trackId, int level) {
      return 0;
    }

    public void saveRecord(long trackId, int level, int points, int combo) {}

    final Map<String, String> settings = new HashMap<>();

    public String setting(String k, String f) {
      return settings.getOrDefault(k, f);
    }

    public void setSetting(String k, String v) {
      settings.put(k, v);
    }
  }

  /** Ferme et rouvre : même base, nouveau mixer, nouvelle session. */
  private Session reopen(Mixer again) {
    session.saveState();
    Session next = new Session(again, store);
    next.restoreState();
    return next;
  }

  private static void play(Mixer m, Session s, double seconds) {
    float[] o = new float[4410 * 2], c = new float[4410 * 2];
    for (int i = 0; i < Math.round(seconds * 10); i++) {
      m.render(o, c, 4410);
      s.tick(0.1);
    }
  }

  @Test
  public void thumbsOnSeveralTracksToggleTogether() {
    Track a = track(1, 100), b = track(2, 100);
    store.all.add(a);
    store.all.add(b);
    session.vote(List.of(a, b), 1);
    assertEquals(1, session.thumbs(a));
    assertEquals(1, session.thumbs(b));
    session.vote(List.of(a), -1); // a change d'avis
    session.vote(List.of(a, b), 1); // pas tous pareils : tous prennent le pouce
    assertEquals(1, session.thumbs(a));
    assertEquals(1, session.thumbs(b));
    session.vote(List.of(a, b), 1); // tous l'ont : on le retire
    assertEquals(0, session.thumbs(a));
    assertEquals(0, session.thumbs(b));
  }

  @Test
  public void currentSideIsTheOneThatPlays() {
    store.all.add(track(1, 100));
    store.all.add(track(2, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.load(Side.RIGHT, store.all.get(1));
    assertEquals(Side.LEFT, session.currentSide()); // rien ne joue, crossfader au milieu
    mixer.setCrossfader(0.6);
    assertEquals(Side.RIGHT, session.currentSide()); // rien ne joue : le côté du crossfader
    session.togglePlay(Side.LEFT);
    assertEquals(Side.LEFT, session.currentSide()); // une seule joue, même loin du crossfader
  }

  @Test
  public void currentSideIsTheLouderWhenBothPlay() {
    store.all.add(track(1, 100));
    store.all.add(track(2, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.load(Side.RIGHT, store.all.get(1));
    session.togglePlay(Side.LEFT);
    session.togglePlay(Side.RIGHT);
    mixer.setCrossfader(0.5);
    assertEquals(Side.RIGHT, session.currentSide());
    mixer.setCrossfader(-0.5);
    assertEquals(Side.LEFT, session.currentSide());
  }

  @Test
  public void currentSideSkipsAnEmptyDeck() {
    store.all.add(track(1, 100));
    session.load(Side.RIGHT, store.all.get(0));
    mixer.setCrossfader(-1);
    assertEquals(Side.RIGHT, session.currentSide());
  }

  @Test
  public void decksComeBackWhereTheyWere() {
    store.all.add(track(1, 100));
    store.all.add(track(2, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.load(Side.RIGHT, store.all.get(1));
    mixer.seek(mixer.deck(Side.RIGHT), 33);
    mixer.deck(Side.RIGHT).setPfl(true);
    session.togglePlay(Side.LEFT);
    play(mixer, session, 20);
    mixer.setCrossfader(-0.4);
    Mixer again = new Mixer(constant());
    reopen(again);
    assertEquals(1, again.deck(Side.LEFT).track().id());
    assertEquals(20, again.deck(Side.LEFT).position(), 0.2);
    assertEquals(2, again.deck(Side.RIGHT).track().id());
    assertEquals(33, again.deck(Side.RIGHT).position(), 0.2);
    assertTrue(again.deck(Side.RIGHT).pfl());
    assertFalse(again.deck(Side.LEFT).playing());
    assertEquals(-0.4, again.crossfader(), 1e-9);
  }

  @Test
  public void autoDjComesBackOnButWaitsForPlay() {
    store.all.add(track(1, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.setAuto(true);
    Mixer again = new Mixer(constant());
    Session next = reopen(again);
    play(again, next, 3);
    assertTrue(next.auto());
    assertFalse(again.deck(Side.LEFT).playing());
    next.togglePlay(Side.LEFT);
    assertTrue(again.deck(Side.LEFT).playing());
  }

  @Test
  public void aRemotePlaysPausesAndSkips() {
    store.all.add(track(1, 100));
    store.all.add(track(2, 100));
    session.enqueue(Side.LEFT, store.all);
    session.play();
    assertTrue(mixer.deck(Side.LEFT).playing(), "Une platine vide prend sa file");
    session.play();
    assertTrue(mixer.deck(Side.LEFT).playing(), "« Lecture » ne met jamais en pause");
    session.pause();
    assertFalse(mixer.deck(Side.LEFT).playing());
    session.pause();
    assertFalse(mixer.deck(Side.LEFT).playing(), "« Pause » ne relance jamais");
    session.play();
    session.next();
    assertEquals(2, mixer.deck(Side.LEFT).track().id());
    assertTrue(mixer.deck(Side.LEFT).playing());
    session.next(); // file vide : le morceau reste
    assertEquals(2, mixer.deck(Side.LEFT).track().id());
    play(mixer, session, 5);
    session.previous();
    assertEquals(0, mixer.deck(Side.LEFT).position(), 0.05);
  }

  @Test
  public void playRestartsBothDecksThatWerePlaying() {
    store.all.add(track(1, 100));
    store.all.add(track(2, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.load(Side.RIGHT, store.all.get(1));
    mixer.setPlaying(mixer.deck(Side.LEFT), true);
    mixer.setPlaying(mixer.deck(Side.RIGHT), true);
    mixer.setCrossfader(1);
    Mixer again = new Mixer(constant());
    Session next = reopen(again);
    next.saveState(); // refermé sans avoir appuyé sur Lecture
    again = new Mixer(constant());
    next = new Session(again, store);
    next.restoreState();
    next.togglePlay(Side.LEFT);
    assertTrue(again.deck(Side.LEFT).playing());
    assertTrue(again.deck(Side.RIGHT).playing());
    assertEquals(1, again.crossfader(), 1e-9, "Le crossfader ne saute pas");
  }

  @Test
  public void aListenCutByARestartIsStillOneListen() {
    store.all.add(track(1, 100));
    session.load(Side.LEFT, store.all.get(0));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    play(mixer, session, 50);
    Mixer again = new Mixer(constant());
    Session next = reopen(again);
    next.togglePlay(Side.LEFT);
    play(again, next, 49);
    next.finishPlay(Side.LEFT);
    assertEquals(List.of(1L), store.started);
    assertEquals(List.of(true), store.finished);
  }

  @Test
  public void aTrackThatDisappearedLeavesItsDeckEmpty() {
    store.all.add(track(1, 100));
    session.load(Side.LEFT, store.all.get(0));
    session.togglePlay(Side.LEFT);
    mixer.setCrossfader(-1);
    play(mixer, session, 5);
    session.saveState();
    store.all.clear();
    Mixer again = new Mixer(constant());
    new Session(again, store).restoreState();
    assertNull(again.deck(Side.LEFT).track());
    assertEquals(List.of(false), store.finished);
  }

  @Test
  public void aThumbGoesUpDownAndBackToZero() {
    store.all.add(track(1, 100));
    session.load(Side.LEFT, store.all.get(0));
    assertEquals(0, session.thumbs(Side.LEFT));
    session.vote(Side.LEFT, 1);
    assertEquals(1, session.thumbs(Side.LEFT));
    session.vote(Side.LEFT, -1);
    assertEquals(-1, session.thumbs(Side.LEFT));
    assertEquals(-1, store.all.get(0).thumbs());
    session.vote(Side.LEFT, -1);
    assertEquals(0, session.thumbs(Side.LEFT));
    session.vote(Side.RIGHT, 1); // platine vide : rien
  }

  /** Une platine qui joue {@code left} et {@code right}, constants. */
  private static Mixer playing(float left, float right) {
    Mixer m =
        new Mixer(
            (track, from) ->
                new PcmSource() {
                  public int read(float[] dst, int frames) {
                    for (int f = 0; f < frames; f++) {
                      dst[2 * f] = left;
                      dst[2 * f + 1] = right;
                    }
                    return frames;
                  }

                  public void close() {}
                });
    m.load(m.deck(Side.LEFT), track(1, 100));
    m.setPlaying(m.deck(Side.LEFT), true);
    return m;
  }

  @Test
  public void eachChannelHasItsOwnLevel() {
    Mixer m = playing(0.5f, 0f);
    m.render(new float[1024], new float[1024], 512);
    assertEquals(0.5, m.deck(Side.LEFT).levelLeft(), 0.01);
    assertEquals(0, m.deck(Side.LEFT).levelRight(), 1e-6);
  }

  @Test
  public void levelIsMeasuredBeforeTheCrossfader() {
    Mixer m = playing(0.5f, 0.5f);
    m.setCrossfader(1);
    m.render(new float[1024], new float[1024], 512);
    assertEquals(0.5, m.deck(Side.LEFT).levelLeft(), 0.01);
  }

  @Test
  public void aPeakIsStillThereAFewBlocksLater() {
    Mixer m = playing(0.8f, 0.8f);
    float[] out = new float[1024], cue = new float[1024];
    m.render(out, cue, 512);
    m.setPlaying(m.deck(Side.LEFT), false);
    for (int i = 0; i < 3; i++) m.render(out, cue, 512);
    float soon = m.deck(Side.LEFT).levelLeft();
    assertTrue(soon > 0.65 && soon < 0.8, "encore haut : " + soon);
    for (int i = 0; i < 400; i++) m.render(out, cue, 512);
    assertTrue(m.deck(Side.LEFT).levelLeft() < 0.01, "puis retombé");
  }

  @Test
  public void levelsComeBackAfterARestart() {
    mixer.deck(Side.LEFT).setVolume(0.4);
    mixer.setMaster(0.6);
    mixer.setHeadphones(0.3);
    mixer.setHeadMix(0.7);
    session.setFadeSeconds(12);
    Levels.save(store, mixer, session);
    Levels.saveRoute(store, Side.RIGHT, "Bluetooth");
    Mixer again = new Mixer(constant());
    Session other = new Session(again, store);
    Levels.restore(store, again, other);
    assertEquals(0.4, again.deck(Side.LEFT).volume(), 1e-6);
    assertEquals(0.6, again.master(), 1e-6);
    assertEquals(0.3, again.headphones(), 1e-6);
    assertEquals(0.7, again.headMix(), 1e-6);
    assertEquals(12, other.fadeSeconds(), 1e-6);
    assertEquals("Bluetooth", again.deck(Side.RIGHT).route());
  }

  final MemStore store = new MemStore();
  final Mixer mixer = new Mixer(constant());
  final Session session = new Session(mixer, store);
  final float[] out = new float[4410 * 2], cue = new float[4410 * 2];

  static Track track(long id, double seconds) {
    return new Track(id, id + ".mp3", "", "t" + id, "", seconds, 0, 0, 1, 0, seconds, "", 0, 0, 0);
  }

  void run(double seconds) {
    for (int i = 0; i < Math.round(seconds * 10); i++) {
      mixer.render(out, cue, 4410);
      session.tick(0.1);
    }
  }

  @Test
  public void equalPowerCurve() {
    assertEquals(1, Mixer.fadeGain(-1, Side.LEFT), 1e-9);
    assertEquals(0, Mixer.fadeGain(-1, Side.RIGHT), 1e-9);
    double l = Mixer.fadeGain(0, Side.LEFT), r = Mixer.fadeGain(0, Side.RIGHT);
    assertEquals(1, l * l + r * r, 1e-9);
  }

  @Test
  public void splitAlternates() {
    session.split(List.of(track(1, 10), track(2, 10), track(3, 10)));
    assertEquals(List.of(1L, 3L), store.queues.get(Side.LEFT));
    assertEquals(List.of(2L), store.queues.get(Side.RIGHT));
  }

  @Test
  public void queueOrderCanChange() {
    session.enqueue(Side.LEFT, List.of(track(1, 10), track(2, 10)));
    session.move(Side.LEFT, 1, 0);
    assertEquals(List.of(2L, 1L), store.queues.get(Side.LEFT));
  }

  @Test
  public void startedThenStoppedIsPartial() {
    session.load(Side.LEFT, track(1, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    run(10);
    session.eject(Side.LEFT);
    assertEquals(List.of(1L), store.started);
    assertEquals(List.of(false), store.finished);
  }

  @Test
  public void playedToTheEndIsFull() {
    session.load(Side.LEFT, track(1, 20));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    run(22);
    session.eject(Side.LEFT);
    assertEquals(List.of(true), store.finished);
  }

  @Test
  public void seekingToTheEndIsNotFull() {
    session.load(Side.LEFT, track(1, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    run(5);
    mixer.seek(mixer.deck(Side.LEFT), 57);
    run(5);
    session.eject(Side.LEFT);
    assertEquals(List.of(false), store.finished);
  }

  @Test
  public void silentOnMasterIsNotALaunch() {
    session.load(Side.RIGHT, track(1, 20));
    mixer.setCrossfader(-1);
    mixer.deck(Side.RIGHT).setPfl(true);
    session.togglePlay(Side.RIGHT);
    run(5);
    assertTrue(cue[100] > 0.1);
    assertEquals(0f, out[100], 1e-6f);
    assertTrue(store.started.isEmpty());
  }

  @Test
  public void volumeSilencesOneSide() {
    session.load(Side.LEFT, track(1, 20));
    mixer.setCrossfader(-1);
    mixer.deck(Side.LEFT).setVolume(0);
    session.togglePlay(Side.LEFT);
    run(2);
    assertEquals(0f, out[100], 1e-6f);
  }

  @Test
  public void autoStartsAndCrossfadesToTheOtherSide() {
    session.enqueue(Side.LEFT, List.of(track(1, 40)));
    session.enqueue(Side.RIGHT, List.of(track(2, 40)));
    session.setFadeSeconds(8);
    session.setAuto(true);
    run(30);
    assertTrue(mixer.deck(Side.LEFT).playing());
    assertFalse(mixer.deck(Side.RIGHT).playing());
    run(4);
    assertTrue(session.fading());
    assertTrue(mixer.deck(Side.RIGHT).playing());
    run(10);
    assertNull(mixer.deck(Side.LEFT).track());
    assertEquals(1, mixer.crossfader(), 1e-6);
    assertEquals(List.of(true), store.finished);
  }

  @Test
  public void autoBorrowsFromTheOtherQueueWhenOneIsEmpty() {
    session.enqueue(Side.LEFT, List.of(track(1, 30), track(2, 30)));
    session.setFadeSeconds(5);
    session.setAuto(true);
    run(45);
    assertTrue(mixer.deck(Side.RIGHT).playing() || mixer.deck(Side.LEFT).playing());
    assertTrue(store.started.contains(2L));
  }

  @Test
  public void autoDoesNotResumeAPausedDeck() {
    session.enqueue(Side.LEFT, List.of(track(1, 40)));
    session.setAuto(true);
    run(5);
    session.togglePlay(Side.LEFT);
    run(5);
    assertFalse(mixer.deck(Side.LEFT).playing());
  }

  private void nextKeepsPlayingOn(Side side, boolean auto) {
    session.enqueue(side, List.of(track(1, 60), track(2, 60)));
    session.enqueue(side.other(), List.of(track(3, 60)));
    session.loadNext(side);
    session.loadNext(side.other());
    mixer.setCrossfader(side == Side.LEFT ? -1 : 1);
    session.togglePlay(side);
    session.setAuto(auto);
    run(5);
    session.loadNext(side);
    run(3);
    assertEquals(2, mixer.deck(side).track().id());
    assertTrue(mixer.deck(side).playing());
    assertFalse(mixer.deck(side.other()).playing());
    assertEquals(side == Side.LEFT ? -1 : 1, mixer.crossfader(), 1e-9);
  }

  @Test
  public void nextOnTheRightKeepsPlayingTheRight() {
    nextKeepsPlayingOn(Side.RIGHT, true);
  }

  @Test
  public void nextOnTheLeftKeepsPlayingTheLeft() {
    nextKeepsPlayingOn(Side.LEFT, true);
  }

  @Test
  public void nextOnTheRightWithoutAutoDj() {
    nextKeepsPlayingOn(Side.RIGHT, false);
  }

  @Test
  public void nextOnTheLeftWithoutAutoDj() {
    nextKeepsPlayingOn(Side.LEFT, false);
  }

  @Test
  public void ejectingThePlayingDeckStopsEvenWithAutoDj() {
    session.load(Side.LEFT, track(1, 60));
    session.load(Side.RIGHT, track(2, 60));
    mixer.setCrossfader(1);
    session.togglePlay(Side.RIGHT);
    session.setAuto(true);
    run(5);
    session.eject(Side.RIGHT);
    run(3);
    assertFalse(mixer.deck(Side.LEFT).playing());
  }

  @Test
  public void rewindingAPausedDeckDoesNotRestartIt() {
    session.enqueue(Side.LEFT, List.of(track(1, 60)));
    session.setAuto(true);
    run(5);
    session.togglePlay(Side.LEFT);
    mixer.seek(mixer.deck(Side.LEFT), 0);
    run(3);
    assertFalse(mixer.deck(Side.LEFT).playing());
  }

  @Test
  public void crossfaderTouchedDuringAnAutoFadeStaysWhereItWasPut() {
    session.enqueue(Side.LEFT, List.of(track(1, 40)));
    session.enqueue(Side.RIGHT, List.of(track(2, 80)));
    session.setFadeSeconds(8);
    session.setAuto(true);
    run(34);
    assertTrue(session.fading());
    session.manualCrossfader(-0.5);
    run(2);
    assertFalse(session.fading());
    assertEquals(-0.5, mixer.crossfader(), 1e-9);
    // Quand le morceau sortant se termine, le mix va sur celui qui joue encore.
    run(10);
    assertEquals(1, mixer.crossfader(), 1e-6);
    assertTrue(mixer.deck(Side.RIGHT).playing());
  }

  @Test
  public void pausingDuringAFadeFreezesIt() {
    session.load(Side.LEFT, track(1, 60));
    session.load(Side.RIGHT, track(2, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.setFadeSeconds(10);
    session.fadeNow();
    run(3);
    session.togglePlay(Side.RIGHT);
    double frozen = mixer.crossfader();
    run(15);
    assertFalse(mixer.deck(Side.LEFT).playing());
    assertFalse(mixer.deck(Side.RIGHT).playing());
    assertEquals(frozen, mixer.crossfader(), 1e-9);
    session.togglePlay(Side.RIGHT);
    run(10);
    assertEquals(1, mixer.crossfader(), 1e-6);
    assertEquals(1, mixer.deck(Side.LEFT).track().id());
    assertTrue(mixer.deck(Side.RIGHT).playing());
  }

  @Test
  public void nextOnTheOutgoingDeckFinishesTheFade() {
    session.enqueue(Side.LEFT, List.of(track(3, 60)));
    session.load(Side.LEFT, track(1, 60));
    session.load(Side.RIGHT, track(2, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.fadeNow();
    run(3);
    session.loadNext(Side.LEFT);
    assertFalse(session.fading());
    assertEquals(1, mixer.crossfader(), 1e-9);
    assertEquals(3, mixer.deck(Side.LEFT).track().id());
    assertTrue(mixer.deck(Side.LEFT).playing());
    assertTrue(mixer.deck(Side.RIGHT).playing());
  }

  @Test
  public void ejectingTheIncomingDeckReturnsToTheOutgoingOne() {
    session.load(Side.LEFT, track(1, 60));
    session.load(Side.RIGHT, track(2, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.fadeNow();
    run(3);
    session.eject(Side.RIGHT);
    assertFalse(session.fading());
    assertEquals(-1, mixer.crossfader(), 1e-9);
    assertTrue(mixer.deck(Side.LEFT).playing());
  }

  @Test
  public void playOnADeckTheCrossfaderHidesBringsTheCrossfaderOver() {
    session.load(Side.RIGHT, track(1, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.RIGHT);
    assertEquals(1, mixer.crossfader(), 1e-9);
  }

  @Test
  public void aDeckWithItsOwnOutputLeavesTheMainMix() {
    float[] own = new float[out.length], other = new float[out.length];
    session.load(Side.RIGHT, track(1, 20));
    mixer.deck(Side.RIGHT).setRoute("Bluetooth");
    session.togglePlay(Side.RIGHT);
    mixer.setCrossfader(1);
    for (int i = 0; i < 5; i++) {
      mixer.render(out, cue, other, own, 4410);
      session.tick(0.1);
    }
    assertEquals(0f, out[100], 1e-6f);
    assertEquals(0f, other[100], 1e-6f);
    assertTrue(own[100] > 0.1);
    assertEquals(List.of(1L), store.started);
  }

  /** Gauche joue le morceau 1, droite tient le 2, le 3 attend dans la file gauche. */
  private void fonduToTheRight(boolean auto, double leftSeconds, double rightSeconds) {
    session.load(Side.LEFT, track(1, leftSeconds));
    session.load(Side.RIGHT, track(2, rightSeconds));
    session.enqueue(Side.LEFT, List.of(track(3, 120)));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.setAuto(auto);
    session.setFadeSeconds(4);
    run(3);
    session.fadeNow();
    run(6);
    assertFalse(session.fading());
    assertEquals(1, mixer.crossfader(), 1e-6);
  }

  @Test
  public void fonduKeepsTheTrackYouLeave() {
    fonduToTheRight(false, 120, 120);
    assertEquals(1, mixer.deck(Side.LEFT).track().id());
    assertTrue(mixer.deck(Side.LEFT).playing());
    assertEquals(1, session.queue(Side.LEFT).size());
  }

  @Test
  public void fonduKeepsTheTrackYouLeaveWithAutoDj() {
    fonduToTheRight(true, 120, 120);
    run(20);
    assertEquals(1, mixer.deck(Side.LEFT).track().id());
    assertTrue(mixer.deck(Side.LEFT).playing());
    assertEquals(1, session.queue(Side.LEFT).size());
  }

  @Test
  public void youCanFadeBackAndForth() {
    fonduToTheRight(true, 120, 120);
    session.fadeNow();
    run(6);
    assertEquals(-1, mixer.crossfader(), 1e-6);
    assertEquals(1, mixer.deck(Side.LEFT).track().id());
    assertEquals(2, mixer.deck(Side.RIGHT).track().id());
    session.fadeNow();
    run(6);
    assertEquals(1, mixer.crossfader(), 1e-6);
    assertEquals(1, mixer.deck(Side.LEFT).track().id());
    assertEquals(2, mixer.deck(Side.RIGHT).track().id());
  }

  @Test
  public void theTrackYouLeftCanBePausedAndComesBackWhereItWas() {
    fonduToTheRight(true, 120, 120);
    session.togglePlay(Side.LEFT);
    double where = mixer.deck(Side.LEFT).position();
    run(15);
    assertFalse(mixer.deck(Side.LEFT).playing());
    assertTrue(mixer.deck(Side.RIGHT).playing());
    assertEquals(where, mixer.deck(Side.LEFT).position(), 1e-6);
    session.fadeNow();
    run(2);
    assertTrue(mixer.deck(Side.LEFT).playing());
    assertEquals(where + 2, mixer.deck(Side.LEFT).position(), 0.2);
  }

  @Test
  public void pausingWhatYouHearIsNotOverruledByTheSilentDeck() {
    fonduToTheRight(true, 40, 120);
    session.togglePlay(Side.RIGHT);
    run(60);
    assertFalse(mixer.deck(Side.RIGHT).playing());
    assertEquals(1, mixer.crossfader(), 1e-6);
  }

  @Test
  public void ejectingWhatYouHearIsNotOverruledByTheSilentDeck() {
    fonduToTheRight(true, 40, 120);
    session.eject(Side.RIGHT);
    run(60);
    assertNull(mixer.deck(Side.RIGHT).track());
    assertEquals(1, mixer.crossfader(), 1e-6);
  }

  @Test
  public void autoDjLoadsTheNextOneOnceTheTrackYouLeftIsOver() {
    fonduToTheRight(true, 25, 120);
    run(25);
    assertEquals(3, mixer.deck(Side.LEFT).track().id());
    assertFalse(mixer.deck(Side.LEFT).playing());
  }

  @Test
  public void grabbingAFonduByHandDoesNotBlockAutoDj() {
    session.load(Side.LEFT, track(1, 200));
    session.load(Side.RIGHT, track(2, 40));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.setAuto(true);
    session.setFadeSeconds(4);
    session.fadeNow();
    run(2);
    session.manualCrossfader(1);
    run(44);
    assertEquals(-1, mixer.crossfader(), 1e-6);
    assertTrue(mixer.deck(Side.LEFT).playing());
  }

  @Test
  public void touchingTheCrossfaderCancelsTheFade() {
    session.load(Side.LEFT, track(1, 60));
    session.load(Side.RIGHT, track(2, 60));
    mixer.setCrossfader(-1);
    session.togglePlay(Side.LEFT);
    session.fadeNow();
    run(2);
    session.manualCrossfader(-0.5);
    run(10);
    assertEquals(-0.5, mixer.crossfader(), 1e-9);
    assertNotNull(mixer.deck(Side.LEFT).track());
  }

  @Test
  public void coreStaysAndroidFriendly() throws IOException {
    try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
      for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        String code = Files.readString(p);
        for (String banned : List.of("javax.sound", "java.awt", "javax.swing", "java.sql"))
          assertFalse(code.contains("import " + banned), p + " utilise " + banned);
      }
    }
  }
}
