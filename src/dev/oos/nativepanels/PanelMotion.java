package dev.oos.nativepanels;

import android.app.Dialog;
import android.view.View;
import android.view.ViewParent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Preserves QS Expandable objects; media searches its source hierarchy for a LaunchableView. */
final class PanelMotion {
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
    Object controller = dialogController(fromSourceOrView(view), "media_output");
    if (controller == null || view == null || source.get() != null) return controller;
    try {
      Class<?> card = r.type("com.oplus.systemui.qs.media.OplusQsBaseMediaPanelView");
      if (!card.isInstance(view)) return controller;
      return mediaCardExit(r.type("com.android.systemui.animation.DialogTransitionAnimator$Controller"), controller);
    } catch (ClassNotFoundException | RuntimeException | LinkageError unsupported) {
      return controller;
    }
  }

  // OPlus passes the entire QS player as the launch source. Ghosting it again
  // on return can expose the stock background underneath a themed card.
  // AnimatedDialog restores the real source via onExitAnimationCancelled and
  // fades its own window when shouldAnimateExit is false.
  static Object mediaCardExit(Class<?> type, Object controller) {
    return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
        (proxy, method, args) -> switch (method.getName()) {
          case "shouldAnimateExit" -> false;
          case "equals" -> proxy == args[0];
          case "hashCode" -> System.identityHashCode(proxy);
          default -> Reflect.invoke(method, controller, args);
        });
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
