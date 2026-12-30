package dev.oos.nativepanels;

import android.graphics.Rect;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import java.lang.ref.WeakReference;

/** Keep 18 dp between the last notification and the painted edge of the footer actions. */
final class NotificationFooterSpacing {
  private static final int GAP_DP = 18;
  private WeakReference<View> adjusted;
  private int originalTop;
  private volatile String status = "";

  void bind(View footer, View button) {
    reset();
    // SystemUI adds the footer to the stack before binding it. The divider is 8 dp
    // on OPlus and can be changed by COE, so use the live layout value.
    if (!(footer.getParent() instanceof View stack) || !(button.getParent() instanceof View row)
        || !(row.getParent() instanceof View content) || content.getParent() != footer
        || !(button.getBackground() instanceof LayerDrawable layers) || layers.getNumberOfLayers() == 0
        || !(layers.getDrawable(0) instanceof InsetDrawable fill)) return;
    try {
      Object algorithm = Reflect.field(stack.getClass(), "mStackScrollAlgorithm").get(stack);
      if (algorithm == null) return;
      float divider = Reflect.field(algorithm.getClass(), "mPaddingBetweenElements").getFloat(algorithm);
      // The ripple can report zero optical insets before its first layout. Its
      // inset fill already knows the gap between the touch target and the paint.
      Rect padding = new Rect();
      fill.getPadding(padding);
      int inset = padding.top;
      int gap = Math.round(GAP_DP * footer.getResources().getDisplayMetrics().density);
      if (!Float.isFinite(divider) || divider < 0 || inset < 0 || divider + inset > gap) return;
      int top = gap - Math.round(divider) - inset;
      if (content.getPaddingTop() != top) {
        adjusted = new WeakReference<>(content);
        originalTop = content.getPaddingTop();
        setTop(content, top);
      }
      status = " gapPx=" + Math.round(divider) + "+" + top + "+" + inset;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // A different stack implementation can keep its own spacing.
    }
  }

  void reset() {
    View content = adjusted == null ? null : adjusted.get();
    if (content != null) setTop(content, originalTop);
    adjusted = null;
    status = "";
  }

  private static void setTop(View content, int top) {
    content.setPaddingRelative(content.getPaddingStart(), top, content.getPaddingEnd(), content.getPaddingBottom());
  }

  String status() { return status; }
}
