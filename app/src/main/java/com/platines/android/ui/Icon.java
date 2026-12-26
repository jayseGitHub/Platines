package com.platines.android.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Les pictos, dessinés sur une grille de 24. */
final class Icon extends Drawable {
  enum Kind {
    PLAY,
    PAUSE,
    START,
    NEXT,
    EJECT,
    LIKE,
    DISLIKE,
    CLOSE,
    SETTINGS,
    SHUFFLE,
    REFRESH,
    DECKS,
    LIBRARY,
    TO_LEFT,
    TO_RIGHT,
    GAME,
    UP,
    DOWN,
    LOAD,
    CLEAR,
    SPLIT,
    HISTORY
  }

  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private Kind kind;

  Icon(Kind kind, int color) {
    this.kind = kind;
    paint.setColor(color);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
    paint.setStrokeWidth(2);
  }

  void set(Kind other) {
    if (kind == other) return;
    kind = other;
    invalidateSelf();
  }

  void color(int color) {
    if (paint.getColor() == color) return;
    paint.setColor(color);
    invalidateSelf();
  }

  @Override
  public void draw(Canvas canvas) {
    float side = Math.min(getBounds().width(), getBounds().height());
    canvas.save();
    canvas.translate(getBounds().exactCenterX() - side / 2, getBounds().exactCenterY() - side / 2);
    canvas.scale(side / 24, side / 24);
    paint.setStyle(Paint.Style.FILL_AND_STROKE);
    path.rewind();
    switch (kind) {
      case PLAY -> triangle(canvas, 7, 4, 20, 12, 7, 20);
      case PAUSE -> {
        canvas.drawRect(6, 5, 9, 19, paint);
        canvas.drawRect(15, 5, 18, 19, paint);
      }
      case START -> {
        canvas.drawRect(5, 5, 6.5f, 19, paint);
        triangle(canvas, 19, 5, 9, 12, 19, 19);
      }
      case NEXT -> {
        triangle(canvas, 4, 5, 14, 12, 4, 19);
        canvas.drawRect(17.5f, 5, 19, 19, paint);
      }
      case EJECT -> {
        triangle(canvas, 5, 13, 12, 4, 19, 13);
        canvas.drawRect(5, 17, 19, 19, paint);
      }
      case LIKE, DISLIKE -> {
        if (kind == Kind.DISLIKE) canvas.rotate(180, 12, 12);
        canvas.drawRect(3, 11, 6, 20, paint);
        path.moveTo(9, 20);
        path.lineTo(9, 11);
        path.lineTo(13, 3);
        path.lineTo(15.5f, 4);
        path.lineTo(14, 10);
        path.lineTo(21, 10);
        path.lineTo(18.5f, 20);
        path.close();
        canvas.drawPath(path, paint);
      }
      case CLOSE -> {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawLine(6, 6, 18, 18, paint);
        canvas.drawLine(18, 6, 6, 18, paint);
      }
      case SETTINGS -> {
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 3; i++) canvas.drawLine(4, 6 + 6 * i, 20, 6 + 6 * i, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawCircle(15, 6, 2, paint);
        canvas.drawCircle(8, 12, 2, paint);
        canvas.drawCircle(14, 18, 2, paint);
      }
      case SHUFFLE -> {
        paint.setStyle(Paint.Style.STROKE);
        path.moveTo(3, 6);
        path.lineTo(7, 6);
        path.lineTo(15, 18);
        path.lineTo(20, 18);
        path.moveTo(3, 18);
        path.lineTo(7, 18);
        path.lineTo(15, 6);
        path.lineTo(20, 6);
        path.moveTo(18, 3.5f);
        path.lineTo(20.5f, 6);
        path.lineTo(18, 8.5f);
        path.moveTo(18, 15.5f);
        path.lineTo(20.5f, 18);
        path.lineTo(18, 20.5f);
        canvas.drawPath(path, paint);
      }
      case REFRESH -> {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawArc(5, 5, 19, 19, -30, 300, false, paint);
        triangle(canvas, 15, 3, 19, 8, 13, 9);
      }
      // Un plateau et son bras.
      case DECKS -> {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawCircle(9.5f, 12, 7, paint);
        path.moveTo(20.5f, 5);
        path.lineTo(20.5f, 13);
        path.lineTo(17.5f, 17.5f);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawCircle(9.5f, 12, 1.2f, paint);
        canvas.drawCircle(20.5f, 5, 0.8f, paint);
      }
      case LIBRARY -> {
        paint.setStyle(Paint.Style.STROKE);
        path.moveTo(9, 18);
        path.lineTo(9, 5);
        path.lineTo(19, 3);
        path.lineTo(19, 16);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawOval(4, 15.5f, 9, 20, paint);
        canvas.drawOval(14, 13.5f, 19, 18, paint);
      }
      // Une liste, et le côté où elle joue.
      case TO_LEFT, TO_RIGHT -> {
        if (kind == Kind.TO_RIGHT) canvas.rotate(180, 12, 12);
        triangle(canvas, 8, 7, 2, 12, 8, 17);
        for (int i = 0; i < 3; i++) canvas.drawRect(12, 5 + 6 * i, 22, 7 + 6 * i, paint);
      }
      // Une manette.
      case GAME -> {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawRoundRect(2, 6.5f, 22, 17.5f, 5.5f, 5.5f, paint);
        canvas.drawLine(5.5f, 12, 10.5f, 12, paint);
        canvas.drawLine(8, 9.5f, 8, 14.5f, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawCircle(15, 13.5f, 0.6f, paint);
        canvas.drawCircle(17.5f, 10.5f, 0.6f, paint);
      }
      case UP, DOWN -> {
        if (kind == Kind.DOWN) canvas.rotate(180, 12, 12);
        canvas.drawRect(11, 10, 13, 20, paint);
        triangle(canvas, 6, 11, 12, 4, 18, 11);
      }
      // Une flèche qui se pose sur le plateau.
      case LOAD -> {
        canvas.drawRect(11.5f, 2, 12.5f, 6, paint);
        triangle(canvas, 8.5f, 6, 15.5f, 6, 12, 9.5f);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawCircle(12, 17, 4.5f, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawCircle(12, 17, 0.8f, paint);
      }
      // Comme sur PC : une tige qui fourche vers la file rose et la file bleue.
      case SPLIT -> {
        int own = paint.getColor();
        paint.setStyle(Paint.Style.STROKE);
        path.moveTo(12, 21);
        path.lineTo(12, 13.5f);
        path.lineTo(6, 7.5f);
        path.moveTo(12, 13.5f);
        path.lineTo(18, 7.5f);
        canvas.drawPath(path, paint);
        paint.setColor(Ui.LEFT);
        triangle(canvas, 3, 3, 3, 10, 10, 3);
        paint.setColor(Ui.RIGHT);
        triangle(canvas, 21, 3, 21, 10, 14, 3);
        paint.setColor(own);
      }
      // Comme sur PC : une horloge qu'on remonte.
      case HISTORY -> {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawArc(4, 4, 21, 21, -135, -270, false, paint);
        triangle(canvas, 1.2f, 5.2f, 8.6f, 4.4f, 4.4f, 11.4f);
        paint.setStyle(Paint.Style.STROKE);
        path.rewind();
        path.moveTo(12.5f, 8);
        path.lineTo(12.5f, 12.5f);
        path.lineTo(16, 14.5f);
        canvas.drawPath(path, paint);
      }
      case CLEAR -> {
        paint.setStyle(Paint.Style.STROKE);
        path.moveTo(9, 6);
        path.lineTo(9, 3.5f);
        path.lineTo(15, 3.5f);
        path.lineTo(15, 6);
        path.moveTo(6, 6);
        path.lineTo(7, 20.5f);
        path.lineTo(17, 20.5f);
        path.lineTo(18, 6);
        canvas.drawPath(path, paint);
        canvas.drawLine(4, 6, 20, 6, paint);
        canvas.drawLine(10, 10, 10, 16.5f, paint);
        canvas.drawLine(14, 10, 14, 16.5f, paint);
      }
    }
    canvas.restore();
  }

  private void triangle(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
    path.rewind();
    path.moveTo(x1, y1);
    path.lineTo(x2, y2);
    path.lineTo(x3, y3);
    path.close();
    paint.setStyle(Paint.Style.FILL_AND_STROKE);
    c.drawPath(path, paint);
  }

  @Override
  public int getIntrinsicWidth() {
    return -1;
  }

  @Override
  public void setAlpha(int alpha) {
    paint.setAlpha(alpha);
  }

  @Override
  public void setColorFilter(ColorFilter filter) {
    paint.setColorFilter(filter);
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
