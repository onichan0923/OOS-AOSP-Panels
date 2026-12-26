package dev.oos.nativepanels;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Monochrome shelf actions independent of OOS artwork, intrinsic padding and icon themes. */
final class ShelfIcon extends Drawable {
  enum Action { SHARE, DEVICES }
  private final Action action;
  private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

  ShelfIcon(Action action, int color) {
    this.action = action;
    ink.setColor(color);
    ink.setStrokeWidth(2);
    ink.setStrokeCap(Paint.Cap.ROUND);
  }

  @Override public void draw(Canvas canvas) {
    Rect bounds = getBounds();
    int save = canvas.save();
    try {
      canvas.translate(bounds.left, bounds.top);
      canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
      if (action == Action.SHARE) {
        canvas.drawLine(6, 12, 18, 5, ink);
        canvas.drawLine(6, 12, 18, 19, ink);
        canvas.drawCircle(6, 12, 3, ink);
        canvas.drawCircle(18, 5, 3, ink);
        canvas.drawCircle(18, 19, 3, ink);
      } else {
        ink.setStyle(Paint.Style.STROKE);
        canvas.drawLine(2, 18, 10, 18, ink);
        canvas.drawLine(4, 17, 4, 5, ink);
        canvas.drawLine(4, 5, 18, 5, ink);
        canvas.drawRoundRect(14, 9, 21, 20, 1, 1, ink);
      }
    } finally { canvas.restoreToCount(save); }
  }

  @Override public int getIntrinsicWidth() { return 24; }
  @Override public int getIntrinsicHeight() { return 24; }
  @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
