package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

/** Restyle only the SystemUI clipboard shelf. Its controller still owns all content and actions. */
final class ClipboardPreviewStyle {
  boolean ready;
  private WeakReference<View> styledPreview = new WeakReference<>(null);
  private int styled, touchBindings, actionDowns;
  private String last = "idle";

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    ShelfIcon.module = runtime.module.getModuleApplicationInfo();
    Class<?> overlay = runtime.type("com.android.systemui.clipboardoverlay.ClipboardOverlayView");
    Constraints constraints = new Constraints(runtime.type("androidx.constraintlayout.widget.ConstraintLayout$LayoutParams"));
    runtime.module.hook(overlay.getDeclaredMethod("onFinishInflate"))
        .setId("native-panels:clipboard-shelf").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> {
          Object result = chain.proceed();
          styledPreview.clear();
          if (runtime.enabled(Protocol.CLIPBOARD)) {
            try {
              ViewGroup root = (ViewGroup) chain.getThisObject();
              Parts parts = Parts.find(root);
              if (parts != null && apply(parts, constraints)) {
                styledPreview = new WeakReference<>(parts.preview);
                styled++;
                last = "styled";
              } else last = "unknown layout";
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
              last = error.getClass().getSimpleName();
            }
          }
          return result;
        });
    ready = true;
    runtime.module.installPart("clipboard-action-region", () -> installActionRegion(runtime, overlay));
    try {
      Class<?> controller = runtime.type("com.android.systemui.clipboardoverlay.ClipboardOverlayController");
      ClipboardMinimized compact = new ClipboardMinimized(overlay, controller, constraints);
      runtime.module.hook(overlay.getDeclaredMethod("setMinimized", boolean.class))
          .setId("native-panels:clipboard-compact").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(chain -> {
            Object result = chain.proceed();
            View preview = styledPreview.get();
            if (preview != null && preview.getParent() == chain.getThisObject()) {
              ViewGroup root = (ViewGroup) chain.getThisObject();
              compact.update(root, Parts.named(root, "actions_container"), (boolean) chain.getArg(0));
            }
            return result;
          });
      runtime.module.hook(controller.getDeclaredMethod("onInsetsChanged", WindowInsets.class, int.class))
          .setId("native-panels:clipboard-ime").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(chain -> {
            Object result = chain.proceed();
            View preview = styledPreview.get();
            if (preview != null && preview.getParent() instanceof ViewGroup root
                && chain.getArg(0) instanceof WindowInsets insets && insets.getInsets(WindowInsets.Type.ime()).bottom == 0)
              compact.keyboardClosed(chain.getThisObject(), root);
            return result;
          });
    } catch (ReflectiveOperationException ignored) { /* No matching OOS minimized view contract. */ }
    // OOS resets both chips on every copy. It still binds the SystemUI share
    // callback but only restores the remote chip when expanding the shelf.
    try {
      Class<?> controller = runtime.type("com.android.systemui.clipboardoverlay.ClipboardOverlayController");
      Field view = Reflect.field(controller, "mView"), model = Reflect.field(controller, "mClipboardModel");
      Field share = Reflect.field(overlay, "mShareChip"), sensitive = Reflect.field(model.getType(), "isSensitive");
      var type = Reflect.method(model.getType(), "getType");
      runtime.module.hook(controller.getDeclaredMethod("setExpandedView", Runnable.class))
          .setId("native-panels:clipboard-share").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(chain -> {
            Object result = chain.proceed();
            View preview = styledPreview.get();
            if (preview == null || !runtime.enabled(Protocol.CLIPBOARD)) return result;
            Object host = chain.getThisObject(), root = view.get(host), clip = model.get(host);
            if (root != null && preview.getParent() == root && clip != null
                && type.invoke(clip) instanceof Enum<?> kind && share.get(root) instanceof View chip) {
              restoreShare(chip, kind.name(), sensitive.getBoolean(clip));
            }
            return result;
          });
    } catch (ReflectiveOperationException ignored) { /* Keep host actions on other versions. */ }
    // Keep the host's own one-word fit test, with the AOSP maximum of 50sp.
    try {
      Class<?> ext = runtime.type("com.oplus.systemui.clipboardoverlay.ClipboardOverlayControllerExImpl");
      runtime.module.hook(ext.getDeclaredMethod("getMaxFontSize"))
          .setId("native-panels:clipboard-text-size").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(chain -> {
            View preview = styledPreview.get();
            if (preview == null || !runtime.enabled(Protocol.CLIPBOARD)) return chain.proceed();
            return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 50, preview.getResources().getDisplayMetrics()));
          });
    } catch (ReflectiveOperationException ignored) { /* Other versions use the platform text sizing. */ }
  }

  // ColorOS checks only the preview border and remote copy chip on DOWN. A tap
  // on Share then starts TAP_OUTSIDE before the host can launch its chooser on UP.
  private void installActionRegion(PanelRuntime runtime, Class<?> overlay) throws ReflectiveOperationException {
    Class<?> controller = runtime.type("com.android.systemui.clipboardoverlay.ClipboardOverlayController");
    Field callbacks = Reflect.field(overlay, "mCallbacks");
    Field receiver = Reflect.field(controller, "mClipboardInputEventReceiver");
    Class<?> function = runtime.type("kotlin.jvm.functions.Function1");
    Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
    runtime.module.hook(receiver.getType().getDeclaredMethod("monitorOutsideTouches", function))
        .setId("native-panels:clipboard-action-region").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> {
          View preview = styledPreview.get();
          if (preview == null || !(preview.getParent() instanceof ViewGroup root)
              || !runtime.enabled(Protocol.CLIPBOARD)) return chain.proceed();
          Object host = callbacks.get(root);
          if (!controller.isInstance(host) || receiver.get(host) != chain.getThisObject()) return chain.proceed();
          View surface = Parts.named(root, "actions_container");
          if (surface == null || surface.getParent() != root) return chain.proceed();
          Object callback = withActionRegion(function, chain.getArg(0), unit, surface);
          Object result = chain.proceed(new Object[]{callback});
          touchBindings++;
          return result;
        });
  }

  // Extend only the clipboard's outside-tap check. Input completion, touch delivery,
  // sharing and URI grants all stay with SystemUI.
  Object withActionRegion(Class<?> function, Object original, Object unit, View surface) {
    return Proxy.newProxyInstance(function.getClassLoader(), new Class<?>[]{function}, (proxy, method, args) -> {
      if (method.getName().equals("equals")) return proxy == args[0];
      if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
      if (method.getName().equals("invoke") && args[0] instanceof MotionEvent event
          && event.getActionMasked() == MotionEvent.ACTION_DOWN && inActionRegion(surface, event)) {
        actionDowns++;
        return unit;
      }
      return Reflect.invoke(method, original, args);
    });
  }

  private static boolean inActionRegion(View surface, MotionEvent event) {
    if (!surface.isShown()) return false;
    Rect area = new Rect();
    if (!surface.getGlobalVisibleRect(area)) return false;
    int[] origin = new int[2];
    surface.getRootView().getLocationOnScreen(origin);
    area.offset(origin[0], origin[1]);
    // Same swipe allowance as AOSP ClipboardOverlayView.isInTouchRegion.
    int pad = (int) (12 * surface.getResources().getDisplayMetrics().density);
    area.inset(-pad, -pad);
    return area.contains((int) event.getRawX(), (int) event.getRawY());
  }

  String report() {
    return "Clipboard preview: hook=" + ready + " styled=" + styled + " last=" + last
        + " touchBindings=" + touchBindings + " actionDowns=" + actionDowns;
  }

  static void restoreShare(View chip, String kind, boolean sensitive) {
    if (!sensitive && ("TEXT".equals(kind) || "IMAGE".equals(kind) || "URI".equals(kind))
        && chip.getVisibility() == View.GONE && chip.isEnabled() && chip.isClickable()
        && chip.hasOnClickListeners()) chip.setVisibility(View.VISIBLE);
  }

  record Parts(FrameLayout preview, View border, TextView text, TextView hidden, ImageView image,
      ScrollView scroll, LinearLayout actions, FrameLayout share, FrameLayout remote) {
    private static View named(View root, String name) {
      int id = root.getResources().getIdentifier(name, "id", Protocol.TARGET);
      return id == 0 ? null : root.findViewById(id);
    }

    static Parts find(ViewGroup root) {
      if (!(named(root, "clipboard_preview") instanceof FrameLayout preview)
          || !(named(root, "text_preview") instanceof TextView text)
          || !(named(root, "hidden_preview") instanceof TextView hidden)
          || !(named(root, "image_preview") instanceof ImageView image)
          || !(named(root, "actions_container") instanceof ScrollView scroll)
          || !(named(root, "actions") instanceof LinearLayout actions)) return null;
      FrameLayout share = named(root, "share_chip") instanceof FrameLayout chip && chip.getParent() == actions ? chip : null;
      FrameLayout remote = named(root, "remote_copy_chip") instanceof FrameLayout chip && chip.getParent() == actions ? chip : null;
      View border = named(root, "preview_border");
      if (border == null || border.getParent() != root || preview.getParent() != root || scroll.getParent() != root
          || text.getParent() != preview || image.getParent() != preview || hidden.getParent() != preview
          || actions.getParent() != scroll) return null;
      return new Parts(preview, border, text, hidden, image, scroll, actions, share, remote);
    }
  }

  // Use the host ConstraintLayout class loader. A second copy of AndroidX in SystemUI
  // would not be assignment-compatible with the existing layout parameters.
  static final class Constraints {
    private final Class<?> type;
    private final Field start, end, below, bottom, constrained, widthMode;
    Constraints(Class<?> type) throws ReflectiveOperationException {
      this.type = type;
      start = type.getField("startToStart");
      end = type.getField("endToEnd");
      below = type.getField("topToBottom");
      bottom = type.getField("bottomToBottom");
      constrained = type.getField("constrainedWidth");
      widthMode = type.getField("matchConstraintDefaultWidth");
    }

    ViewGroup.MarginLayoutParams compact(ShelfPalette p) throws ReflectiveOperationException {
      // The full border follows two barriers referencing the now-hidden preview.
      var lp = (ViewGroup.MarginLayoutParams) type.getConstructor(int.class, int.class)
          .newInstance(p.dp(72), p.dp(48));
      start.setInt(lp, 0);
      bottom.setInt(lp, 0);
      lp.setMarginStart(p.dp(12));
      lp.bottomMargin = p.dp(8);
      return lp;
    }

    boolean anchor(ViewGroup.MarginLayoutParams p, int borderId) throws IllegalAccessException {
      if (!type.isInstance(p) || start.getInt(p) != borderId || below.getInt(p) != borderId) return false;
      start.setInt(p, 0);
      end.setInt(p, 0);
      below.setInt(p, -1);
      bottom.setInt(p, 0);
      widthMode.setInt(p, 0);
      constrained.setBoolean(p, true);
      p.width = ViewGroup.LayoutParams.WRAP_CONTENT;
      return true;
    }
  }

  static boolean apply(Parts v, Constraints constraints) throws ReflectiveOperationException {
    if (v.actions.getOrientation() != LinearLayout.VERTICAL || v.border.getId() <= 0
        || !(v.scroll.getLayoutParams() instanceof ViewGroup.MarginLayoutParams ap)
        || !(v.border.getLayoutParams() instanceof ViewGroup.MarginLayoutParams bp)
        || !(v.preview.getLayoutParams() instanceof ViewGroup.MarginLayoutParams pp)) return false;
    Context context = v.preview.getContext();
    Palette palette = new Palette(context);
    if (!constraints.anchor(ap, v.border.getId())) return false;
    int pad = palette.dp(8);
    int previewSize = palette.dp(80), border = palette.dp(4), gap = palette.dp(12);
    // The AOSP action surface extends behind the thumbnail. Keep the scrollable
    // viewport beside it so extra actions can never scroll underneath it.
    ap.setMarginStart(gap);
    ap.bottomMargin = palette.dp(6);
    ap.setMarginEnd(pad);
    v.scroll.setLayoutParams(ap);
    v.scroll.setBackground(palette.round(palette.surface, 48));
    v.scroll.setPaddingRelative(pad + previewSize + 2 * border + gap, pad, pad, pad);
    v.scroll.setClipToPadding(true);
    v.scroll.setClipToOutline(true);
    v.scroll.setElevation(palette.dp(4));
    // Keep the original ScrollView as the drag target, including for outside-tap
    // dismissal. Extra smart actions can scroll horizontally on small displays.
    HorizontalScrollView horizontal = new HorizontalScrollView(context);
    horizontal.setHorizontalScrollBarEnabled(false);
    v.scroll.removeView(v.actions);
    horizontal.addView(v.actions, new FrameLayout.LayoutParams(-2, -2));
    v.scroll.addView(horizontal, new FrameLayout.LayoutParams(-2, -2));
    v.actions.setOrientation(LinearLayout.HORIZONTAL);
    v.actions.setGravity(Gravity.CENTER_VERTICAL);
    v.actions.setPadding(0, 0, 0, 0);
    v.actions.setBackground(null);
    if (v.share != null) palette.chip(v.share, ShelfIcon.SHARE.load(palette));
    if (v.remote != null) palette.chip(v.remote, ShelfIcon.DEVICES.load(palette));
    // SystemUI can add smart actions after the initial inflation.
    v.actions.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
      for (int i = 0; i < v.actions.getChildCount(); i++) {
        View chip = v.actions.getChildAt(i);
        if (chip != v.share && chip != v.remote && chip instanceof FrameLayout action
            && !(chip.getBackground() instanceof RippleDrawable)) {
          try { palette.chip(action, null); }
          catch (RuntimeException | LinkageError ignored) { /* Keep an unfamiliar smart action as supplied. */ }
        }
      }
    });
    bp.setMarginStart(gap + pad);
    bp.bottomMargin = ap.bottomMargin + pad;
    v.border.setLayoutParams(bp);
    v.border.setElevation(palette.dp(7));
    v.border.setBackground(palette.round(palette.surface, 16));
    pp.width = pp.height = previewSize;
    pp.setMargins(border, border, border, border);
    v.preview.setLayoutParams(pp);
    v.preview.setElevation(palette.dp(7));
    v.preview.setBackground(palette.round(palette.accent, 12));
    v.preview.setClipToOutline(true);
    v.image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    v.image.setLayoutParams(new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    for (TextView label : new TextView[]{v.text, v.hidden}) {
      label.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
      label.setPadding(pad, pad, pad, pad);
      label.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
      label.setTextColor(palette.foreground);
      label.setLinkTextColor(palette.foreground);
    }
    v.hidden.setTextSize(14);
    return true;
  }

  private static final class Palette extends ShelfPalette {
    Palette(Context context) { super(context); }

    private static <T extends View> T uniqueChild(ViewGroup group, Class<T> type) {
      T match = null;
      for (int i = 0; i < group.getChildCount(); i++) {
        View child = group.getChildAt(i);
        if (!type.isInstance(child)) continue;
        if (match != null) return null;
        match = type.cast(child);
      }
      return match;
    }

    void chip(FrameLayout chip, Drawable icon) {
      LinearLayout body = uniqueChild(chip, LinearLayout.class);
      if (!(chip.getParent() instanceof LinearLayout parent)
          || !(chip.getLayoutParams() instanceof LinearLayout.LayoutParams lp)
          || body == null) return;
      lp.topMargin = 0;
      lp.setMarginStart(chip == parent.getChildAt(0) ? 0 : dp(8));
      lp.height = dp(48);
      lp.width = icon == null ? -2 : dp(48);
      chip.setLayoutParams(lp);
      chip.setBackground(new RippleDrawable(ColorStateList.valueOf((foreground & 0xffffff) | 0x33000000),
          round(accent, 32), null));
      TextView label = uniqueChild(body, TextView.class);
      if (icon == null) {
        body.setBackground(null);
        body.setGravity(Gravity.CENTER);
        body.setLayoutParams(new FrameLayout.LayoutParams(-2, -1, Gravity.CENTER));
        body.setPadding(dp(16), 0, dp(16), 0);
        if (label != null) label.setTextColor(foreground);
        return;
      }
      if (label != null && chip.getContentDescription() == null) chip.setContentDescription(label.getText());
      body.setVisibility(View.GONE);
      ImageView glyph = new ImageView(context);
      glyph.setImageDrawable(icon);
      glyph.setScaleType(ImageView.ScaleType.FIT_XY);
      glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      int size = Math.min(dp(30), Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
          24, context.getResources().getDisplayMetrics())));
      chip.addView(glyph, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
    }
  }
}
