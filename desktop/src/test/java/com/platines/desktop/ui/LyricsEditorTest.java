package com.platines.desktop.ui;

import static org.junit.Assert.*;

import com.platines.core.Decoder;
import com.platines.core.Lyrics;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** La fenêtre des paroles sans l'ouvrir : on appuie sur ses boutons. Paroles inventées. */
public class LyricsEditorTest {
  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  private static final Decoder SILENCE =
      (track, from) ->
          new PcmSource() {
            public int read(float[] dst, int frames) {
              java.util.Arrays.fill(dst, 0, frames * 2, 0f);
              return frames;
            }

            public void close() {}
          };

  private static Track track(long id) {
    return new Track(id, id + ".mp3", "A", "t" + id, "", 100, 0, 0, 1, 0, 100, "", 0, 0, 0);
  }

  private final List<Lyrics> saved = new ArrayList<>();
  private final List<String> asked = new ArrayList<>();

  private static <T extends Component> List<T> all(Container root, Class<T> type) {
    List<T> out = new ArrayList<>();
    for (Component c : root.getComponents()) {
      if (type.isInstance(c)) out.add(type.cast(c));
      if (c instanceof Container box) out.addAll(all(box, type));
    }
    return out;
  }

  private static AbstractButton button(Container root, String name, int which) {
    return all(root, AbstractButton.class).stream()
        .filter(b -> name.equals(b.getName()))
        .toList()
        .get(which);
  }

  private static List<String> texts(Container root) {
    return all(root, JTextField.class).stream()
        .filter(f -> f.getParent() instanceof javax.swing.JPanel && !f.getText().isEmpty())
        .map(JTextField::getText)
        .toList();
  }

  @Test
  public void correctsListensAndRedoes() throws Exception {
    try (SqliteStore store = new SqliteStore(tmp.getRoot().toPath().resolve("t.db"))) {
      Mixer mixer = new Mixer(SILENCE);
      Session session = new Session(mixer, store);
      Lyrics before =
          new Lyrics(
              false,
              List.of(new Lyrics.Line(12, 15, "première"), new Lyrics.Line(20, 23, "deuxième")));
      SwingUtilities.invokeAndWait(
          () -> {
            LyricsEditor editor =
                new LyricsEditor(
                    track(1),
                    before,
                    mixer,
                    session,
                    (language, follow, done) -> {
                      asked.add(language);
                      return () -> {};
                    },
                    saved::add,
                    () -> {});
            assertEquals(List.of("première", "deuxième"), texts(editor));
            assertFalse(editor.dirty());

            // Un clic sur l'heure : le morceau est chargé et joue à cet endroit.
            button(editor, "time", 1).doClick();
            assertEquals(1, mixer.deck(Side.LEFT).track().id());
            assertTrue(mixer.deck(Side.LEFT).playing());
            assertEquals(20, mixer.deck(Side.LEFT).position(), 0.1);

            all(editor, JTextField.class).stream()
                .filter(f -> f.getText().equals("première"))
                .findFirst()
                .orElseThrow()
                .setText("corrigée");
            assertTrue(editor.dirty());
            button(editor, "lyricsRemove", 1).doClick();
            button(editor, "save", 0).doClick();
            assertEquals(
                List.of(
                    new Lyrics(false, List.of(new Lyrics.Line(12, 15, "corrigée")), true, false)),
                saved);
            assertFalse(editor.dirty());

            button(editor, "redo", 0).doClick();
            assertEquals(List.of("fr"), asked);
            javax.swing.JProgressBar bar = all(editor, javax.swing.JProgressBar.class).get(0);
            assertTrue(bar.isVisible());
            editor.waiting(0.6);
            assertEquals("En attente : l'analyse finit un autre morceau (60 %)", bar.getString());
            editor.running(-1);
            assertTrue(bar.isIndeterminate());
            editor.running(0.1);
            assertEquals("Transcription : 10 %", bar.getString());
            editor.waiting(0.9);
            assertEquals(
                "Une fois lancée, plus d'attente", "Transcription : 10 %", bar.getString());
            editor.running(0.5);
            assertEquals(500, bar.getValue());
            editor.transcribed(new Lyrics(false, List.of(new Lyrics.Line(1, 2, "toute neuve"))));
            assertFalse(bar.isVisible());
            assertEquals(List.of("toute neuve"), texts(editor));
            button(editor, "save", 0).doClick();
            assertFalse("une relance n'est pas une correction", saved.get(1).edited());

            // La platine joue un autre morceau : on ne le lui retire pas.
            session.load(Side.LEFT, track(2));
            session.load(Side.RIGHT, track(2));
            session.togglePlay(Side.RIGHT);
            button(editor, "time", 0).doClick();
            if (mixer.deck(Side.LEFT).playing())
              assertEquals(2, mixer.deck(Side.LEFT).track().id());
          });
    }
  }
}
