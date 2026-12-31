package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.graphics.ColorUtils;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.List;

/** Connected icon buttons over the native full-screen, floating and split capture targets. */
final class ScreenshotPicker {
  private record Slot(Object item, RectF hit, RectF icon, Path screen, Path capture) {
    Slot {
      if (hit == null || icon == null || screen == null || capture == null)
        throw new IllegalArgumentException("Incomplete capture target");
    }
  }
  private final View view;
  private final List<?> items;
  private final Slot[] slots;
  private final Method selection;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path background = new Path();
  private final float[] radii = new float[8];
  private final float dp;
  final int selectedColor;
  private final int idleColor, onSelected, onIdle;
  private int pressed = -1;

  static void install(ModuleEntry module, Class<?> widget, ClassLoader loader) throws ReflectiveOperationException {
    Method getter = Reflect.optionalMethod(widget, "getSwitchView");
    Class<?> type = ScreenshotPreview.floatingType(getter, "SwitchPreviewView", loader);
    // Never install drawing hooks on a framework class if the getter only returns View.
    if (type.getClassLoader() == View.class.getClassLoader()) return;
    Method draw = type.getDeclaredMethod("onDraw", Canvas.class);
    module.hook(draw).setId("native-panels:screenshot-picker")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          ScreenshotPicker picker = active((View)chain.getThisObject());
          if (picker != null && picker.draw((Canvas)chain.getArg(0))) return null;
          return chain.proceed();
        });
    module.hook(type.getDeclaredMethod("onTouchEvent", MotionEvent.class))
        .setId("native-panels:screenshot-picker-touch")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          ScreenshotPicker picker = active((View)chain.getThisObject());
          if (picker != null && chain.getArg(0) instanceof MotionEvent event) picker.touch(event);
          return chain.proceed();
        });
  }

  private static ScreenshotPicker active(View view) {
    if (view.getParent() instanceof View row && row.getBackground() instanceof ScreenshotPreview.Shelf shelf
        && shelf.picker != null && shelf.picker.view == view) return shelf.picker;
    return null;
  }

  static ScreenshotPicker bind(View view, ShelfPalette palette) {
    try {
      Object list = view.getClass().getMethod("getIconList").invoke(view);
      if (!(list instanceof List<?> items) || items.size() < 2) return null;
      return new ScreenshotPicker(view, items, palette);
    } catch (ReflectiveOperationException | RuntimeException unsupported) { return null; }
  }

  private ScreenshotPicker(View view, List<?> items, ShelfPalette palette) throws ReflectiveOperationException {
    this.view = view;
    this.items = items;
    selection = view.getClass().getMethod("getCurSelect");
    slots = new Slot[items.size()];
    // OOS 17.11.10 builds these paths from the actual window bounds. Keep
    // references so rotation, RTL and window resizing track its hit testing.
    for (int i = 0; i < slots.length; i++) {
      Object item = items.get(i);
      Class<?> type = item.getClass();
      slots[i] = new Slot(item, (RectF)ScreenshotPreview.hostField(type, "btnRect", "b").get(item),
          (RectF)ScreenshotPreview.hostField(type, "iconRect", "c").get(item),
          (Path)ScreenshotPreview.hostField(type, "bgPath", "f").get(item),
          (Path)ScreenshotPreview.hostField(type, "linePath", "h").get(item));
    }
    Context context = palette.context;
    dp = context.getResources().getDisplayMetrics().density;
    boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    selectedColor = palette.accent;
    onSelected = palette.foreground;
    idleColor = context.getColor(dark ? android.R.color.system_secondary_container_dark
        : android.R.color.system_secondary_container_light);
    onIdle = context.getColor(dark ? android.R.color.system_on_secondary_container_dark
        : android.R.color.system_on_secondary_container_light);
    paint.setStrokeJoin(Paint.Join.ROUND);
  }

  boolean matches(View picker) {
    if (picker != view || items.size() != slots.length) return false;
    for (int i = 0; i < slots.length; i++) if (items.get(i) != slots[i].item) return false;
    return true;
  }

  void touch(MotionEvent event) {
    int next = -1;
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
      for (int i = 0; i < slots.length; i++)
        if (slots[i].hit.contains(event.getX(), event.getY())) next = i;
    }
    if (next != pressed) {
      pressed = next;
      view.invalidate();
    }
  }

  boolean draw(Canvas canvas) {
    if (!matches(view) || view.getWidth() == 0 || view.getHeight() == 0) return false;
    RectF current;
    try {
      current = (RectF)selection.invoke(view);
    } catch (ReflectiveOperationException | RuntimeException unsupported) { return false; }
    if (current == null || current.isEmpty()) return false;
    for (Slot slot : slots) {
      if (slot.hit.isEmpty() || slot.icon.isEmpty() || slot.screen.isEmpty() || slot.capture.isEmpty()) return false;
    }
    // Follow the host's animated selection rectangle. M3 Expressive connected
    // groups use 2dp spacing, 8dp inner corners, 4dp pressed and full checked.
    for (int i = 0; i < slots.length; i++) {
      Slot slot = slots[i];
      float start = i == 0 ? 0 : slot.hit.left + dp;
      float end = i == slots.length - 1 ? view.getWidth() : slot.hit.right - dp;
      float selected = Math.max(0f, 1f - Math.abs(current.centerX() - slot.hit.centerX()) / slot.hit.width());
      float full = Math.min(end - start, view.getHeight()) / 2f;
      float inner = i == pressed ? 4 * dp : 8 * dp + selected * (full - 8 * dp);
      float left = i == 0 ? full : inner, right = i == slots.length - 1 ? full : inner;
      radii[0] = radii[1] = radii[6] = radii[7] = left;
      radii[2] = radii[3] = radii[4] = radii[5] = right;
      background.rewind();
      background.addRoundRect(start, 0, end, view.getHeight(), radii, Path.Direction.CW);
      int fill = ColorUtils.blendARGB(idleColor, selectedColor, selected);
      int ink = selected >= .5f ? onSelected : onIdle;
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(i == pressed ? ColorUtils.blendARGB(fill, ink, .12f) : fill);
      canvas.drawPath(background, paint);

      int save = canvas.save();
      canvas.translate((start + end) / 2, view.getHeight() / 2f);
      float scale = 23 * dp / slot.icon.width();
      canvas.scale(scale, scale);
      canvas.translate(-slot.icon.width() / 2, -slot.icon.height() / 2);
      paint.setColor(ink);
      paint.setAlpha(48);
      canvas.drawPath(slot.screen, paint);
      paint.setStyle(Paint.Style.STROKE);
      paint.setAlpha(255);
      paint.setStrokeWidth(1.5f * dp / scale);
      canvas.drawPath(slot.capture, paint);
      canvas.restoreToCount(save);
    }
    return true;
  }
}
