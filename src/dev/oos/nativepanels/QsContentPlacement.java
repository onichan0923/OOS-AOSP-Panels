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
    Class<?> placement = runtime.type(fragment.getName() + "$$ExternalSyntheticLambda4");
    Method invoke = placement.getDeclaredMethod("invoke", Object.class);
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
    runtime.module.deoptimize(invoke);
  }

  // The native placement and graphicsLayer blocks read different snapshot
  // state. Invalidate both observations without toggling any visibility flag.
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
    String callback = fragment.getClass().getName() + "$$ExternalSyntheticLambda5";
    for (int depth = 0; coordinator != null && depth < 64; depth++) {
      Object block = Reflect.call(coordinator, "getLayerBlock");
      if (block != null && block.getClass().getName().equals(callback)
          && Reflect.get(block, "f$0") == fragment
          && Boolean.TRUE.equals(Reflect.call(coordinator, "isValidOwnerScope"))) {
        if (!((float)Reflect.get(coordinator, "lastLayerAlpha") <= 0f)) return "other-layer";
        Reflect.invoke(Reflect.method(coordinator.getClass(), "updateLayerParameters", boolean.class),
            coordinator, true);
        return "reapplied/" + Reflect.get(coordinator, "lastLayerAlpha");
      }
      coordinator = Reflect.call(coordinator, "getWrappedBy$ui");
    }
    return "no-match";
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
