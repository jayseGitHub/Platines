package com.platines.android.ui;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import com.platines.android.PlatinesApp;
import com.platines.android.Player;
import com.platines.android.Texts;
import com.platines.core.Side;

/** L'unique écran : platines, morceaux, files ou jeu, choisis par la barre du bas. */
public final class MainActivity extends Activity {
  private static final int DECKS = 0, LIBRARY = 1, GAME = 2, QUEUE_LEFT = 3, QUEUE_RIGHT = 4;
  // L'ordre de la barre : chaque file de son côté.
  private static final int[] BAR = {QUEUE_LEFT, DECKS, LIBRARY, GAME, QUEUE_RIGHT};
  private static final String AUDIO =
      Build.VERSION.SDK_INT >= 33
          ? Manifest.permission.READ_MEDIA_AUDIO
          : Manifest.permission.READ_EXTERNAL_STORAGE;

  private final Handler handler = new Handler(Looper.getMainLooper());
  private final ImageButton[] tabs = new ImageButton[BAR.length];
  private Player player;
  private LinearLayout root, tabBar;
  private FrameLayout content;
  private DecksScreen decks;
  private LibraryScreen library;
  private GameScreen game;
  private QueueScreen leftQueue, rightQueue;
  private int shown = DECKS;

  private final Runnable refresh =
      new Runnable() {
        @Override
        public void run() {
          if (shown == DECKS) decks.refresh();
          if (shown == GAME) game.refresh();
          if (shown == QUEUE_LEFT) leftQueue.refresh();
          if (shown == QUEUE_RIGHT) rightQueue.refresh();
          // Le nom de ces deux onglets porte la taille de la file.
          describe(QUEUE_LEFT);
          describe(QUEUE_RIGHT);
          handler.postDelayed(this, 50);
        }
      };

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    player = ((PlatinesApp) getApplication()).player();

    root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    content = new FrameLayout(this);
    root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    tabBar = new LinearLayout(this);
    tabBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
    Icon.Kind[] pictos = new Icon.Kind[BAR.length];
    pictos[DECKS] = Icon.Kind.DECKS;
    pictos[LIBRARY] = Icon.Kind.LIBRARY;
    pictos[GAME] = Icon.Kind.GAME;
    pictos[QUEUE_LEFT] = Icon.Kind.TO_LEFT;
    pictos[QUEUE_RIGHT] = Icon.Kind.TO_RIGHT;
    for (int which : BAR) {
      tabs[which] = Ui.icon(this, pictos[which], name(which));
      tabs[which].setOnClickListener(v -> show(which));
      LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1);
      size.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
      tabBar.addView(tabs[which], size);
    }
    root.addView(tabBar);

    decks =
        new DecksScreen(this, player, side -> show(side == Side.LEFT ? QUEUE_LEFT : QUEUE_RIGHT));
    leftQueue = new QueueScreen(this, player, Side.LEFT);
    rightQueue = new QueueScreen(this, player, Side.RIGHT);
    library = new LibraryScreen(this, player, this::askPermission);
    game = new GameScreen(this, player, () -> show(DECKS), () -> show(LIBRARY));
    content.addView(decks);
    content.addView(library);
    content.addView(game);
    content.addView(leftQueue);
    content.addView(rightQueue);
    player.onLibraryChange(
        x -> {
          library.reload();
          library.permission(granted());
        });
    root.setOnApplyWindowInsetsListener(this::inset);
    setContentView(root);
    show(state == null ? DECKS : state.getInt("screen", DECKS));
    if (!granted() && state == null) askPermission();
  }

  private WindowInsets inset(View v, WindowInsets insets) {
    Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
    Insets cutout = insets.getInsets(WindowInsets.Type.displayCutout());
    if (shown == GAME) {
      root.setPadding(0, 0, 0, 0);
      game.topInset(cutout.top);
    } else root.setPadding(bars.left, Math.max(bars.top, cutout.top), bars.right, bars.bottom);
    return insets;
  }

  private void show(int screen) {
    int before = shown;
    shown = screen;
    decks.setVisibility(screen == DECKS ? View.VISIBLE : View.GONE);
    library.setVisibility(screen == LIBRARY ? View.VISIBLE : View.GONE);
    game.setVisibility(screen == GAME ? View.VISIBLE : View.GONE);
    tabBar.setVisibility(screen == GAME ? View.GONE : View.VISIBLE);
    leftQueue.setVisibility(screen == QUEUE_LEFT ? View.VISIBLE : View.GONE);
    rightQueue.setVisibility(screen == QUEUE_RIGHT ? View.VISIBLE : View.GONE);
    for (int which : BAR) {
      // Les files gardent la couleur de leur côté : en picto au repos, en fond quand on y est.
      int side = which == QUEUE_LEFT ? Ui.LEFT : which == QUEUE_RIGHT ? Ui.RIGHT : 0;
      boolean on = which == screen;
      int fill = !on ? Ui.BUTTON : side != 0 ? side : Ui.ACCENT;
      tabs[which].setBackground(Ui.background(this, fill, 12));
      ((Icon) tabs[which].getDrawable()).color(on || side == 0 ? Ui.TEXT : side);
      describe(which);
    }
    if (screen == QUEUE_LEFT) leftQueue.refresh();
    if (screen == QUEUE_RIGHT) rightQueue.refresh();
    if (screen == GAME) game.start();
    else if (before == GAME) game.stop();
    if (screen == LIBRARY) library.permission(granted());
    // Le jeu prend tout l'écran ; les barres du système reviennent d'un balayage.
    WindowInsetsController bars = getWindow().getDecorView().getWindowInsetsController();
    if (bars != null) {
      bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
      if (screen == GAME) bars.hide(WindowInsets.Type.systemBars());
      else bars.show(WindowInsets.Type.systemBars());
    }
    root.requestApplyInsets();
  }

  /** Le nom d'un écran : la description de son onglet. */
  private String name(int screen) {
    return switch (screen) {
      case DECKS -> Texts.t("android.tab.decks");
      case LIBRARY -> Texts.t("android.tab.library");
      case GAME -> Texts.t("tip.game.title");
      case QUEUE_LEFT -> Texts.t("queue.left", player.session.queue(Side.LEFT).size());
      default -> Texts.t("queue.right", player.session.queue(Side.RIGHT).size());
    };
  }

  private void describe(int screen) {
    String name = name(screen);
    if (name.contentEquals(String.valueOf(tabs[screen].getContentDescription()))) return;
    tabs[screen].setContentDescription(name);
    tabs[screen].setTooltipText(name);
  }

  private boolean granted() {
    return checkSelfPermission(AUDIO) == PackageManager.PERMISSION_GRANTED;
  }

  private void askPermission() {
    String[] wanted =
        Build.VERSION.SDK_INT >= 33
            ? new String[] {AUDIO, Manifest.permission.POST_NOTIFICATIONS}
            : new String[] {AUDIO};
    requestPermissions(wanted, 1);
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    library.permission(granted());
    player.scan();
  }

  @Override
  protected void onResume() {
    super.onResume();
    player.scan();
    handler.post(refresh);
    if (shown == GAME) game.start();
  }

  @Override
  protected void onPause() {
    super.onPause();
    handler.removeCallbacks(refresh);
    if (shown == GAME) game.stop();
    player.session.saveState();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("screen", shown);
  }

  @Override
  @SuppressWarnings("deprecation")
  public void onBackPressed() {
    if (shown != DECKS) show(DECKS);
    else moveTaskToBack(true);
  }
}
