package dev.oos.nativepanels;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Opt in to the existing SystemUI PIN controller, without changing the device's lock settings. */
final class AospPinAutoConfirm {
  private final Set<Object> controllers = Collections.newSetFromMap(new WeakHashMap<>());
  private Field length;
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
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Leave the system setting intact. */ }
  }

  void track(Object controller) {
    if (ready && length.getDeclaringClass().isInstance(controller)) controllers.add(controller);
  }

  // The OS may withhold the length until the first successful unlock after boot.
  // Never infer it from the layout, and never store or publish it.
  boolean eligible(Object controller) throws IllegalAccessException {
    return controllers.contains(controller) && length.getLong(controller) >= 6;
  }
}
