package dev.oos.nativepanels;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.View;
import com.google.android.material.R;
import com.google.android.material.color.MaterialColors;

/** Inline badge measured as part of the heading, independent of the title's auto-sizing. */
final class CiBadge extends ReplacementSpan {
  private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float padding, top, bottom;

  CiBadge(View view) {
    var metrics = view.getResources().getDisplayMetrics();
    label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, metrics));
    label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    label.setColor(MaterialColors.getColor(view, R.attr.colorOnPrimaryContainer));
    background.setColor(MaterialColors.getColor(view, R.attr.colorPrimaryContainer));
    padding = 5 * metrics.density;
    top = label.ascent() - 3 * metrics.density;
    bottom = label.descent() + 2 * metrics.density;
  }

  @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
    if (fm != null) {
      fm.top = fm.ascent = (int) Math.floor(top);
      fm.bottom = fm.descent = (int) Math.ceil(bottom);
    }
    return (int) Math.ceil(label.measureText(text, start, end) + 2 * padding);
  }

  @Override public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
      int lineTop, int baseline, int lineBottom, Paint paint) {
    float right = x + getSize(paint, text, start, end, null);
    float radius = (bottom - top) / 2;
    canvas.drawRoundRect(x, baseline + top, right, baseline + bottom, radius, radius, background);
    canvas.drawText(text, start, end, x + padding, baseline, label);
  }
}
