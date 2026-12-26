package dev.oos.nativepanels;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Monochrome shelf actions independent of OOS artwork, intrinsic padding and icon themes. */
final class ShelfIcon extends Drawable {
  enum Action { SHARE, DEVICES, SCROLL, SAVE, LOG, WALLET, CLIPBOARD, CHEVRON }
  private final Action action;
  private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

  ShelfIcon(Action action, int color) {
    this.action = action;
    ink.setColor(color);
    ink.setStrokeWidth(2);
    ink.setStrokeCap(Paint.Cap.ROUND);
    if (action != Action.SHARE) ink.setStyle(Paint.Style.STROKE);
  }

  @Override public void draw(Canvas canvas) {
    Rect bounds = getBounds();
    int save = canvas.save();
    try {
      canvas.translate(bounds.left, bounds.top);
      canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
      switch (action) {
        case SHARE -> {
          canvas.drawLine(6, 12, 18, 5, ink);
          canvas.drawLine(6, 12, 18, 19, ink);
          canvas.drawCircle(6, 12, 3, ink);
          canvas.drawCircle(18, 5, 3, ink);
          canvas.drawCircle(18, 19, 3, ink);
        }
        case DEVICES -> {
          canvas.drawLine(2, 18, 10, 18, ink);
          canvas.drawLine(4, 17, 4, 5, ink);
          canvas.drawLine(4, 5, 18, 5, ink);
          canvas.drawRoundRect(14, 9, 21, 20, 1, 1, ink);
        }
        case SCROLL -> {
          canvas.drawLine(5, 3, 19, 3, ink);
          canvas.drawLine(5, 21, 19, 21, ink);
          canvas.drawLine(12, 7, 12, 17, ink);
          for (int x = 9; x <= 15; x += 6) {
            canvas.drawLine(x, 10, 12, 7, ink);
            canvas.drawLine(x, 14, 12, 17, ink);
          }
        }
        case SAVE -> {
          canvas.drawLine(5, 3, 13, 3, ink);
          canvas.drawLine(5, 3, 5, 21, ink);
          canvas.drawLine(5, 21, 12, 17, ink);
          canvas.drawLine(12, 17, 19, 21, ink);
          canvas.drawLine(19, 21, 19, 11, ink);
          canvas.drawLine(16, 5, 22, 5, ink);
          canvas.drawLine(19, 2, 19, 8, ink);
        }
        case LOG -> {
          canvas.drawRoundRect(4, 3, 20, 21, 2, 2, ink);
          for (int y = 8; y <= 16; y += 4) canvas.drawLine(8, y, y == 16 ? 13 : 16, y, ink);
        }
        case WALLET -> {
          canvas.drawRoundRect(3, 5, 21, 19, 2, 2, ink);
          canvas.drawRoundRect(14, 9, 21, 15, 2, 2, ink);
        }
        case CLIPBOARD -> {
          canvas.drawRoundRect(4, 4, 20, 21, 2, 2, ink);
          canvas.drawRoundRect(9, 2, 15, 6, 2, 2, ink);
          canvas.drawLine(8, 11, 16, 11, ink);
          canvas.drawLine(8, 15, 14, 15, ink);
        }
        case CHEVRON -> {
          if (getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, 12, 12);
          canvas.drawLine(10, 7, 15, 12, ink);
          canvas.drawLine(10, 17, 15, 12, ink);
        }
      }
    } finally { canvas.restoreToCount(save); }
  }

  @Override public int getIntrinsicWidth() { return 24; }
  @Override public int getIntrinsicHeight() { return 24; }
  @Override public void setAlpha(int alpha) {
    if (ink.getAlpha() != alpha) { ink.setAlpha(alpha); invalidateSelf(); }
  }
  @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
