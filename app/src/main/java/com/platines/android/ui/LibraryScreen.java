package com.platines.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import com.platines.core.Search;
import com.platines.core.Shuffle;
import com.platines.core.Side;
import com.platines.core.Track;
import java.util.ArrayList;
import java.util.List;

/** Les morceaux du téléphone : chercher, mélanger, envoyer à gauche, à droite ou sur les deux. */
final class LibraryScreen extends LinearLayout {
  private final Player player;
  private final Runnable allow;
  private final Search search;
  private final EditText typed;
  private final ImageButton shuffle, split;
  private final Button grant;
  private final TextView empty;
  private final LinearLayout nothing;
  private final Adapter adapter = new Adapter();
  private List<Track> all = List.of(), shown = List.of();
  private long seed; // 0 : ordre alphabétique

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
    ListView list = new ListView(context);
    list.setAdapter(adapter);
    list.setDivider(null);
    list.setDividerHeight(Ui.dp(context, 4));
    list.setOnItemClickListener((parent, view, position, id) -> choose(shown.get(position)));
    addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    reload();
  }

  /** Relit la base : après un scan du téléphone. */
  void reload() {
    search.refresh();
    all = player.tracks();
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
    List<Track> base = seed == 0 ? all : Shuffle.order(all, seed);
    String words = typed.getText().toString().trim();
    if (words.isEmpty()) shown = base;
    else {
      List<Track> found = new ArrayList<>(base);
      found.removeIf(search.matching(words).negate());
      shown = found;
    }
    split.setEnabled(!shown.isEmpty());
    split.setAlpha(shown.isEmpty() ? 0.35f : 1);
    adapter.notifyDataSetChanged();
    if (grant.getVisibility() == GONE) nothing.setVisibility(all.isEmpty() ? VISIBLE : GONE);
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
    String[] actions = {
      Texts.t("library.loadLeft"),
      Texts.t("library.loadRight"),
      Texts.t("library.queueLeft"),
      Texts.t("library.queueRight"),
      Texts.t("tip.like.title"),
      Texts.t("tip.dislike.title")
    };
    new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(t.title())
        .setItems(
            actions,
            (dialog, which) -> {
              switch (which) {
                case 0 -> player.session.load(Side.LEFT, t);
                case 1 -> player.session.load(Side.RIGHT, t);
                case 2 -> player.session.enqueue(Side.LEFT, List.of(t));
                case 3 -> player.session.enqueue(Side.RIGHT, List.of(t));
                default -> player.session.vote(List.of(t), which == 4 ? 1 : -1);
              }
              adapter.notifyDataSetChanged();
            })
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
      row.show(shown.get(position));
      return row;
    }
  }

  private final class Row extends LinearLayout {
    private final TextView title, artist;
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

    void show(Track t) {
      title.setText(t.title());
      int vote = player.session.thumbs(t);
      String about = t.artist() + (t.artist().isEmpty() ? "" : " · ") + Ui.clock(t.duration());
      artist.setText(vote > 0 ? "👍 " + about : vote < 0 ? "👎 " + about : about);
      toLeft.setOnClickListener(v -> player.session.enqueue(Side.LEFT, List.of(t)));
      toRight.setOnClickListener(v -> player.session.enqueue(Side.RIGHT, List.of(t)));
    }
  }
}
