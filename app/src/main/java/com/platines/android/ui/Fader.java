package com.platines.android.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.DoubleConsumer;

/**
 * Le crossfader, dessiné comme celui du PC, de -1 (gauche) à 1 (droite). On le fait glisser ; un
 * double appui le remet au milieu. {@code onSlide} n'est appelé que pour un geste de la personne,
 * jamais par {@link #show}.
 */
final class Fader extends View {
  private static final float CAP_W = 56, CAP_H = 40, HEIGHT = CAP_H + 22;

  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final String leftLabel, rightLabel;
  private final DoubleConsumer onSlide;
  private final GestureDetector doubleTap;
  private double value;
  private boolean held, centred;

  Fader(Context context, String name, String leftLabel, String rightLabel, DoubleConsumer onSlide) {
    super(context);
    this.leftLabel = leftLabel;
    this.rightLabel = rightLabel;
    this.onSlide = onSlide;
    setContentDescription(name);
    doubleTap =
        new GestureDetector(
            context,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDoubleTap(MotionEvent e) {
                centred = true;
                slide(0);
                return true;
              }
            });
  }

  /** Affiche une position venue d'ailleurs (fondu en cours). Ignoré pendant qu'on le tient. */
  void show(double v) {
    if (held || v == value) return;
    value = v;
    invalidate();
  }

  private void slide(double v) {
    value = Math.max(-1, Math.min(1, v));
    onSlide.accept(value);
    invalidate();
  }

  private float dp(float v) {
    return Ui.dp(getContext(), v);
  }

  /** La place laissée à chaque bout, pour que le curseur ne sorte pas. */
  private float margin() {
    return dp(CAP_W) / 2 + dp(2);
  }

  private double valueAt(float x) {
    return -1 + 2 * (x - margin()) / Math.max(1, getWidth() - 2 * margin());
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) centred = false;
    doubleTap.onTouchEvent(e);
    if (action == MotionEvent.ACTION_DOWN) {
      getParent().requestDisallowInterceptTouchEvent(true);
      held = true;
    }
    // Après un double appui, le doigt encore posé ne doit pas l'écarter du milieu.
    if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) && !centred)
      slide(valueAt(e.getX()));
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held = false;
    return true;
  }

  @Override
  protected void onMeasure(int width, int height) {
    setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(Math.round(dp(HEIGHT)), height));
  }

  @Override
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    info.setClassName("android.widget.SeekBar");
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
  }

  @Override
  public boolean performAccessibilityAction(int action, Bundle arguments) {
    if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) slide(value + 0.25);
    else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) slide(value - 0.25);
    else return super.performAccessibilityAction(action, arguments);
    return true;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float margin = margin(), span = getWidth() - 2 * margin, mid = dp(CAP_H) / 2;

    // La glissière et ses cinq repères, celui du milieu plus haut.
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xff0c0d0f);
    canvas.drawRoundRect(
        margin - dp(6), mid - dp(4), margin + span + dp(6), mid + dp(4), dp(4), dp(4), paint);
    paint.setColor(0xff6a6a6a);
    for (int i = 0; i <= 4; i++) {
      float x = margin + span * i / 4, h = dp(i == 2 ? 13 : 9);
      canvas.drawRect(x - dp(0.75f), mid - dp(7) - h, x + dp(0.75f), mid - dp(7), paint);
    }

    // Le curseur : deux rainures et un trait orange.
    float x = margin + (float) (span * (value + 1) / 2), half = dp(CAP_W) / 2;
    float top = dp(1), bottom = dp(CAP_H) - dp(1);
    paint.setColor(0xff34363b);
    canvas.drawRoundRect(x - half, top, x + half, bottom, dp(9), dp(9), paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(dp(1.5f));
    paint.setColor(0xff8a8a8a);
    canvas.drawRoundRect(x - half, top, x + half, bottom, dp(9), dp(9), paint);
    canvas.drawLine(x - dp(15), dp(10), x - dp(15), bottom - dp(9), paint);
    canvas.drawLine(x + dp(15), dp(10), x + dp(15), bottom - dp(9), paint);
    paint.setStrokeWidth(dp(4));
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setColor(0xffff8c1a);
    canvas.drawLine(x, dp(8), x, bottom - dp(7), paint);
    paint.setStrokeCap(Paint.Cap.BUTT);

    paint.setStyle(Paint.Style.FILL);
    paint.setTypeface(Typeface.DEFAULT_BOLD);
    paint.setTextSize(
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 13, getResources().getDisplayMetrics()));
    float base = dp(HEIGHT) - dp(4);
    paint.setColor(Ui.LEFT);
    paint.setTextAlign(Paint.Align.LEFT);
    canvas.drawText(leftLabel, dp(6), base, paint);
    paint.setColor(Ui.RIGHT);
    paint.setTextAlign(Paint.Align.RIGHT);
    canvas.drawText(rightLabel, getWidth() - dp(6), base, paint);
  }
}
