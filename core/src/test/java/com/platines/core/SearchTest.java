package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Paroles inventées pour l'essai. */
public class SearchTest {
  private final SessionTest.MemStore store = new SessionTest.MemStore();
  private final Track track =
      new Track(1, "a.mp3", "Été", "Le titre", "", 100, 0, 0, 1, 0, 100, "", 0, 0, 0);

  private boolean finds(String typed) {
    Search search = new Search(store);
    search.refresh();
    return search.matching(typed).test(track);
  }

  @Test
  public void findsTheTagsAsBefore() {
    assertTrue(finds(""));
    assertTrue(finds("ete itr"));
    assertFalse(finds("lampadaire"));
  }

  @Test
  public void findsAlsoTheWordsThatAreSung() {
    store.saveLyrics(
        1,
        new Lyrics(
            false,
            List.of(
                new Lyrics.Line(12, 14, "J'allume un lampadaire"),
                new Lyrics.Line(20, 22, "près de la rivière"))));
    assertTrue(finds("lampadaire"));
    assertTrue(finds("j'allume riviere"));
    assertTrue(finds("ete lampadaire"), "titre et paroles mêlés");
    assertFalse(finds("padaire"), "seulement au début d'un mot");
    assertFalse(finds("12.0"), "les heures ne sont pas des paroles");
    assertFalse(finds("un"), "trop court pour les paroles");
  }

  @Test
  public void aFailedTranscriptionChangesNothing() {
    store.saveLyrics(1, Lyrics.FAILED);
    assertTrue(finds("titre"));
    assertFalse(finds("lampadaire"));
  }
}
