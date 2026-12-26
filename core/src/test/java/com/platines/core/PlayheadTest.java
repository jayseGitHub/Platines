package com.platines.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlayheadTest {
  private static final long MS = 1_000_000;

  @Test
  void movesBetweenTwoBuffersAndNeverGoesBack() {
    Playhead head = new Playhead();
    assertEquals(10, head.at(10, true, 1000 * MS), 1e-9);
    assertEquals(10.03, head.at(10, true, 1030 * MS), 1e-9);
    // Le moteur arrive un peu en retard sur l'estimation : pas de recul.
    assertEquals(10.03, head.at(10.02, true, 1031 * MS), 1e-9);
    // Sans nouvelle du moteur, on n'avance pas de plus d'un dixième de seconde.
    assertEquals(10.12, head.at(10.02, true, 2000 * MS), 1e-9);
  }

  @Test
  void doesNotHopWhenPlayingResumes() {
    Playhead head = new Playhead();
    head.at(5, false, 1000 * MS);
    assertEquals(5, head.at(5, true, 31000 * MS), 1e-9);
    assertEquals(5.02, head.at(5, true, 31020 * MS), 1e-9);
  }

  @Test
  void followsAJumpAndAPause() {
    Playhead head = new Playhead();
    head.at(60, true, 1000 * MS);
    assertEquals(5, head.at(5, true, 1010 * MS), 1e-9);
    assertEquals(5, head.at(5, false, 1500 * MS), 1e-9);
  }
}
