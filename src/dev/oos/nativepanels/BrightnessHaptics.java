package dev.oos.nativepanels;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;

/** Scope the player substitution to the QS slider factory without changing its config. */
final class BrightnessHaptics {
  private static final ThreadLocal<BrightnessHaptics> creating = new ThreadLocal<>();
  private final QsHaptics haptics;
  private Object original, adapter;
  private volatile String status = "waiting";

  BrightnessHaptics(QsHaptics haptics) { this.haptics = haptics; }

  String status() { return status; }

  // Only bind the player of a slider being built by our QS factory. The same
  // provider class also serves other sliders, such as the volume controls.
  static void install(PanelRuntime runtime) throws Exception {
    String pkg = "com.android.systemui.haptics.slider.";
    QsHaptics.Api api = QsHaptics.Api.resolve(runtime);
    var constructor = runtime.type(pkg + "SliderHapticFeedbackProvider").getDeclaredConstructor(
        runtime.type("com.android.systemui.statusbar.VibratorHelper"), api.type(),
        runtime.type(pkg + "SliderDragVelocityProvider"), runtime.type(pkg + "SliderHapticFeedbackConfig"),
        runtime.type("com.android.systemui.util.time.SystemClock"));
    runtime.module.hook(constructor).setId("native-panels:slider-haptics")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          BrightnessHaptics owner = creating.get();
          if (owner == null || chain.getArg(1) == null) return chain.proceed();
          Object[] args = chain.getArgs().toArray();
          args[1] = owner.haptics.wrap(api, args[1]);
          owner.status = args[1] == chain.getArg(1) ? "stock" : "bound";
          return chain.proceed(args);
        });
  }

  void apply(Class<?> factory, Object[] trackArgs) {
    Object source = trackArgs[12];
    if (source == null || source == adapter) return;
    // Keep the factory stable across recompositions and delegate to the original exactly once.
    if (source != original) {
      status = "stock";
      if (!factory.isInterface() || !factory.isInstance(source)) return;
      try {
        adapter = Proxy.newProxyInstance(factory.getClassLoader(), new Class<?>[]{factory},
            (proxy, method, args) -> switch (method.getName()) {
              case "equals" -> proxy == args[0];
              case "hashCode" -> System.identityHashCode(proxy);
              case "toString" -> "QS brightness haptics";
              default -> {
                if (!method.getName().equals("create") || args == null || args.length != 5)
                  yield Reflect.invoke(method, source, args);
                BrightnessHaptics previous = creating.get();
                creating.set(this);
                try { yield Reflect.invoke(method, source, args); }
                finally {
                  if (previous == null) creating.remove();
                  else creating.set(previous);
                }
              }
            });
        original = source;
      } catch (RuntimeException | LinkageError unsupported) {
        return;
      }
    }
    trackArgs[12] = adapter;
    trackArgs[16] = (Integer) trackArgs[16] & ~0x380; // Recheck only the factory in Compose's second mask.
  }
}
