package com.platines.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import com.platines.android.Player;
import com.platines.android.Texts;
import com.platines.core.HistoryEntry;
import com.platines.core.Search;
import com.platines.core.Shuffle;
import com.platines.core.Side;
import com.platines.core.Track;
import java.util.ArrayList;
import java.util.List;

/**
 * Les morceaux du téléphone : chercher, mélanger, envoyer à gauche, à droite ou sur les deux. La
 * même liste montre aussi l'historique d'écoute, une ligne par écoute, la plus récente en haut.
 */
final class LibraryScreen extends LinearLayout {
  /** Écoutes chargées d'un coup ; la suite vient en descendant dans la liste. */
  private static final int PAGE = 200;

  private final Player player;
  private final Runnable allow;
  private final Search search;
  private final EditText typed;
  private final ImageButton shuffle, split, past;
  private final ListView list;
  private final Button grant;
  private final TextView empty;
  private final LinearLayout nothing;
  private final Adapter adapter = new Adapter();
  private List<Track> all = List.of(), shown = List.of();
  private long seed; // 0 : ordre alphabétique
  // Historique affiché : les écoutes chargées, et celles que montre chaque ligne de « shown ».
  private boolean history, complete, asked;
  private List<HistoryEntry> heard = List.of(), lines = List.of();
  private long checked;
  private int listPosition, listOffset; // Où l'on était dans les morceaux avant l'historique.

  LibraryScreen(Context context, Player player, Runnable allow) {
    super(context);
    this.player = player;
    this.allow = allow;
    search = new Search(player.store());
    setOrientation(VERTICAL);
    int pad = Ui.dp(context, 8);
    setPadding(pad, pad, pad, 0);

    LinearLayout top = new LinearLayout(context);
    typed = new EditText(context);
    typed.setHint(Texts.t("library.search"));
    typed.setSingleLine();
    typed.setTextColor(Ui.TEXT);
    typed.setHintTextColor(Ui.DIM);
    typed.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int start, int before, int count) {}

