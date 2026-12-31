package dev.oos.nativepanels;

import android.animation.AnimatorSet;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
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
import java.lang.reflect.Modifier;

/** longshot_done_float uses a full-window canvas and a separate action row. */
final class LongshotPreview {
  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> type = Class.forName(ScreenshotPreview.PACKAGE + ".ui.widget.longshot.LongshotFloatContainer",
        false, loader);
    Method anim = type.getDeclaredMethod("setAnim", boolean.class);
    if (anim.getReturnType() != void.class) return;
    module.hook(anim).setId("native-panels:longshot-preview")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!(chain.getThisObject() instanceof View photo) || photo.getBackground() instanceof Surface) return result;
          Bundle settings = ScreenshotPreview.settings(module, photo.getContext());
          if (!settings.getBoolean(CombinedQsSettings.SCREENSHOT)) return result;
          boolean collect = !settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true);
          ScreenshotTrash.Target trash = settings.getBoolean(CombinedQsSettings.SHOW_DELETE) ? trash(photo) : null;
          if ((boolean) chain.getArg(0)) {
            Frame frame = animation(photo);
            if (frame != null) prepare(photo, null, frame, collect, trash);
          } else {
            // Some builds expose the final thumbnail but not the animation internals.
            // At zero duration the host finishes its clip *after* setAnim(false).
            photo.post(() -> {
              if (!photo.isAttachedToWindow() || photo.getBackground() instanceof Surface) return;
              try {
                Controls controls = controls(photo);
                // With animations disabled this post can precede our first pre-draw.
                // Prefer the full layout when all its fields are available.
                if (controls != null) {
                  Frame frame = animation(photo);
                  if (frame == null || !apply(photo, controls, frame, collect, trash))
                    apply(photo, controls, null, collect, trash);
                }
              } catch (RuntimeException | LinkageError unsupported) { /* Keep the original actions. */ }
            });
          }
          return result;
        });
  }

  static Frame animation(View photo) {
    try { return Frame.resolve(photo); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) { return null; }
  }

  static ScreenshotTrash.Target trash(View photo) {
    try {
      if (Settings.Global.getInt(photo.getContext().getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0) == 0)
        return null;
      Class<?> type = photo.getClass();
      Object actions = type.getMethod("getLongshotDoneActions").invoke(photo);
      return actions == null ? null : ScreenshotTrash.Longshot.resolve(type, actions.getClass());
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) { return null; }
  }

  record Controls(LinearLayout rail, TextView collect, TextView share) {}

  private static Controls controls(View photo) {
    if (!(photo.getParent() instanceof FrameLayout root)) return null;
    View share = ScreenshotPreview.part(root, null, "longshot_done_share");
    View collect = ScreenshotPreview.part(root, null, "longshot_done_content_analyse");
    return controls(photo, share, collect);
  }

  static Controls controls(View photo, View share, View collect) {
    if (!(share instanceof TextView button) || !(button.getParent() instanceof LinearLayout rail)
        || !(photo.getParent() instanceof FrameLayout root) || rail.getParent() != root) return null;
    return new Controls(rail, collect instanceof TextView label && label.getParent() == rail ? label : null, button);
  }

  // The same release can have different R8 mappings. Select a complete drawing
  // layout by its outline and image types, independently of the animation clock.
  private record Drawing(String bitmap, String touch, String outline, String border,
      String fill, String image, String dim) {
    private static final Drawing NAMED = new Drawing("animDisplayRect", "animFloatRect",
        "saveRadiusPath", "roundPaint", "roundBgPaint", "animPaint", "maskColor");
    private static final Drawing FIRST = new Drawing("t", "u", "y", "z", "A", "q", "E");
    private static final Drawing SECOND = new Drawing("y", "z", "B0", "C0", "D0", "v", "H0");

    static Drawing of(Class<?> type) throws NoSuchFieldException {
      for (Drawing layout : new Drawing[]{NAMED, SECOND, FIRST}) {
        Field outline = Reflect.optionalField(type, layout.outline);
        if (outline == null || outline.getType() != Path.class) continue;
        Field bitmap = Reflect.optionalField(type, layout.bitmap);
        if (bitmap != null && bitmap.getType() == RectF.class) return layout;
      }
      throw new NoSuchFieldException("Unknown longshot outline");
    }
  }

  // On unknown mappings only read a unique clip or clock. Do not infer the
  // writable paints or touch rectangles from the order of the host's fields.
  private static <T> T uniqueValue(Object host, Class<T> type) throws IllegalAccessException {
    Field only = null;
    for (Field field : host.getClass().getDeclaredFields()) {
      if (field.getType() != type || Modifier.isStatic(field.getModifiers())) continue;
      if (only != null) return null;
      only = field;
    }
    if (only == null) return null;
    only.setAccessible(true);
    return type.cast(only.get(host));
  }

  private static Path settledOutline(View photo) throws ReflectiveOperationException {
    Class<?> type = photo.getClass();
    try { return (Path) Reflect.field(type, Drawing.of(type).outline).get(photo); }
    catch (NoSuchFieldException unknown) { return uniqueValue(photo, Path.class); }
  }

  // Use the host clip in place when the revised animation cannot be applied.
  static Rect settledBounds(View photo) {
    try {
      Path path = settledOutline(photo);
      if (path != null && !path.isEmpty()) {
        RectF bounds = new RectF();
        path.computeBounds(bounds, true);
        Rect clip = new Rect();
        bounds.round(clip);
        if (!clip.isEmpty()) return clip;
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    try {
      if (photo.getClass().getMethod("getFillPhotoRect").invoke(photo) instanceof Rect rect) return new Rect(rect);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    return new Rect();
  }

  // setAnim(true) can precede attachment. Measure against the actual window, then let the
  // new row lay out before the first visible frame, including when animations are disabled.
  static void prepare(View photo, Controls controls, Frame frame, boolean collect, ScreenshotTrash.Target trash) {
    photo.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        photo.getViewTreeObserver().removeOnPreDrawListener(this);
        try {
          Controls row = controls != null ? controls : controls(photo);
          return row == null || !apply(photo, row, frame, collect, trash);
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
        || (photo.getBackground() != null && !(photo.getBackground() instanceof ColorDrawable bg && bg.getAlpha() == 0))
        || photo.getLeft() != 0 || photo.getTop() != 0 || rail.getVisibility() != View.VISIBLE
        || rail.getOrientation() != LinearLayout.VERTICAL || share.getVisibility() != View.VISIBLE
        || !(share.getLayoutParams() instanceof LinearLayout.LayoutParams)
        || (collect != null && !(collect.getLayoutParams() instanceof LinearLayout.LayoutParams))) return false;

    ShelfPalette p = new ShelfPalette(photo.getContext());
    Rect rect = frame != null ? destination(photo, p, frame.left) : settledBounds(photo);
    int w = photo.getWidth(), h = photo.getHeight();
    boolean left = frame != null ? frame.left : rect.centerX() < w / 2;
    boolean two = showCollect && collect != null && collect.getVisibility() == View.VISIBLE;
    int pad = p.dp(8), size = p.dp(48), gap = p.dp(12);
    int width = two ? 2 * size + pad : size;
    for (int i = 0; i < rail.getChildCount(); i++) {
      View extra = rail.getChildAt(i);
      if (extra == collect || extra == share || extra.getVisibility() == View.GONE) continue;
      int extraWidth = ScreenshotPreview.extraActionWidth(extra, size);
      if (extraWidth < 0) return false;
      width += extraWidth + pad;
    }
    int space = (left ? w - rect.right : rect.left) - gap - pad
        - dimension(photo.getResources(), "float_v2_window_widget_margin_side", p.dp(16));
    if (rect.isEmpty() || rect.top < 0 || rect.left < pad || rect.right > w - pad || rect.bottom > h - pad
        || rect.width() < p.dp(40) || rect.width() > p.dp(200) || space < width || rect.bottom < size + pad)
      return false;
    if (trash != null && space >= width + size + pad) width += size + pad;
    else trash = null;
    if (frame != null) {
      int preview = ScreenshotPreview.previewWidth(p, rect.width(), rect.height(), space - width);
      rect.top = rect.bottom - Math.round(preview * (float) rect.height() / rect.width());
      if (left) rect.right = rect.left + preview;
      else rect.left = rect.right - preview;
    }
    if (rect.top < 0) return false;
    int x = left ? rect.right + gap : rect.left - gap - width;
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
    if (frame != null) {
      frame.dragPhoto.set(rect);
      frame.dragWidget.set(start, rect.top, end, rect.bottom + pad);
    }

    int distance = left ? rect.right : w - rect.left;
    var sync = new ViewTreeObserver.OnPreDrawListener() {
      private boolean entering = frame != null;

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

    // Kotlin appends the build's module name to internal property getters.
    private static Object animationScale(View photo) throws ReflectiveOperationException {
      Class<?> type = photo.getClass();
      Method getter = Reflect.optionalMethod(type, "getAnimScale$app");
      if (getter != null) return getter.invoke(photo);
      Field scale = Reflect.optionalField(type, "animScale");
      if (scale != null) return scale.get(photo);
      for (Method method : type.getMethods()) {
        String name = method.getName();
        if ((name.equals("getAnimScale") || name.startsWith("getAnimScale$"))
            && method.getParameterCount() == 0 && !method.getReturnType().isPrimitive()
            && !Modifier.isStatic(method.getModifiers())) return method.invoke(photo);
      }
      return null;
    }

    static Frame resolve(View photo) throws ReflectiveOperationException {
      Class<?> type = photo.getClass();
      Drawing drawing = Drawing.of(type);
      Object scale = animationScale(photo);
      if (scale == null) return null;
      Class<?> animator = scale.getClass();
      AnimatorSet clock = uniqueValue(scale, AnimatorSet.class);
      if (clock == null) return null;
      Field radius = ScreenshotPreview.hostField(animator, "mDstRound", "i");
      Field left = ScreenshotPreview.hostField(type, "isWidgetInScreenLeft", "e");
      Field dim = Reflect.field(type, drawing.dim);
      if (dim.getType() != int.class
          || !(type.getMethod("getInitRect").invoke(photo) instanceof RectF source) || source.isEmpty()
          || !(Reflect.field(type, drawing.bitmap).get(photo) instanceof RectF bitmap)
          || !(Reflect.field(type, drawing.touch).get(photo) instanceof RectF touch)
          || !(type.getMethod("getFillPhotoRect").invoke(photo) instanceof Rect dragPhoto)
          || !(type.getMethod("getFillWidgetRect").invoke(photo) instanceof Rect dragWidget)
          || !(Reflect.field(type, drawing.outline).get(photo) instanceof Path outline)
          || !(Reflect.field(type, drawing.border).get(photo) instanceof Paint border)
          || !(Reflect.field(type, drawing.fill).get(photo) instanceof Paint fill)
          || !(Reflect.field(type, drawing.image).get(photo) instanceof Paint image)) return null;
      return new Frame(left.getBoolean(photo), clock, new RectF(source), bitmap,
          touch, dragPhoto, dragWidget, outline, border, fill, image, dim, radius.getFloat(scale));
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
