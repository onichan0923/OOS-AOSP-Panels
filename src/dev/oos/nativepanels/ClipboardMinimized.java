package dev.oos.nativepanels;

import android.animation.Animator;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** OOS removed the minimized clipboard view but still minimizes the shelf above the IME. */
final class ClipboardMinimized {
  private final ClipboardPreviewStyle.Constraints constraints;
  private final Field callbacks, previewBorder, view, model, minimized, enter, exit;
  private final Method interact, expand, animate;

  ClipboardMinimized(Class<?> overlay, Class<?> controller, ClipboardPreviewStyle.Constraints constraints)
      throws ReflectiveOperationException {
    this.constraints = constraints;
    callbacks = Reflect.field(overlay, "mCallbacks");
    previewBorder = Reflect.field(overlay, "mPreviewBorder");
    view = Reflect.field(controller, "mView");
    model = Reflect.field(controller, "mClipboardModel");
    minimized = Reflect.field(controller, "mIsMinimized");
    enter = Reflect.field(controller, "mEnterAnimator");
    exit = Reflect.field(controller, "mExitAnimator");
    interact = Reflect.method(controller, "onInteraction");
    expand = Reflect.method(controller, "setExpandedView", Runnable.class);
    animate = Reflect.method(controller, "animateIn");
  }

  void update(ViewGroup root, View scroll, boolean compact) throws ReflectiveOperationException {
    if (!(previewBorder.get(root) instanceof View border) || scroll == null
        || border.getParent() != root || scroll.getParent() != root) return;
    Object host = callbacks.get(root);
    if (!view.getDeclaringClass().isInstance(host) || view.get(host) != root) return;
    if (!compact) {
      if (border.getBackground() instanceof Button button) {
        button.restore(border);
        scroll.setVisibility(View.VISIBLE);
        minimized.setBoolean(host, false);
      }
      return;
    }
    // OOS includes the border in both its touch region and enter/exit animation.
    // Reuse it, leaving the actual preview and actions hidden until SystemUI binds them.
    if (!(border.getBackground() instanceof Button)) {
      if (border.hasOnClickListeners() || border.isClickable() || border.isFocusable()) return;
      ShelfPalette p = new ShelfPalette(root.getContext());
      var layout = constraints.compact(p);
      Button button = new Button(p, border);
      int label = root.getResources().getIdentifier("clipboard", "string", Protocol.TARGET);
      border.setContentDescription(root.getResources().getText(label != 0 ? label : android.R.string.paste));
      border.setLayoutParams(layout);
      border.setBackground(button);
      border.setFocusable(true);
      border.setOnClickListener(v -> {
        try { show(host, root); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Host disposed. */ }
      });
    }
    scroll.setVisibility(View.GONE);
    border.setVisibility(View.VISIBLE);
  }

  void keyboardClosed(Object host, ViewGroup root) throws ReflectiveOperationException {
    // The host already checks IME insets at the end of its enter animation.
    if (view.get(host) == root && minimized.getBoolean(host) && !running(enter.get(host))) show(host, root);
  }

  private static boolean running(Object animator) { return animator instanceof Animator a && a.isRunning(); }

  private void show(Object host, ViewGroup root) throws ReflectiveOperationException {
    if (!root.isAttachedToWindow() || callbacks.get(root) != host || view.get(host) != root
        || !(previewBorder.get(root) instanceof View border) || !(border.getBackground() instanceof Button)
        || !minimized.getBoolean(host) || running(exit.get(host))) return;
    Object clip = model.get(host);
    if (clip == null) return;
    interact.invoke(host);
    // setExpandedView calls setMinimized(false), masks sensitive clips, and
    // can run this callback asynchronously after loading an image thumbnail.
    expand.invoke(host, (Runnable) () -> {
      try {
        if (root.isAttachedToWindow() && view.get(host) == root && model.get(host) == clip
            && !minimized.getBoolean(host) && !running(exit.get(host))) animate.invoke(host);
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Stale preview. */ }
    });
  }

  private static final class Button extends RippleDrawable {
    private final Drawable background;
    private final ViewGroup.LayoutParams layout;
    private final CharSequence description;

    Button(ShelfPalette p, View border) {
      super(ColorStateList.valueOf((p.foreground & 0xffffff) | 0x33000000), content(p), null);
      layout = border.getLayoutParams();
      background = border.getBackground();
      description = border.getContentDescription();
    }

    private static Drawable content(ShelfPalette p) {
      LayerDrawable row = new LayerDrawable(new Drawable[]{p.round(p.accent, 24),
          new ShelfIcon(ShelfIcon.Action.CLIPBOARD, p.foreground), new ShelfIcon(ShelfIcon.Action.CHEVRON, p.foreground)});
      for (int i = 1; i <= 2; i++) {
        row.setLayerSize(i, p.dp(24), p.dp(24));
        row.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.START);
        row.setLayerInsetRelative(i, p.dp(i == 1 ? 12 : 36), 0, 0, 0);
      }
      return row;
    }

    void restore(View border) {
      border.setOnClickListener(null);
      border.setClickable(false);
      border.setFocusable(false);
      border.setContentDescription(description);
      border.setLayoutParams(layout);
      border.setBackground(background);
    }
  }
}
