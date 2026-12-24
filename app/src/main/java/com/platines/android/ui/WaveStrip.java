package com.platines.android.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import java.util.function.DoubleConsumer;

/** La forme d'onde du morceau d'une platine ; toucher ou glisser déplace la lecture. */
final class WaveStrip extends View {
  private final Paint paint = new Paint();
  private final int color;
  private final DoubleConsumer seek;
  private Track track;
  private byte[] peaks;
  private double position;
  // La hauteur de chaque colonne pour les trois bandes, recalculée quand l'onde change.
  private float[] columns = new float[0];
  private float shownAt = -1;

  WaveStrip(Context context, int color, DoubleConsumer seek) {
    super(context);
    this.color = color;
    this.seek = seek;
    setBackground(Ui.background(context, 0xff101115, 8));
  }

  void show(Track t, byte[] wave, double at) {
    boolean changed = t != track || wave != peaks;
    track = t;
    peaks = wave;
    position = at;
    if (changed) columns = new float[0];
    float x = track == null ? 0 : (float) (position / track.duration() * getWidth());
    if (changed || Math.abs(x - shownAt) >= 1) invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth(), h = getHeight();
    float mid = h / 2f;
    paint.setColor(0x40ffffff);
    canvas.drawRect(0, mid, w, mid + 1, paint);
    if (track == null || track.duration() <= 0) return;
    float head = (float) (position / track.duration() * w);
    shownAt = head;
    if (peaks != null) {
      if (columns.length != w * Waveform.BANDS) measure(w);
      for (int x = 0; x < w; x += 2) {
        for (int band = 0; band < Waveform.BANDS; band++) {
          float half = columns[x * Waveform.BANDS + band] * mid * 0.92f;
          paint.setColor(band == 0 ? color : band == 1 ? 0xffc9cbe0 : 0xffffffff);
          paint.setAlpha(x < head ? 70 : band == 0 ? 255 : 190);
          canvas.drawRect(x, mid - half, x + 2, mid + half, paint);
        }
      }
    }
    paint.setColor(0xffff9d2e);
    canvas.drawRect(head - 2, 0, head + 2, h, paint);
  }

  private void measure(int w) {
    columns = new float[w * Waveform.BANDS];
    int bins = peaks.length / Waveform.BANDS;
    for (int x = 0; x < w; x += 2) {
      int from = (int) ((long) x * bins / w), to = (int) ((long) (x + 2) * bins / w);
      for (int i = from; i < Math.max(to, from + 1) && i < bins; i++)
        for (int band = 0; band < Waveform.BANDS; band++) {
          float v = (peaks[i * Waveform.BANDS + band] & 0xff) / 255f;
          int at = x * Waveform.BANDS + band;
          if (v > columns[at]) columns[at] = v;
        }
    }
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (track == null) return false;
    if (e.getAction() == MotionEvent.ACTION_DOWN)
      getParent().requestDisallowInterceptTouchEvent(true);
    if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_UP)
      seek.accept(Math.max(0, Math.min(1, e.getX() / getWidth())) * track.duration());
    return true;
  }
}
