package dev.oos.nativepanels;

import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Screenshot 17.11.10 longshot_done_float draws the photo on a full-window canvas.
 * Keep that canvas, gesture coordinates, bitmap, and the original button listeners. */
final class LongshotPreview {
  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> type = Class.forName(ScreenshotPreview.PACKAGE + ".ui.widget.longshot.LongshotFloatContainer",
        false, loader);
    Method anim = type.getDeclaredMethod("setAnim", boolean.class);
    Field outline = Reflect.field(type, "y");
    Field border = Reflect.field(type, "z");
    if (anim.getReturnType() != void.class || outline.getType() != Path.class
        || border.getType() != Paint.class) return;
    WeakHashMap<View, Pending> entering = new WeakHashMap<>();
    module.hook(anim).setId("native-panels:longshot-preview")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!(chain.getThisObject() instanceof View photo)) return result;
          if ((boolean) chain.getArg(0)) {
            Controls controls = controls(photo);
            if (controls == null || controls.rail.getVisibility() != View.VISIBLE) return result;
            Bundle settings = ScreenshotPreview.settings(module, photo.getContext());
            if (settings.getBoolean(CombinedQsSettings.SCREENSHOT)) {
              entering.put(photo, new Pending(new WeakReference<>(controls.rail),
                  !settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true)));
              controls.rail.setVisibility(View.INVISIBLE);
            }
          } else {
            Pending pending = entering.remove(photo);
            if (pending != null) {
              // With animation scale zero the host computes the final clip *after* setAnim(false).
              photo.post(() -> finish(photo, pending, outline, border));
            }
          }
          return result;
        });
  }

  private record Pending(WeakReference<LinearLayout> rail, boolean showCollect) {}
  record Controls(LinearLayout rail, TextView collect, TextView share) {}

  private static Controls controls(View photo) {
    if (!(photo.getParent() instanceof FrameLayout root) || root.getChildCount() != 2
        || root.getChildAt(0) != photo || !(root.getChildAt(1) instanceof LinearLayout rail)
        || rail.getChildCount() != 2 || !(rail.getChildAt(0) instanceof TextView collect)
        || !(rail.getChildAt(1) instanceof TextView share)
        || !named(rail, "longshot_done_button_container") || !named(collect, "longshot_done_content_analyse")
        || !named(share, "longshot_done_share")) return null;
    return new Controls(rail, collect, share);
  }

  private static boolean named(View view, String name) {
    return view.getId() != View.NO_ID && view.getId() != 0
        && view.getId() == view.getResources().getIdentifier(name, "id", ScreenshotPreview.PACKAGE);
  }

  private static void finish(View photo, Pending pending, Field outline, Field border) {
    LinearLayout rail = pending.rail.get();
    if (rail == null || rail.getVisibility() != View.INVISIBLE) return;
    try {
      Controls controls = controls(photo);
      if (controls == null || controls.rail != rail) return;
      RectF bounds = new RectF();
      ((Path) outline.get(photo)).computeBounds(bounds, true);
      Rect rect = new Rect();
      bounds.round(rect);
      if (apply(photo, controls, rect, (Paint) border.get(photo), pending.showCollect)) {
        rail.setAlpha(0f);
        rail.animate().alpha(1f).setDuration(photo.getResources().getInteger(
            android.R.integer.config_shortAnimTime)).start();
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      // An unknown layout must still offer the original actions.
    } finally {
      rail.setVisibility(View.VISIBLE);
    }
  }

  static boolean apply(View photo, Controls controls, Rect rect, Paint border, boolean showCollect) {
    LinearLayout rail = controls.rail;
    TextView collect = controls.collect, share = controls.share;
    if (!(photo.getParent() instanceof FrameLayout root) || rail.getParent() != root
        || photo.getBackground() != null || photo.getLeft() != 0 || photo.getTop() != 0
        || rail.getOrientation() != LinearLayout.VERTICAL || share.getVisibility() != View.VISIBLE
        || rect.isEmpty() || border == null) return false;

    ShelfPalette p = new ShelfPalette(photo.getContext());
    boolean two = showCollect && collect.getVisibility() == View.VISIBLE;
    int pad = p.dp(8), size = p.dp(48), gap = p.dp(12);
    int width = two ? 2 * size + pad : size;
    int w = photo.getWidth(), h = photo.getHeight();
    boolean left = rect.centerX() < w / 2;
    int x = left ? rect.right + gap : rect.left - gap - width;
    int y = rect.bottom - size;
    int start = Math.min(rect.left, x) - pad;
    int end = Math.max(rect.right, x + width) + pad;
    if (start < 0 || end > w || y < pad || rect.bottom + pad > h || rect.top < 0
        || rect.width() < p.dp(40) || rect.width() > p.dp(200)) return false;

    // The background sits behind the host's clip. Only the actual buttons receive touches.
    ScreenshotPreview.Shelf shelf = new ScreenshotPreview.Shelf(p);
    shelf.setLayerInset(0, start, y - pad, w - end, h - rect.bottom - pad);
    shelf.setPadding(0, 0, 0, 0);
    p.resources();
    shelf.style(share, ShelfIcon.SHARE);
    if (two) shelf.style(collect, ShelfIcon.SAVE);
    else collect.setVisibility(View.GONE);
    rail.setOrientation(LinearLayout.HORIZONTAL);
    rail.setPadding(0, 0, 0, 0);
    rail.setGravity(Gravity.CENTER_VERTICAL);
    collect.setLayoutParams(new LinearLayout.LayoutParams(size, size));
    LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(size, size);
    if (two) action.setMarginStart(pad);
    share.setLayoutParams(action);
    FrameLayout.LayoutParams row = new FrameLayout.LayoutParams(width, size, Gravity.TOP | Gravity.LEFT);
    row.leftMargin = x;
    row.topMargin = y;
    rail.setLayoutParams(row);
    photo.setBackground(shelf);
    border.setColor(p.surface);
    border.setStrokeWidth(p.dp(4));

    // The native side exit only moves by the thumbnail width. Fade the wider shelf along with it.
    int distance = left ? rect.right : w - rect.left;
    var sync = new ViewTreeObserver.OnPreDrawListener() {
      private boolean sliding;

      @Override public boolean onPreDraw() {
        float slide = Math.min(1f, Math.abs(root.getTranslationX()) / distance);
        if (slide != 0f || sliding || photo.getVisibility() != View.VISIBLE) {
          if (!sliding) rail.animate().cancel();
          sliding = slide != 0f || photo.getVisibility() != View.VISIBLE;
          float alpha = photo.getVisibility() == View.VISIBLE ? 1f - slide : 0f;
          if (rail.getAlpha() != alpha) rail.setAlpha(alpha);
        }
        int opacity = Math.round(rail.getAlpha() * 255);
        if (shelf.getAlpha() != opacity) shelf.setAlpha(opacity);
        return true;
      }
    };
    root.getViewTreeObserver().addOnPreDrawListener(sync);
    root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
      @Override public void onViewAttachedToWindow(View v) {}
      @Override public void onViewDetachedFromWindow(View v) {
        v.getViewTreeObserver().removeOnPreDrawListener(sync);
        v.removeOnAttachStateChangeListener(this);
      }
    });
    return true;
  }

  private LongshotPreview() {}
}
