package dev.oos.nativepanels;

import android.app.Activity;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** The editor can lock directly from GONE to GLANCEABLE_HUB. That transition
 * doesn't run GlanceableHubBlurProvider, even though the Hub is already visible. */
final class HubEditBlur {
  volatile String last = "unavailable";

  void install(PanelRuntime runtime, Class<?> container, LockscreenWidgets.Layers layers)
      throws ReflectiveOperationException {
    Method destroy = runtime.type(LockscreenWidgets.BASE + "widgets.EditWidgetsActivity")
        .getDeclaredMethod("onDestroy");
    Method radiusFlow = Reflect.method(runtime.type(
        "com.android.systemui.keyguard.ui.viewmodel.LockscreenToGlanceableHubTransitionViewModel"),
        "getWindowBlurRadius");
    Class<?> overflow = runtime.type("kotlinx.coroutines.channels.BufferOverflow");
    Class<?> shared = runtime.type("kotlinx.coroutines.flow.MutableSharedFlow");
    Method merge = Reflect.method(runtime.type("kotlinx.coroutines.flow.FlowKt"), "merge", Iterable.class);
    // No replay. An editor return must never carry over to the next lock/unlock.
    Object returns = Reflect.method(runtime.type("kotlinx.coroutines.flow.SharedFlowKt"),
        "MutableSharedFlow", int.class, int.class, overflow)
        .invoke(null, 0, 1, Reflect.field(overflow, "SUSPEND").get(null));
    Target target = new Target(container, shared, returns);

    // WindowRootViewModel combines Hub, shade and bouncer radii and applies
    // the device's blur support checks downstream of this flow.
    runtime.module.hook(radiusFlow).setId("native-panels:hub-blur-flow")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object normal = chain.proceed();
          Object combined = merge.invoke(null, List.of(normal, returns));
          last = "bound";
          return combined;
        });
    runtime.module.hook(destroy).setId("native-panels:hub-editor-finished")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Activity editor = (Activity)chain.getThisObject();
          Object result = chain.proceed();
          if (editor.isFinishing() && !editor.isChangingConfigurations()) {
            // Let SystemUI clear edit mode. Recheck the live controller after
            // the main queue turn, without retaining the editor or its views.
            runtime.main.post(() -> {
              try {
                last = target.restore(layers.activeController);
              } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                last = failure.getClass().getSimpleName();
              }
            });
          }
          return result;
        });
    last = "waiting";
  }

  static final class Target {
    private final Field scene, interactor, model;
    private final Method idle, editState, blurring, radius, value, emit;
    private final Object returns, subscriptions;

    Target(Class<?> container, Class<?> shared, Object returns) throws ReflectiveOperationException {
      scene = Reflect.field(container, "communalSceneInteractor");
      interactor = Reflect.field(container, "communalInteractor");
      model = Reflect.field(container, "communalViewModel");
      idle = Reflect.method(scene.getType(), "isIdleOnCommunal");
      editState = Reflect.method(scene.getType(), "getEditModeState");
      blurring = Reflect.method(interactor.getType(), "isCommunalBlurring");
      radius = Reflect.method(model.getType(), "getBlurRadiusPx");
      value = idle.getReturnType().getMethod("getValue");
      this.returns = returns;
      subscriptions = shared.getMethod("getSubscriptionCount").invoke(returns);
      emit = shared.getMethod("tryEmit", Object.class);
    }

    String restore(Object controller) throws ReflectiveOperationException {
      if (controller == null) return "hidden";
      Object current = scene.get(controller);
      if (value.invoke(editState.invoke(current)) != null) return "editing";
      if (!Boolean.TRUE.equals(value.invoke(idle.invoke(current)))) return "away";
      if (!Boolean.TRUE.equals(value.invoke(blurring.invoke(interactor.get(controller))))) return "disabled";
      if (((Number)value.invoke(subscriptions)).intValue() <= 0) return "inactive";
      float px = ((Number)radius.invoke(model.get(controller))).floatValue();
      if (!Float.isFinite(px) || px <= 0) return "no-radius";
      return Boolean.TRUE.equals(emit.invoke(returns, px)) ? "sent" : "busy";
    }
  }
}
