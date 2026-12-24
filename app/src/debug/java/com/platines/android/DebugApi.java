package com.platines.android;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import com.gtour.debugkit.DebugKit;
import com.gtour.debugkit.DebugRoutes;
import com.gtour.debugkit.MiniHttp;
import com.platines.core.Deck;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.game.Game;
import com.platines.core.game.Scene;
import com.platines.core.game.SongMap;
import java.io.ByteArrayOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Routes de debug de Platines, pour l'essayer depuis le PC.
 *
 * <pre>
 * GET  /platines                        platines, files, partie en cours
 * POST /load  {"side","title","play"}   charge un morceau par son titre
 * POST /seek  {"side","seconds"}
 * POST /play  {"side"}                  lecture ou pause
 * POST /auto
 * POST /eject {"side"}
 * POST /volume {"value":0}              volume du mixer : essayer sans bruit
 * POST /notes {"title"}                 les notes calculées, toutes les attaques au niveau difficile
 * POST /onset {"title","from"}          instant du premier son fort après {@code from}, par la lecture
 * POST /hit   {"lanes":[0,2],"ms":900}  doigts posés sur des pistes du jeu (évènements tactiles)
 * POST /drive {"ms":5000}               fait avancer le jeu quand l'écran ne le fait pas
 * POST /render                          l'écran dessiné en PNG, même téléphone verrouillé
 * </pre>
 */
public final class DebugApi implements DebugRoutes {
  @Override
  public MiniHttp.Response handle(Activity activity, String method, String path, JSONObject in)
      throws Exception {
    if (activity == null) return null;
    Player player = player(activity);
    return switch (path) {
      case "/platines" -> DebugKit.onUi(() -> DebugKit.ok(state(player)));
      case "/load" ->
          DebugKit.onUi(
              () -> {
                Side side = side(in);
                for (Track t : player.tracks())
                  if (t.title().equals(in.getString("title"))) {
                    player.session.load(side, t);
                    if (in.optBoolean("play")) player.session.togglePlay(side);
                    return DebugKit.ok(state(player));
                  }
                return DebugKit.error(404, "titre inconnu");
              });
      case "/seek" ->
          DebugKit.onUi(
              () -> {
                player.mixer.seek(player.mixer.deck(side(in)), in.getDouble("seconds"));
                return DebugKit.ok(state(player));
              });
      case "/play" ->
          DebugKit.onUi(
              () -> {
                player.session.togglePlay(side(in));
                return DebugKit.ok(state(player));
              });
      case "/auto" ->
          DebugKit.onUi(
              () -> {
                player.session.setAuto(!player.session.auto());
                return DebugKit.ok(state(player));
              });
      case "/volume" ->
          DebugKit.onUi(
              () -> {
                player.mixer.setMaster(in.getDouble("value"));
                return DebugKit.ok(state(player));
              });
      case "/eject" ->
          DebugKit.onUi(
              () -> {
                player.session.eject(side(in));
                return DebugKit.ok(state(player));
              });
      case "/hit" -> hit(activity, in);
      case "/render" -> render(activity);
      case "/drive" -> {
        Handler main = new Handler(Looper.getMainLooper());
        long end = SystemClock.uptimeMillis() + in.optLong("ms", 5000);
        main.post(
            new Runnable() {
              @Override
              public void run() {
                player.lanes.tick();
                if (SystemClock.uptimeMillis() < end) main.postDelayed(this, 16);
              }
            });
        yield DebugKit.ok(new JSONObject().put("ok", true));
      }
      case "/notes" -> notes(player, in);
      case "/onset" -> onset(player, in);
      default -> null;
    };
  }

  private static Track track(Player player, JSONObject in) throws Exception {
    return DebugKit.onUi(
        () -> {
          for (Track t : player.tracks()) if (t.title().equals(in.getString("title"))) return t;
          throw new IllegalArgumentException("titre inconnu");
        });
  }

  private static MiniHttp.Response notes(Player player, JSONObject in) throws Exception {
    long start = System.nanoTime();
    SongMap map = player.prepare(track(player, in));
    JSONArray notes = new JSONArray();
    for (SongMap.Note n : map.notes(SongMap.Difficulty.HARD))
      notes.put(
          new JSONArray()
              .put(Math.round(n.time() * 1000) / 1000.0)
              .put(n.lane())
              .put(Math.round(n.length() * 100) / 100.0));
    return DebugKit.ok(
        new JSONObject()
            .put("bpm", map.bpm())
            .put("ms", (System.nanoTime() - start) / 1000000)
            .put("notes", notes));
  }

  private static MiniHttp.Response onset(Player player, JSONObject in) throws Exception {
    double from = in.getDouble("from");
    Track t = track(player, in);
    try (AudioFileReader reader = new AudioFileReader(player.file(t), from)) {
      long frames = 0;
      int got;
      while ((got = reader.read()) >= 0 && frames < reader.rate() * 3L) {
        float[] x = reader.samples();
        for (int i = 0; i < got; i++)
          if (Math.abs(x[2 * i]) > 0.3f)
            return DebugKit.ok(
                new JSONObject().put("at", from + (double) (frames + i) / reader.rate()));
        frames += got;
      }
    }
    return DebugKit.error(404, "silence");
  }

  private static Side side(JSONObject in) {
    return in.optString("side").equalsIgnoreCase("right") ? Side.RIGHT : Side.LEFT;
  }

