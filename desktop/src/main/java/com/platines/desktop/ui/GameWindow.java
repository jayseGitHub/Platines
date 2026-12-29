package com.platines.desktop.ui;

import com.platines.desktop.SqliteStore;
import java.awt.GraphicsDevice;
import java.awt.event.KeyEvent;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * La fenêtre du jeu. Ses touches (D, F, J, K) ne commandent pas les platines : elle n'a pas de
 * propriétaire.
 */
final class GameWindow extends StageWindow {
  private final ExecutorService worker;
  final GamePanel panel;

  /**
   * @param home l'écran de la fenêtre principale
   * @param panel construit le contenu à partir du fil de calcul et de l'action qui ferme
   */
  GameWindow(
      SqliteStore store,
      GraphicsDevice home,
      ExecutorService worker,
      Function<Runnable, GamePanel> panel,
      Consumer<GameWindow> closed) {
    super(Texts.t("game.title"), store, home, "game");
    this.worker = worker;
    this.panel = panel.apply(this::dispose);
    this.panel.onScreenButton(() -> setFullScreen(!isUndecorated()));
    start(this.panel, () -> closed.accept(this));
  }

  @Override
  void frame() {
    panel.tick();
  }

  @Override
  boolean key(KeyEvent e, double age) {
    return panel.key(e, age);
  }

  @Override
  void release() {
    panel.release();
  }

  @Override
  void fullScreenShown(boolean full) {
    panel.showFullScreen(full);
  }

  @Override
  void stop() {
    panel.endRun();
    worker.shutdownNow();
  }
}
