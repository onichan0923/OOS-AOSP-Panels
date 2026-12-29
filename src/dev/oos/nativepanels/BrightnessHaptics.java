package dev.oos.nativepanels;

import android.content.Context;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Scope the player substitution to the QS slider factory without changing its config. */
final class BrightnessHaptics {
  private static final ThreadLocal<BrightnessHaptics> creating = new ThreadLocal<>();
  private final QsHaptics haptics;
  private Object original, adapter;
  private Object model, player;
  private CouiSlider coui;
  private boolean unavailable;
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
          args[1] = owner.bindPlayer(api, args[1]);
          return chain.proceed(args);
        });

    try { installCoui(runtime, api); }
    catch (ReflectiveOperationException | LinkageError unsupported) {
      // Older builds can still use the step and edge effects through the wrapped player.
    }
  }

  private static void installCoui(PanelRuntime runtime, QsHaptics.Api api) throws ReflectiveOperationException {
    // Observe this slider's user input before the AOSP tracker applies its time,
    // distance and 5% bookend thresholds. Always let the view model update its state.
    Class<?> vm = runtime.type("com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel");
    Class<?> token = api.minimum().getDeclaringClass();
    SliderApi slider = new SliderApi(api, vm.getDeclaredMethod("normalize", float.class),
        token.getField("DRAG_INDICATOR_CONTINUOUS").get(null),
        token.getField("DRAG_THRESHOLD_INDICATOR_LIMIT").get(null),
        runtime.type("com.coui.appcompat.seekbar.feedback.VibrationFeedbackHandler"),
        runtime.type("com.coui.appcompat.vibrateutil.VibrateUtils"));
    try {
      runtime.module.deoptimize(runtime.type("com.android.systemui.brightness.ui.compose.BrightnessSliderKt$$ExternalSyntheticLambda13")
          .getDeclaredMethod("invoke", Object.class));
    } catch (ReflectiveOperationException | RuntimeException ignored) {}
    runtime.module.hook(vm.getDeclaredMethod("onValueChange", float.class))
        .setId("native-panels:brightness-coui")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          ShadeDecor decor = runtime.combinedQs.layout.hapticOwner();
          if (decor != null && decor.brightnessHaptics.model == chain.getThisObject())
            decor.brightnessHaptics.onInput(slider, decor.frame, (Float)chain.getArg(0));
          return chain.proceed();
        });
  }

  Object bindPlayer(QsHaptics.Api api, Object source) {
    Object wrapped = haptics.wrap(api, source);
    player = wrapped == source ? null : source;
    status = player == null ? "stock" : "bound";
    return wrapped;
  }

  record SliderApi(QsHaptics.Api api, Method normalize, Object step, Object edge, Class<?> handler, Class<?> utils) {}

  void onInput(SliderApi slider, View view, float value) {
    if (player == null || unavailable || !haptics.useOplus()) {
      stop();
      haptics.sliderHandled(false);
      if (player != null && !unavailable) status = "bound";
      return;
    }
    try {
      float fraction = (Float)slider.normalize.invoke(model, value);
      Object event = fraction <= 0f || fraction >= 1f ? slider.edge : slider.step;
      if (!Float.isFinite(fraction) || !slider.api.allows(player, event)) {
        stop();
        haptics.sliderHandled(false);
        status = "bound";
        return;
      }
      if (coui == null) coui = new CouiSlider(view, slider.handler, slider.utils);
      coui.progress(fraction);
      haptics.sliderHandled(true);
      status = "COUI";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      release();
      unavailable = true;
      status = "fallback";
    }
  }

  void stop() {
    if (coui != null) coui.stop();
  }

  void release() {
    haptics.sliderHandled(false);
    if (coui == null) return;
    coui.release();
    coui = null;
  }

  /** SystemUI's horizontal COUISeekBar handler owns the motor, strength curve and end stops. */
  private static final class CouiSlider {
    private static final int MAX = 65535;
    private final Context context;
    private final Object handler;
    private final Method register, dragging, feedback, clear, release;
    private boolean active;

    CouiSlider(View view, Class<?> type, Class<?> utils) throws ReflectiveOperationException {
      context = view.getContext();
      register = utils.getMethod("registerHapticObserver", Context.class);
      dragging = type.getMethod("setDragging", boolean.class);
      feedback = type.getMethod("performFeedback", int.class);
      clear = type.getMethod("clearPendingTasks");
      release = type.getMethod("release");
      handler = type.getConstructor(Context.class).newInstance(context);
      type.getMethod("setView", View.class).invoke(handler, view);
      type.getField("mMin").setInt(handler, 0);
      type.getField("mMax").setInt(handler, MAX);
    }

    void progress(float fraction) throws ReflectiveOperationException {
      if (!active) {
        // A stock slider may have unregistered COUI's shared observer on detach.
        register.invoke(null, context);
        dragging.invoke(handler, true);
        active = true;
      }
      feedback.invoke(handler, Math.round(fraction * MAX));
    }

    void stop() {
      if (!active) return;
      active = false;
      try {
        dragging.invoke(handler, false);
        clear.invoke(handler);
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    void release() {
      stop();
      try { release.invoke(handler); }
      catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }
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
                try {
                  release();
                  model = player = null;
                  model = Reflect.invoke(method, source, args);
                  yield model;
                } finally {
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
