package dev.oos.nativepanels;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import java.util.Arrays;

/** Match the normal card while SystemUI hosts inline controls in its reusable guts view. */
final class NotificationControlCorners implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
  private static final int BINDING = 0x7e000000 | View.generateViewId();
  private GradientDrawable panel;
  private float[] original;
  private float radius;

  static void bind(View content) {
    // NotificationMenuRow may return the same content before setGutsContent
    // removes and reattaches it. Keep one listener for that view's lifetime.
    if (content.getTag(BINDING) instanceof NotificationControlCorners) return;
    var corners = new NotificationControlCorners();
    content.setTag(BINDING, corners);
    content.addOnLayoutChangeListener(corners);
    content.addOnAttachStateChangeListener(corners);
  }

  // The theme may have changed the painted layer without changing the row's clip path.
  // Read the base layer, not the inset focus ring. Keep the two ends independent.
  static float[] radii(Object normal) throws ReflectiveOperationException {
    try {
      Object layer = Reflect.method(normal.getClass(), "getBaseBackgroundLayer").invoke(normal);
      if (layer instanceof GradientDrawable shape) {
        float[] corners = shape.getCornerRadii();
        if (corners != null && corners.length == 8) return corners;
      }
    } catch (NoSuchMethodException ignored) {
      // Older builds expose only the array populated by setRadius.
    }
    return Reflect.field(normal.getClass(), "mCornerRadii").get(normal) instanceof float[] corners
        && corners.length == 8 ? corners.clone() : null;
  }

  @Override public void onViewAttachedToWindow(View content) { sync(content); }

  @Override public void onLayoutChange(View content, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
    sync(content);
  }

  private void sync(View content) {
    if (!(content.getParent() instanceof View guts) || !(guts.getParent() instanceof View row)) return;
    try {
      Object normal = Reflect.field(row.getClass(), "mBackgroundNormal").get(row);
      if (normal == null || !(Reflect.field(guts.getClass(), "mBackground").get(guts)
          instanceof GradientDrawable background)) return;
      float[] corners = radii(normal);
      if (corners == null || Arrays.equals(corners, background.getCornerRadii())) return;
      if (panel != background) {
        panel = (GradientDrawable) background.mutate();
        original = panel.getCornerRadii();
        radius = panel.getCornerRadius();
      }
      panel.setCornerRadii(corners);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // A different background implementation can keep the ROM's own clip.
    }
  }

  @Override public void onViewDetachedFromWindow(View content) {
    if (panel == null) return;
    if (original == null) panel.setCornerRadius(radius);
    else panel.setCornerRadii(original);
    panel = null;
    original = null;
  }
}