          @Override
          public void afterTextChanged(Editable s) {
            filter();
          }
        });
    top.addView(typed, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
    shuffle = Ui.icon(context, Icon.Kind.SHUFFLE, Texts.t("order.shuffle"));
    // Toucher : un nouveau mélange. Appui long : retour à l'ordre alphabétique.
    shuffle.setOnClickListener(v -> order(System.nanoTime() | 1));
    shuffle.setOnLongClickListener(
        v -> {
          order(0);
          return true;
        });
    top.addView(shuffle, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));
    split = Ui.icon(context, Icon.Kind.SPLIT, Texts.t("tip.split.title"));
    split.setOnClickListener(v -> confirmSplit());
    LayoutParams apart = new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48));
    apart.setMarginStart(pad);
    top.addView(split, apart);
    past = Ui.icon(context, Icon.Kind.HISTORY, Texts.t("tip.history.title"));
    past.setOnClickListener(v -> showHistory(!history));
    LayoutParams last = new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48));
    last.setMarginStart(pad);
    top.addView(past, last);
    addView(top);

    nothing = new LinearLayout(context);
    nothing.setOrientation(VERTICAL);
    nothing.setGravity(Gravity.CENTER);
    nothing.setPadding(pad * 3, pad, pad * 3, pad);
    empty = new TextView(context);
    empty.setTextColor(Ui.DIM);
    empty.setTextSize(16);
    empty.setGravity(Gravity.CENTER);
    nothing.addView(empty);
    grant = Ui.button(context, Texts.t("android.allow"));
    grant.setOnClickListener(v -> allow.run());
    nothing.addView(grant, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(context, 48)));
    // Au-dessus de la liste, sans la recouvrir : les fichiers de l'application sont visibles sans
    // permission.
    addView(nothing);
    list = new ListView(context);
    list.setAdapter(adapter);
    list.setDivider(null);
    list.setDividerHeight(Ui.dp(context, 4));
    list.setOnItemClickListener((parent, view, position, id) -> choose(shown.get(position)));
    list.setOnScrollListener(
        new AbsListView.OnScrollListener() {
          @Override
          public void onScrollStateChanged(AbsListView view, int state) {}

          @Override
          public void onScroll(AbsListView view, int first, int visible, int total) {
            // Près du bas : la page suivante. Pas pendant que la liste se dessine.
            if (history && !complete && !asked && total > 0 && first + visible >= total - 5) {
              asked = true; // une page à la fois
              list.post(() -> more());
            }
          }
        });
    addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    reload();
  }

  /** Relit la base : après un scan du téléphone. */
  void reload() {
    search.refresh();
    all = player.tracks();
    if (history) read(Math.max(PAGE, heard.size()));
    filter();
  }

  private void showHistory(boolean on) {
    if (on) {
      listPosition = list.getFirstVisiblePosition();
      View first = list.getChildAt(0);
      listOffset = first == null ? 0 : first.getTop();
    }
    history = on;
    if (on) read(PAGE);
    else heard = List.of();
    past.setBackground(Ui.background(getContext(), on ? Ui.ACCENT : Ui.BUTTON, 10));
    past.setSelected(on);
    typed.setHint(Texts.t(on ? "tip.history.title" : "library.search"));
    filter();
    list.setSelectionFromTop(on ? 0 : listPosition, on ? 0 : listOffset);
  }

  private void read(int want) {
    heard = player.store().history(want, 0);
    complete = heard.size() < want;
  }

  private void more() {
    asked = false;
    if (!history || complete) return;
    read(heard.size() + PAGE);
    filter();
  }

  /** Appelé souvent : de nouvelles écoutes arrivent en haut de l'historique. */
  void refresh() {
    if (!history) return;
    long now = SystemClock.uptimeMillis();
    if (now - checked < 2000) return;
    checked = now;
    // Les trois dernières suffisent à voir qu'une écoute a commencé ou s'est terminée.
    List<HistoryEntry> latest = player.store().history(3, 0);
    if (latest.equals(heard.subList(0, Math.min(3, heard.size())))) return;
    read(Math.max(PAGE, heard.size()));
    filter();
  }

  void permission(boolean granted) {
    grant.setVisibility(granted ? GONE : VISIBLE);
    empty.setText(Texts.t(granted ? "android.noMusic" : "android.permission"));
    nothing.setVisibility(all.isEmpty() || !granted ? VISIBLE : GONE);
  }

  private void order(long wanted) {
    seed = wanted;
    ((Icon) shuffle.getDrawable()).color(seed == 0 ? Ui.TEXT : Ui.ACCENT);
    filter();
  }

  private void filter() {
    String words = typed.getText().toString().trim();
    if (history) {
      // La recherche porte sur tout l'historique, qu'on charge donc en entier.
      if (!words.isEmpty() && !complete) read(Integer.MAX_VALUE);
      var found = words.isEmpty() ? null : search.matching(words);
      List<HistoryEntry> kept = new ArrayList<>(heard);
      if (found != null) kept.removeIf(e -> !found.test(e.track()));
      lines = kept;
      List<Track> tracks = new ArrayList<>(kept.size());
      for (HistoryEntry e : kept) tracks.add(e.track());
      shown = tracks;
    } else {
      lines = List.of();
      List<Track> base = seed == 0 ? all : Shuffle.order(all, seed);
      if (words.isEmpty()) shown = base;
      else {
        List<Track> found = new ArrayList<>(base);
        found.removeIf(search.matching(words).negate());
        shown = found;
      }
    }
    // L'ordre et la répartition ne valent que pour la liste des morceaux.
    enable(shuffle, !history);
    enable(split, !history && !shown.isEmpty());
    adapter.notifyDataSetChanged();
    if (grant.getVisibility() == GONE)
      nothing.setVisibility(all.isEmpty() && !history ? VISIBLE : GONE);
  }

  private static void enable(View button, boolean on) {
    button.setEnabled(on);
    button.setAlpha(on ? 1 : 0.35f);
  }

  /** De l'historique vers ce morceau dans la liste (en vidant la recherche). */
  private void reveal(Track track) {
    showHistory(false);
    typed.setText("");
    for (int i = 0; i < shown.size(); i++)
      if (shown.get(i).id() == track.id()) {
        int at = i;
        // Après le menu, qui redessine la liste : sinon elle reste où elle était.
        list.post(() -> list.setSelection(at));
        return;
      }
  }

  /**
   * Toute la liste affichée (recherche et mélange compris), un morceau sur deux dans chaque file, à
   * la suite de ce qui y est. Demande d'abord : sans recherche, c'est toute la bibliothèque.
   */
  private void confirmSplit() {
    List<Track> these = List.copyOf(shown);
    int left = player.session.queue(Side.LEFT).size() + (these.size() + 1) / 2;
    int right = player.session.queue(Side.RIGHT).size() + these.size() / 2;
    String after = Texts.t("queue.left", left) + "\n" + Texts.t("queue.right", right);
    new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(Texts.t("tip.split.title"))
        .setMessage(after)
        .setPositiveButton(
            Texts.t("swing.OptionPane.okButtonText"),
            (dialog, w) -> {
              player.session.split(these);
              Toast.makeText(getContext(), after, Toast.LENGTH_SHORT).show();
            })
        .setNegativeButton(Texts.t("swing.OptionPane.cancelButtonText"), null)
        .show();
  }

  private void choose(Track t) {
    List<String> actions =
        new ArrayList<>(
            List.of(
                Texts.t("library.loadLeft"),
                Texts.t("library.loadRight"),
                Texts.t("library.queueLeft"),
                Texts.t("library.queueRight"),
                Texts.t("tip.like.title"),
                Texts.t("tip.dislike.title")));
    if (history) actions.add(Texts.t("history.reveal"));
    new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(t.title())
        .setItems(
            actions.toArray(new String[0]),
            (dialog, which) -> {
              switch (which) {
                case 0 -> player.session.load(Side.LEFT, t);
                case 1 -> player.session.load(Side.RIGHT, t);
                case 2 -> player.session.enqueue(Side.LEFT, List.of(t));
                case 3 -> player.session.enqueue(Side.RIGHT, List.of(t));
                case 4 -> player.session.vote(List.of(t), 1);
                case 5 -> player.session.vote(List.of(t), -1);
                default -> reveal(t);
              }
              adapter.notifyDataSetChanged();
            })
        .show();
  }

  private static String how(HistoryEntry e) {
    String text =
        e.source().equals("mixxx")
            ? Texts.t("history.mixxx")
            : e.full() == 1
                ? Texts.t("library.fulls")
                : e.full() == 0 ? Texts.t("library.partials") : "";
    return text.isEmpty() ? "" : " · " + text;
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
      row.show(shown.get(position), position < lines.size() ? lines.get(position) : null);
      return row;
    }
  }

  private final class Row extends LinearLayout {
    private final TextView title, artist, when;
    private final Button toLeft, toRight;

    Row() {
      super(LibraryScreen.this.getContext());
      Context c = getContext();
      setGravity(Gravity.CENTER_VERTICAL);
      setBackground(Ui.background(c, Ui.CARD, 10));
      setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
      LinearLayout names = new LinearLayout(c);
      names.setOrientation(VERTICAL);
      title = Ui.label(c, 15, Ui.TEXT);
      artist = Ui.label(c, 12, Ui.DIM);
      names.addView(title);
      names.addView(artist);
      when = Ui.label(c, 12, Ui.DIM);
      names.addView(when);
      addView(names, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
      toLeft = side(c, "◀", Ui.LEFT, Texts.t("library.queueLeft"));
      toRight = side(c, "▶", Ui.RIGHT, Texts.t("library.queueRight"));
    }

    private Button side(Context c, String arrow, int color, String description) {
      Button b = Ui.button(c, arrow);
      b.setTextColor(color);
      b.setContentDescription(description);
      // La liste garde le toucher sur le reste de la ligne.
      b.setFocusable(false);
      LayoutParams size = new LayoutParams(Ui.dp(c, 48), Ui.dp(c, 44));
      size.setMarginStart(Ui.dp(c, 6));
      addView(b, size);
      return b;
    }

    void show(Track t, HistoryEntry entry) {
      title.setText(t.title());
      int vote = player.session.thumbs(t);
      String about = t.artist() + (t.artist().isEmpty() ? "" : " · ") + Ui.clock(t.duration());
      artist.setText(vote > 0 ? "👍 " + about : vote < 0 ? "👎 " + about : about);
      // Une ligne est réemployée d'une liste à l'autre.
      when.setVisibility(entry == null ? GONE : VISIBLE);
      if (entry != null) when.setText(entry.date() + how(entry));
      toLeft.setOnClickListener(v -> player.session.enqueue(Side.LEFT, List.of(t)));
      toRight.setOnClickListener(v -> player.session.enqueue(Side.RIGHT, List.of(t)));
    }
  }
}
