package com.platines.desktop.ui;

import com.platines.desktop.SqliteStore;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * La fenêtre du jeu. Sans propriétaire : les raccourcis de la fenêtre principale (D, F, J, K y
 * commandent les platines) ne s'y appliquent pas.
 */
final class GameWindow extends JFrame {
  private final SqliteStore store;
  private final ExecutorService worker;
  final GamePanel panel;
  private final Timer timer;
  private final KeyEventDispatcher keys;

  /**
   * @param panel construit le contenu à partir du fil de calcul et de l'action qui ferme
   */
  GameWindow(
      SqliteStore store,
      ExecutorService worker,
      Function<Runnable, GamePanel> panel,
      Consumer<GameWindow> closed) {
    super(Texts.t("game.title"));
    setIconImages(AppIcon.all());
    this.store = store;
    this.worker = worker;
    this.panel = panel.apply(this::dispose);
    setContentPane(this.panel);
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setMinimumSize(new java.awt.Dimension(780, 560));
    place();
    timer =
        new Timer(
            20,
            e -> {
              if ((getExtendedState() & ICONIFIED) == 0) this.panel.tick();
            });
    keys =
        e -> {
          Window w =
              e.getComponent() instanceof Window own
                  ? own
                  : SwingUtilities.getWindowAncestor(e.getComponent());
          return w == this
              && this.panel.key(
                  e, Math.clamp(System.currentTimeMillis() - e.getWhen(), 0, 200) / 1e3);
        };
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
    addWindowFocusListener(
        new WindowAdapter() {
          @Override
          public void windowLostFocus(WindowEvent e) {
            GameWindow.this.panel.release();
          }
        });
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            closed.accept(GameWindow.this);
          }
        });
  }

  /** Montre la fenêtre, ou la ramène devant. */
  void open() {
    if (!isVisible()) {
      setVisible(true);
      timer.start();
    }
    setExtendedState(getExtendedState() & ~ICONIFIED);
    toFront();
    panel.requestFocusInWindow();
  }

  @Override
  public void dispose() {
    if (timer != null && keys != null) {
      timer.stop();
      panel.endRun();
      KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys);
      worker.shutdownNow();
      store.setSetting("gameWindow", WindowPlace.encode(getBounds(), getExtendedState()));
    }
    super.dispose();
  }

  private void place() {
    List<Rectangle> screens =
        java.util.Arrays.stream(
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            .map(d -> d.getDefaultConfiguration().getBounds())
            .toList();
    String saved = store.setting("gameWindow", "");
    Rectangle before = WindowPlace.bounds(saved, screens);
    if (before == null) {
      setSize(900, 760);
      setLocationRelativeTo(null);
    } else setBounds(before);
    if (WindowPlace.maximized(saved)) setExtendedState(MAXIMIZED_BOTH);
  }
}
