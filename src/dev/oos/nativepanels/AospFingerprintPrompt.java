package dev.oos.nativepanels;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.RelativeLayout;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * OOS disables AOSP's alternate bouncer and puts its fingerprint prompt inside
 * the OEM input controller. Keep that controller for a pending lockscreen action.
 * Only SystemUI decides whether to show the prompt and how to authenticate.
 */
final class AospFingerprintPrompt {
  private static final String OEM = "com.oplus.keyguard.security.view.";
  private static final String BINDER = "com.android.systemui.bouncer.ui.binder.KeyguardBouncerViewBinder$";
  private final AospCredentialBouncer owner;
  private final WeakHashMap<Object, WeakReference<Request>> requests = new WeakHashMap<>();
  private Method reinflate, supported, allowed;
  private Object fingerprint, fingerSwitch;
  private boolean installed, gestures;
  private int prompts, switches;
  private String last = "idle";
  private String appearance = "idle";

  AospFingerprintPrompt(AospCredentialBouncer owner) { this.owner = owner; }

  String report() {
    return " fpPrompt=" + installed + "/" + prompts + "/" + switches + "/" + last + " fpView=" + appearance;
  }

  void install(PanelRuntime runtime, Class<?> inflated) {
    try {
      Class<?> host = runtime.type("com.android.keyguard.KeyguardSecurityContainerController");
      Class<?> input = runtime.type(OEM + "OplusKeyguardInputViewController");
      Class<?> monitor = runtime.type("com.android.keyguard.KeyguardUpdateMonitor");
      Class<?> source = runtime.type("android.hardware.biometrics.BiometricSourceType");
      fingerprint = source.getField("FINGERPRINT").get(null);
      fingerSwitch = runtime.type("com.oplus.systemui.biometrics.finger.FingerSwitchHelper")
          .getField("Companion").get(null);
      allowed = monitor.getDeclaredMethod("isUnlockingWithBiometricAllowed", source);
      supported = runtime.type("com.oplusos.systemui.common.feature.KeyguardFeatureOption")
          .getDeclaredMethod("isSupportUdfps");
      reinflate = host.getDeclaredMethod("reinflateViewFlipper", inflated);
      Method fling = input.getDeclaredMethod("onFling", float.class, float.class);
      Method tap = input.getDeclaredMethod("onClickEvent", MotionEvent.class);
      if (reinflate.getReturnType() != void.class || tap.getReturnType() != void.class
          || fling.getReturnType() != void.class || allowed.getReturnType() != boolean.class
          || supported.getReturnType() != boolean.class) return;

      Class<?> ext = runtime.type(OEM + "OplusKeyguardSecurityContainerControllerExImpl");
      Method annotate = ext.getDeclaredMethod("setHasDismissAction", boolean.class,
          runtime.type("com.android.keyguard.KeyguardInputViewController"));
      if (annotate.getReturnType() != void.class) return;
      // afterKeyguardGone actions stay on the manager. Expose only their
      // presence to OOS's presentation code, never move or invoke the action.
      runtime.module.hook(annotate).setId("native-panels:credential-deferred-prompt")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (Boolean.FALSE.equals(chain.getArg(0)) && deferred(chain.getArg(1)))
              return chain.proceedWith(chain.getThisObject(), new Object[]{true, chain.getArg(1)});
            return chain.proceed();
          });
      runtime.module.hook(reinflate).setId("native-panels:credential-prompt")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object container = chain.getThisObject(), callback = chain.getArg(0);
            Object show = callback != null && callback.getClass().getName().startsWith(BINDER)
                ? callback : null;
            boolean replacingPrompt = !requests.isEmpty();
            begin(container, show, runtime);
            Object result = chain.proceed();
            if (replacingPrompt) releaseDetachedInput(container);
            return result;
          });
      installed = true;

      runtime.module.hook(fling).setId("native-panels:credential-prompt-swipe")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object controller = chain.getThisObject();
            Request current = biometric(controller);
            Object result = chain.proceed();
            // Let the ROM reject gestures during lockout, secure lock or cancellation.
            if (current != null) current.queue(controller, false);
            return result;
          });
      runtime.module.hook(tap).setId("native-panels:credential-prompt-tap")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object controller = chain.getThisObject();
            Request current = biometric(controller);
            // This is the ROM's background-tap callback, not the sensor touch stream.
            if (current != null && current.queue(controller, true)) return null;
            return chain.proceed();
          });
      runtime.module.deoptimize(ext.getDeclaredMethod("access$onClickEvent", ext, MotionEvent.class));
      runtime.module.deoptimize(ext.getDeclaredMethod("access$onFling", ext, float.class, float.class));
      gestures = true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      last = installed ? "system-gestures" : "unsupported";
    }
  }

  // OOS only replaces its gesture target on a touch inside another OEM page.
  // After switching to AOSP it would otherwise send taps to the removed prompt.
  static void releaseDetachedInput(Object container) {
    try {
      Object ext = Reflect.get(container, "mExt");
      Object input = Reflect.get(ext, "controller");
      if (input != null
          && Reflect.get(input, "mKeyguardSecurityCallback") == Reflect.get(container, "mKeyguardSecurityCallback")
          && AospCredentialBouncer.modeIndex(Reflect.get(input, "mSecurityMode")) >= 0
          && Reflect.get(input, "mView") instanceof View page && page.getParent() == null
          && !page.isAttachedToWindow()) Reflect.field(ext.getClass(), "controller").set(ext, null);
    } catch (Exception | LinkageError unavailable) { /* No cached OOS gesture target. */ }
  }

  private static Object managerFor(PanelRuntime runtime, Object host) {
    if (runtime == null || runtime.graph == null) return null;
    try {
      Object manager = runtime.provider("statusBarKeyguardViewManagerProvider");
      Object delegate = Reflect.call(Reflect.get(manager, "mPrimaryBouncerView"), "getDelegate");
      return Reflect.get(delegate, "$securityContainerController") == host ? manager : null;
    } catch (Throwable unavailable) { return null; }
  }

  private void begin(Object host, Object show, PanelRuntime runtime) {
    try {
      Object manager = Boolean.TRUE.equals(owner.choice()) && Reflect.get(host, "mDismissAction") == null
          ? managerFor(runtime, host) : null;
      prepare(host, show, manager);
    } catch (Exception | LinkageError unavailable) { last = "unsupported"; }
  }

  void prepare(Object host, Object show, Object manager) {
    try {
      Object key = Reflect.get(host, "mKeyguardSecurityCallback");
      Request previous = request(key);
      Object action = pending(host, manager);
      boolean same = previous != null && previous.host == host && previous.sameAction(action)
          && previous.user == selectedUser(host);
      if (same && previous.credentials) return;
      if (previous != null) {
        if (same && show == null) show = previous.show;
        previous.close();
      }
      if (action == null || !Boolean.TRUE.equals(owner.choice())) return;
      View root = (View) Reflect.get(host, "mView");
      Object monitor = Reflect.get(host, "mUpdateMonitor");
      int user = selectedUser(host);
      if (!eligible(monitor, root.getContext(), user)) { last = "credentials"; return; }
      Request current = new Request(host, key, action, manager, user, show, root);
      root.addOnAttachStateChangeListener(current);
      requests.put(key, new WeakReference<>(current));
    } catch (Exception | LinkageError unavailable) { last = "unsupported"; }
  }

  private static int selectedUser(Object host) throws Exception {
    Object users = Reflect.get(host, "mSelectedUserInteractor");
    return (Integer) Reflect.method(users.getClass(), "getSelectedUserId").invoke(users);
  }

  private static Object pending(Object host, Object manager) throws Exception {
    Object direct = Reflect.get(host, "mDismissAction");
    if (manager == null) return direct;
    return direct == null ? Reflect.get(manager, "mAfterKeyguardGoneAction") : null;
  }

  private boolean eligible(Object monitor, Context context, int user) throws Exception {
    if (!Boolean.TRUE.equals(supported.invoke(null))
        || !flag(monitor, "useOplusBiometricUnlock")
        || flag(monitor, "getIsSecureLockDeviceEnabled") || flag(monitor, "isFingerprintLockedOut")
        || !Boolean.TRUE.equals(allowed.invoke(monitor, fingerprint))) return false;
    Object ext = Reflect.get(monitor, "mOplusKeyguardUpdateMonitor");
    Object settings = Reflect.method(fingerSwitch.getClass(), "getInstance", Context.class)
        .invoke(fingerSwitch, context);
    if (!flag(settings, "isFingerprintUnlockEnable")) return false;
    return Boolean.TRUE.equals(Reflect.method(ext.getClass(), "isFingerprintUnlockPossible", int.class)
        .invoke(ext, user));
  }

  private static boolean flag(Object obj, String method) throws Exception {
    return Boolean.TRUE.equals(Reflect.method(obj.getClass(), method).invoke(obj));
  }

  boolean deferred(Object input) {
    if (requests.isEmpty() || !Boolean.TRUE.equals(owner.choice())) return false;
    try {
      Request current = request(Reflect.get(input, "mKeyguardSecurityCallback"));
      return current != null && current.manager != null && current.matches(input);
    } catch (Exception | LinkageError unavailable) { return false; }
  }

  private Request request(Object key) {
    WeakReference<Request> ref = requests.get(key);
    return ref != null ? ref.get() : null;
  }

  boolean useSystemPage(Object key, Object mode) {
    Request current = request(key);
    if (current == null || current.credentials || !Boolean.TRUE.equals(owner.choice())
        || AospCredentialBouncer.modeIndex(mode) < 0) return false;
    // Keep the same inflater for every lookup, including fixed PINs, while
    // the asynchronous view and its controller are being constructed.
    if (current.mode == null) {
      try {
        if (!current.pendingFor(mode)) return false;
      } catch (Exception | LinkageError unavailable) { return false; }
      current.mode = mode;
      prompts++;
      last = "system";
    }
    return current.mode == mode;
  }

  boolean ownsPage(Object key, Object mode) {
    Request current = request(key);
    return current != null && !current.credentials && mode != null && current.mode == mode
        && Boolean.TRUE.equals(owner.choice());
  }

  void attach(Object key, Object input, RelativeLayout page, Context context, AospBouncerSurface surface) {
    Request current = request(key);
    try {
      if (current == null || !current.matches(input) || Reflect.get(input, "mView") != page) return;
      // Do not initialize OOS's lazy switcher while its input controller is
      // still being constructed. Read the state after SystemUI attaches it.
      Method switcher = Reflect.method(input.getClass(), "getSwitcher");
      Method biometric = Reflect.method(switcher.getReturnType(), "isStateBiometric");
      AospBouncerSurface.Binding background = surface.binding(page, context);
      if (background == null) return;
      AospFingerprintView view = new AospFingerprintView(page, background, () -> {
        if (request(key) != current || !Boolean.TRUE.equals(owner.choice())) return false;
        if (current.queued || current.credentials) return true;
        try { return Boolean.TRUE.equals(biometric.invoke(switcher.invoke(input))); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
      });
      current.appearance = new WeakReference<>(view);
      appearance = view.attach(context, gestures && current.show != null);
    } catch (Exception | LinkageError unavailable) { appearance = "system"; }
  }

  Request biometric(Object input) {
    if (requests.isEmpty() || !Boolean.TRUE.equals(owner.choice())) return null;
    try {
      Request current = request(Reflect.get(input, "mKeyguardSecurityCallback"));
      return current != null && current.active(input) && state(input, true) ? current : null;
    } catch (Exception | LinkageError unavailable) { return null; }
  }

  private static boolean state(Object input, boolean biometric) throws Exception {
    Object switcher = Reflect.method(input.getClass(), "getSwitcher").invoke(input);
    return switcher != null && flag(switcher, biometric ? "isStateBiometric" : "isStateNormal");
  }

  final class Request implements View.OnAttachStateChangeListener {
    final Object host, key, show, manager;
    final int user;
    final WeakReference<Object> action;
    final View root;
    Object mode;
    WeakReference<AospFingerprintView> appearance;
    boolean credentials, queued;

    Request(Object host, Object key, Object action, Object manager, int user, Object show, View root) {
      this.host = host;
      this.key = key;
      this.action = new WeakReference<>(action);
      this.manager = manager;
      this.user = user;
      this.show = show;
      this.root = root;
    }

    boolean sameAction(Object pending) { return pending != null && pending == action.get(); }

    boolean pendingFor(Object challenge) throws Exception {
      return selectedUser(host) == user && sameAction(pending(host, manager))
          && challenge == Reflect.get(host, "mCurrentSecurityMode");
    }

    boolean matches(Object input) throws Exception {
      return !credentials && mode != null && request(key) == this && Boolean.TRUE.equals(owner.choice())
          && pendingFor(mode) && mode == Reflect.get(input, "mSecurityMode");
    }

    boolean active(Object input) throws Exception {
      return show != null && matches(input) && Boolean.FALSE.equals(Reflect.get(input, "mPaused"))
          && Reflect.get(input, "mView") instanceof View page && page.isAttachedToWindow() && page.isShown()
          && page.getParent() instanceof ViewFlipper flipper && flipper.getCurrentView() == page;
    }

    boolean queue(Object input, boolean tap) {
      try {
        if (queued) return true;
        if (!active(input) || !state(input, tap)) return false;
        // Rebuild outside dispatchTouchEvent. Back, biometric success, or a
        // new notification can invalidate this request before the next turn.
        queued = root.post(() -> switchPage(input, tap));
        return queued;
      } catch (Exception | LinkageError unavailable) { return false; }
    }

    private void switchPage(Object input, boolean tap) {
      queued = false;
      try {
        if (!active(input) || !state(input, tap)) return;
        credentials = true;
        AospFingerprintView view = appearance == null ? null : appearance.get();
        if (view != null) view.switchingToCredentials();
        reinflate.invoke(host, show);
        switches++;
        last = tap ? "tap" : "swipe";
      } catch (Exception | LinkageError unavailable) { last = "system-gestures"; }
    }

    void close() {
      root.removeOnAttachStateChangeListener(this);
      if (request(key) == this) requests.remove(key);
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }
  }
}
