package dev.oos.nativepanels;

import android.app.Application;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;

/** Enable the installed Glanceable Hub. SystemUI retains gesture arbitration, device
 * policy, suppression reasons, authentication, widget hosting and configuration. */
final class LockscreenWidgets {
  static final String BASE = "com.android.systemui.communal.";
  volatile boolean requested, ready;
  final HubWidgetSizing sizing = new HubWidgetSizing();
  private volatile int blurReturns;
  private final HubEditBlur editBlur = new HubEditBlur();
  private final HubWidgetRefresh refresh = new HubWidgetRefresh();
  volatile String picker = "idle";
  String report() {
    return sizing.report() + " blurReturns=" + blurReturns + " blurRestore=" + editBlur.last
        + " picker=" + picker + " widgetRefresh=" + refresh.last;
  }

  void install(PanelRuntime runtime, Application host) throws ReflectiveOperationException {
    if (!Protocol.TARGET.equals(host.getPackageName())) return;
    requested = SystemUiStartupSettings.read(runtime.module, host, CombinedQsSettings.LOCK_WIDGETS).enabled();
    if (!requested) return;
    Class<?> container = runtime.type("com.android.systemui.shade.GlanceableHubContainerController");
    Class<?> repo = runtime.type(BASE + "data.repository.CommunalSettingsRepositoryImpl");
    Class<?> settings = runtime.type(BASE + "domain.interactor.CommunalSettingsInteractor");
    Class<?> provider = runtime.type(BASE + "dagger.CommunalModule$Companion");
    Class<?> auto = runtime.type(BASE + "domain.interactor.CommunalAutoOpenInteractor");
    Class<?> model = runtime.type(BASE + "ui.viewmodel.CommunalViewModel");
    Object enabled = Reflect.method(runtime.type("kotlinx.coroutines.flow.StateFlowKt"),
        "MutableStateFlow", Object.class).invoke(null, Boolean.TRUE);

    // Register inert hooks first. On an incompatible ROM a partial install cannot
    // leave the setting enabled with the rest of the dependencies missing.
    replace(runtime, Reflect.method(repo, "getSettingEnabledByUser"), enabled);
    replace(runtime, Reflect.method(settings, "getSettingEnabledForCurrentUser"), enabled);
    for (Method m : new Method[] {Reflect.method(repo, "getFlagEnabled"),
        Reflect.method(repo, "getV2FlagEnabled"), Reflect.method(settings, "isCommunalFlagEnabled"),
        Reflect.method(settings, "isV2FlagEnabled"), Reflect.method(provider, "provideSwipeToHub", Resources.class)})
      replace(runtime, m, Boolean.TRUE);
    Method defaults = Reflect.optionalMethod(repo, "getHubEnabledByUserDefault");
    if (defaults != null && defaults.getReturnType() == int.class)
      replace(runtime, defaults, Integer.valueOf(1));
    else if (defaults != null && defaults.getReturnType() == boolean.class)
      replace(runtime, defaults, Boolean.TRUE);
    // These inputs can be inlined by Dagger. Change only the manual swipe flag.
    swipeInput(runtime, auto, "allowSwipeAlways", "com.android.systemui.dock.DockManager", null);
    swipeInput(runtime, model, "swipeToHub", "com.android.systemui.keyguard.ui.transitions.BlurConfig",
        BASE + "shared.log.CommunalSceneLogger");
    for (String owner : new String[]{"CommunalSceneStartable", "CommunalSuppressionStartable",
        "domain.suppression.dagger.CommunalSuppressionModule$Companion"}) {
      try {
        for (Method m : runtime.type(BASE + owner).getDeclaredMethods())
          if (m.getName().equals("start") || m.getName().equals("getSuppressionReasons")
              || m.getName().equals("provideSettingDisabledSuppressor")) runtime.module.deoptimize(m);
      } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {}
    }
    Layers layers = new Layers();
    runtime.module.installPart("hub-layers", () -> layers.install(runtime, container));
    runtime.module.installPart("hub-blur-return", () -> editBlur.install(runtime, container, layers));
    runtime.module.installPart("hub-edit-blur", () -> installEditBlur(runtime));
    runtime.module.installPart("hub-refresh", () -> refresh.install(runtime));
    runtime.module.installPart("hub-picker", () -> HubWidgetPicker.install(runtime));
    runtime.module.installPart("hub-grid", () -> sizing.install(runtime, host));
    runtime.module.installPart("hub-size-options", () -> sizing.installOptions(runtime));
    ready = true;
  }

