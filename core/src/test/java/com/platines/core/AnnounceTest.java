package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

public class AnnounceTest {
  private final SessionTest.MemStore store = new SessionTest.MemStore();
  private final Mixer mixer = new Mixer(SessionTest.constant());
  private final float[] out = new float[4410 * 2], cue = new float[4410 * 2];

  private Session session() {
    for (long id = 1; id <= 2; id++)
      store.all.add(
          new Track(id, id + ".mp3", "A" + id, "T" + id, "", 60, 0, 0, 1, 0, 0, "", 0, 0, 0));
    return new Session(mixer, store);
  }

  /** Avec Auto DJ : début et fin de chaque morceau, jamais pendant le fondu ni collés à lui. */
  @Test
  public void eachTrackIsAnnouncedAtBothEndsAwayFromTheFade() {
    Session session = session();
    session.setAuto(true);
    session.setFadeSeconds(8);
    session.enqueue(Side.LEFT, store.all);
    Announce announce = new Announce(mixer, session);
    // Une annonce : {morceau, première seconde, dernière seconde}.
    List<double[]> shown = new ArrayList<>();
    boolean showing = false;
    for (int i = 1; i <= 1150; i++) {
      mixer.render(out, cue, 4410);
      session.tick(0.1);
      Announce.Card card = announce.tick(0.1);
      if (card != null) {
        assertFalse(session.fading(), "Pas d'annonce pendant le fondu");
        assertTrue(card.alpha() > 0 && card.alpha() <= 1);
        if (!showing) shown.add(new double[] {card.track().id(), i / 10.0, 0});
        shown.getLast()[2] = i / 10.0;
      }
      showing = card != null;
    }
    // Le premier fondu va de 52 à 60 s ; le second morceau finit à 112 s.
    double[][] expected = {{1, 2, 10}, {1, 41, 49}, {2, 62, 70}, {2, 93, 101}};
    assertEquals(expected.length, shown.size());
    for (int i = 0; i < expected.length; i++) assertArrayEquals(expected[i], shown.get(i), 0.4);
  }

  /** Quand on mélange à la main et que les deux s'entendent, on n'annonce rien. */
  @Test
  public void nothingIsAnnouncedWhileBothDecksAreHeard() {
    Session session = session();
    mixer.load(mixer.deck(Side.LEFT), store.all.get(0));
    mixer.load(mixer.deck(Side.RIGHT), store.all.get(1));
    mixer.setPlaying(mixer.deck(Side.LEFT), true);
    mixer.setPlaying(mixer.deck(Side.RIGHT), true);
    mixer.setCrossfader(0);
    Announce announce = new Announce(mixer, session);
    for (int i = 0; i < 100; i++) assertNull(announce.tick(0.1));
    session.manualCrossfader(1);
    Announce.Card card = null;
    for (int i = 0; i < 40; i++) card = announce.tick(0.1);
    assertEquals(2, card.track().id());
  }
}
