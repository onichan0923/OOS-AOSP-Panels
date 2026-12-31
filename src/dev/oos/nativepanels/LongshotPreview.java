package dev.oos.nativepanels;

import android.animation.AnimatorSet;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Screenshot 17.11.10 longshot_done_float uses a full-window canvas and a separate action row. */
final class LongshotPreview {
  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> type = Class.forName(ScreenshotPreview.PACKAGE + ".ui.widget.longshot.LongshotFloatContainer",
        false, loader);
    Method anim = type.getDeclaredMethod("setAnim", boolean.class);
    if (anim.getReturnType() != void.class) return;
    module.hook(anim).setId("native-panels:longshot-preview")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!(chain.getThisObject() instanceof View photo) || !(boolean) chain.getArg(0)) return result;
          Controls controls = controls(photo);
          if (controls == null || controls.rail.getVisibility() != View.VISIBLE) return result;
          Bundle settings = ScreenshotPreview.settings(module, photo.getContext());
          if (!settings.getBoolean(CombinedQsSettings.SCREENSHOT)) return result;
          Frame frame = Frame.resolve(photo);
          if (frame == null) return result;
          Object actions = type.getMethod("getLongshotDoneActions").invoke(photo);
          boolean collect = !settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true);
          ScreenshotTrash.Target trash = actions != null && settings.getBoolean(CombinedQsSettings.SHOW_DELETE)
              && Settings.Global.getInt(photo.getContext().getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0) != 0
              ? ScreenshotTrash.Longshot.resolve(type, actions.getClass()) : null;
          prepare(photo, controls, frame, collect, trash);
          return result;
        });
  }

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

  // setAnim(true) can precede attachment. Measure against the actual window, then let the
  // new row lay out before the first visible frame, including when animations are disabled.
  static void prepare(View photo, Controls controls, Frame frame, boolean collect, ScreenshotTrash.Target trash) {
    photo.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        photo.getViewTreeObserver().removeOnPreDrawListener(this);
        try {
          return !apply(photo, controls, frame, collect, trash);
        } catch (RuntimeException | LinkageError unsupported) {
          return true;
        }
      }
    });
  }

  private static int dimension(Resources res, String name, int fallback) {
    int id = res.getIdentifier(name, "dimen", ScreenshotPreview.PACKAGE);
    return id == 0 ? fallback : res.getDimensionPixelSize(id);
  }

  // Match FloatWindowLayer.o/w: the preview uses the display aspect ratio and the
  // horizontal shelf sits above the navigation bar, without the old vertical button gap.
  static Rect destination(View photo, ShelfPalette p, boolean left) {
    Resources res = photo.getResources();
    int w = photo.getWidth(), h = photo.getHeight(), pad = p.dp(8);
    if (w <= 0 || h <= 0) return new Rect();
    int side = dimension(res, "float_v2_window_widget_margin_side", p.dp(16));
    int bottom = dimension(res, "float_window_bottom_spacing", p.dp(w > h ? 8 : 32));
    int width = dimension(res, "float_v2_preview_widget_width", p.dp(w > h ? 164 : 84));
    WindowInsets insets = photo.getRootWindowInsets();
    if (insets != null) {
      var bars = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars());
      var cutout = insets.getInsets(WindowInsets.Type.displayCutout());
      bottom += bars.bottom + cutout.bottom;
      side += left ? bars.left + cutout.left : bars.right + cutout.right;
    }
    int height = (int) (width / (float) w * h);
    int x = left ? side + pad : w - side - pad - width;
    int y = h - bottom - pad;
    return new Rect(x, y - height, x + width, y);
  }

  static boolean apply(View photo, Controls controls, Frame frame, boolean showCollect, ScreenshotTrash.Target trash) {
    LinearLayout rail = controls.rail;
    TextView collect = controls.collect, share = controls.share;
    if (!(photo.getParent() instanceof FrameLayout root) || rail.getParent() != root
        || photo.getBackground() != null || photo.getLeft() != 0 || photo.getTop() != 0
        || rail.getOrientation() != LinearLayout.VERTICAL || share.getVisibility() != View.VISIBLE
        || !(share.getLayoutParams() instanceof LinearLayout.LayoutParams)
        || !(collect.getLayoutParams() instanceof LinearLayout.LayoutParams)) return false;

    ShelfPalette p = new ShelfPalette(photo.getContext());
    Rect rect = destination(photo, p, frame.left);
    boolean two = showCollect && collect.getVisibility() == View.VISIBLE;
    int pad = p.dp(8), size = p.dp(48), gap = p.dp(12);
    int width = two ? 2 * size + pad : size;
    int w = photo.getWidth(), h = photo.getHeight();
    int space = (frame.left ? w - rect.right : rect.left) - gap - pad
        - dimension(photo.getResources(), "float_v2_window_widget_margin_side", p.dp(16));
    if (rect.isEmpty() || rect.top < 0 || rect.width() < p.dp(40) || rect.width() > p.dp(200)
        || space < width || rect.bottom < size + pad) return false;
    if (trash != null && space >= width + size + pad) width += size + pad;
    else trash = null;
    int preview = ScreenshotPreview.previewWidth(p, rect.width(), rect.height(), space - width);
    rect.top = rect.bottom - Math.round(preview * (float) rect.height() / rect.width());
    if (frame.left) rect.right = rect.left + preview;
    else rect.left = rect.right - preview;
    if (rect.top < 0) return false;
    int x = frame.left ? rect.right + gap : rect.left - gap - width;
    int y = rect.bottom - size - pad;
    int start = Math.min(rect.left, x) - pad;
    int end = Math.max(rect.right, x + width) + pad;
    p.resources();
    // Paint behind the original canvas. The action row only owns its own touch targets.
    Surface shelf = new Surface(p);
    shelf.setLayerInset(0, start, y, w - end, h - rect.bottom - pad);
    shelf.setPadding(0, 0, 0, 0);
    rail.setOrientation(LinearLayout.HORIZONTAL);
    rail.setGravity(Gravity.CENTER_VERTICAL);
    rail.setPadding(0, pad, 0, pad);
    shelf.bindActions(rail, new ScreenshotPreview.Buttons(share, null, collect, null, null),
        two, null, 0, photo, trash);
    FrameLayout.LayoutParams row = new FrameLayout.LayoutParams(width, size + 2 * pad, Gravity.TOP | Gravity.LEFT);
    row.leftMargin = x;
    row.topMargin = y;
    rail.setLayoutParams(row);
    photo.setBackground(shelf);
    shelf.motion = new ScreenshotMotion(rail, share, shelf);
    // The drag inset provider otherwise reconstructs the old vertical layout.
    frame.dragPhoto.set(rect);
    frame.dragWidget.set(start, rect.top, end, rect.bottom + pad);

    int distance = frame.left ? rect.right : w - rect.left;
    var sync = new ViewTreeObserver.OnPreDrawListener() {
      private boolean entering = true;

      @Override public boolean onPreDraw() {
        // LongshotScaleAnimator rewrites the clip and paints on every tick. Update them
        // after its callbacks but before drawing. The host still owns the bitmap and gestures.
        if (entering) entering = frame.update(photo, rect, p);
        shelf.follow(rail.getTranslationY());
        float slide = Math.min(1f, Math.abs(root.getTranslationX()) / distance);
        float alpha = photo.getVisibility() == View.VISIBLE ? 1f - slide : 0f;
        if (rail.getAlpha() != alpha) rail.setAlpha(alpha);
        if (photo.getAlpha() != alpha) photo.setAlpha(alpha);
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

  // FloatEnterAnim in Screenshot 17.11.10 uses a 320ms transform and a single curve
  // for translation, scale and border. Use the longshot clock so duration scale and
  // cancellation still follow the host. Never copy or resample the saved bitmap.
  record Frame(boolean left, AnimatorSet clock, RectF source, RectF bitmap, RectF touch, Rect dragPhoto, Rect dragWidget,
      Path outline, Paint border, Paint fill, Paint image, Field dim, float radius) {
    private static final PathInterpolator ENTER = new PathInterpolator(.15f, 0f, .1f, 1f);

    static Frame resolve(View photo) throws ReflectiveOperationException {
      Class<?> type = photo.getClass();
      Object scale = type.getMethod("getAnimScale$app").invoke(photo);
      Field dim = Reflect.field(type, "E");
      if (scale == null || dim.getType() != int.class
          || !(Reflect.field(scale.getClass(), "c").get(scale) instanceof AnimatorSet clock)
          || !(type.getMethod("getInitRect").invoke(photo) instanceof RectF source) || source.isEmpty()
          || !(Reflect.field(type, "t").get(photo) instanceof RectF bitmap)
          || !(Reflect.field(type, "u").get(photo) instanceof RectF touch)
          || !(type.getMethod("getFillPhotoRect").invoke(photo) instanceof Rect dragPhoto)
          || !(type.getMethod("getFillWidgetRect").invoke(photo) instanceof Rect dragWidget)
          || !(Reflect.field(type, "y").get(photo) instanceof Path outline)
          || !(Reflect.field(type, "z").get(photo) instanceof Paint border)
          || !(Reflect.field(type, "A").get(photo) instanceof Paint fill)
          || !(Reflect.field(type, "q").get(photo) instanceof Paint image)) return null;
      return new Frame(Reflect.field(type, "e").getBoolean(photo), clock, new RectF(source), bitmap,
          touch, dragPhoto, dragWidget, outline, border, fill, image, dim,
          Reflect.field(scale.getClass(), "i").getFloat(scale));
    }

    boolean update(View photo, Rect end, ShelfPalette p) {
      boolean running = clock.isStarted();
      float progress = running ? ENTER.getInterpolation(Math.min(1f, clock.getCurrentPlayTime() / 320f)) : 1f;
      try {
        dim.setInt(photo, Color.TRANSPARENT);
      } catch (IllegalAccessException ignored) { /* Keep the host scrim. */ }
      position(end, photo.getHeight(), progress, p);
      return running;
    }

    void position(Rect end, int height, float progress, ShelfPalette p) {
      float remaining = 1f - progress;
      // A stitched bitmap may be many screens tall. Keep its top edge in the preview
      // and clip to one screen instead of squeezing the entire image into the thumbnail.
      touch.set(end.left + (source.left - end.left) * remaining,
          end.top + (source.top - end.top) * remaining,
          end.right + (source.right - end.right) * remaining,
          end.bottom + (Math.min(height, source.bottom) - end.bottom) * remaining);
      // FloatPreviewWidget draws its stroke inside the measured thumbnail. Preserve
      // the full touch target and fit the visible screen within the same stroke.
      float stroke = p.dp(4) * progress;
      float padding = (stroke + progress) / 2f;
      float aspect = (float) end.height() / end.width();
      bitmap.set(touch);
      bitmap.inset(padding * Math.max(1f, 1f / aspect), padding * Math.max(1f, aspect));
      outline.rewind();
      outline.addRoundRect(bitmap, radius * progress, radius * progress, Path.Direction.CW);
      float scale = Math.max(bitmap.width() / source.width(), bitmap.height() / source.height());
      float x = bitmap.centerX() - source.width() * scale / 2f;
      bitmap.set(x, bitmap.top, x + source.width() * scale, bitmap.top + source.height() * scale);
      image.setAlpha(255);
      fill.setColor(p.surface);
      border.setColor(p.surface);
      border.setStrokeWidth(stroke);
    }
  }

  private static final class Surface extends ScreenshotPreview.Shelf {
    private float offset;

    Surface(ShelfPalette p) { super(p); }

    void follow(float y) {
      if (offset == y) return;
      offset = y;
      invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
      int save = canvas.save();
      canvas.translate(0, offset);
      super.draw(canvas);
      canvas.restoreToCount(save);
    }
  }

  private LongshotPreview() {}
}
