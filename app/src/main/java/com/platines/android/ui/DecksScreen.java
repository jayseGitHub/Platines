package com.platines.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import com.platines.android.Player;
import com.platines.android.Texts;
import com.platines.core.Deck;
import com.platines.core.Side;
import com.platines.core.Track;
import java.util.List;

/** Les deux platines l'une au-dessus de l'autre, le crossfader entre elles. */
final class DecksScreen extends LinearLayout {
  private final Player player;
  private final DeckCard left, right;
  private final SeekBar crossfader;
  private final Button auto;
  private boolean dragging;

  DecksScreen(Context context, Player player) {
    super(context);
    this.player = player;
    setOrientation(VERTICAL);
    int pad = Ui.dp(context, 8);
    setPadding(pad, pad, pad, pad);

    left = new DeckCard(Side.LEFT, Ui.LEFT);
    addView(left, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

    LinearLayout middle = new LinearLayout(context);
    middle.setOrientation(VERTICAL);
    middle.setPadding(0, pad, 0, pad);
    crossfader = new SeekBar(context);
    crossfader.setMax(200);
    crossfader.setSplitTrack(false);
    crossfader.setProgressTintList(ColorStateList.valueOf(0xff55585f));
    crossfader.setProgressBackgroundTintList(ColorStateList.valueOf(0xff55585f));
    crossfader.setThumbTintList(ColorStateList.valueOf(0xffff9d2e));
    crossfader.setContentDescription(Texts.t("tip.crossfader.title"));
    crossfader.setPadding(Ui.dp(context, 24), pad, Ui.dp(context, 24), pad);
    crossfader.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
            if (fromUser) player.session.manualCrossfader((value - 100) / 100.0);
          }

          @Override
          public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
          }

