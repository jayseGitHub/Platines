package com.platines.core.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

public class GameTest {
  private final Score score = new Score();

  private Game game() {
    List<SongMap.Note> notes = new ArrayList<>();
    for (int i = 1; i <= 40; i++) notes.add(new SongMap.Note(i, i % 4));
    return new Game(notes, score);
  }

  @Test
  public void judgesHitsAndMisses() {
    Game game = game();
    assertNull(game.press(1, 0.5), "Trop tôt");
    assertNull(game.press(3, 1), "Mauvaise piste");
    assertEquals(Game.Verdict.PERFECT, game.press(1, 1.03));
    assertNull(game.press(1, 1.03), "Déjà frappée");
    assertEquals(Game.Verdict.GOOD, game.press(2, 1.9));
    assertNull(game.advance(2.5, 0, false));
    assertEquals(Game.Verdict.MISS, game.advance(3.2, 0, false));
    assertEquals(150, score.points());
    assertEquals(0, score.combo());
    assertEquals(2, score.best());
    assertEquals(1, score.missed());
  }

  @Test
  public void lateTapsStillCount() {
    Game game = game();
    assertNull(game.advance(1.2, 0.1, false), "Pas encore manquée");
    assertEquals(Game.Verdict.PERFECT, game.press(1, 1.2 - 0.18));
  }

  @Test
  public void jumpingCountsNothing() {
    Game game = game();
    game.jump(20.5);
    assertNull(game.advance(20.6, 0, false));
    assertEquals(0, score.missed());
    assertEquals(Game.Verdict.PERFECT, game.press(21 % 4, 21));
    // Retour en arrière : la note se rejoue.
    game.jump(20.5);
    assertEquals(Game.Verdict.PERFECT, game.press(21 % 4, 21));
  }

  @Test
  public void playsAloneAndMultiplies() {
    Game game = game();
    game.advance(10, 0, true);
    assertEquals(10, score.combo());
    assertEquals(2, score.multiplier());
    assertEquals(9 * 100 + 200, score.points());
    score.restart();
    assertEquals(0, score.points());
  }

  @Test
  public void holdsPayForTheTimeHeld() {
    List<SongMap.Note> notes =
        List.of(new SongMap.Note(1, 0, 2), new SongMap.Note(1, 1, 2), new SongMap.Note(2, 2));
    Game game = new Game(notes, score);
    game.press(0, 1);
    game.press(1, 1);
    assertEquals(0, game.holding(0));
    // Une autre piste se joue pendant qu'on tient.
    game.advance(2, 0, false);
    assertEquals(Game.Verdict.PERFECT, game.press(2, 2));
    game.release(1, 2);
    assertTrue(game.dropped(1), "Lâchée trop tôt");
    assertEquals(300 + 100, score.points());
    game.advance(3.01, 0, false);
    assertEquals(-1, game.holding(0));
    assertFalse(game.dropped(0));
    assertEquals(400 + 200, score.points());
    game.release(0, 3.02);
    assertEquals(600, score.points(), "Déjà payée");
  }

  @Test
  public void releasingJustBeforeTheEndIsWhole() {
    Game game = new Game(List.of(new SongMap.Note(1, 3, 1)), score);
    game.press(3, 1);
    game.release(3, 1.9);
    assertFalse(game.dropped(0));
    assertEquals(200, score.points());
  }

  @Test
  public void autoplayHoldsToTheEnd() {
    Game game = new Game(List.of(new SongMap.Note(1, 0, 2)), score);
    game.advance(1.1, 0, true);
    assertEquals(0, game.holding(0));
    game.advance(3, 0, true);
    assertEquals(300, score.points());
  }

  @Test
  public void reportsHowLateTheTapsAre() {
    Game game = game();
    for (int i = 1; i <= 19; i++) game.press(i % 4, i + 0.07);
    assertEquals(0, score.drift(), 0, "Trop peu pour conclure");
    game.press(0, 20.07);
    assertEquals(0.07, score.drift(), 1e-9);
    score.forgetDrift();
    assertEquals(0, score.drift(), 0);
  }

  @Test
  public void clockSmoothsAndSpotsJumps() {
    GameClock clock = new GameClock();
    assertTrue(clock.update(10, true, 0));
    // La position n'a pas encore bougé : le temps avance quand même.
    assertFalse(clock.update(10, true, 20_000_000));
    assertEquals(10.02, clock.time(), 0.003);
    assertEquals(clock.time() + 0.01, clock.at(30_000_000), 1e-9);
    assertFalse(clock.update(10.02, false, 40_000_000), "En pause");
    double still = clock.time();
    // Le retard estimé oscille : l'image, elle, ne doit pas trembler.
    assertFalse(clock.update(10.035, false, 60_000_000));
    assertFalse(clock.update(10.005, false, 80_000_000));
    assertEquals(still, clock.time(), 0);
    assertTrue(clock.update(60, true, 60_000_000), "Saut");
    assertEquals(60, clock.time(), 0);
    clock.restart();
    assertTrue(clock.update(60.02, true, 80_000_000));
  }
}
