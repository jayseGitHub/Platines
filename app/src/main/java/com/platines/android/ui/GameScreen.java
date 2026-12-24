package com.platines.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import com.platines.android.Player;
import com.platines.android.Texts;
import com.platines.core.game.FourLanes;
import com.platines.core.game.SongMap;

/** Le jeu en plein écran, avec pause, réglages et sortie en haut à droite. */
final class GameScreen extends FrameLayout {
  private final Player player;
  private final FourLanes lanes;
  private final GameView view;
  private final LinearLayout bar;
  private final ImageButton pause;
  private final Button apply;

  GameScreen(Context context, Player player, Runnable close, Runnable pickTrack) {
    super(context);
    this.player = player;
    this.lanes = player.lanes;
    view =
        new GameView(
            context,
            lanes,
            () -> {
              if (lanes.scene().track == null) pickTrack.run();
              else togglePlay();
            });
    addView(view);

    bar = new LinearLayout(context);
    pause = Ui.icon(context, Icon.Kind.PAUSE, Texts.t("tip.pause.title"));
    pause.setOnClickListener(v -> togglePlay());
    ImageButton settings = Ui.icon(context, Icon.Kind.SETTINGS, Texts.t("tip.game.title"));
    settings.setOnClickListener(v -> settings());
    ImageButton back =
        Ui.icon(context, Icon.Kind.CLOSE, Texts.t("swing.OptionPane.cancelButtonText"));
    back.setOnClickListener(v -> close.run());
    for (ImageButton b : new ImageButton[] {pause, settings, back}) {
      b.setBackground(Ui.background(context, 0x66000000, 22));
      LinearLayout.LayoutParams size =
          new LinearLayout.LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44));
      size.setMarginStart(Ui.dp(context, 8));
      bar.addView(b, size);
    }
    FrameLayout.LayoutParams corner =
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    corner.gravity = Gravity.TOP | Gravity.END;
    corner.setMargins(0, Ui.dp(context, 16), Ui.dp(context, 12), 0);
    addView(bar, corner);

    apply = Ui.button(context, "");
    apply.setBackground(Ui.background(context, Ui.ACCENT, 22));
    apply.setVisibility(GONE);
    apply.setOnClickListener(
        v -> {
          lanes.takeSuggestion();
          apply.setVisibility(GONE);
        });
    FrameLayout.LayoutParams low =
        new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 44));
    low.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
    low.setMargins(0, 0, 0, Ui.dp(context, 16));
    addView(apply, low);
  }

  void start() {
    view.start();
  }

  void stop() {
    view.stop();
    lanes.endRun();
  }

  void topInset(int pixels) {
    view.topInset(pixels);
    ((FrameLayout.LayoutParams) bar.getLayoutParams()).topMargin = pixels + Ui.dp(getContext(), 12);
    bar.requestLayout();
  }

  void refresh() {
    boolean playing = lanes.scene().playing;
    ((Icon) pause.getDrawable()).set(playing ? Icon.Kind.PAUSE : Icon.Kind.PLAY);
    if (lanes.offersDelay()) {
      String text = Texts.t("game.apply", lanes.suggestedDelay());
      if (!text.contentEquals(apply.getText())) apply.setText(text);
      apply.setVisibility(VISIBLE);
    } else apply.setVisibility(GONE);
  }

  private void togglePlay() {
    player.session.togglePlay(lanes.follow());
  }

  /** Niveau, jeu automatique, fond et latence. La musique continue pendant qu'on règle. */
  private void settings() {
    Context c = getContext();
    LinearLayout box = new LinearLayout(c);
    box.setOrientation(LinearLayout.VERTICAL);
    int pad = Ui.dp(c, 20);
    box.setPadding(pad, Ui.dp(c, 8), pad, 0);

    RadioGroup levels = new RadioGroup(c);
    levels.setOrientation(RadioGroup.HORIZONTAL);
    String[] names = {"game.level.easy", "game.level.normal", "game.level.hard"};
    for (int i = 0; i < names.length; i++) {
      RadioButton choice = new RadioButton(c);
      choice.setId(i + 1);
      choice.setText(Texts.t(names[i]));
      levels.addView(choice);
    }
    levels.check(lanes.scene().level.ordinal() + 1);
    levels.setOnCheckedChangeListener(
        (group, id) -> lanes.setLevel(SongMap.Difficulty.values()[id - 1]));
    box.addView(levels);

    CheckBox auto = new CheckBox(c);
    auto.setText(Texts.t("game.auto"));
    auto.setChecked(lanes.auto());
    auto.setOnCheckedChangeListener((v, on) -> lanes.setAuto(on));
    box.addView(auto);
    CheckBox backdrop = new CheckBox(c);
    backdrop.setText(Texts.t("game.backdrop"));
    backdrop.setChecked(lanes.backdrop());
    backdrop.setOnCheckedChangeListener((v, on) -> lanes.setBackdrop(on));
    box.addView(backdrop);

    TextView delay = new TextView(c);
    delay.setPadding(0, Ui.dp(c, 12), 0, 0);
    delay.setText(Texts.t("game.latency") + " : " + lanes.delay() + " ms");
    box.addView(delay);
    SeekBar slider = new SeekBar(c);
    slider.setMax(2 * FourLanes.DELAY_MAX / 5);
    slider.setProgress((lanes.delay() + FourLanes.DELAY_MAX) / 5);
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
            if (!fromUser) return;
            lanes.setDelay(value * 5 - FourLanes.DELAY_MAX);
            delay.setText(Texts.t("game.latency") + " : " + lanes.delay() + " ms");
          }

          @Override
          public void onStartTrackingTouch(SeekBar bar) {}

          @Override
          public void onStopTrackingTouch(SeekBar bar) {}
        });
    box.addView(slider);
    TextView hint = new TextView(c);
    hint.setTextSize(12);
    hint.setText(Texts.t("game.latency.tip"));
    box.addView(hint);

    new AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(Texts.t("tip.game.title"))
        .setView(box)
        .setNegativeButton(Texts.t("game.reset"), (d, w) -> lanes.endRun())
        .setPositiveButton(Texts.t("swing.OptionPane.okButtonText"), null)
        .show();
  }
}
