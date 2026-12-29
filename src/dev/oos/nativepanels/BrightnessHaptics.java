package dev.oos.nativepanels;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Tune the QS track at ViewModel creation. SystemUI still tracks and plays every tick. */
final class BrightnessHaptics {
  private Object original, adapter;
  private volatile String status = "waiting";

  String status() { return status; }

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
                if (method.getName().equals("create") && args != null && args.length == 5 && args[3] != null)
                  args[3] = tune(args[3]);
                yield Reflect.invoke(method, source, args);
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

  // Kotlin SliderHapticFeedbackConfig.copy parameter order on OOS 17.
  private static final String[] PARAMETERS = {
      "VelocityInterpolatorFactor", "ProgressInterpolatorFactor", "ProgressBasedDragMinScale",
      "ProgressBasedDragMaxScale", "AdditionalVelocityMaxBump", "DeltaMillisForDragInterval",
      "DeltaProgressForDragThreshold", "NumberOfLowTicks", "MaxVelocityToScale", "VelocityAxis",
      "UpperBookendScale", "LowerBookendScale", "Exponent", "SliderStepSize", "Filter"
  };
  private static final int DRAG_MIN = 2, DRAG_MAX = 3, EDGE_MAX = 10, EDGE_MIN = 11, STEP = 13;

  private Object tune(Object config) {
    status = "stock";
    try {
      Class<?> type = config.getClass();
      Class<?>[] types = new Class<?>[PARAMETERS.length];
      Object[] values = new Object[PARAMETERS.length];
      for (int i = 0; i < PARAMETERS.length; i++) {
        Method getter = type.getMethod("get" + PARAMETERS[i]);
        types[i] = getter.getReturnType();
        values[i] = getter.invoke(config);
      }
      // Only replace the stock continuous profile. Leave stepped and vendor-tuned profiles alone.
      if ((float) values[STEP] != 0f || (float) values[DRAG_MIN] != 0f || (float) values[DRAG_MAX] != .20f
          || (float) values[EDGE_MAX] != 1f || (float) values[EDGE_MIN] != .05f) return config;
      values[DRAG_MIN] = .10f;
      values[DRAG_MAX] = .36f;
      // Both ends interpolate from this slow-impact scale to the original full-speed maximum.
      values[EDGE_MIN] = .40f;
      Object tuned = type.getMethod("copy", types).invoke(config, values);
      if (!type.isInstance(tuned)) return config;
      status = "tuned";
      return tuned;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      return config;
    }
  }
}
