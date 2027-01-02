package dev.oos.nativepanels;

import android.app.Activity;
import android.os.SystemClock;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** The editor can lock directly from GONE to GLANCEABLE_HUB. That transition
 * doesn't run GlanceableHubBlurProvider, even though the Hub is already visible. */
final class HubEditBlur {
  volatile String last = "unavailable";
  private boolean returning;
  private long expires;
  private boolean scheduled;

  void install(PanelRuntime runtime, Class<?> container, LockscreenWidgets.Layers layers)
      throws ReflectiveOperationException {
    Class<?> editorType = runtime.type(LockscreenWidgets.BASE + "widgets.EditWidgetsActivity");
    Method destroy = editorType.getDeclaredMethod("onDestroy");
    Method lock = Reflect.optionalMethod(editorType, "access$lockNow", editorType);
    if (lock == null) lock = Reflect.method(editorType, "lockNow");
    Field editorModel = Reflect.field(editorType, "communalViewModel");
    Method getScene = Reflect.method(editorModel.getType(), "getCommunalSceneInteractor");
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
    // FromGoneTransitionInteractor samples isIdleOnCommunalNotEditMode on
    // relock. onDestroy clears SHOWING too late for that decision on OPlus.
    // The editor has already saved and waited for the Hub to be idle here.
    // Leave the actual lock call, editModeOpen and authentication untouched.
    // The synthetic lock accessor can be inlined into the completion coroutine.
    try {
      Class<?> done = runtime.type(editorType.getName() + "$onEditDone$1");
      runtime.module.deoptimize(Reflect.method(done, "invokeSuspend", Object.class));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    runtime.module.hook(lock).setId("native-panels:hub-editor-relock")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object editor = chain.getThisObject() == null ? chain.getArg(0) : chain.getThisObject();
          returning = target.endEdit(getScene.invoke(editorModel.get(editor)));
          last = returning ? "relocking" : "not-idle";
          return chain.proceed();
        });
    runtime.module.hook(destroy).setId("native-panels:hub-editor-finished")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Activity editor = (Activity)chain.getThisObject();
          Object result = chain.proceed();
          if (returning && editor.isFinishing() && !editor.isChangingConfigurations()) {
            // Bound the one-shot listener to the current return. The controller
            // notifies us when GONE -> GLANCEABLE_HUB finishes, even after teardown.
            expires = SystemClock.uptimeMillis() + 3000;
            checkReturn(runtime, layers, target);
          }
          returning = false;
          return result;
        });
    layers.onHubStateChanged = () -> checkReturn(runtime, layers, target);
    last = "waiting";
  }

  private void checkReturn(PanelRuntime runtime, LockscreenWidgets.Layers layers, Target target) {
    if (scheduled || expires == 0) return;
    scheduled = true;
    runtime.main.post(() -> {
      scheduled = false;
      if (SystemClock.uptimeMillis() > expires) {
        expires = 0;
        return;
      }
      try {
        last = target.restore(layers.activeController);
      } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
        last = failure.getClass().getSimpleName();
      }
      if (!"transition".equals(last) && !"hidden".equals(last)) expires = 0;
    });
  }

  static final class Target {
    private final Field scene, interactor, model, keyguard;
    private final Method idle, editState, setEditState, blurring, radius, value, emit, transition;
    private final Object returns, subscriptions;

    Target(Class<?> container, Class<?> shared, Object returns) throws ReflectiveOperationException {
      scene = Reflect.field(container, "communalSceneInteractor");
      interactor = Reflect.field(container, "communalInteractor");
      model = Reflect.field(container, "communalViewModel");
      keyguard = Reflect.field(container, "keyguardTransitionInteractor");
      transition = Reflect.method(keyguard.getType(), "getTransitionState");
      setEditState = Reflect.uniqueMethod(scene.getType(), method ->
          method.getName().equals("setEditModeState") && method.getParameterCount() == 1
              && !method.getParameterTypes()[0].isPrimitive());
      idle = Reflect.method(scene.getType(), "isIdleOnCommunal");
      editState = Reflect.method(scene.getType(), "getEditModeState");
      blurring = Reflect.method(interactor.getType(), "isCommunalBlurring");
      radius = Reflect.method(model.getType(), "getBlurRadiusPx");
      value = idle.getReturnType().getMethod("getValue");
      this.returns = returns;
      subscriptions = shared.getMethod("getSubscriptionCount").invoke(returns);
      emit = shared.getMethod("tryEmit", Object.class);
    }

    boolean endEdit(Object current) throws ReflectiveOperationException {
      Object state = value.invoke(editState.invoke(current));
      if (!(state instanceof Enum<?> mode) || !"SHOWING".equals(mode.name())
          || !Boolean.TRUE.equals(value.invoke(idle.invoke(current)))) return false;
      setEditState.invoke(current, (Object)null);
      return true;
    }

    String restore(Object controller) throws ReflectiveOperationException {
      if (controller == null) return "hidden";
      Object current = scene.get(controller);
      if (value.invoke(editState.invoke(current)) != null) return "editing";
      if (!Boolean.TRUE.equals(value.invoke(idle.invoke(current)))) return "away";
      Object step = value.invoke(transition.invoke(keyguard.get(controller)));
      Enum<?> phase = (Enum<?>)Reflect.method(step.getClass(), "getTransitionState").invoke(step);
      Enum<?> to = (Enum<?>)Reflect.method(step.getClass(), "getTo").invoke(step);
      if (!"FINISHED".equals(phase.name()) || "GONE".equals(to.name())) return "transition";
      if (!"GLANCEABLE_HUB".equals(to.name())) return "skip-" + to.name();
      if (!Boolean.TRUE.equals(value.invoke(blurring.invoke(interactor.get(controller))))) return "disabled";
      if (((Number)value.invoke(subscriptions)).intValue() <= 0) return "inactive";
      float px = ((Number)radius.invoke(model.get(controller))).floatValue();
      if (!Float.isFinite(px) || px <= 0) return "no-radius";
      return Boolean.TRUE.equals(emit.invoke(returns, px)) ? "sent" : "busy";
    }
  }
}
