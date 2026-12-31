package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;

/** Match the normal card while SystemUI hosts inline controls in its reusable guts view. */
final class NotificationControlCorners implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
  private static final int BINDING = 0x7e000000 | View.generateViewId();
  private record Surface(WeakReference<Object> normal, float[] radii, Path clip) {}
  private Surface surface;
  private boolean themed;
  private final RectF bounds = new RectF();
  private GradientDrawable panel;
  private float[] original;
  private float radius;

  static String bind(View content, View row, Object hook, Runnable installClip) {
    // NotificationMenuRow may return the same content before setGutsContent
    // removes and reattaches it. Refresh the shape on every press, even on reuse.
    NotificationControlCorners binding;
    if (content.getTag(BINDING) instanceof NotificationControlCorners previous) {
      binding = previous;
    } else {
      binding = new NotificationControlCorners();
      content.setTag(BINDING, binding);
      content.addOnLayoutChangeListener(binding);
      content.addOnAttachStateChangeListener(binding);
    }
    binding.surface = capture(row, hook);
    if (binding.surface == null) return "SystemUI";
    if (binding.surface.clip != null) installClip.run();
    float[] corners = binding.surface.radii;
    return "COE/" + Math.round(corners[0]) + "/" + Math.round(corners[4]);
  }

  // COE replaces NotificationBackgroundView.onDraw without changing the ROM drawable.
  // Read the exact surface it drew before opening guts, including group and section edges.
  private static Surface capture(View row, Object hook) {
    if (hook == null) return null;
    try {
      Object normal = Reflect.field(row.getClass(), "mBackgroundNormal").get(row);
      if (normal == null || !(Reflect.field(hook.getClass(), "drawStates").get(hook) instanceof Map<?, ?> states))
        return null;
      Object state;
      synchronized (states) { state = states.get(normal); }
      if (state == null || !(Reflect.method(state.getClass(), "getCornerRadii").invoke(state)
          instanceof float[] values) || values.length != 8) return null;
      for (float value : values) if (!Float.isFinite(value) || value < 0f) return null;
      var field = Reflect.optionalField(normal.getClass(), "mCornerRadii");
      boolean clipped = field != null && field.get(normal) instanceof float[] stock && stock.length == 8
          && (stock[0] > values[0] || stock[4] > values[4]);
      return new Surface(new WeakReference<>(normal), values.clone(), clipped ? new Path() : null);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return null;
    }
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

  // A smaller custom radius would still get cut off by the row's stock clip.
  // Keep its live bounds (including scroll/overlap insets) and never edit its shared Path.
  static Path clip(ViewGroup guts, Path original) {
    if (original.isEmpty()) return original;
    NotificationControlCorners binding = null;
    for (int i = 0; i < guts.getChildCount(); i++) {
      if (guts.getChildAt(i).getTag(BINDING) instanceof NotificationControlCorners candidate && candidate.themed) {
        if (binding != null) return original;
        binding = candidate;
      }
    }
    if (binding == null || binding.surface == null || binding.surface.clip == null) return original;
    original.computeBounds(binding.bounds, true);
    Path path = binding.surface.clip;
    path.rewind();
    path.addRoundRect(binding.bounds, binding.surface.radii, Path.Direction.CW);
    return path;
  }

  @Override public void onViewAttachedToWindow(View content) { sync(content, true); }

  @Override public void onLayoutChange(View content, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
    sync(content, false);
  }

  // NotificationGuts loads its background only in onFinishInflate. A later open can bind
  // new controls after a theme change while the same drawable still has the previous fill.
  private static void refreshFill(Context context, GradientDrawable background) {
    try {
      int id = context.getResources().getIdentifier("notification_guts_bg", "drawable", Protocol.TARGET);
      if (id == 0 || !(context.getDrawable(id) instanceof GradientDrawable current)) return;
      var fill = current.getColor();
      if (fill == null || fill.equals(background.getColor())) return;
      background.mutate();
      background.setColor(fill);
    } catch (Resources.NotFoundException unavailable) {
      // Keep the host background and continue matching the row's corners.
    }
  }

  private void sync(View content, boolean attaching) {
    themed = false;
    if (!(content.getParent() instanceof View guts) || !(guts.getParent() instanceof View row)) return;
    try {
      if (!(Reflect.field(guts.getClass(), "mBackground").get(guts) instanceof GradientDrawable background))
        return;
      if (attaching) refreshFill(content.getContext(), background);
      Object normal = Reflect.field(row.getClass(), "mBackgroundNormal").get(row);
      if (normal == null) return;
      themed = surface != null && surface.normal.get() == normal;
      float[] corners = themed ? surface.radii : radii(normal);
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
    themed = false;
    if (panel == null) return;
    if (original == null) panel.setCornerRadius(radius);
    else panel.setCornerRadii(original);
    panel = null;
    original = null;
  }
}
