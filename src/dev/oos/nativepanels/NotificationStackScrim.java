package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Paint the notification surface under the panel children in the native scrim's coordinates. */
final class NotificationStackScrim {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path shape = new Path();
  private final Rect bounds = new Rect();
  private final int[] hostPos = new int[2], scrimPos = new int[2];
  private final float[] radii = new float[8];
  private Class<?> panelType, windowType;
  private View layer, drawHost;
  private Field lastClip, screenCorner, minHeight;
  private Method surfaceColor;
  private Object controller;
  private View panel, nativeScrim, stack;
  private int stackId;
  private NotificationBounds clipping;
  private float window = Float.NaN;

  View portraitStack(PanelRuntime runtime) throws ReflectiveOperationException {
    return !effectiveSplit && stack != null && ownsShade(runtime) && runtime.combinedQs.layout.unlockedStack()
        ? stack : null;
  }

  static float progress(float shade, float window) {
    if (!Float.isFinite(window)) return shade;
    return Float.isFinite(shade) ? Math.min(shade, window) : window;
  }

  void windowProgress(float next) {
    if (Float.compare(next, window) == 0) return;
    boolean edge = (window > 0f) != (next > 0f);
    window = next;
    if (effectiveSplit) return;
    if (next <= 0f) hide();
    if (edge && stack != null) stack.invalidate();
  }
  private boolean splitShade;
  private boolean effectiveSplit;
  private SplitShadeChrome.Surface splitLayer;
  private String lastColumn = "none";
  private int scrimId, firstTop, minTop, maxTop, draws;
  private int rawTop, paintedTop, rawFirst, rawMin, rawMax, lastDrawAlpha;
  private float shadeFraction, firstShade;
  private int firstAlpha;
  private String firstHost = "none";
  private boolean installed, visible, tracking;
  private String problem = "";

  private static boolean ownsShade(PanelRuntime runtime) {
    return runtime.combinedQs.status == R.string.combined_selected && runtime.combinedQs.layout.hasCombinedGrid();
  }

