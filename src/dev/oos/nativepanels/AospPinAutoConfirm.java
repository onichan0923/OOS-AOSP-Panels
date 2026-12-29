package dev.oos.nativepanels;

import static androidx.constraintlayout.widget.ConstraintSet.VISIBILITY_MODE_IGNORE;
import android.content.Context;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Opt in to the existing SystemUI PIN controller, without changing the device's lock settings. */
final class AospPinAutoConfirm {
  private static final long PIN_LENGTH_UNAVAILABLE = -1;
  private final Set<Object> controllers = Collections.newSetFromMap(new WeakHashMap<>());
  private Field length;
  private Method currentUser, numericLength;
  volatile boolean ready;

  void install(PanelRuntime runtime) {
    try {
      Class<?> type = runtime.type("com.android.keyguard.KeyguardPinViewController");
      Method setting = type.getDeclaredMethod("isAutoPinConfirmEnabledInSettings");
      Method update = type.getDeclaredMethod("updateAutoConfirmationState");
      Method input = type.getDeclaredMethod("onUserInput");
      length = Reflect.field(type, "mPinLength");
      if (setting.getReturnType() != boolean.class || length.getType() != long.class
          || Reflect.field(type, "mDisabledAutoConfirmation").getType() != boolean.class) return;
      // OOS inlines the setting check in both the layout and input paths.
      // The controller itself owns hinting, auto-submit, failed attempts and lockout.
      runtime.module.deoptimize(update);
      runtime.module.deoptimize(input);
      runtime.module.hook(setting).setId("native-panels:pin-auto-confirm")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (runtime.enabled(Protocol.PIN_AUTO_CONFIRM) && eligible(chain.getThisObject())) return true;
            return chain.proceed();
          });
      ready = true;
    } catch (ReflectiveOperationException | RuntimeException unavailable) { return; }

    // Optional on other ROMs. AOSP and fixed PINs do not depend on either method.
    try {
      resolveQuickUnlock(runtime.type("com.android.keyguard.KeyguardUpdateMonitor"),
          runtime.type("com.oplus.keyguard.utils.KeyguardPasswordUtils"));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { /* Manual fallback. */ }
  }

  void resolveQuickUnlock(Class<?> monitor, Class<?> utils) throws NoSuchMethodException {
    Method user = Reflect.method(monitor, "getCurrentUser");
    Method numeric = Reflect.method(utils, "getNumericPwdLength", Context.class, int.class);
    if (!Modifier.isStatic(user.getModifiers()) || user.getReturnType() != int.class
        || !Modifier.isStatic(numeric.getModifiers()) || numeric.getReturnType() != int.class) return;
    currentUser = user;
    numericLength = numeric;
  }

  // Use the same per-user metadata as OPlus Quick Unlock once at creation, never on a key press.
  private void supplyMissingLength(Object controller, Object securityMode) throws ReflectiveOperationException {
    if (AospCredentialBouncer.fixedPinIndex(securityMode) == AospCredentialBouncer.FIXED_SIX_INDEX) {
      length.setLong(controller, 6);
      return;
    }
    if (numericLength == null || !(securityMode instanceof Enum<?> mode) || !"PIN".equals(mode.name())
        || AospCredentialBouncer.modeIndex(mode) != 2) return;
    Class<?> type = length.getDeclaringClass();
    if (Reflect.field(type, "mSecurityMode").get(controller) != mode
        || !(Reflect.field(type, "mOkButton").get(controller) instanceof View button)) return;
    Object users = Reflect.field(type, "mSelectedUserInteractor").get(controller);
    if (users == null) return;
    int selected = (int) Reflect.method(users.getClass(), "getSelectedUserId").invoke(users);
    if (selected < 0 || selected != (int) currentUser.invoke(null)) return;
    int reported = (int) numericLength.invoke(null, button.getContext(), selected);
    // OPlus uses separate modes for 4 and 6 digits and allows up to 16 for a custom PIN.
    if (reported > 6 && reported <= 16) length.setLong(controller, reported);
  }

  void track(Object controller, Object securityMode, boolean enabled) {
    if (!ready || !length.getDeclaringClass().isInstance(controller)) return;
    controllers.add(controller);
    if (!enabled) return;
    try {
      // LockSettings may not have the length before first unlock. Only fill its
      // unavailable sentinel on this new controller, before SystemUI configures the keys.
      if (length.getLong(controller) == PIN_LENGTH_UNAVAILABLE) supplyMissingLength(controller, securityMode);
      if (!eligible(controller)) return;
      Class<?> type = length.getDeclaringClass();
      if (!(Reflect.field(type, "mBackspaceKey").get(controller) instanceof View delete)
          || !(Reflect.field(type, "mOkButton").get(controller) instanceof View enter)
          || delete.getId() <= 0 || enter.getId() <= 0 || delete.getId() == enter.getId()
          || !(delete.getParent() instanceof View keypad) || enter.getParent() != keypad) return;

      // MotionLayout snapshots both keys as visible before the controller attaches.
      // Its first draw can replay that snapshot even after onViewAttached hid them.
      // Leave visibility to SystemUI in every posture, including during lockout.
      Object scene = Reflect.method(keypad.getClass(), "getScene").invoke(keypad);
      if (scene == null) return;
      Method getSet = Reflect.method(scene.getClass(), "getConstraintSet", int.class);
      Method mode = Reflect.method(getSet.getReturnType(), "setVisibilityMode", int.class, int.class);
      int[] states = (int[]) Reflect.method(scene.getClass(), "getConstraintSetIds").invoke(scene);
      for (int state : states) {
        Object constraints = getSet.invoke(scene, state);
        if (constraints == null) continue;
        mode.invoke(constraints, delete.getId(), VISIBILITY_MODE_IGNORE);
        mode.invoke(constraints, enter.getId(), VISIBILITY_MODE_IGNORE);
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Unknown vendor APIs and layouts keep SystemUI's own behavior.
    }
  }

  // Never infer a length from a layout or input. No value is persisted or published.
  boolean eligible(Object controller) throws IllegalAccessException {
    return controllers.contains(controller) && length.getLong(controller) >= 6;
  }
}
