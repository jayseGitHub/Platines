package com.platines.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.SparseIntArray;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import com.platines.android.Texts;
import com.platines.core.Track;
import com.platines.core.game.Flames;
import com.platines.core.game.FourLanes;
import com.platines.core.game.Game;
import com.platines.core.game.Scene;
import com.platines.core.game.SongMap;
import java.util.List;
import java.util.Random;

/**
 * « Quatre pistes » en portrait : quatre colonnes sur toute la largeur, un doigt par piste. Le fond
 * suit la musique, les notes descendent en perspective.
 */
final class GameView extends View {
  private static final int[] COLORS = {0xff5ce1e6, 0xffb388ff, 0xffff6fae, 0xffffc857};
  private static final int TEXT = 0xffe8eaf6, GOLD = 0xffffd54a, DIM = 0xff9fa5c9;

  private final FourLanes lanes;
  private final Scene scene;
  private final Runnable onTap;
  private final float dp;

  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint glow = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Paint fire = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final float[] ring = new float[32];
  private final RectF box = new RectF();
  private final Rect source = new Rect();
  // Un halo en transparence seule : il prend la couleur du pinceau, sans rien créer à l'image.
  private final Bitmap halo = halo();
  private final float[][] stars = new float[120][3];
  private final Flames flames = new Flames();
  private final Flames.Road road =
      new Flames.Road() {
        @Override
        public double x(double position, double z) {
          return GameView.this.x(position, z);
        }

        @Override
        public double y(double z) {
          return GameView.this.y(z);
        }

        @Override
        public double scale(double z) {
          return GameView.scale(z);
        }

        @Override
        public double lane() {
          return lane;
        }
      };

  private int w, h;
  private float lane, horizon, hitY, topInset;
  // Doigts posés : identifiant du pointeur → piste.
  private final SparseIntArray fingers = new SparseIntArray();
  private final int[] down = new int[4];
  private boolean running;