  static boolean returningToHub(int direction, boolean editing, Object state) {
    return direction == 1 && editing && state instanceof Enum<?> mode && "SHOWING".equals(mode.name());
  }

  // When the return runs the normal lockscreen-to-Hub transition, its
  // incoming animation snapshots this value and otherwise stays unblurred even at
  // completion. Correct only that snapshot, leaving the editor state, outgoing
  // animation and SystemUI's blur support, radius and easing untouched.
  private void installEditBlur(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> owner = runtime.type("com.android.systemui.keyguard.ui.transitions.GlanceableHubBlurProvider");
    Class<?> callback = runtime.type(owner.getName() + "$$ExternalSyntheticLambda1");
    Class<?> scene = runtime.type(BASE + "domain.interactor.CommunalSceneInteractor");
    Field provider = Reflect.instanceField(callback, owner);
    Field interactor = Reflect.instanceField(callback, scene);
    Field direction = Reflect.field(callback, "$r8$classId");
    Field editing = Reflect.field(owner, "wasInEditModeAtStart");
    Method state = Reflect.method(scene, "getEditModeState");
    Method value = state.getReturnType().getMethod("getValue");
    runtime.module.hook(callback.getDeclaredMethod("invoke")).setId("native-panels:hub-blur-entry")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          Object call = chain.getThisObject();
          Object blur = provider.get(call);
          if (ready && returningToHub(direction.getInt(call), editing.getBoolean(blur),
              value.invoke(state.invoke(interactor.get(call))))) {
            editing.setBoolean(blur, false);
            blurReturns++;
          }
          return result;
        });
  }

  private void replace(PanelRuntime runtime, Method method, Object value) throws NoSuchMethodException {
    if (!(method.getReturnType() == boolean.class && value instanceof Boolean)
        && !(method.getReturnType() == int.class && value instanceof Integer)
        && !method.getReturnType().isInstance(value)) throw new NoSuchMethodException(method.toString());
    runtime.module.hook(method).setId("native-panels:hub-" + method.getName())
        .intercept(chain -> ready ? value : chain.proceed());
  }

  private void swipeInput(PanelRuntime runtime, Class<?> owner, String name, String before, String after) {
    Field flag = Reflect.optionalField(owner, name);
    if (flag == null || flag.getType() != boolean.class) return;
    for (Constructor<?> c : owner.getDeclaredConstructors()) {
      Class<?>[] types = c.getParameterTypes();
      for (int i = 1; i < types.length; ++i) {
        if (types[i] != boolean.class || !types[i - 1].getName().equals(before)) continue;
        if (after == null ? i + 1 != types.length
            : i + 1 == types.length || !types[i + 1].getName().equals(after)) continue;
        int index = i;
        runtime.module.hook(c).setId("native-panels:hub-" + name).intercept(chain -> {
          if (!ready) return chain.proceed();
          Object[] args = chain.getArgs().toArray();
          args[index] = true;
          return chain.proceed(args);
        });
        return;
      }
    }
  }

  /** OOS leaves sibling lock screen layers visible behind the Hub. Use the
   * controller's lifecycle events, never poll the window or intercept all View draws. */
  static final class Layers implements View.OnAttachStateChangeListener, DisplayManager.DisplayListener {
    private final WeakHashMap<View, Boolean> fingerprints = new WeakHashMap<>();
    private DisplayManager displays;
    private final IdentityHashMap<View, Float> hidden = new IdentityHashMap<>();
    private View host;
    Object activeController;
    Runnable onHubStateChanged;

    void install(PanelRuntime runtime, Class<?> container) throws ReflectiveOperationException {
      Field view = Reflect.field(container, "communalContainerView");
      Field showing = Reflect.field(container, "hubShowing");
      Field bouncer = Reflect.field(container, "anyBouncerShowing");
      Field dreaming = Reflect.optionalField(container, "isDreaming");
      Field shade = Reflect.field(container, "shadeShowing");
      runtime.module.hook(Reflect.method(container, "disposeView")).setId("native-panels:hub-dispose")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            restore();
            return chain.proceed();
          });
      Method update = Reflect.method(container, "access$updateTouchHandlingState", container);
      runtime.module.hook(update).setId("native-panels:hub-visibility")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            Object owner = chain.getArg(0);
            View next = (View)view.get(owner);
            if (next == null || !next.isAttachedToWindow() || !showing.getBoolean(owner)
                || bouncer.getBoolean(owner) || shade.getBoolean(owner)
                || (dreaming != null && dreaming.getBoolean(owner))) restore();
            else if (host != next) {
              restore();
              host = next;
              activeController = owner;
              host.addOnAttachStateChangeListener(this);
              visit(host.getRootView());
              displays = host.getContext().getSystemService(DisplayManager.class);
              if (displays != null) displays.registerDisplayListener(this, runtime.main);
              refreshFingerprints();
            }
            if (onHubStateChanged != null) onHubStateChanged.run();
            return result;
          });
      runtime.module.installPart("hub-fingerprint", () -> {
        Class<?> icon = runtime.type("com.oplus.systemui.biometrics.finger.udfps.OnScreenFingerprintIcon");
        for (Constructor<?> constructor : icon.getDeclaredConstructors())
          runtime.module.hook(constructor).setId("native-panels:hub-fingerprint")
              .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                trackFingerprint((View)chain.getThisObject());
                return result;
              });
      });
      runtime.module.installPart("hub-visibility-caller", () -> runtime.module.deoptimize(
          Reflect.method(runtime.type(container.getName() + "$initView$3"), "accept", Object.class)));
    }

    // OOS hosts the optical sensor glyph in a separate window. Leave authentication,
    // finger-down illumination and the icon's own visibility/alpha under system control.
    void trackFingerprint(View v) {
      if (fingerprints.put(v, true) == null) v.addOnAttachStateChangeListener(this);
      if (v.isAttachedToWindow()) updateFingerprint(v);
    }

    private void updateFingerprint(View v) {
      Display display = host == null ? null : host.getDisplay();
      if (display != null && display.getState() == Display.STATE_ON && v.getDisplay() != null
          && v.getDisplay().getDisplayId() == display.getDisplayId()) hide(v);
      else reveal(v);
    }

    private void reveal(View v) {
      Float alpha = hidden.remove(v);
      if (alpha != null && v.getTransitionAlpha() == 0f) v.setTransitionAlpha(alpha);
    }

    private void refreshFingerprints() {
      for (View v : fingerprints.keySet()) if (v.isAttachedToWindow()) updateFingerprint(v);
    }

    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayChanged(int id) { refreshFingerprints(); }
    @Override public void onDisplayRemoved(int id) { refreshFingerprints(); }

    private void visit(View v) {
      if (v == host) return;
      switch (v.getClass().getName()) {
        case "com.android.systemui.keyguard.ui.view.KeyguardRootView":
        case "com.oplus.systemui.separate.OplusPanelViewPager":
        case "com.android.keyguard.OplusLockIconView":
        case "com.oplus.systemui.keyguard.tips.view.FingerprintTipsView":
        case "com.android.systemui.biometrics.UdfpsKeyguardViewLegacy":
        case "com.android.systemui.biometrics.UdfpsKeyguardView":
          if (!ancestor(v, host)) {
            hide(v);
            return;
          }
      }
      if (v instanceof ViewGroup group)
        for (int i = 0; i < group.getChildCount(); i++) visit(group.getChildAt(i));
    }

    static boolean ancestor(View parent, View child) {
      for (ViewParent p = child.getParent(); p != null; p = p.getParent()) if (p == parent) return true;
      return false;
    }

    void hide(View v) {
      hidden.putIfAbsent(v, v.getTransitionAlpha());
      v.setTransitionAlpha(0f);
    }

    void restore() {
      if (host != null) host.removeOnAttachStateChangeListener(this);
      host = null;
      activeController = null;
      if (displays != null) displays.unregisterDisplayListener(this);
      displays = null;
      hidden.forEach((v, alpha) -> { if (v.getTransitionAlpha() == 0f) v.setTransitionAlpha(alpha); });
      hidden.clear();
    }

    @Override public void onViewAttachedToWindow(View v) {
      if (v != host) updateFingerprint(v);
    }
    @Override public void onViewDetachedFromWindow(View v) {
      if (v == host) restore();
      else reveal(v);
    }
  }
}
