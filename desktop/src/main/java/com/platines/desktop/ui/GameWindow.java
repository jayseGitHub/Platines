package com.platines.desktop.ui;

import java.awt.GraphicsDevice;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * La fenêtre du jeu, en plein écran : sur le second écran s'il y en a un. Sans propriétaire : les
 * raccourcis de la fenêtre principale (D, F, J, K y commandent les platines) ne s'y appliquent pas.
 */
final class GameWindow extends JFrame {
  private final ExecutorService worker;
  final GamePanel panel;
  private final Timer timer;
  private final KeyEventDispatcher keys;

  /**
   * @param home l'écran de la fenêtre principale
   * @param panel construit le contenu à partir du fil de calcul et de l'action qui ferme
   */
  GameWindow(
      GraphicsDevice home,
      ExecutorService worker,
      Function<Runnable, GamePanel> panel,
      Consumer<GameWindow> closed) {
    super(Texts.t("game.title"));
    setIconImages(AppIcon.all());
    this.worker = worker;
    this.panel = panel.apply(this::dispose);
    setContentPane(this.panel);
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setUndecorated(true);
    GraphicsDevice other = AnnounceWindow.other(home);
    setBounds((other != null ? other : home).getDefaultConfiguration().getBounds());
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
    }
    super.dispose();
  }
}