          @Override
          public void onStopTrackingTouch(SeekBar bar) {
            dragging = false;
          }
        });
    middle.addView(crossfader);

    LinearLayout row = new LinearLayout(context);
    row.setGravity(Gravity.CENTER);
    auto = Ui.button(context, Texts.t("mixer.auto"));
    auto.setOnClickListener(
        v -> {
          player.session.setAuto(!player.session.auto());
          refresh();
        });
    Button fade = Ui.button(context, Texts.t("mixer.fade"));
    fade.setOnClickListener(v -> player.session.fadeNow());
    LayoutParams wide = new LayoutParams(0, Ui.dp(context, 46), 1);
    wide.setMargins(pad, 0, pad, 0);
    row.addView(auto, wide);
    row.addView(fade, wide);
    middle.addView(row);
    addView(middle);

    right = new DeckCard(Side.RIGHT, Ui.RIGHT);
    addView(right, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    refresh();
  }

  void refresh() {
    left.refresh();
    right.refresh();
    if (!dragging) crossfader.setProgress((int) Math.round(player.mixer.crossfader() * 100) + 100);
    boolean on = player.session.auto();
    if (auto.isSelected() != on || auto.getTag() == null) {
      auto.setSelected(on);
      auto.setTag(on);
      auto.setBackground(Ui.background(getContext(), on ? Ui.ACCENT : Ui.BUTTON, 10));
    }
  }

  private final class DeckCard extends LinearLayout {
    private final Side side;
    private final int color;
    private final TextView title, artist, time;
    private final ImageButton play, like, dislike;
    private final Icon playIcon, likeIcon, dislikeIcon;
    private final Button queue;
    private final WaveStrip wave;

    DeckCard(Side side, int color) {
      super(DecksScreen.this.getContext());
      this.side = side;
      this.color = color;
      Context c = getContext();
      setOrientation(VERTICAL);
      setBackground(Ui.background(c, Ui.CARD, 14));
      int pad = Ui.dp(c, 10);
      setPadding(pad, pad, pad, pad);

      LinearLayout head = new LinearLayout(c);
      LinearLayout names = new LinearLayout(c);
      names.setOrientation(VERTICAL);
      title = Ui.label(c, 17, Ui.TEXT);
      artist = Ui.label(c, 13, Ui.DIM);
      names.addView(title);
      names.addView(artist);
      head.addView(names, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
      like = Ui.icon(c, Icon.Kind.LIKE, Texts.t("tip.like.title"));
      dislike = Ui.icon(c, Icon.Kind.DISLIKE, Texts.t("tip.dislike.title"));
      likeIcon = (Icon) like.getDrawable();
      dislikeIcon = (Icon) dislike.getDrawable();
      like.setOnClickListener(v -> player.session.vote(side, 1));
      dislike.setOnClickListener(v -> player.session.vote(side, -1));
      LayoutParams small = new LayoutParams(Ui.dp(c, 42), Ui.dp(c, 42));
      small.setMarginStart(Ui.dp(c, 6));
      head.addView(like, small);
      head.addView(dislike, small);
      addView(head);

      time = Ui.label(c, 13, color);
      time.setGravity(Gravity.END);
      time.setFontFeatureSettings("tnum");
      addView(time);

      wave =
          new WaveStrip(c, color, seconds -> player.mixer.seek(player.mixer.deck(side), seconds));
      LayoutParams strip = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
      strip.setMargins(0, Ui.dp(c, 4), 0, Ui.dp(c, 8));
      addView(wave, strip);

      LinearLayout transport = new LinearLayout(c);
      LayoutParams button = new LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48));
      button.setMarginEnd(Ui.dp(c, 6));
      play = Ui.icon(c, Icon.Kind.PLAY, Texts.t("tip.play.title"));
      playIcon = (Icon) play.getDrawable();
      play.setBackground(Ui.background(c, color, 24));
      play.setOnClickListener(v -> player.session.togglePlay(side));
      ImageButton start = Ui.icon(c, Icon.Kind.START, Texts.t("tip.start.title"));
      start.setOnClickListener(
          v -> {
            Deck d = player.mixer.deck(side);
            player.mixer.seek(d, d.track() == null ? 0 : d.track().start());
          });
      ImageButton next = Ui.icon(c, Icon.Kind.NEXT, Texts.t("tip.next.title"));
      next.setOnClickListener(v -> player.session.loadNext(side));
      ImageButton eject = Ui.icon(c, Icon.Kind.EJECT, Texts.t("tip.eject.title"));
      eject.setOnClickListener(v -> player.session.eject(side));
      for (ImageButton b : new ImageButton[] {play, start, next, eject})
        transport.addView(b, button);
      queue = Ui.button(c, "");
      queue.setOnClickListener(v -> showQueue());
      transport.addView(queue, new LayoutParams(0, Ui.dp(c, 48), 1));
      addView(transport);
    }

    void refresh() {
      Deck d = player.mixer.deck(side);
      Track t = d.track();
      set(title, t == null ? Texts.t("deck.empty") : t.title());
      set(artist, t == null ? "" : t.artist());
      set(
          time,
          t == null
              ? ""
              : Ui.clock(d.position()) + "  ·  -" + Ui.clock(t.duration() - d.position()));
      wave.show(t, t == null ? null : player.wave(t), d.position());
      playIcon.set(d.playing() ? Icon.Kind.PAUSE : Icon.Kind.PLAY);
      int vote = player.session.thumbs(side);
      likeIcon.color(vote > 0 ? 0xff5ce18a : Ui.TEXT);
      dislikeIcon.color(vote < 0 ? 0xffff6b6b : Ui.TEXT);
      set(
          queue,
          Texts.t(
              side == Side.LEFT ? "queue.left" : "queue.right", player.session.queue(side).size()));
    }

    private void set(TextView view, String text) {
      if (!text.contentEquals(view.getText())) view.setText(text);
    }

    /** La file de ce côté : toucher un morceau pour le charger, le déplacer ou le retirer. */
    private void showQueue() {
      List<Track> tracks = player.session.queue(side);
      String[] names = new String[tracks.size()];
      for (int i = 0; i < names.length; i++) {
        Track t = tracks.get(i);
        names[i] = t.artist().isEmpty() ? t.title() : t.artist() + " — " + t.title();
      }
      new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
          .setTitle(queue.getText())
          .setItems(names, (dialog, i) -> showEntry(i, names[i]))
          .setNegativeButton(Texts.t("tip.clear.title"), (dialog, w) -> player.session.clear(side))
          .setPositiveButton(Texts.t("swing.OptionPane.okButtonText"), null)
          .show();
    }

    private void showEntry(int index, String name) {
      String[] actions = {
        Texts.t(side == Side.LEFT ? "library.loadLeft" : "library.loadRight"),
        Texts.t("tip.up.title"),
        Texts.t("tip.down.title"),
        Texts.t("tip.remove.title")
      };
      new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
          .setTitle(name)
          .setItems(
              actions,
              (dialog, action) -> {
                // La file a pu avancer pendant que la fenêtre était ouverte.
                List<Track> now = player.session.queue(side);
                if (index >= now.size()) return;
                if (action == 0) {
                  player.session.load(side, now.get(index));
                  player.session.remove(side, index);
                } else if (action == 3) player.session.remove(side, index);
                else player.session.move(side, index, index + (action == 1 ? -1 : 1));
                if (action != 0) showQueue();
              })
          .show();
    }
  }
}