  private static MiniHttp.Response hit(Activity activity, JSONObject in) throws Exception {
    JSONArray lanes = in.getJSONArray("lanes");
    Handler main = new Handler(Looper.getMainLooper());
    return DebugKit.onUi(
        () -> {
          View game = find(activity.getWindow().getDecorView(), "GameView");
          if (game == null || game.getWidth() == 0) return DebugKit.error(409, "jeu pas affiché");
          long down = SystemClock.uptimeMillis();
          int count = lanes.length();
          for (int i = 0; i < count; i++)
            touch(game, lanes, down, i + 1, i == 0 ? MotionEvent.ACTION_DOWN : pointer(i, false));
          main.postDelayed(
              () -> {
                try {
                  for (int i = count - 1; i >= 0; i--)
                    touch(
                        game,
                        lanes,
                        down,
                        i + 1,
                        i == 0 ? MotionEvent.ACTION_UP : pointer(i, true));
                } catch (org.json.JSONException e) {
                  throw new IllegalArgumentException(e);
                }
              },
              in.optLong("ms", 80));
          JSONArray held = new JSONArray();
          for (boolean h : player(activity).lanes.scene().held) held.put(h);
          return DebugKit.ok(new JSONObject().put("held", held));
        });
  }

  private static int pointer(int index, boolean up) {
    int action = up ? MotionEvent.ACTION_POINTER_UP : MotionEvent.ACTION_POINTER_DOWN;
    return action | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
  }

  /** Un évènement avec les {@code count} premiers doigts, comme Android les enverrait. */
  private static void touch(View game, JSONArray lanes, long down, int count, int action)
      throws org.json.JSONException {
    MotionEvent.PointerProperties[] who = new MotionEvent.PointerProperties[count];
    MotionEvent.PointerCoords[] where = new MotionEvent.PointerCoords[count];
    for (int i = 0; i < count; i++) {
      who[i] = new MotionEvent.PointerProperties();
      who[i].id = i;
      where[i] = new MotionEvent.PointerCoords();
      where[i].x = game.getWidth() * (lanes.getInt(i) + 0.5f) / 4;
      where[i].y = game.getHeight() * 0.8f;
    }
    MotionEvent event =
        MotionEvent.obtain(
            down, SystemClock.uptimeMillis(), action, count, who, where, 0, 0, 1, 1, 0, 0, 0, 0);
    game.dispatchTouchEvent(event);
    event.recycle();
  }

  private static MiniHttp.Response render(Activity activity) throws Exception {
    byte[] png =
        DebugKit.onUi(
            () -> {
              View root = activity.getWindow().getDecorView();
              DisplayMetrics screen = activity.getResources().getDisplayMetrics();
              int w = screen.widthPixels, h = screen.heightPixels;
              root.measure(
                  View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                  View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
              root.layout(0, 0, w, h);
              if (find(root, "GameView") != null) player(activity).lanes.tick();
              Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
              root.draw(new Canvas(image));
              ByteArrayOutputStream bytes = new ByteArrayOutputStream();
              image.compress(Bitmap.CompressFormat.PNG, 100, bytes);
              return bytes.toByteArray();
            });
    return MiniHttp.Response.png(png);
  }

  /** La première vue visible de ce nom. */
  private static View find(View v, String name) {
    if (v.getVisibility() != View.VISIBLE) return null;
    if (v.getClass().getSimpleName().equals(name)) return v;
    if (v instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        View found = find(group.getChildAt(i), name);
        if (found != null) return found;
      }
    return null;
  }

  private static Player player(Activity activity) {
    return ((PlatinesApp) activity.getApplication()).player();
  }

  private static JSONObject state(Player player) throws Exception {
    JSONObject out = new JSONObject();
    for (Side s : Side.values()) {
      Deck d = player.mixer.deck(s);
      out.put(
          s.name().toLowerCase(java.util.Locale.ROOT),
          new JSONObject()
              .put("title", d.track() == null ? "" : d.track().title())
              .put("position", d.position())
              .put("duration", d.track() == null ? 0 : d.track().duration())
              .put("playing", d.playing())
              .put("wave", d.track() != null && player.wave(d.track()) != null)
              .put("queue", player.session.queue(s).size()));
    }
    out.put("tracks", player.tracks().size());
    out.put("latency", player.outputLatency());
    out.put("underruns", player.underruns());
    out.put("crossfader", player.mixer.crossfader());
    out.put("auto", player.session.auto());
    Scene scene = player.lanes.scene();
    JSONObject game =
        new JSONObject()
            .put("title", scene.track == null ? "" : scene.track.title())
            .put("time", scene.time)
            .put("playing", scene.playing)
            .put("points", scene.score.points())
            .put("combo", scene.score.combo())
            .put("hits", scene.score.hits())
            .put("missed", scene.score.missed())
            .put("verdict", scene.verdict)
            .put("delay", player.lanes.delay());
    if (scene.map != null && scene.game != null) {
      game.put("bpm", scene.map.bpm()).put("notes", scene.game.notes().size());
      JSONArray next = new JSONArray();
      for (int i = scene.game.next(); i < scene.game.notes().size() && next.length() < 12; i++) {
        SongMap.Note n = scene.game.notes().get(i);
        Game.Verdict v = scene.game.verdict(i);
        next.put(
            new JSONArray()
                .put(Math.round(n.time() * 1000) / 1000.0)
                .put(n.lane())
                .put(Math.round(n.length() * 100) / 100.0)
                .put(v == null ? "" : v.name()));
      }
      game.put("next", next);
    }
    out.put("game", game);
    return out;
  }
}
