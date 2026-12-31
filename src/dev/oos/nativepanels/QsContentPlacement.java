package dev.oos.nativepanels;

import android.graphics.Rect;
import android.view.View;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Method;

/** Observe the shared QS Content box, including calls made from Compose layout and layer updates. */
final class QsContentPlacement {
  enum State {
    UNKNOWN, UNPLACED, TRANSPARENT, PLACED;

    boolean missing() { return this == UNPLACED || this == TRANSPARENT; }
  }

  private Object revision;
  private Method read, write;
  private int changes;

  void install(PanelRuntime runtime, Class<?> fragment, Class<?> model) throws ReflectiveOperationException {
    Method gate = model.getDeclaredMethod("isQsVisibleAndAnyShadeExpanded");
    if (gate.getReturnType() != boolean.class) return;
    read = runtime.type("androidx.compose.runtime.State").getMethod("getValue");
    write = runtime.type("androidx.compose.runtime.MutableState").getMethod("setValue", Object.class);
    revision = runtime.type("androidx.compose.runtime.SnapshotStateKt")
        .getMethod("mutableStateOf$default", Object.class).invoke(null, 0);
    runtime.module.hook(gate).setId("native-panels:qs-content-placement")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          if (c.getThisObject() == runtime.combinedQs.layout.selectedModel()) observe();
          return c.proceed();
        });
    deoptimizeCaller(runtime, fragment, 4);
  }

  // These are known ART callers on 17.0.2, not prerequisites for the hooks.
  static void deoptimizeCaller(PanelRuntime runtime, Class<?> fragment, int number) {
    try {
      runtime.module.deoptimize(runtime.type(fragment.getName() + "$$ExternalSyntheticLambda" + number)
          .getDeclaredMethod("invoke", Object.class));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // The active layer is identified from its live capture when recovery is needed.
    }
  }

  // Invalidate placement without toggling any visibility flag. The unlocked
  // graphicsLayer observes only the native view model.
  void observe() {
    if (revision != null) try { read.invoke(revision); }
    catch (ReflectiveOperationException | RuntimeException ignored) {}
  }

  boolean refresh() {
    if (revision == null) return false;
    try {
      write.invoke(revision, ++changes);
      return true;
    } catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
  }

  // The embedded header is an AndroidView sibling of SceneTransitionLayout.
  // Both share the outer placement gate and alpha layer. An attached holder
  // alone doesn't imply that Compose placed it. Never retain a layout node.
  static State inspect(View header) {
    if (header == null || !header.isAttachedToWindow() || header.getParent() == null) return State.UNKNOWN;
    try {
      return inspectHolder(header.getParent());
    } catch (Throwable unsupported) { return State.UNKNOWN; }
  }

  static State inspectHolder(Object holder) throws Throwable {
    Object node = Reflect.call(holder, "getLayoutNode");
    Object pass = Reflect.call(node, "getMeasurePassDelegate$ui");
    if (Boolean.FALSE.equals(Reflect.get(pass, "isPlaced"))) return State.UNPLACED;
    Object coordinator = Reflect.call(node, "getOuterCoordinator$ui");
    return Boolean.TRUE.equals(Reflect.call(coordinator, "isTransparent")) ? State.TRANSPARENT : State.PLACED;
  }

  // Redrawing an OwnedLayer does not recompute lastLayerAlpha. Follow the
  // same chain as NodeCoordinator.isTransparent(), and let Compose re-read
  // the fragment's own graphicsLayer block and register its snapshot reads.
  // Never write alpha or revive a layer belonging to another screen.
  static String refreshAlpha(Object holder, Object fragment) throws Throwable {
    Object node = Reflect.call(holder, "getLayoutNode");
    Object coordinator = Reflect.call(node, "getOuterCoordinator$ui");
    Object target = null;
    for (int depth = 0; coordinator != null && depth < 64; depth++) {
      Object block = Reflect.call(coordinator, "getLayerBlock");
      if (ownsLayer(block, fragment) && Boolean.TRUE.equals(Reflect.call(coordinator, "isValidOwnerScope"))) {
        if (target != null) return "no-match";
        target = coordinator;
      }
      coordinator = Reflect.call(coordinator, "getWrappedBy$ui");
    }
    if (target == null || coordinator != null) return "no-match";
    if (!((float)Reflect.get(target, "lastLayerAlpha") <= 0f)) return "other-layer";
    Reflect.invoke(Reflect.method(target.getClass(), "updateLayerParameters", boolean.class), target, true);
    return "reapplied/" + Reflect.get(target, "lastLayerAlpha");
  }

  private static boolean ownsLayer(Object block, Object fragment) throws IllegalAccessException {
    if (block == null || fragment == null) return false;
    Class<?> type = block.getClass();
    String prefix = fragment.getClass().getName() + "$$ExternalSyntheticLambda";
    if (!type.getName().startsWith(prefix)) return false;
    var capture = Reflect.singleCapture(type, fragment.getClass());
    return capture != null && capture.get(block) == fragment;
  }

  static String geometry(View frame, View header) {
    Rect area = new Rect();
    boolean visible = header != null && header.getGlobalVisibleRect(area);
    String bounds = visible ? area.toShortString() : "none";
    if (!(frame.getParent() instanceof View host)) return " headerRect=" + bounds;
    return " headerRect=" + bounds + " hostAlpha=" + host.getAlpha() + "/" + host.getTransitionAlpha()
        + " hostY=" + host.getTranslationY();
  }
}
