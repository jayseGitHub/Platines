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
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.platines.android.PlatinesApp;
import com.platines.android.Player;
import com.platines.android.Texts;

/** L'unique écran : platines, morceaux ou jeu, choisis par la barre du bas. */
public final class MainActivity extends Activity {
  private static final int DECKS = 0, LIBRARY = 1, GAME = 2;
  private static final String AUDIO =
      Build.VERSION.SDK_INT >= 33
          ? Manifest.permission.READ_MEDIA_AUDIO
          : Manifest.permission.READ_EXTERNAL_STORAGE;

  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Button[] tabs = new Button[3];
  private Player player;
  private LinearLayout root, tabBar;
  private FrameLayout content;
  private DecksScreen decks;
  private LibraryScreen library;
  private GameScreen game;
  private int shown = DECKS;

  private final Runnable refresh =
      new Runnable() {
        @Override
        public void run() {
          if (shown == DECKS) decks.refresh();
          if (shown == GAME) game.refresh();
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
    String[] names = {
      Texts.t("android.tab.decks"), Texts.t("android.tab.library"), Texts.t("tip.game.title")
    };
    for (int i = 0; i < names.length; i++) {
      int which = i;
      tabs[i] = Ui.button(this, names[i]);
      tabs[i].setOnClickListener(v -> show(which));
      LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1);
      size.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
      tabBar.addView(tabs[i], size);
    }
    root.addView(tabBar);

    decks = new DecksScreen(this, player);
    library = new LibraryScreen(this, player, this::askPermission);
    game = new GameScreen(this, player, () -> show(DECKS), () -> show(LIBRARY));
    content.addView(decks);
    content.addView(library);
    content.addView(game);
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
    for (int i = 0; i < tabs.length; i++)
      tabs[i].setBackground(Ui.background(this, i == screen ? Ui.ACCENT : Ui.BUTTON, 12));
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