  // On OOS this dedicated drawable paints only the grip. Keep ScrimView itself,
  // its bounds and every touch target intact, including during QS fallback.
  static void installHandle(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> handle = runtime.type("com.oplus.systemui.scrim.NotificationBarDrawable");
    if (!android.graphics.drawable.Drawable.class.isAssignableFrom(handle)
        || handle.getDeclaredField("handleWidth").getType() != int.class
        || handle.getDeclaredField("handleHeight").getType() != int.class) return;
    runtime.module.hook(handle.getDeclaredMethod("draw", Canvas.class))
        .setId("native-panels:notification-handle")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain ->
            ownsShade(runtime) ? null : chain.proceed());
  }

  // OOS keeps separate copies of the grip inset for placement, measurement and
  // clipping. Enable the adjustment only once all three paths are available.
  static void installRowInset(PanelRuntime runtime) throws ReflectiveOperationException {
    String pkg = "com.android.systemui.statusbar.notification.stack.";
    Class<?> list = runtime.type(pkg + "NotificationStackScrollLayout");
    Class<?> algorithm = runtime.type(pkg + "StackScrollAlgorithm");
    Class<?> extension = runtime.type("com.oplus.systemui.statusbar.notification.stack.NotificationStackScrollLayoutExtImpl");
    Class<?> drawing = runtime.type("com.oplus.systemui.statusbar.notification.stack.OplusStackScrollAlgorithmExImpl");
    Class<?> ambient = runtime.type(pkg + "AmbientState");
    Field host = Reflect.field(algorithm, "mHostView"), owner = Reflect.field(extension, "view");
    Field side = Reflect.field(list, "mSidePaddings"), state = Reflect.field(list, "mStatusBarState");
    Field margin = Reflect.field(drawing, "mNotificationMarginWithScrim");
    Method clip = drawing.getDeclaredMethod("calculateNotificationStackDrawStart", ViewGroup.class, ambient);
    Method layout = algorithm.getDeclaredMethod("getScrimTopPaddingOrZero", ambient);
    Method measure = extension.getDeclaredMethod("getMinimumPaddingsScrimTop");
    if (layout.getReturnType() != float.class || measure.getReturnType() != int.class
        || clip.getReturnType() != float.class || margin.getType() != float.class
        || side.getType() != int.class || state.getType() != int.class) return;
    var installed = new java.util.concurrent.atomic.AtomicBoolean();
    runtime.module.hook(clip).setId("native-panels:notification-clip-top")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          float start = (float)chain.proceed();
          if (!installed.get() || start <= 0 || !ownsShade(runtime)) return start;
          float top = margin.getFloat(chain.getThisObject());
          return clipStart(start, top, rowInset(top, chain.getArg(0), side, state));
        });
    runtime.module.hook(layout).setId("native-panels:notification-row-top")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          float top = (float)chain.proceed();
          if (!installed.get() || top <= 0 || !ownsShade(runtime)) return top;
          return rowInset(top, host.get(chain.getThisObject()), side, state);
        });
    runtime.module.hook(measure).setId("native-panels:notification-content-top")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          int top = (int)chain.proceed();
          if (!installed.get() || top <= 0 || !ownsShade(runtime)) return top;
          return (int)rowInset(top, owner.get(chain.getThisObject()), side, state);
        });
    installed.set(true);
  }

  static float clipStart(float start, float original, float inset) {
    // Both the scrolling edge and its pinned QS minimum include the same margin.
    // Retain the host's scroll, heads-up and expansion offsets.
    return original > 0 && start >= original && inset > 0 && inset != original
        ? start - original + inset : start;
  }

  static float rowInset(float top, Object host, Field side, Field state) throws IllegalAccessException {
    if (!(host instanceof View view) || !side.getDeclaringClass().isInstance(view)
        || state.getInt(view) != 0 || SplitShadeChrome.landscape(view)) return top;
    int inset = side.getInt(view);
    return top > 0f && inset > 0 ? inset : top;
  }

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> qs = runtime.type("com.android.systemui.shade.QuickSettingsControllerImpl");
    // applyClippingImmediately writes this rectangle before converting to stack-local coordinates.
    lastClip = Reflect.field(qs, "mLastClipBounds");
    screenCorner = Reflect.optionalField(qs, "mScreenCornerRadius");
    minHeight = Reflect.optionalField(qs, "mMinExpansionHeight");
    panelType = runtime.type("com.android.systemui.shade.NotificationPanelView");
    try { windowType = runtime.type("com.android.systemui.shade.NotificationShadeWindowView"); }
    catch (ClassNotFoundException absent) { /* Use the panel renderer on other shade branches. */ }
    try {
      surfaceColor = runtime.type("com.android.systemui.shade.ui.ShadeColors").getMethod(
          "classicShadeNotificationScrimBg", Context.class, boolean.class, boolean.class);
    } catch (ClassNotFoundException | NoSuchMethodException unavailable) {
      // Framework palette fallback for a SystemUI branch without ShadeColors.
    }
    runtime.module.hook(panelType.getDeclaredMethod("dispatchDraw", Canvas.class))
        .setId("native-panels:notification-panel-scrim")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (drawHost == chain.getThisObject()) drawSurface((Canvas)chain.getArg(0));
          return chain.proceed();
        });
    Class<?> listType = runtime.type("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout");
    try {
      clipping = new NotificationBounds(listType);
      clipping.installRows(runtime, this);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
      runtime.combinedQs.layout.warn(missing);
    }
    runtime.module.hook(listType.getDeclaredMethod("dispatchDraw", Canvas.class))
        .setId("native-panels:split-notification-clip")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          View view = (View)chain.getThisObject();
          if (clipping != null && view == portraitStack(runtime)) {
            float open = progress(runtime.combinedQs.layout.shadeExpansion, window);
            return NotificationBounds.draw(chain, view, 0f, clipping.edge(view, open));
          }
          if (splitLayer == null || !splitLayer.forList(view)) return chain.proceed();
          Canvas canvas = (Canvas)chain.getArg(0);
          int save = canvas.save();
          try {
            splitLayer.clipRows(canvas);
            return chain.proceed();
          } finally { canvas.restoreToCount(save); }
        });
    runtime.module.hook(listType.getMethod("dispatchTouchEvent", android.view.MotionEvent.class))
        .setId("native-panels:split-list-hit").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          android.view.MotionEvent event = (android.view.MotionEvent)chain.getArg(0);
          if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && splitLayer != null
              && splitLayer.forList((View)chain.getThisObject()) && !splitLayer.containsTouch(event.getX(), event.getY())) return false;
          return chain.proceed();
        });
    runtime.module.hook(listType.getMethod("updateTopPadding", float.class, boolean.class))
        .setId("native-panels:split-row-padding")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (splitLayer == null || !splitLayer.ownsList((View)chain.getThisObject())) return chain.proceed();
          float value = (float)chain.getArg(0);
          float effective = splitLayer.onSystemPadding(value);
          return value == effective ? chain.proceed() : chain.proceed(new Object[]{effective, chain.getArg(1)});
        });
    Field bottomPadding = Reflect.optionalField(listType, "mBottomPadding");
    Field content = Reflect.optionalField(listType, "mContentHeight");
    Field layoutHeight = Reflect.optionalField(listType, "mMaxLayoutHeight");
    if (content != null && layoutHeight != null) {
      runtime.module.hook(listType.getMethod("getScrollRange")).setId("native-panels:split-scroll-bottom")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            int original = (int)chain.proceed();
            View view = (View)chain.getThisObject();
            if (splitLayer == null || !splitLayer.forList(view)) return original;
            return scrollRange(original, content.getInt(view), layoutHeight.getInt(view), splitLayer.scrollEnd(bottomPadding == null ? 0 : bottomPadding.getInt(view)));
          });
    }
    installed = true;
  }

  static int scrollRange(int original, int content, int nativeHeight, int visibleBottom) {
    if (visibleBottom <= 0 || visibleBottom >= nativeHeight) return original;
    return Math.max(original, Math.min(original + nativeHeight - visibleBottom, content - visibleBottom));
  }

  void attachLayer(View frame) {
    if (windowType == null || !frame.isAttachedToWindow() || layer != null) return;
    View branch = frame;
    while (branch.getParent() instanceof ViewGroup parent) {
      if (windowType.isInstance(parent)) {
        int index = parent.indexOfChild(branch);
        if (index < 0) return;
        // Use the shade window's own default full-size LayoutParams, as its inset handler expects.
        View surface = new View(parent.getContext()) {
          @Override protected void onDraw(Canvas canvas) {
            if (this == drawHost) drawSurface(canvas);
          }
        };
        surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        surface.setVisibility(View.INVISIBLE);
        parent.addView(surface, index);
        layer = surface;
        return;
      }
      branch = parent;
    }
  }

  private void drawSurface(Canvas canvas) {
    if (!visible) return;
    canvas.drawPath(shape, paint);
    draws++;
    if (!tracking) {
      rawFirst = rawMin = rawMax = rawTop;
      firstTop = minTop = maxTop = paintedTop;
      firstShade = shadeFraction;
      firstAlpha = paint.getAlpha();
      firstHost = drawHost == layer ? "window" : "panel";
      tracking = true;
    } else {
      rawMin = Math.min(rawMin, rawTop); rawMax = Math.max(rawMax, rawTop);
      minTop = Math.min(minTop, paintedTop); maxTop = Math.max(maxTop, paintedTop);
    }
    lastDrawAlpha = paint.getAlpha();
  }

  void bind(Object qs, boolean split) {
    if (qs != controller || split != splitShade) {
      hide();
      stack = null;
    }
    controller = qs;
    splitShade = split;
  }

  boolean isSplit() { return effectiveSplit; }
  boolean splitFor(View frame) {
    if (!SplitShadeChrome.landscape(frame)) return false;
    if (controller != null) resolveStack(frame);
    return SplitShadeChrome.split(frame, splitShade, stack);
  }

  private void releaseColumn() {
    if (splitLayer == null) return;
    View old = splitLayer;
    splitLayer.hideColumn();
    if (old.getParent() instanceof ViewGroup parent) {
      if (!parent.isAttachedToWindow() || parent.isInLayout())
        parent.post(() -> { if (old.getParent() == parent) parent.removeView(old); });
      else parent.removeView(old);
    }
    splitLayer = null;
  }

  private void resolveStack(View frame) {
    if (stack == null || !stack.isAttachedToWindow() || stack.getRootView() != frame.getRootView()) {
      stack = null;
      try {
        Object owner = Reflect.field(controller.getClass(), "mNotificationStackScrollLayoutController").get(controller);
        Object candidate = owner == null ? null : Reflect.method(owner.getClass(), "getView").invoke(owner);
        if (candidate instanceof View v && v.getRootView() == frame.getRootView()) stack = v;
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
        // Fall back to the stack in this window if the vendor controller differs.
      }
      if (stack == null) {
        if (stackId == 0) stackId = frame.getResources().getIdentifier("notification_stack_scroller", "id", Protocol.TARGET);
        stack = stackId == 0 ? null : frame.getRootView().findViewById(stackId);
      }
    }
  }

  // splitFor has already resolved the stack for this update.
  private void updateColumn(View frame, int alpha) throws ReflectiveOperationException {
    if (stack == null || !stack.isShown() || !(stack.getParent() instanceof ViewGroup parent)) {
      hide(); problem = "waiting for live notification stack"; return;
    }
    if (splitLayer == null || splitLayer.getParent() != parent || !splitLayer.ownsList(stack)) {
      releaseColumn();
      splitLayer = new SplitShadeChrome.Surface(parent, stack);
    }
    if (splitLayer.place(stack, frame, resolveColor(frame.getContext()), alpha)) {
      problem = "";
    } else problem = "waiting for column layout";
  }

  void update(View frame, float shade, float qs) {
    if (!installed || controller == null) return;
    effectiveSplit = splitFor(frame);
    if (!effectiveSplit && window <= 0f) { hide(); return; }
    int alpha = surfaceAlpha(shade, qs, effectiveSplit);
    if (alpha == 0 && !(effectiveSplit && shade > 0f)) { hide(); return; }
    try {
      if (effectiveSplit) {
        if (visible) hide();
        updateColumn(frame, alpha);
        return;
      }
      if (splitLayer != null) releaseColumn();
      if (panel == null || !panel.isAttachedToWindow() || panel.getRootView() != frame.getRootView()) {
        hide();
        View parent = frame;
        while (parent != null && !panelType.isInstance(parent))
          parent = parent.getParent() instanceof View p ? p : null;
        panel = parent;
        if (panel == null) { problem = "no shade panel"; return; }
        nativeScrim = stack = null;
      }
      if (clipping != null) resolveStack(frame);
      View host = layer != null && layer.isAttachedToWindow() && layer.getRootView() == frame.getRootView() &&
          layer.getWidth() > 0 && layer.getHeight() > 0 ? layer : panel;
      if (host == panel && !panel.isShown()) { hide(); return; }
      if (drawHost != host) { hide(); drawHost = host; }
      if (nativeScrim == null || !nativeScrim.isAttachedToWindow()) {
        if (scrimId == 0) scrimId = panel.getResources().getIdentifier("scrim_notifications", "id", panel.getContext().getPackageName());
        nativeScrim = scrimId == 0 ? null : panel.getRootView().findViewById(scrimId);
      }
      host.getLocationInWindow(hostPos);
      View root = panel.getRootView();
      Rect src = (Rect)lastClip.get(controller);
      int headerHeight = minHeight == null ? 0 : minHeight.getInt(controller);
      int l, r, b, destination;
      if (src != null && !src.isEmpty() && nativeScrim != null) {
        nativeScrim.getLocationInWindow(scrimPos);
        int dx = scrimPos[0] - hostPos[0];
        l = src.left + dx; r = src.right + dx;
        // The bottom of the list can stop above the navigation inset. The shade
        // surface belongs to the window, while the rows keep their own clip.
        b = host == layer ? host.getHeight() : src.bottom + scrimPos[1] - hostPos[1];
        destination = Math.max(0, src.top + scrimPos[1]);
      } else {
        // The first expansion update can precede applyClippingImmediately.
        if (headerHeight <= 0 || host.getWidth() <= 0 || root.getHeight() <= 0) {
          hide(); problem = "waiting for shade geometry"; return;
        }
        l = 0; r = host.getWidth(); b = root.getHeight() - hostPos[1]; destination = Math.round(ShadePullMotion.revealEdge(headerHeight, headerHeight, shade));
      }
      rawTop = destination;
      shadeFraction = shade;
      // The controller used this same window edge to clip the tiles and notification rows.
      paintedTop = destination;
      int t = paintedTop - hostPos[1];
      if (t >= b || l >= r) { hide(); return; }
      Context context = panel.getContext();
      float openRadius = openRadius(panel);
      float screenRadius = screenCorner != null ? screenCorner.getInt(controller) : openRadius;
      WindowInsets insets = panel.getRootWindowInsets();
      float leftCorner = cornerAtTop(topRadius(insets, true, screenRadius), openRadius, paintedTop);
      float rightCorner = cornerAtTop(topRadius(insets, false, screenRadius), openRadius, paintedTop);
      int color = (resolveColor(context) & 0x00ffffff) | (alpha << 24);
      if (!visible || l != bounds.left || t != bounds.top || r != bounds.right || b != bounds.bottom ||
          leftCorner != radii[0] || rightCorner != radii[2] || color != paint.getColor()) {
        bounds.set(l, t, r, b);
        radii[0] = radii[1] = leftCorner;
        radii[2] = radii[3] = rightCorner;
        shape.rewind();
        shape.addRoundRect(l, t, r, b, radii, Path.Direction.CW);
        paint.setColor(color);
        visible = true;
        if (host == layer && layer.getVisibility() != View.VISIBLE) layer.setVisibility(View.VISIBLE);
        host.invalidate();
      }
      problem = "";
    } catch (ReflectiveOperationException | RuntimeException e) { hide(); problem = e.toString(); }
  }

  private static float topRadius(WindowInsets insets, boolean left, float fallback) {
    if (Build.VERSION.SDK_INT >= 31 && insets != null) {
      RoundedCorner c = insets.getRoundedCorner(left ? RoundedCorner.POSITION_TOP_LEFT : RoundedCorner.POSITION_TOP_RIGHT);
      if (c != null) return c.getRadius();
    }
    return fallback;
  }

  private static float openRadius(View view) {
    return 32f * view.getResources().getDisplayMetrics().density;
  }

  // FrameLayoutTouchPassthrough clips the tiles with a single radius. The ROM normally
  // supplies 16dp here, while the notification surface opens to 32dp.
  int exclusionRadius(View frame, int top, int original) throws IllegalAccessException {
    if (!installed || frame == null || frame.getWidth() <= 0
        || frame.getWidth() != frame.getRootView().getWidth() || SplitShadeChrome.landscape(frame))
      return original;
    int y = top;
    if (controller != null && lastClip.get(controller) instanceof Rect clip && !clip.isEmpty()) {
      y = clip.top;
      if (nativeScrim != null && nativeScrim.isAttachedToWindow()) {
        nativeScrim.getLocationInWindow(scrimPos);
        y += scrimPos[1];
      }
    }
    float radius = openRadius(frame);
    if (y >= radius) return Math.round(radius);
    float screen = controller != null && screenCorner != null ? screenCorner.getInt(controller) : radius;
    WindowInsets insets = frame.getRootWindowInsets();
    return Math.round(cornerAtTop(Math.min(topRadius(insets, true, screen),
        topRadius(insets, false, screen)), radius, y));
  }

  static float cornerAtTop(float screen, float open, float y) {
    if (open <= 0) return 0;
    float progress = Math.max(0f, Math.min(1f, y / open));
    return screen + (open - screen) * progress;
  }

  private int resolveColor(Context context) {
    boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    if (surfaceColor != null) {
      try { return (Integer)surfaceColor.invoke(null, context, true, false); }
      catch (ReflectiveOperationException unavailable) { surfaceColor = null; }
    }
    return context.getColor(dark ? android.R.color.system_accent1_800 : android.R.color.system_accent1_100);
  }

  static int surfaceAlpha(float shade, float qs, boolean split) {
    return Math.round(128f * (split ? ShadePullMotion.splitContentAlpha(shade) : fraction(shade, qs)));
  }

  static float fraction(float shade, float qs) {
    if (!Float.isFinite(shade) || !Float.isFinite(qs)) return 0f;
    return Math.max(0f, Math.min(1f, shade / .3f)) * (1f - Math.max(0f, Math.min(1f, qs)));
  }

  void hide() {
    if (splitLayer != null) {
      if (splitLayer.getVisibility() == View.VISIBLE) lastColumn = splitLayer.status();
      splitLayer.hideColumn();
    }
    if (!visible) return;
    visible = false;
    if (drawHost == layer && layer != null) layer.setVisibility(View.INVISIBLE);
    if (drawHost != null) drawHost.invalidate();
  }

  void endPull() {
    hide();
    tracking = false;
  }

  void release() {
    endPull();
    View old = layer;
    layer = drawHost = panel = nativeScrim = stack = null;
    releaseColumn();
    effectiveSplit = splitShade = false;
    controller = null;
    window = Float.NaN;
    if (old != null && old.getParent() instanceof ViewGroup parent)
      parent.post(() -> { if (old.getParent() == parent) parent.removeView(old); });
  }

  String report() {
    return !installed ? "unavailable" : "draws=" + draws + " raw(first/min/max)=" + rawFirst + "/" + rawMin + "/" + rawMax +
        " painted(first/min/max)=" + firstTop + "/" + minTop + "/" + maxTop + " firstShade=" + firstShade +
        " splitColumn=" + (splitLayer == null ? lastColumn : splitLayer.status()) + " firstHost=" + firstHost + " firstAlpha=" + firstAlpha + " radius=" + Math.round(radii[0]) + "/" + Math.round(radii[2]) + " lastDrawAlpha=" + lastDrawAlpha +
        (problem.isEmpty() ? "" : " " + problem);
  }
}
