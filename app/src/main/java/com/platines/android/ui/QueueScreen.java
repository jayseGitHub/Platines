package com.platines.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.platines.android.Player;
import com.platines.android.Texts;
import com.platines.core.Side;
import com.platines.core.Track;
import java.util.List;

/** La file d'un côté : toucher un morceau pour le choisir, puis agir avec les boutons du bas. */
final class QueueScreen extends LinearLayout {
  private final Player player;
  private final Side side;
  private final int color;
  private final TextView title, empty;
  private final ListView list;
  private final ImageButton up, down, load, remove, clear;
  private final Adapter adapter = new Adapter();
  private List<Track> shown = List.of();
  private int selected = -1;

  QueueScreen(Context context, Player player, Side side) {
    super(context);
    this.player = player;
    this.side = side;
    color = side == Side.LEFT ? Ui.LEFT : Ui.RIGHT;
    setOrientation(VERTICAL);
    int pad = Ui.dp(context, 8);
    setPadding(pad, pad, pad, 0);

    LinearLayout top = new LinearLayout(context);
    top.setGravity(Gravity.CENTER_VERTICAL);
    title = Ui.label(context, 18, color);
    top.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
    clear = Ui.icon(context, Icon.Kind.CLEAR, Texts.t("tip.clear.title"));
    clear.setOnClickListener(v -> confirmClear());
    top.addView(clear, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));
    addView(top);

    empty = new TextView(context);
    empty.setTextColor(Ui.DIM);
    empty.setTextSize(16);
    empty.setGravity(Gravity.CENTER);
    empty.setPadding(pad * 3, pad, pad * 3, pad);
    empty.setText(
        Texts.t(
            "android.emptyQueue", side == Side.LEFT ? "◀" : "▶", Texts.t("android.tab.library")));
    addView(empty, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

    list = new ListView(context);
    list.setAdapter(adapter);
    list.setDivider(null);
    list.setDividerHeight(Ui.dp(context, 4));
    list.setPadding(0, pad, 0, 0);
    list.setOnItemClickListener(
        (parent, view, position, id) -> select(position == selected ? -1 : position));
    addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

    LinearLayout actions = new LinearLayout(context);
    actions.setPadding(0, pad, 0, 0);
    up = action(actions, Icon.Kind.UP, Texts.t("tip.up.title"), () -> move(-1));
    down = action(actions, Icon.Kind.DOWN, Texts.t("tip.down.title"), () -> move(1));
    load =
        action(
            actions,
            Icon.Kind.LOAD,
            Texts.t(side == Side.LEFT ? "library.loadLeft" : "library.loadRight"),
            this::load);
    remove = action(actions, Icon.Kind.CLOSE, Texts.t("tip.remove.title"), this::remove);
    addView(actions);
    redraw();
  }

  private ImageButton action(LinearLayout row, Icon.Kind kind, String description, Runnable run) {
    Context c = getContext();
    ImageButton b = Ui.icon(c, kind, description);
    b.setOnClickListener(v -> run.run());
    LayoutParams size = new LayoutParams(0, Ui.dp(c, 52), 1);
    size.setMargins(Ui.dp(c, 3), 0, Ui.dp(c, 3), 0);
    row.addView(b, size);
    return b;
  }

  /** La file change sous l'écran : Auto DJ et « Suivant » prennent le premier morceau. */
  void refresh() {
    List<Track> now = player.session.queue(side);
    if (same(now, shown)) return;
    selected = follow(shown, now, selected);
    shown = now;
    redraw();
  }

  /** Les mêmes morceaux aux mêmes places : une file peut en compter des milliers. */
  private static boolean same(List<Track> a, List<Track> b) {
    if (a.size() != b.size()) return false;
    for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
    return true;
  }

  /** Où est passé le morceau choisi ; -1 s'il a quitté la file ou si on ne peut pas le savoir. */
  private static int follow(List<Track> before, List<Track> now, int at) {
    if (at < 0) return -1;
    int gone = before.size() - now.size();
    // Partis par la tête : la sélection remonte d'autant.
    if (gone > 0 && before.subList(gone, before.size()).equals(now))
      return at >= gone ? at - gone : -1;
    return at < now.size() && now.get(at).id() == before.get(at).id() ? at : -1;
  }

