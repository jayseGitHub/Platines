package com.platines.android.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import com.platines.android.Texts;
import com.platines.core.Deck;
import com.platines.core.Playhead;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.WaveStyle;
import com.platines.core.analysis.Waveform;
import java.util.function.DoubleConsumer;

/**
 * La forme d'onde d'une platine, comme sur le PC : en haut l'onde zoomée qui défile sous une tête
 * de lecture fixe, avec une ligne par seconde ; en bas le morceau entier. Glisser l'une ou toucher
 * l'autre déplace la lecture, au moment où le doigt se lève : chaque saut relit le fichier.
 */
final class WaveView extends LinearLayout {
  private static final int BANDS = Waveform.BANDS;

  private final Deck deck;
  private final DoubleConsumer seek;
  private final int[] tones = new int[BANDS], played = new int[BANDS];
  private final Playhead playhead = new Playhead();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Zoomed zoomed;
  private final Overview overview;
  private Track track;
  private byte[] peaks;
  // Les hauteurs des trois couches de chaque tranche, calculées quand l'onde arrive.
  private byte[] layers;
  // Où le doigt veut aller, -1 quand il ne touche à rien.
  private double preview = -1;
  private double lastPosition = -1;
  private boolean lastPlaying;

  WaveView(Context context, Deck deck, Side side, DoubleConsumer seek) {
    super(context);
    this.deck = deck;
    this.seek = seek;
    for (int band = 0; band < BANDS; band++) {
      tones[band] = 0xff000000 | WaveStyle.tone(side, band);
      played[band] = 0xff000000 | WaveStyle.played(side, band);
    }
    setOrientation(VERTICAL);
    zoomed = new Zoomed(context);
    zoomed.setContentDescription(Texts.t("tip.wave.title"));
    addView(zoomed, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    overview = new Overview(context);
    overview.setContentDescription(Texts.t("tip.overview.title"));
    LayoutParams below = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 32));
    below.topMargin = Ui.dp(context, 4);
    addView(overview, below);
  }

  /** À appeler régulièrement ; pendant la lecture, l'onde zoomée s'anime ensuite d'elle-même. */
  void show(Track t, byte[] wave) {
    byte[] usable =
        t != null && wave != null && wave.length == Waveform.size(t.duration()) ? wave : null;
    boolean changed = t != track || usable != peaks;
    if (changed) {
      if (t != track) preview = -1;
      track = t;
      peaks = usable;
      layers = usable == null ? null : layered(usable);
      overview.forget();
    }
    double position = deck.position();
    boolean playing = deck.playing();
    if (changed || position != lastPosition || playing != lastPlaying) {
      lastPosition = position;
      lastPlaying = playing;
      zoomed.invalidate();
      overview.invalidateIfMoved(changed);
    }
  }

  private static byte[] layered(byte[] peaks) {
    byte[] out = new byte[peaks.length];
    for (int i = 0; i < peaks.length; i += BANDS) {
      int below = 255;
      for (int band = 0; band < BANDS; band++) {
        below = WaveStyle.layer(peaks[i + band] & 0xff, band, below);
        out[i + band] = (byte) below;
      }
    }
    return out;
  }

  private double position() {
    return preview >= 0 ? preview : playhead.at(deck.position(), deck.playing(), System.nanoTime());
  }

  private void preview(double seconds) {
    preview = Math.max(0, Math.min(track.duration() - 0.05, seconds));
    zoomed.invalidate();
    overview.invalidate();
  }

  private void release(boolean go) {
    if (go && preview >= 0 && track != null) seek.accept(preview);
    preview = -1;
    zoomed.invalidate();
    overview.invalidate();
  }

  private void flat(Canvas canvas, int w, int h) {
    paint.setColor(tones[1]);
    canvas.drawRect(0, h / 2f, w, h / 2f + 1, paint);
  }

  /** Les deux moitiés d'une couche : ce qui est joué, puis ce qui reste. */
  private void layer(Canvas canvas, float[] lines, int count, int split, int band, float width) {
    paint.setStrokeWidth(width);
    if (split > 0) {
      paint.setColor(played[band]);
      canvas.drawLines(lines, 0, split * 4, paint);
    }
    if (count > split) {
      paint.setColor(tones[band]);
      canvas.drawLines(lines, split * 4, (count - split) * 4, paint);
    }
  }

  private static void line(float[] lines, int at, float x, float mid, float half) {
    lines[at * 4] = x;
    lines[at * 4 + 1] = mid - half;
    lines[at * 4 + 2] = x;
    lines[at * 4 + 3] = mid + half;
  }

  private abstract class Strip extends View {
    // Si le morceau change pendant que le doigt est posé, le geste ne vaut plus.
    private Track touched;

    Strip(Context context) {
      super(context);
      setBackground(Ui.background(context, 0xff000000 | WaveStyle.BACKGROUND, 8));
      setClipToOutline(true);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (track == null || track.duration() <= 0) return false;
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN -> {
          getParent().requestDisallowInterceptTouchEvent(true);
          touched = track;
          down(e.getX());
        }
        case MotionEvent.ACTION_MOVE -> {
          if (track == touched) move(e.getX());
        }
        case MotionEvent.ACTION_UP -> release(track == touched && moved(e.getX()));
        case MotionEvent.ACTION_CANCEL -> release(false);
        default -> {}
      }
      return true;
    }

    abstract void down(float x);

    abstract void move(float x);

    /** Faut-il sauter quand le doigt se lève ici ? */
    abstract boolean moved(float x);
  }

  private final class Zoomed extends Strip {
    private final float[] lines =
        new float[((int) Math.ceil(WaveStyle.SPAN * Waveform.PER_SECOND) + 3) * 4];
    private final Path marker = new Path();
    private final int slop;
    private float downX;
    private double downAt;

    Zoomed(Context context) {
      super(context);
      slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override
    void down(float x) {
      downX = x;
      downAt = position();
    }

    @Override
    void move(float x) {
      if (preview < 0 && !moved(x)) return;
      preview(downAt - (x - downX) * WaveStyle.SPAN / getWidth());
    }

    @Override
    boolean moved(float x) {
      return Math.abs(x - downX) > slop;
    }

    @Override
    protected void onDraw(Canvas canvas) {
      int w = getWidth(), h = getHeight();
      if (track == null || track.duration() <= 0) {
        flat(canvas, w, h);
        return;
      }
      double pos = position(), px = w / WaveStyle.SPAN, t0 = pos - WaveStyle.HEAD * WaveStyle.SPAN;
      if (layers == null) flat(canvas, w, h);
      else bars(canvas, h, pos, t0, px);
      seconds(canvas, w, h, t0, px);
      if (track.end() < track.duration()) {
        paint.setColor(0x32ffffff);
        float end = (float) ((track.end() - t0) * px);
        canvas.drawRect(end, 0, end + Ui.dp(getContext(), 1), h, paint);
      }
      head(canvas, (float) (WaveStyle.HEAD * w), h);
      if (deck.playing() && preview < 0) postInvalidateOnAnimation();
    }

    // Une barre par tranche, accrochée au morceau et non aux pixels : les crêtes ne scintillent pas
    // en défilant.
    private void bars(Canvas canvas, int h, double pos, double t0, double px) {
      int bins = layers.length / BANDS;
      int from = Math.max(0, (int) Math.floor(t0 * Waveform.PER_SECOND));
      int to = Math.min(bins, (int) Math.ceil((t0 + WaveStyle.SPAN) * Waveform.PER_SECOND) + 1);
      int count = Math.max(0, Math.min(lines.length / 4, to - from));
      int split =
          Math.max(0, Math.min(count, (int) Math.ceil(pos * Waveform.PER_SECOND - 0.5) - from));
      float mid = h / 2f, reach = mid - Ui.dp(getContext(), 3);
      float width = (float) (px / Waveform.PER_SECOND) + 0.5f;
      for (int band = 0; band < BANDS; band++) {
        for (int i = 0; i < count; i++) {
          float x = (float) (((from + i + 0.5) / Waveform.PER_SECOND - t0) * px);
          float half = (layers[(from + i) * BANDS + band] & 0xff) * reach / 255f;
          line(lines, i, x, mid, Math.max(0.5f, half));
        }
        layer(canvas, lines, count, split, band, width);
      }
    }

    /** Une ligne par seconde, plus marquée toutes les 5 et 10 s, avec des repères aux bords. */
    private void seconds(Canvas canvas, int w, int h, double t0, double px) {
      Context c = getContext();
      float thin = Math.max(1, Ui.dp(c, 0.7f));
      paint.setTextSize(Ui.dp(c, 10));
      for (int s = Math.max(0, (int) Math.ceil(t0));
          s <= t0 + WaveStyle.SPAN && s <= track.duration();
          s++) {
        float x = (float) ((s - t0) * px);
        boolean big = s % 10 == 0, five = s % 5 == 0;
        paint.setColor(big ? 0x69ffffff : five ? 0x4cffffff : 0x2bffffff);
        canvas.drawRect(x, 0, x + thin, h, paint);
        paint.setColor(big ? 0xf0ffffff : 0xa5ffffff);
        int tick = Ui.dp(c, big ? 9 : five ? 7 : 4);
        canvas.drawRect(x, 0, x + thin, tick, paint);
        canvas.drawRect(x, h - tick, x + thin, h, paint);
        if (five) {
          paint.setColor(0xbeffffff);
          canvas.drawText(Ui.clock(s), x + Ui.dp(c, 3), Ui.dp(c, 11), paint);
        }
      }
    }

    private void head(Canvas canvas, float x, int h) {
      Context c = getContext();
      paint.setColor(WaveStyle.HEAD_COLOR | 0xff000000);
      canvas.drawRect(x - Ui.dp(c, 1), 0, x + Ui.dp(c, 1), h, paint);
      marker.rewind();
      marker.moveTo(x - Ui.dp(c, 5), 0);
      marker.lineTo(x + Ui.dp(c, 5), 0);
      marker.lineTo(x, Ui.dp(c, 7));
      marker.close();
      canvas.drawPath(marker, paint);
    }
  }

  private final class Overview extends Strip {
    private static final int STEP = 2;
    // Le morceau entier ne change pas : ses barres ne sont calculées qu'une fois.
    private float[][] lines;
    private float drawnAt = -1;

    Overview(Context context) {
      super(context);
    }

    @Override
    void down(float x) {
      move(x);
    }

    @Override
    void move(float x) {
      preview(x / getWidth() * track.duration());
    }

    @Override
    boolean moved(float x) {
      return true;
    }

    void forget() {
      lines = null;
    }

    void invalidateIfMoved(boolean changed) {
      if (changed
          || track == null
          || Math.abs(deck.position() / track.duration() * getWidth() - drawnAt) >= 1) invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
      lines = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
      int w = getWidth(), h = getHeight();
      if (track == null || track.duration() <= 0) {
        flat(canvas, w, h);
        return;
      }
      double pos = preview >= 0 ? preview : deck.position();
      float px = (float) (w / track.duration()), head = (float) (pos * px);
      drawnAt = head;
      if (layers == null) flat(canvas, w, h);
      else {
        if (lines == null) lines = whole(w, h);
        int count = lines[0].length / 4;
        int split = Math.max(0, Math.min(count, (int) Math.ceil(head / STEP)));
        for (int band = 0; band < BANDS; band++)
          layer(canvas, lines[band], count, split, band, STEP);
      }
      Context c = getContext();
      float thin = Math.max(1, Ui.dp(c, 0.7f));
      paint.setColor(0x32ffffff);
      float end = (float) (track.end() * px);
      canvas.drawRect(end - thin, 0, end, h, paint);
      // La fenêtre que montre l'onde zoomée.
      float x0 = (float) ((pos - WaveStyle.HEAD * WaveStyle.SPAN) * px);
      float x1 = (float) ((pos + (1 - WaveStyle.HEAD) * WaveStyle.SPAN) * px);
      paint.setColor(0x1affffff);
      canvas.drawRect(x0, 0, x1, h, paint);
      paint.setColor(0x8cffffff);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(thin);
      canvas.drawRect(x0, thin / 2, x1, h - thin / 2, paint);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(WaveStyle.HEAD_COLOR | 0xff000000);
      canvas.drawRect(head - Ui.dp(c, 1), 0, head + Ui.dp(c, 1), h, paint);
    }

    private float[][] whole(int w, int h) {
      int count = (w + STEP - 1) / STEP, bins = peaks.length / BANDS;
      float[][] out = new float[BANDS][count * 4];
      float mid = h / 2f, reach = mid - Ui.dp(getContext(), 3);
      for (int i = 0; i < count; i++) {
        int from = (int) ((long) i * STEP * bins / w);
        int to = Math.max(from + 1, (int) ((long) (i + 1) * STEP * bins / w));
        int below = 255;
        for (int band = 0; band < BANDS; band++) {
          int p = 0;
          for (int bin = from; bin < to && bin < bins; bin++)
            p = Math.max(p, peaks[bin * BANDS + band] & 0xff);
          below = WaveStyle.layer(p, band, below);
          line(out[band], i, i * STEP + STEP / 2f, mid, Math.max(0.5f, below * reach / 255f));
        }
      }
      return out;
    }
  }
}
