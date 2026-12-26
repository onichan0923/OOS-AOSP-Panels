package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/** Restyle only the SystemUI clipboard shelf. Its controller still owns all content and actions. */
final class ClipboardPreviewStyle {
  boolean ready;
  private WeakReference<View> styledPreview = new WeakReference<>(null);
  private int styled;
  private String last = "idle";

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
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

  String report() { return "Clipboard preview: hook=" + ready + " styled=" + styled + " last=" + last; }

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
          || !(named(root, "actions") instanceof LinearLayout actions)
          || !(named(root, "share_chip") instanceof FrameLayout share)
          || !(named(root, "remote_copy_chip") instanceof FrameLayout remote)) return null;
      View border = named(root, "preview_border");
      if (border == null || border.getParent() != root || preview.getParent() != root || scroll.getParent() != root
          || text.getParent() != preview || image.getParent() != preview || hidden.getParent() != preview
          || actions.getParent() != scroll || share.getParent() != actions || remote.getParent() != actions) return null;
      return new Parts(preview, border, text, hidden, image, scroll, actions, share, remote);
    }
  }

  // Use the host ConstraintLayout class loader. A second copy of AndroidX in SystemUI
  // would not be assignment-compatible with the existing layout parameters.
  static final class Constraints {
    private final Class<?> type;
    private final Field start, after, end, below, bottom, constrained, widthMode;
    Constraints(Class<?> type) throws ReflectiveOperationException {
      this.type = type;
      start = type.getField("startToStart");
      after = type.getField("startToEnd");
      end = type.getField("endToEnd");
      below = type.getField("topToBottom");
      bottom = type.getField("bottomToBottom");
      constrained = type.getField("constrainedWidth");
      widthMode = type.getField("matchConstraintDefaultWidth");
    }

    boolean anchor(ViewGroup.MarginLayoutParams p, int borderId) throws IllegalAccessException {
      if (!type.isInstance(p) || start.getInt(p) != borderId || below.getInt(p) != borderId) return false;
      start.setInt(p, -1);
      after.setInt(p, borderId);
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
    if (v.actions.getOrientation() != LinearLayout.VERTICAL || v.share.getChildCount() != 1
        || v.remote.getChildCount() != 1 || v.border.getId() <= 0
        || !(v.scroll.getLayoutParams() instanceof ViewGroup.MarginLayoutParams ap)
        || !(v.border.getLayoutParams() instanceof ViewGroup.MarginLayoutParams bp)
        || !(v.preview.getLayoutParams() instanceof ViewGroup.MarginLayoutParams pp)) return false;
    Context context = v.preview.getContext();
    Palette palette = new Palette(context);
    Drawable shareIcon = palette.icon("ic_screenshot_share", android.R.drawable.ic_menu_share);
    int deviceIcon = palette.id("ic_more_devices", "drawable");
    Drawable devices = palette.icon("ic_baseline_devices_24", deviceIcon != 0 ? deviceIcon : android.R.drawable.ic_menu_send);
    if (shareIcon == null || !constraints.anchor(ap, v.border.getId())) return false;
    int pad = palette.dp(8);
    ap.bottomMargin = palette.dp(6);
    ap.setMarginEnd(pad);
    v.scroll.setLayoutParams(ap);
    v.scroll.setPadding(0, 0, 0, 0);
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
    v.actions.setPadding(pad, pad, pad, pad);
    v.actions.setBackground(palette.round(palette.surface, 48));
    palette.chip(v.share, shareIcon);
    palette.chip(v.remote, devices);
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
    bp.setMarginStart(palette.dp(20));
    bp.bottomMargin = palette.dp(14);
    v.border.setLayoutParams(bp);
    v.border.setElevation(palette.dp(7));
    v.border.setBackground(palette.round(palette.surface, 16));
    pp.width = pp.height = palette.dp(80);
    v.preview.setLayoutParams(pp);
    v.preview.setElevation(palette.dp(7));
    v.preview.setBackground(palette.round(palette.accent, 12));
    v.preview.setClipToOutline(true);
    v.image.setScaleType(ImageView.ScaleType.FIT_CENTER);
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

  private static final class Palette {
    final Context context;
    final int surface, accent, foreground;
    Palette(Context context) {
      this.context = context;
      boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          == Configuration.UI_MODE_NIGHT_YES;
      surface = color("materialColorSurfaceBright", dark ? 0xff39393d : 0xfffaf8ff);
      accent = color("materialColorSecondary", dark ? 0xffc6c5dc : 0xff585b70);
      foreground = color("materialColorOnSecondary", dark ? 0xff2b3043 : 0xffffffff);
    }
    int id(String name, String type) { return context.getResources().getIdentifier(name, type, Protocol.TARGET); }
    int color(String name, int fallback) {
      int id = id(name, "color");
      return id != 0 ? context.getColor(id) : fallback;
    }
    Drawable icon(String name, int fallback) {
      int id = id(name, "drawable");
      return id != 0 ? context.getDrawable(id) : fallback != 0 ? context.getDrawable(fallback) : null;
    }
    int dp(int size) { return Math.round(size * context.getResources().getDisplayMetrics().density); }
    GradientDrawable round(int color, int radius) {
      GradientDrawable shape = new GradientDrawable();
      shape.setColor(color);
      shape.setCornerRadius(dp(radius));
      return shape;
    }
    void chip(FrameLayout chip, Drawable icon) {
      if (!(chip.getParent() instanceof LinearLayout parent)
          || !(chip.getLayoutParams() instanceof LinearLayout.LayoutParams lp)
          || !(chip.getChildAt(0) instanceof LinearLayout body)) return;
      lp.topMargin = 0;
      lp.setMarginStart(chip == parent.getChildAt(0) ? 0 : dp(8));
      lp.height = dp(48);
      lp.width = icon == null ? -2 : dp(48);
      chip.setLayoutParams(lp);
      chip.setBackground(new RippleDrawable(ColorStateList.valueOf((foreground & 0xffffff) | 0x33000000),
          round(accent, 32), null));
      TextView label = body.getChildAt(0) instanceof TextView text ? text : null;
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
      glyph.setImageTintList(ColorStateList.valueOf(foreground));
      glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      chip.addView(glyph, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
    }
  }
}
