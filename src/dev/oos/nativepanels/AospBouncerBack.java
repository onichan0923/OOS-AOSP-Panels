package dev.oos.nativepanels;

import android.view.View;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Return from a module-provided input view to the still-locked keyguard. */
final class AospBouncerBack {
  private static final String MANAGER = "com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager";
  private static final String DELEGATE = "com.android.systemui.bouncer.ui.binder.KeyguardBouncerViewBinder$bind$delegate$1";
  private final WeakHashMap<View, Object> screens = new WeakHashMap<>();
  private boolean backHook, retractHook;
  private int backs, retractions, resets;
  private String last = "idle";

  void track(View screen, Object mode) {
    if (AospCredentialBouncer.modeIndex(mode) >= 0) screens.put(screen, mode);
  }

  void install(PanelRuntime runtime) {
    try {
      // OOS sets its animation flag and requests another controller lookup in
      // this delegate. The AOSP views have no OOS animation to finish.
      Method retract = runtime.type(DELEGATE).getDeclaredMethod("startRetractBouncerAnimation", Runnable.class);
      if (retract.getReturnType() == void.class) {
        runtime.module.hook(retract).setId("native-panels:credential-retract")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::retract);
        retractHook = true;
      }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* The manager can still handle Back. */ }
    try {
      Class<?> manager = runtime.type(MANAGER);
      Method back = manager.getDeclaredMethod("onBackPressed");
      if (back.getReturnType() != void.class) return;
      runtime.module.hook(back).setId("native-panels:credential-back")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::back);
      backHook = true;
      runtime.module.deoptimize(back);
      runtime.module.deoptimize(manager.getDeclaredMethod("reset", boolean.class));
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the original dispatch. */ }
  }

  private View current(Object delegate) throws Throwable {
    if (delegate == null || screens.isEmpty()) return null;
    Object container = Reflect.get(delegate, "$securityContainerController");
    Object flipper = Reflect.get(container, "mSecurityViewFlipperController");
    if (!(Reflect.call(flipper, "getView") instanceof ViewFlipper views)) return null;
    View screen = views.getCurrentView();
    Object mode = screens.get(screen);
    return mode != null && mode == Reflect.get(container, "mCurrentSecurityMode") && screen.isShown()
        ? screen : null;
  }

  Object retract(XposedInterface.Chain chain) throws Throwable {
    if (!(chain.getArg(0) instanceof Runnable finish) || current(chain.getThisObject()) == null)
      return chain.proceed();
    retractions++;
    last = "callback";
    finish.run();
    return null;
  }

  private View active(Object manager) throws Throwable {
    Object primary = Reflect.get(manager, "mPrimaryBouncerInteractor");
    if (!Boolean.TRUE.equals(Reflect.call(primary, "isFullyShowing"))) return null;
    Object bouncer = Reflect.get(manager, "mPrimaryBouncerView");
    return current(Reflect.call(bouncer, "getDelegate"));
  }

  // Both the navigation button and the committed edge gesture reach this
  // method. The non-scrimmed path can call reset(false) without retracting.
  Object back(XposedInterface.Chain chain) throws Throwable {
    Object manager = chain.getThisObject();
    backs++;
    last = "system";
    View screen = active(manager);
    if (screen == null || !Boolean.FALSE.equals(Reflect.call(manager, "needsFullscreenBouncer")))
      return chain.proceed();
    int before = retractions;
    Object result = chain.proceed();
    if (before != retractions || active(manager) != screen) return result;
    // Only a still-visible, unchanged input after an unhandled Back. These
    // are the same two operations as OOS's retract completion listener.
    Method hide = Reflect.method(manager.getClass(), "hideBouncer", boolean.class);
    Method update = Reflect.method(manager.getClass(), "updateStates");
    hide.invoke(manager, false);
    update.invoke(manager);
    resets++;
    last = "reset";
    return result;
  }

  String report() {
    return " retractions=" + retractions + " backHooks=" + backHook + "/" + retractHook
        + " backPresses=" + backs + " backResets=" + resets + " backLast=" + last;
  }
}
