package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.SingleLineTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** OOS Screenshot 17.11.10. The host draws and animates its own bitmap and handles every gesture. */
final class ScreenshotPreview {
  static final String PACKAGE = "com.oplus.screenshot";

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    ShelfIcon.module = module.getModuleApplicationInfo();
    Class<?> layer = Class.forName(PACKAGE + ".ui.widget.floating.FloatWindowLayer", false, loader);
    Method widget = layer.getDeclaredMethod("getWindowWidget");
    Class<?> type = widget.getReturnType();
    Method preview = type.getDeclaredMethod("getPreview");
    Method actions = type.getDeclaredMethod("getActionContainer");
    Method share = type.getDeclaredMethod("getShareIconContainer");
    Method scroll = type.getDeclaredMethod("getLongIconContainer");
    Method collect = type.getDeclaredMethod("getCollectionContainer");
    Method log = type.getDeclaredMethod("getLogtrialContainer");
    Method wallet = type.getDeclaredMethod("getWalletIconContainer");
    Method border = preview.getReturnType().getDeclaredMethod("setBorderColor", int.class);
    Method width = preview.getReturnType().getDeclaredMethod("setBorderWidthDst", float.class);
    Method enabledCollection = layer.getDeclaredMethod("getCollectionEnabled");
    Method provisioned = layer.getDeclaredMethod("getDeviceProvisioned");
    ScreenshotTrash.Binding trash = ScreenshotTrash.Binding.resolve(layer);
    WeakHashMap<ViewGroup, Bundle> layers = new WeakHashMap<>();
    // OOS assigns the thumbnail aspect ratio and the action column's minimum
    // height after inflation. Adapt those final dimensions before the first
    // measure so its touch rectangles and animation endpoints use our layout.
    module.hook(layer.getDeclaredMethod("onMeasure", int.class, int.class))
        .setId("native-panels:screenshot-shelf")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (!(chain.getThisObject() instanceof ViewGroup root)) return chain.proceed();
          Bundle settings = layers.computeIfAbsent(root, view -> {
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
              @Override public void onViewAttachedToWindow(View v) {}
              @Override public void onViewDetachedFromWindow(View v) {
                layers.remove(v);
                v.removeOnAttachStateChangeListener(this);
              }
            });
            return settings(view.getContext());
          });
          if (settings.getBoolean(CombinedQsSettings.SCREENSHOT)) {
            try {
              if (widget.invoke(root) instanceof LinearLayout panel && panel.getParent() == root
                  && preview.invoke(panel) instanceof FrameLayout image
                  && actions.invoke(panel) instanceof LinearLayout rail
                  && share.invoke(panel) instanceof TextView button) {
                Buttons buttons = new Buttons(button, (View) scroll.invoke(panel), (View) collect.invoke(panel),
                    (View) log.invoke(panel), (View) wallet.invoke(panel));
                Shelf shelf = apply(panel, image, rail, buttons, View.MeasureSpec.getSize((int)chain.getArg(0)),
                    settings.getBoolean(CombinedQsSettings.SHOW_DELETE) && (boolean) provisioned.invoke(root) ? trash : null,
                    !settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE) && (boolean) enabledCollection.invoke(root));
                if (shelf != null) {
                  border.invoke(image, shelf.colors.surface);
                  width.invoke(image, (float)shelf.colors.dp(4));
                }
              }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
              layers.put(root, Bundle.EMPTY);
            }
          }
          return chain.proceed();
        });
    module.installPart("screenshot-dismiss", () -> ScreenshotMotion.install(module, type));
  }

  private static Bundle settings(Context context) {
    try {
      Bundle setting = context.getContentResolver().call(CombinedQsSettings.SCREENSHOT_URI,
          CombinedQsSettings.SCREENSHOT, null, null);
      return setting != null ? setting : Bundle.EMPTY;
    } catch (RuntimeException unavailable) { return Bundle.EMPTY; }
  }

  // Resolve actions by host identity, independently of language, visibility and order.
  record Buttons(View share, View scroll, View collect, View log, View wallet) {
    ShelfIcon icon(View button) {
      if (button instanceof ScreenshotTrash) return ShelfIcon.DELETE;
      if (button == share) return ShelfIcon.SHARE;
      if (button == scroll) return ShelfIcon.SCROLL;
      if (button == collect) return ShelfIcon.SAVE;
      if (button == log) return ShelfIcon.LOG;
      if (button == wallet) return ShelfIcon.WALLET;
      return null;
    }
  }

  static Shelf apply(LinearLayout panel, FrameLayout image, LinearLayout rail, Buttons buttons, int available) {
    return apply(panel, image, rail, buttons, available, null, true);
  }

  static Shelf apply(LinearLayout panel, FrameLayout image, LinearLayout rail, Buttons buttons, int available,
      ScreenshotTrash.Binding binding, boolean collectEnabled) {
    if (panel.getChildCount() != 2 || panel.getChildAt(0) != image || panel.getChildAt(1) != rail
        || buttons.share.getParent() != rail || !(panel.getLayoutParams() instanceof ViewGroup.MarginLayoutParams window)
        || !(image.getLayoutParams() instanceof LinearLayout.LayoutParams photo)
        || !(rail.getLayoutParams() instanceof LinearLayout.LayoutParams row)
        || photo.width <= 0 || photo.height <= 0 || rail.getVisibility() != View.VISIBLE) return null;
    int count = 0;
    for (int i = 0; i < rail.getChildCount(); i++) {
      View action = rail.getChildAt(i);
      if (action.getVisibility() == View.GONE || action instanceof ScreenshotTrash
          || (action == buttons.collect && !collectEnabled)) continue;
      // SwitchPreviewView is a separate multi-window picker, not a shelf action.
      if (!(action instanceof TextView) || buttons.icon(action) == null
          || !(action.getLayoutParams() instanceof LinearLayout.LayoutParams)) return null;
      count++;
    }
    if (count == 0) return null;
    Shelf shelf = panel.getBackground() instanceof Shelf active ? active : null;
    ShelfPalette p = shelf == null ? new ShelfPalette(panel.getContext()) : shelf.colors;
    int pad = p.dp(8), gap = p.dp(12), size = p.dp(48);
    int space = available - window.getMarginStart() - window.getMarginEnd()
        - photo.width - 2 * pad - gap - (count - 1) * pad;
    if (shelf == null) {
      if (panel.getOrientation() != LinearLayout.VERTICAL || rail.getOrientation() != LinearLayout.VERTICAL
          || photo.width < p.dp(40) || photo.width > p.dp(200) || space < count * size) return null;
      p.resources(); // Verify the module resource table before changing the host layout.
      shelf = new Shelf(p);
      panel.setOrientation(LinearLayout.HORIZONTAL);
      panel.setGravity(Gravity.BOTTOM | Gravity.START);
      panel.setBackground(shelf);
      panel.setPaddingRelative(pad, 0, pad, 0);
      photo.gravity = Gravity.BOTTOM;
      photo.bottomMargin = pad;
      image.setElevation(p.dp(7));
      row.gravity = Gravity.BOTTOM;
      row.setMarginStart(gap);
      row.resolveLayoutDirection(panel.getLayoutDirection());
      rail.setGravity(Gravity.CENTER_VERTICAL);
      rail.setOrientation(LinearLayout.HORIZONTAL);
      rail.setPadding(0, pad, 0, pad);
      ScreenshotMotion.enter(rail, shelf);
    }
    if (buttons.collect != null && !collectEnabled) buttons.collect.setVisibility(View.GONE);
    boolean showTrash = binding != null && space >= (count + 1) * size + pad;
    if (showTrash && shelf.trash == null && panel.getParent() instanceof View layer) {
      shelf.trash = new ScreenshotTrash(layer, binding, p);
      rail.addView(shelf.trash, new LinearLayout.LayoutParams(size, size));
    }
    if (shelf.trash != null) shelf.trash.setVisibility(showTrash ? View.VISIBLE : View.GONE);
    // Split capture and later action updates can reset these OOS dimensions.
    if (rail.getMinimumHeight() != 0) rail.setMinimumHeight(0);
    int index = 0;
    for (int i = 0; i < rail.getChildCount(); i++) {
      if (!(rail.getChildAt(i) instanceof TextView action) || action.getVisibility() == View.GONE) continue;
      LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) action.getLayoutParams();
      lp.width = lp.height = size;
      lp.gravity = Gravity.CENTER_VERTICAL;
      lp.setMargins(0, 0, 0, 0);
      lp.setMarginStart(index++ == 0 ? 0 : pad);
      lp.setMarginEnd(0);
      lp.resolveLayoutDirection(rail.getLayoutDirection());
      shelf.style(action, buttons.icon(action));
    }
    return shelf;
  }

  /** Only the lower 64dp is painted. No overlay view can intercept a swipe or tap. */
  static final class Shelf extends LayerDrawable {
    final ShelfPalette colors;
    ScreenshotTrash trash;
    private float translation;

    void offset(float y) {
      translation = y;
      invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
      int save = canvas.save();
      canvas.translate(0, translation);
      try { super.draw(canvas); }
      finally { canvas.restoreToCount(save); }
    }

    Shelf(ShelfPalette p) {
      super(new Drawable[]{p.round(p.surface, 32)});
      colors = p;
      setLayerHeight(0, p.dp(64));
      setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
    }

    void style(TextView action, ShelfIcon icon) {
      if (action.getBackground() instanceof Chip) return;
      if (TextUtils.isEmpty(action.getContentDescription())) action.setContentDescription(action.getText());
      action.setTooltipText(action.getContentDescription());
      // Preserve the localized label and host click/drag listeners. A later OOS
      // setText or setTextColor must not paint lettering over the icon.
      action.setTransformationMethod(new SingleLineTransformationMethod() {
        @Override public CharSequence getTransformation(CharSequence source, View view) { return ""; }
      });
      action.setCompoundDrawablesRelative(null, null, null, null);
      action.setBackgroundTintList(null);
      action.setForeground(null);
      action.setBackground(new Chip(colors, action, icon));
      action.setForceDarkAllowed(false);
      action.setGravity(Gravity.CENTER);
      action.setElevation(0);
      action.setMinimumWidth(0);
      action.setMinimumHeight(0);
      action.setMinWidth(colors.dp(48));
      action.setMaxWidth(colors.dp(48));
      action.setPadding(0, 0, 0, 0);
    }
  }

  private static final class Chip extends RippleDrawable {
    private final TextView button;
    private final Drawable icon;
    private final int size;

    Chip(ShelfPalette p, TextView button, ShelfIcon action) {
      super(ColorStateList.valueOf((p.foreground & 0xffffff) | 0x33000000), p.round(p.accent, 32), null);
      this.button = button;
      icon = action.load(p);
      size = p.dp(24);
    }

    @Override public void draw(Canvas canvas) {
      super.draw(canvas);
      // Paint in the same bounds as the ripple, independent of the OEM
      // foreground. OOS 17.11.10 signals unavailable actions using 30% white.
      int alpha = Color.alpha(button.getCurrentTextColor());
      icon.setAlpha(!button.isEnabled() || alpha == 0x4d ? 0x61 : 255);
      Rect bounds = getBounds();
      int x = bounds.centerX() - size / 2, y = bounds.centerY() - size / 2;
      icon.setBounds(x, y, x + size, y + size);
      icon.draw(canvas);
    }
  }
}
