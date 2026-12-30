package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** Preserves QS Expandable objects; media searches its source hierarchy for a LaunchableView. */
final class PanelMotion {
  private static final int OUTPUT_ANCHOR = 0x7e000000 | View.generateViewId();
  final ThreadLocal<Object> source = new ThreadLocal<>();
  private final PanelRuntime r;

  PanelMotion(PanelRuntime r) {
    this.r = r;
  }

  Object fromSourceOrView(View view) throws Throwable {
    Object current = source.get();
    if (current != null) return current;
    View candidate = launchable(view);
    if (candidate == null) return null;
    Class<?> expandable = r.type("com.android.systemui.animation.Expandable");
    return Reflect.invoke(Reflect.method(expandable, "fromView", View.class), null, candidate);
  }

  private View launchable(View view) throws ClassNotFoundException {
    Class<?> launchable = r.type("com.android.systemui.animation.LaunchableView");
    View current = view;
    for (int i = 0; current != null && i < 12; i++) {
      if (launchable.isInstance(current) && current.isAttachedToWindow()) return current;
      ViewParent parent = current.getParent();
      current = parent instanceof View ? (View) parent : null;
    }
    return null;
  }

  Object mediaController(View view) throws Throwable {
    if (view != null && source.get() == null && r.enabled(Protocol.MEDIA_OUTPUT_MYFC)
        && isOplusPlayer(view)) return outputController(view);
    return dialogController(fromSourceOrView(view), "media_output");
  }

  private boolean isOplusPlayer(View view) {
    try {
      return r.type("com.oplus.systemui.qs.media.OplusQsBaseMediaPanelView").isInstance(view);
    } catch (ClassNotFoundException | LinkageError unsupported) {
      return false;
    }
  }

  private Object outputController(View card) {
    try {
      View button = (View) Reflect.call(card, "getMediaOutputSwitchBtn");
      if (button == null || !button.isShown() || button.getWidth() <= 0 || button.getHeight() <= 0)
        return null;
      Class<? extends View> type = r.type("com.android.systemui.animation.view.LaunchableFrameLayout")
          .asSubclass(View.class);
      View anchor = outputAnchor(button, type);
      if (anchor == null || !anchor.isAttachedToWindow()
          || !r.type("com.android.systemui.animation.LaunchableView").isInstance(anchor)) return null;
      return dialogController(fromSourceOrView(anchor), "media_output");
    } catch (Throwable unsupported) {
      // Missing animation support must not disable the output chooser or ghost the whole card.
      return null;
    }
  }

  // The real output button is a plain ImageButton. Give SystemUI a launchable surface
  // at its bounds without hiding or reparenting the themed player. A transient view
  // stays out of ConstraintLayout, hit testing and the normal child list.
  static View outputAnchor(View button, Class<? extends View> type) throws ReflectiveOperationException {
    if (!(button.getParent() instanceof ViewGroup parent)) return null;
    View anchor = (View) parent.getTag(OUTPUT_ANCHOR);
    if (anchor == null) {
      anchor = type.getConstructor(Context.class).newInstance(button.getContext());
      anchor.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      GradientDrawable shape = new GradientDrawable();
      shape.setColor(Color.TRANSPARENT);
      anchor.setBackground(shape);
      Reflect.method(ViewGroup.class, "addTransientView", View.class, int.class).invoke(parent, anchor, 0);
      parent.setTag(OUTPUT_ANCHOR, anchor);
    }
    int width = button.getWidth(), height = button.getHeight();
    int x = Math.round(button.getX()), y = Math.round(button.getY());
    ((GradientDrawable) anchor.getBackground()).setCornerRadius(Math.min(width, height) / 2f);
    anchor.layout(x, y, x + width, y + height);
    return anchor;
  }

  void showFromTile(Dialog dialog, Object source, Object delegate, String tag) throws Throwable {
    if (dialog.getWindow() != null)
      dialog.getWindow().setWindowAnimations(android.R.style.Animation_Dialog);
    Object controller = dialogController(source, tag);
    if (controller == null) dialog.show();
    else {
      Object animator = Reflect.get(delegate, "dialogTransitionAnimator");
      boolean shown = showWithController(dialog, animator, controller);
      if (!shown && !dialog.isShowing()) dialog.show();
    }
  }

  Object dialogController(Object source, String tag) throws Throwable {
    if (source == null) return null;
    Class<?> cuj = r.type("com.android.systemui.animation.DialogCuj");
    Object marker = cuj.getConstructor(int.class, String.class).newInstance(58, tag);
    return Reflect.invoke(r.type("com.android.systemui.animation.Expandable")
        .getMethod("dialogTransitionController", cuj), source, marker);
  }

  boolean showWithController(Dialog dialog, Object animator, Object controller) throws Throwable {
    return (Boolean)Reflect.invoke(Reflect.method(animator.getClass(), "show", Dialog.class,
        r.type("com.android.systemui.animation.DialogTransitionAnimator$Controller"), boolean.class),
        animator, dialog, controller, false);
  }

  void install() throws Throwable {
    // Native transition animators override these attributes when a source is available.
    // For tests started by another process, keep a platform popup animation instead of a hard cut.
    String[] delegates = {
      "com.android.systemui.qs.tiles.dialog.InternetDialogDelegateLegacy",
      "com.android.systemui.bluetooth.qsdialog.BluetoothTileDialogDelegate",
      "com.android.systemui.media.dialog.MediaOutputDialogDelegate"
    };
    for (String name : delegates) {
      Method create = Reflect.method(r.type(name), "createDialog");
      r.module
          .hook(create)
          .setId("native-panels:window-motion")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(
              c -> {
                Object result = c.proceed();
                if (result instanceof Dialog) {
                  Dialog dialog = (Dialog) result;
                  if (dialog.getWindow() != null)
                    dialog.getWindow().setWindowAnimations(android.R.style.Animation_Dialog);
                }
                return result;
              });
    }
  }
}
