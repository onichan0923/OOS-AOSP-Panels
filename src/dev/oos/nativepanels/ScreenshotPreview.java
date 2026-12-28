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
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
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
            return settings(module, view.getContext());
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
                  border.invoke(image, shelf.border);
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

  static Bundle settings(XposedInterface framework, Context context) {
    Bundle setting = HostPreferences.read(HostPreferences.open(framework), context,
        CombinedQsSettings.SCREENSHOT_URI, CombinedQsSettings.SCREENSHOT,
        CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE);
    return setting != null ? setting : Bundle.EMPTY;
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
    View picker = null;
    int slots = 0, count = 0;
    for (int i = 0; i < rail.getChildCount(); i++) {
      View action = rail.getChildAt(i);
      if (action.getVisibility() == View.GONE || action instanceof ScreenshotTrash
          || (action == buttons.collect && !collectEnabled)) continue;
      if (!(action.getLayoutParams() instanceof LinearLayout.LayoutParams)) return null;
      if (action instanceof TextView && buttons.icon(action) != null) {
        count++;
      } else if (action instanceof FrameLayout && (slots = pickerSlots(panel, action)) > 0) {
        picker = action;
      } else return null;
    }
    if (count == 0) return null;
    Shelf shelf = panel.getBackground() instanceof Shelf active ? active : null;
    ShelfPalette p = shelf == null ? new ShelfPalette(panel.getContext()) : shelf.colors;
    int pad = p.dp(8), gap = p.dp(12), size = p.dp(48);
    int space = available - window.getMarginStart() - window.getMarginEnd()
        - photo.width - 2 * pad - gap - (count - 1) * pad;
    // OOS uses MATCH_PARENT in a vertical column. Give each capture target
    // its own horizontal space; onSizeChanged recalculates the native hit regions.
    int pickerWidth = 0;
    if (picker != null) {
      pickerWidth = Math.min(slots * size, space - count * size - pad);
      if (pickerWidth < Math.min(photo.width, slots * p.dp(40))) return null;
      space -= pickerWidth + pad;
    }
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
      ScreenshotMotion.followActions(rail, buttons.share, shelf);
    }
    shelf.border = picker == null ? p.surface : shelf.stylePicker(picker);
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
      View action = rail.getChildAt(i);
      if (action.getVisibility() == View.GONE) continue;
      LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) action.getLayoutParams();
      lp.width = action == picker ? pickerWidth : size;
      lp.height = size;
      lp.gravity = Gravity.CENTER_VERTICAL;
      lp.setMargins(0, 0, 0, 0);
      lp.setMarginStart(index++ == 0 ? 0 : pad);
      lp.setMarginEnd(0);
      lp.resolveLayoutDirection(rail.getLayoutDirection());
      if (action instanceof TextView text) shelf.style(text, buttons.icon(action));
    }
    return shelf;
  }

  private static int pickerSlots(LinearLayout panel, View action) {
    try {
      if (panel.getClass().getMethod("getSwitchView").invoke(panel) == action
          && action.getClass().getMethod("getIconList").invoke(action) instanceof List<?> icons)
        return Math.max(2, icons.size());
    } catch (ReflectiveOperationException | RuntimeException ignored) { /* Unknown host layout. */ }
    return 0;
  }

  /** Only the lower 64dp is painted. No overlay view can intercept a swipe or tap. */
  static final class Shelf extends LayerDrawable {
    final ShelfPalette colors;
    ScreenshotTrash trash;
    int border;
    private View styledPicker;
    private int selection;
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

    int stylePicker(View picker) {
      if (styledPicker == picker) return selection;
      styledPicker = picker;
      // SwitchPreviewView draws its own paths and white glyphs. Keep their
      // contrast in both themes and match the thumbnail to the selected target.
      selection = colors.context.getColor(android.R.color.system_primary_light);
      try {
        Field track = Reflect.field(picker.getClass(), "a");
        Field thumb = Reflect.field(picker.getClass(), "g");
        if (track.getType() == int.class && thumb.getType() == int.class
            && matches(picker, track.getInt(picker), "split_screen_switch_bg")
            && matches(picker, thumb.getInt(picker), "switch_button")) {
          track.setInt(picker, colors.context.getColor(android.R.color.system_surface_container_high_dark));
          thumb.setInt(picker, selection);
          picker.invalidate();
        }
      } catch (ReflectiveOperationException | RuntimeException ignored) { /* Keep the OEM picker colors. */ }
      return selection;
    }

    private static boolean matches(View picker, int color, String name) {
      int id = picker.getResources().getIdentifier(name, "color", PACKAGE);
      return id != 0 && picker.getContext().getColor(id) == color;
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

    @Override protected boolean onStateChange(int[] state) {
      // FloatButton.isFocused() always returns true for scrolling its text.
      // Drop only that synthetic focus highlight from the icon ripple.
      if (!(button instanceof ScreenshotTrash)) {
        for (int i = 0; i < state.length; i++) {
          if (state[i] == android.R.attr.state_focused) {
            int[] filtered = new int[state.length - 1];
            System.arraycopy(state, 0, filtered, 0, i);
            System.arraycopy(state, i + 1, filtered, i, filtered.length - i);
            state = filtered;
            break;
          }
        }
      }
      return super.onStateChange(state);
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
