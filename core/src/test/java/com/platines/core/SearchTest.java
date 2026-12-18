package com.platines.core;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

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
    assertTrue("titre et paroles mêlés", finds("ete lampadaire"));
    assertFalse("seulement au début d'un mot", finds("padaire"));
    assertFalse("les heures ne sont pas des paroles", finds("12.0"));
    assertFalse("trop court pour les paroles", finds("un"));
  }

  @Test
  public void aFailedTranscriptionChangesNothing() {
    store.saveLyrics(1, Lyrics.FAILED);
    assertTrue(finds("titre"));
    assertFalse(finds("lampadaire"));
  }
}