  private final Choreographer.FrameCallback frame =
      new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long nanos) {
          if (!running) return;
          lanes.tick();
          invalidate();
          Choreographer.getInstance().postFrameCallback(this);
        }
      };

  GameView(Context context, FourLanes lanes, Runnable onTap) {
    super(context);
    this.lanes = lanes;
    this.scene = lanes.scene();
    this.onTap = onTap;
    dp = getResources().getDisplayMetrics().density;
    Random random = new Random(7);
    for (float[] star : stars) {
      star[0] = (float) (random.nextDouble() * Math.PI * 2);
      star[1] = random.nextFloat();
      star[2] = 0.4f + random.nextFloat();
    }
    stroke.setStyle(Paint.Style.STROKE);
    fire.setBlendMode(BlendMode.PLUS);
    text.setTextAlign(Paint.Align.CENTER);
  }

  private static Bitmap halo() {
    int size = 128;
    Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
    Paint paint = new Paint();
    paint.setShader(
        new RadialGradient(
            size / 2f,
            size / 2f,
            size / 2f,
            new int[] {0xff000000, 0x60000000, 0},
            new float[] {0, 0.45f, 1},
            Shader.TileMode.CLAMP));
    new Canvas(bitmap).drawRect(0, 0, size, size, paint);
    return bitmap;
  }

  void start() {
    if (running) return;
    running = true;
    setKeepScreenOn(true);
    Choreographer.getInstance().postFrameCallback(frame);
  }

  void stop() {
    running = false;
    setKeepScreenOn(false);
    releaseAll();
    Choreographer.getInstance().removeFrameCallback(frame);
  }

  /** La place prise en haut par l'encoche : rien d'écrit n'y va. */
  void topInset(int pixels) {
    topInset = pixels;
    invalidate();
  }

  private void releaseAll() {
    fingers.clear();
    java.util.Arrays.fill(down, 0);
    lanes.releaseAll();
  }

  @Override
  protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    w = width;
    h = height;
    lane = w / 4f;
    // Les pistes des bords touchent ceux de l'écran : le geste « retour » ne doit pas les prendre.
    int top = (int) (h * 0.8f - 110 * dp), bottom = (int) (h * 0.8f + 90 * dp);
    int edge = (int) (40 * dp);
    setSystemGestureExclusionRects(
        List.of(new Rect(0, top, edge, bottom), new Rect(w - edge, top, w, bottom)));
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked(), index = e.getActionIndex(), id = e.getPointerId(index);
    double age = Math.max(0, SystemClock.uptimeMillis() - e.getEventTime()) / 1000.0;
    switch (action) {
      case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
        if (!scene.playing || scene.track == null) {
          // Le premier doigt seulement : un second remettrait aussitôt en pause.
          if (action == MotionEvent.ACTION_DOWN) onTap.run();
          return true;
        }
        if (e.getY(index) < h * 0.4f) return true;
        int i = Math.max(0, Math.min(3, (int) (e.getX(index) / lane)));
        fingers.put(id, i);
        down[i]++;
        lanes.press(i, age);
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
      }
      case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
        int at = fingers.indexOfKey(id);
        if (at < 0) return true;
        int i = fingers.valueAt(at);
        fingers.removeAt(at);
        if (--down[i] <= 0) {
          down[i] = 0;
          lanes.release(i, age);
        }
      }
      case MotionEvent.ACTION_CANCEL -> releaseAll();
      default -> {}
    }
    return true;
  }

  // Perspective : z vaut 0 sur la ligne de frappe, 1 à l'apparition.
  private static float scale(double z) {
    return (float) (1 / (1 + 3 * z));
  }

  private float y(double z) {
    return horizon + (hitY - horizon) * scale(z);
  }

  private float x(double position, double z) {
    return (float) (w / 2f + (position - 2) * lane * scale(z));
  }

  @Override
  protected void onDraw(Canvas canvas) {
    boolean words =
        scene.lyrics != null && !scene.lyrics.hidden() && !scene.lyrics.lines().isEmpty();
    horizon = h * (words ? 0.25f : 0.13f);
    hitY = h * 0.8f;
    canvas.drawColor(0xff070812);
    if (scene.backdrop) backdrop(canvas);
    highway(canvas);
    head(canvas, words);
    message(canvas);
  }

  private void light(Canvas canvas, float cx, float cy, float rx, float ry, int color, float a) {
    glow.setColor(color);
    glow.setAlpha((int) (255 * clamp(a)));
    box.set(cx - rx, cy - ry, cx + rx, cy + ry);
    canvas.drawBitmap(halo, null, box, glow);
  }

  private void backdrop(Canvas canvas) {
    SongMap map = scene.map;
    float[] bands = {0.15f, 0.12f, 0.1f, 0.08f};
    double beat = 0, travelled = scene.now / 4e9;
    if (map != null) {
      for (int b = 0; b < 4; b++) bands[b] = (float) map.level(b, scene.time);
      int i = map.beatAt(scene.time);
      double phase = 0;
      if (i >= 0 && i + 1 < map.beats().length) {
        phase = (scene.time - map.beats()[i]) / (map.beats()[i + 1] - map.beats()[i]);
        beat = Math.exp(-phase * 4);
      }
      travelled = Math.max(0, i) + phase;
    }
    float energy = (bands[0] + bands[1] + bands[2] + bands[3]) / 4;
    // La teinte suit l'équilibre du son : grave vers le bleu-violet, aigu vers le rose.
    double hue = 215 + 130 * (bands[2] + bands[3]) / (energy * 4 + 0.001);
    float cx = w / 2f, reach = h;

    float spread = reach * (0.55f + 0.08f * (float) beat);
    light(canvas, cx, horizon, spread, spread, hsl(hue, 0.75, 0.42), 0.45f + 0.5f * energy);

    fill.setStyle(Paint.Style.FILL);
    for (float[] star : stars) {
      double depth = (star[1] + travelled * 0.06 * star[2]) % 1;
      float radius = (float) (depth * depth * reach * 0.8);
      float size = (float) (0.5 + depth * 1.6 * (1 + bands[3])) * dp;
      fill.setColor(hsl(hue + 40, 0.8, 0.85));
      fill.setAlpha((int) (255 * depth));
      float px = cx + (float) Math.cos(star[0]) * radius;
      float py = horizon + (float) Math.sin(star[0]) * radius;
      canvas.drawRect(px, py, px + size, py + size, fill);
    }

    // Un anneau par temps, qui vient vers le joueur.
    for (int k = 0; k < 8; k++) {
      double depth = (k + (travelled % 1)) / 8;
      double radius = 30 * dp + depth * depth * reach * 0.7;
      // Des segments, pas un chemin : un grand contour coûte trop cher à chaque image.
      for (int i = 0; i <= 8; i++) {
        double a = i * Math.PI / 4 + travelled * 0.08;
        float px = cx + (float) (Math.cos(a) * radius);
        float py = horizon + (float) (Math.sin(a) * radius * 0.9);
        if (i < 8) {
          ring[i * 4] = px;
          ring[i * 4 + 1] = py;
        }
        if (i > 0) {
          ring[i * 4 - 2] = px;
          ring[i * 4 - 1] = py;
        }
      }
      stroke.setColor(hsl(hue + 20 * k, 0.9, 0.65));
      stroke.setAlpha((int) (255 * clamp(depth * (0.14f + 0.4f * bands[0]))));
      stroke.setStrokeWidth((float) (1 + depth * 5 * (0.4 + bands[0])) * dp);
      canvas.drawLines(ring, stroke);
    }
  }

  private void line(Canvas canvas, double p1, double z1, double p2, double z2) {
    canvas.drawLine(x(p1, z1), y(z1), x(p2, z2), y(z2), stroke);
  }

  private void highway(Canvas canvas) {
    fill.setStyle(Paint.Style.FILL);
    path.rewind();
    path.moveTo(x(0, 1), y(1));
    path.lineTo(x(4, 1), y(1));
    path.lineTo(x(4, -0.1), y(-0.1));
    path.lineTo(x(0, -0.1), y(-0.1));
    path.close();
    fill.setColor(0xb0080a18);
    canvas.drawPath(path, fill);
    // La piste touchée s'éclaire.
    for (int i = 0; i < 4; i++)
      if (scene.held[i])
        light(canvas, x(i + 0.5, 0), hitY, lane * 0.75f, lane * 2.2f, COLORS[i], 0.55f);
    stroke.setStrokeWidth(dp);
    stroke.setColor(0x4ca0aae6);
    for (int i = 0; i <= 4; i++) line(canvas, i, 1, i, -0.1);

    double travel = scene.level.travel();
    if (scene.map != null && scene.game != null) {
      double[] beats = scene.map.beats();
      stroke.setColor(0x2ea0aae6);
      for (int i = Math.max(0, scene.map.beatAt(scene.time)); i < beats.length; i++) {
        double z = (beats[i] - scene.time) / travel;
        if (z > 1) break;
        if (z >= -0.1) line(canvas, 0, z, 4, z);
      }
    }
    flames(canvas);

    for (int i = 0; i < 4; i++) {
      float cx = x(i + 0.5, 0), rx = lane * 0.42f, ry = lane * 0.2f;
      fill.setColor(COLORS[i]);
      fill.setAlpha(scene.held[i] ? 130 : 30);
      canvas.drawOval(cx - rx, hitY - ry, cx + rx, hitY + ry, fill);
      stroke.setColor(COLORS[i]);
      stroke.setStrokeWidth((scene.held[i] ? 5 : 2.5f) * dp);
      canvas.drawOval(cx - rx, hitY - ry, cx + rx, hitY + ry, stroke);
      float flash = 1 - (scene.now - scene.flashes[i]) / 220e6f;
      if (scene.flashes[i] != 0 && flash > 0 && flash <= 1) {
        light(canvas, cx, hitY, lane, lane * 0.7f, COLORS[i], flash);
        stroke.setAlpha((int) (255 * flash));
        float out = 1.9f - 0.9f * flash;
        canvas.drawOval(cx - rx * out, hitY - ry * out, cx + rx * out, hitY + ry * out, stroke);
      }
    }

    Game game = scene.game;
    if (game != null) {
      tails(canvas, game, travel);
      notes(canvas, game, travel);
    }
    if (!scene.verdict.isEmpty() && scene.now - scene.verdictAt < 400e6)
      write(canvas, scene.verdict, w / 2f, hitY - lane * 0.8f, 26, TEXT, true);
  }

  /** Des halos additionnés : blancs et chauds là où ils se recouvrent. */
  private void flames(Canvas canvas) {
    flames.step(scene, road, dp);
    for (int i = 0; i < flames.count(); i++) {
      float px = flames.x(i), py = flames.y(i), r = flames.radius(i);
      int color = flames.color(i);
      fire.setColor(color);
      box.set(px - r, py - r * 1.8f, px + r, py + r * 1.2f);
      canvas.drawBitmap(halo, null, box, fire);
    }
  }

  private void notes(Canvas canvas, Game game, double travel) {
    var notes = game.notes();
    int end = game.next();
    while (end < notes.size() && notes.get(end).time() <= scene.time + travel) end++;
    for (int i = end - 1; i >= Math.max(0, game.next() - 8); i--) {
      Game.Verdict verdict = game.verdict(i);
      boolean kept = game.holding(notes.get(i).lane()) == i;
      if (!kept && (verdict == Game.Verdict.PERFECT || verdict == Game.Verdict.GOOD)) continue;
      // Une note sautée (on a changé de place dans le morceau) n'a pas de verdict : cachée.
      if (i < game.next() && verdict == null) continue;
      SongMap.Note n = notes.get(i);
      // La tête d'une note tenue reste sur la ligne.
      double z = kept ? 0 : (n.time() - scene.time) / travel;
      if (z < -0.1 || z > 1) continue;
      float s = scale(z), cx = x(n.lane() + 0.5, z), cy = y(z);
      float a = (float) (verdict == Game.Verdict.MISS ? 0.3 : Math.min(1, (1 - z) * 5));
      float rx = lane * 0.4f * s, ry = lane * 0.19f * s;
      light(canvas, cx, cy, rx * 1.9f, ry * 2.4f, COLORS[n.lane()], a * 0.8f);
      fill.setColor(COLORS[n.lane()]);
      fill.setAlpha((int) (255 * a));
      canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill);
      fill.setColor(0xffffffff);
      fill.setAlpha((int) (217 * a));
      canvas.drawOval(cx - rx * 0.55f, cy - ry * 0.6f, cx + rx * 0.55f, cy + ry * 0.2f, fill);
    }
  }

  /** Les traînes des notes à maintenir. */
  private void tails(Canvas canvas, Game game, double travel) {
    var notes = game.notes();
    for (int i = Math.max(0, game.next() - 24); i < notes.size(); i++) {
      SongMap.Note n = notes.get(i);
      if (n.time() > scene.time + travel) break;
      if (n.length() <= 0) continue;
      Game.Verdict verdict = game.verdict(i);
      boolean kept = game.holding(n.lane()) == i;
      boolean lost = verdict == Game.Verdict.MISS || game.dropped(i);
      // Tenue jusqu'au bout, ou sautée : plus rien à montrer.
      if (!kept && !lost && (verdict != null || i < game.next())) continue;
      double z0 = Math.max(kept ? 0 : -0.1, (n.time() - scene.time) / travel);
      double z1 = Math.min(1, (n.end() - scene.time) / travel);
      if (z1 <= z0) continue;
      float a = scale(z0) * lane * 0.18f, b = scale(z1) * lane * 0.18f;
      float x0 = x(n.lane() + 0.5, z0), x1 = x(n.lane() + 0.5, z1);
      path.rewind();
      path.moveTo(x0 - a, y(z0));
      path.lineTo(x1 - b, y(z1));
      path.lineTo(x1 + b, y(z1));
      path.lineTo(x0 + a, y(z0));
      path.close();
      fill.setColor(COLORS[n.lane()]);
      fill.setAlpha(lost ? 46 : kept ? 220 : 130);
      canvas.drawPath(path, fill);
      if (kept) {
        // Les deux bords seulement : un contour de chemin coûte plus cher.
        stroke.setColor(0xc8ffffff);
        stroke.setStrokeWidth(2 * dp);
        canvas.drawLine(x0 - a, y(z0), x1 - b, y(z1), stroke);
        canvas.drawLine(x0 + a, y(z0), x1 + b, y(z1), stroke);
      }
    }
  }

  /** Avancement, points, titre et paroles. */
  private void head(Canvas canvas, boolean words) {
    Track t = scene.track;
    if (t == null) return;
    float top = topInset + 8 * dp;
    fill.setColor(0x26ffffff);
    canvas.drawRect(0, topInset, w, topInset + 4 * dp, fill);
    if (t.duration() > 0) {
      fill.setColor(COLORS[0]);
      canvas.drawRect(
          0, topInset, (float) (w * clamp(scene.time / t.duration())), topInset + 4 * dp, fill);
    }
    text.setTextAlign(Paint.Align.LEFT);
    write(canvas, String.valueOf(scene.score.points()), 16 * dp, top + 32 * dp, 34, TEXT, true);
    String combo = Texts.t("game.combo", scene.score.combo(), scene.score.multiplier());
    if (scene.auto) combo += " · " + Texts.t("game.auto");
    int heat = Scene.heat(scene.score.combo());
    write(canvas, combo, 16 * dp, top + 54 * dp, 15, heat > 0 ? 0xffffa033 : TEXT, false);
    if (scene.record > 0) {
      boolean beaten = !scene.auto && scene.score.points() > scene.record;
      String record = beaten ? Texts.t("game.newRecord") : Texts.t("game.record", scene.record);
      write(canvas, record, 16 * dp, top + 74 * dp, 14, beaten ? GOLD : DIM, false);
    }
    text.setTextAlign(Paint.Align.CENTER);
    String name = t.artist().isEmpty() ? t.title() : t.artist() + " — " + t.title();
    write(canvas, name, w / 2f, top + 104 * dp, 15, 0xffc5cae9, false);
    if (!scene.banner.isEmpty() && scene.now - scene.bannerAt < 4e9)
      write(canvas, scene.banner, w / 2f, h * 0.6f, 21, GOLD, true);
    if (!words) return;
    String[] sung = scene.lyrics.sung(scene.time);
    write(canvas, sung[0], w / 2f, top + 150 * dp, 24, 0xffffffff, true);
    write(canvas, sung[1], w / 2f, top + 178 * dp, 15, DIM, false);
  }

  private void message(Canvas canvas) {
    String key = null;
    if (scene.track == null) key = "game.empty";
    else if (scene.map == null) key = "game.loading";
    else if (scene.game != null && scene.game.notes().isEmpty()) key = "game.none";
    else if (!scene.playing) key = "android.paused";
    if (key == null) return;
    write(canvas, Texts.t(key), w / 2f, h * 0.55f, 22, TEXT, true);
  }

  /** Un texte trop large rétrécit plutôt que d'être coupé. */
  private void write(
      Canvas canvas, String s, float cx, float y, float sp, int color, boolean bold) {
    if (s.isEmpty()) return;
    text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    float size = sp * dp, room = w - 32 * dp;
    text.setTextSize(size);
    float wide = text.measureText(s);
    if (wide > room) text.setTextSize(size * room / wide);
    text.setColor(color);
    text.setShadowLayer(3 * dp, 0, 1.5f * dp, 0xe0000000);
    canvas.drawText(s, cx, y, text);
  }

  private static float clamp(double v) {
    return (float) Math.max(0, Math.min(1, v));
  }

  /** Couleur en teinte (degrés), saturation et clarté. */
  private static int hsl(double hue, double saturation, double light) {
    double value = light + saturation * Math.min(light, 1 - light);
    float s = value == 0 ? 0 : (float) (2 * (1 - light / value));
    return android.graphics.Color.HSVToColor(
        new float[] {(float) (((hue % 360) + 360) % 360), s, (float) value});
  }
}