  private void select(int position) {
    selected = position;
    redraw();
  }

  private void redraw() {
    title.setText(Texts.t(side == Side.LEFT ? "queue.left" : "queue.right", shown.size()));
    empty.setVisibility(shown.isEmpty() ? VISIBLE : GONE);
    list.setVisibility(shown.isEmpty() ? GONE : VISIBLE);
    boolean chosen = selected >= 0;
    enable(up, chosen && selected > 0);
    enable(down, chosen && selected < shown.size() - 1);
    enable(load, chosen);
    enable(remove, chosen);
    enable(clear, !shown.isEmpty());
    adapter.notifyDataSetChanged();
  }

  private static void enable(View button, boolean on) {
    button.setEnabled(on);
    button.setAlpha(on ? 1 : 0.35f);
  }

  private void move(int by) {
    refresh();
    int to = selected + by;
    if (selected < 0 || to < 0 || to >= shown.size()) return;
    player.session.move(side, selected, to);
    selected = to;
    shown = player.session.queue(side);
    redraw();
    list.post(() -> list.smoothScrollToPosition(to));
  }

  private void load() {
    refresh();
    if (selected < 0) return;
    player.session.load(side, shown.get(selected));
    player.session.remove(side, selected);
    selected = -1;
    refresh();
  }

  /** La sélection reste à la même place, sur le suivant : on peut en retirer plusieurs de suite. */
  private void remove() {
    refresh();
    if (selected < 0) return;
    player.session.remove(side, selected);
    shown = player.session.queue(side);
    selected = Math.min(selected, shown.size() - 1);
    redraw();
  }

  private void confirmClear() {
    new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(title.getText())
        .setMessage(Texts.t("tip.clear.info"))
        .setPositiveButton(
            Texts.t("tip.clear.title"),
            (dialog, w) -> {
              player.session.clear(side);
              refresh();
            })
        .setNegativeButton(Texts.t("swing.OptionPane.cancelButtonText"), null)
        .show();
  }

  private final class Adapter extends BaseAdapter {
    @Override
    public int getCount() {
      return shown.size();
    }

    @Override
    public Object getItem(int position) {
      return shown.get(position);
    }

    @Override
    public long getItemId(int position) {
      return shown.get(position).id();
    }

    @Override
    public View getView(int position, View recycled, ViewGroup parent) {
      Row row = recycled instanceof Row r ? r : new Row();
      row.show(position);
      return row;
    }
  }

  private final class Row extends LinearLayout {
    private final TextView number, name, artist;

    Row() {
      super(QueueScreen.this.getContext());
      Context c = getContext();
      setGravity(Gravity.CENTER_VERTICAL);
      setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6));
      setMinimumHeight(Ui.dp(c, 56));
      number = Ui.label(c, 13, color);
      number.setFontFeatureSettings("tnum");
      LayoutParams pill = new LayoutParams(Ui.dp(c, 36), LayoutParams.WRAP_CONTENT);
      pill.setMarginEnd(Ui.dp(c, 10));
      addView(number, pill);
      LinearLayout names = new LinearLayout(c);
      names.setOrientation(VERTICAL);
      name = Ui.label(c, 15, Ui.TEXT);
      artist = Ui.label(c, 12, Ui.DIM);
      names.addView(name);
      names.addView(artist);
      addView(names, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
    }

    void show(int position) {
      Track t = shown.get(position);
      boolean chosen = position == selected;
      setBackground(Ui.background(getContext(), chosen ? Ui.BUTTON : Ui.CARD, 10));
      // Le numéro du morceau choisi passe en pastille de la couleur du côté.
      number.setBackground(chosen ? Ui.background(getContext(), color, 8) : null);
      number.setTextColor(chosen ? Ui.TEXT : color);
      number.setGravity(Gravity.CENTER);
      number.setText(String.valueOf(position + 1));
      name.setText(t.title());
      artist.setText(t.artist() + (t.artist().isEmpty() ? "" : " · ") + Ui.clock(t.duration()));
      setSelected(chosen);
    }
  }
}
