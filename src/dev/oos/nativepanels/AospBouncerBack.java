package dev.oos.nativepanels;

import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.widget.ViewFlipper;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedDispatcher;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Return from a module-provided input view to the still-locked keyguard. */
final class AospBouncerBack {
  private static final String MANAGER = "com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager";
  private static final String DELEGATE = "com.android.systemui.bouncer.ui.binder.KeyguardBouncerViewBinder$bind$delegate$1";
  private static final String KEYS = "com.android.systemui.keyevent.domain.interactor.SysUIKeyEventHandler";
  private final WeakHashMap<View, Object> screens = new WeakHashMap<>();
  final AospBouncerEdge edge = new AospBouncerEdge();
  private WeakReference<AospBouncerExit> exit = new WeakReference<>(null);
  private View completing;
  private PanelRuntime runtime;
  private boolean backHook, retractHook, keyHook;
  private int backs, retractions, resets, bindings, gestures, keys;
  private String last = "idle", route = "idle";

  void track(View screen, Object mode) {
    if (AospCredentialBouncer.modeIndex(mode) < 0) return;
    if (screens.put(screen, mode) != null) return;
    if (Build.VERSION.SDK_INT >= 34 && runtime != null) new WindowBack(screen).listen();
  }

  void install(PanelRuntime runtime) {
    this.runtime = runtime;
    edge.install(runtime);
    try {
      // OOS sets its animation flag and requests another controller lookup in
      // this delegate. The AOSP views have no OOS animation to finish.
      Method retract = runtime.type(DELEGATE).getDeclaredMethod("startRetractBouncerAnimation", Runnable.class);
      if (retract.getReturnType() == void.class) {
        runtime.module.hook(retract).setId("native-panels:credential-retract")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::retract);
        retractHook = true;
      }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* The manager can still handle Back. */ }
    try {
      Class<?> manager = runtime.type(MANAGER);
      Method back = manager.getDeclaredMethod("onBackPressed");
      if (back.getReturnType() != void.class) return;
      runtime.module.hook(back).setId("native-panels:credential-back")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::back);
      backHook = true;
      runtime.module.deoptimize(back);
      runtime.module.deoptimize(manager.getDeclaredMethod("reset", boolean.class));
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the original dispatch. */ }
    try {
      Method dispatch = runtime.type(KEYS).getDeclaredMethod("dispatchKeyEvent", KeyEvent.class);
      if (dispatch.getReturnType() != boolean.class) return;
      runtime.module.hook(dispatch).setId("native-panels:credential-back-key")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::key);
      keyHook = true;
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Window Back still works. */ }
  }

  // OOS registers its callback on the shade root. Bind to the actual
  // input window only while our screen is the displayed flipper child.
  final class WindowBack implements View.OnAttachStateChangeListener,
      ViewTreeObserver.OnGlobalLayoutListener, OnBackAnimationCallback {
    private final View screen;
    private ViewTreeObserver observer;
    private OnBackInvokedDispatcher dispatcher;
    private OnBackAnimationCallback preview;
    private final PathInterpolator predictive = new PathInterpolator(.1f, .1f, 0f, 1f);
    private View previewContent;
    private Object manager;

    WindowBack(View screen) { this.screen = screen; }

    void listen() {
      screen.addOnAttachStateChangeListener(this);
      if (screen.isAttachedToWindow()) onViewAttachedToWindow(screen);
    }

    @Override public void onViewAttachedToWindow(View view) {
      observer = view.getViewTreeObserver();
      observer.addOnGlobalLayoutListener(this);
      onGlobalLayout();
    }

    @Override public void onGlobalLayout() {
      if (!screen.isShown() || !(screen.getParent() instanceof ViewFlipper flipper)
          || flipper.getCurrentView() != screen) {
        release();
        return;
      }
      if (dispatcher != null || exiting(screen)) return;
      try {
        bind(runtime.provider("statusBarKeyguardViewManagerProvider"), screen.findOnBackInvokedDispatcher());
      } catch (Throwable unavailable) { route = "window-" + unavailable.getClass().getSimpleName(); }
    }

    void bind(Object host, OnBackInvokedDispatcher window) throws Throwable {
      if (window == null) { route = "no-window"; return; }
      // The first layout can precede the end of the entrance animation.
      // Check isFullyShowing on commit, when it is meaningful.
      if (input(host) != screen) { route = "inactive"; return; }
      // Like PasswordBouncer's pre-IME Back, dismiss the overlay in one gesture.
      // A default-priority listener can lose the first Back to the keyboard.
      window.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, this);
      dispatcher = window;
      manager = host;
      bindings++;
      route = "bound";
      edge.bind(screen);
    }

    // Keep the security container's gesture lifecycle. The Scene preview scales
    // just the content to 80%, with the scrim covering the entire window.
    // Only a committed gesture asks the manager to return to the keyguard.
    @Override public void onBackStarted(BackEvent event) {
      try {
        if (manager == null || cancelable(manager) != screen) return;
        previewContent = AospBouncerSurface.animatedContent(screen);
        Object delegate = Reflect.call(Reflect.get(manager, "mPrimaryBouncerView"), "getDelegate");
        if (Reflect.call(delegate, "getBackCallback") instanceof OnBackAnimationCallback callback) {
          preview = callback;
          preview.onBackStarted(event);
        }
      } catch (Throwable unavailable) { preview = null; }
    }

    @Override public void onBackProgressed(BackEvent event) {
      if (preview != null) preview.onBackProgressed(event);
      if (previewContent != null && previewContent == AospBouncerSurface.animatedContent(screen)) {
        float scale = 1f - .2f * predictive.getInterpolation(event.getProgress());
        previewContent.setScaleX(scale);
        previewContent.setScaleY(scale);
      }
    }

    private void endPreview() {
      if (previewContent == null) return;
      previewContent.setScaleX(1f);
      previewContent.setScaleY(1f);
      previewContent = null;
    }

    @Override public void onBackCancelled() {
      OnBackAnimationCallback callback = preview;
      preview = null;
      if (callback != null) callback.onBackCancelled();
      endPreview();
    }

    @Override public void onBackInvoked() {
      if (manager == null) return;
      gestures++;
      OnBackAnimationCallback callback = preview;
      preview = null;
      boolean committed = request(manager, screen);
      if (callback != null) {
        if (committed) callback.onBackInvoked();
        else callback.onBackCancelled();
      }
      // Preserve the preview through the content fade. The exit restores the
      // shared container before another credential view can use it.
      if (committed && exiting(screen)) previewContent = null;
      release();
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      observer = null;
      release();
    }

    private void release() {
      if (dispatcher == null) return;
      edge.release(screen);
      onBackCancelled();
      try { dispatcher.unregisterOnBackInvokedCallback(this); }
      catch (RuntimeException gone) { route = "window-detached"; }
      dispatcher = null;
      manager = null;
    }
  }

  // SysUIKeyEventHandler consumes KEYCODE_BACK without dispatching it
  // when it believes a predictive callback is already registered.
  Object key(XposedInterface.Chain chain) throws Throwable {
    if (screens.isEmpty() || !(chain.getArg(0) instanceof KeyEvent event)
        || event.getKeyCode() != KeyEvent.KEYCODE_BACK || event.getAction() != KeyEvent.ACTION_UP
        || event.isCanceled()) return chain.proceed();
    keys++;
    Object interactor = Reflect.get(chain.getThisObject(), "backActionInteractor");
    Object manager = Reflect.get(interactor, "statusBarKeyguardViewManager");
    View screen = cancelable(manager);
    int before = backs;
    Object result = chain.proceed();
    if (screen != null && before == backs && request(manager, screen)) return true;
    return result;
  }

  private boolean request(Object manager, View screen) {
    try {
      if (cancelable(manager) != screen) { route = "changed"; return false; }
      route = "requested";
      Reflect.call(manager, "onBackPressed");
      return true;
    } catch (Throwable unavailable) {
      route = "request-" + unavailable.getClass().getSimpleName();
      return false;
    }
  }

  private View current(Object delegate) throws Throwable {
    if (delegate == null || screens.isEmpty()) return null;
    Object container = Reflect.get(delegate, "$securityContainerController");
    Object flipper = Reflect.get(container, "mSecurityViewFlipperController");
    if (!(Reflect.call(flipper, "getView") instanceof ViewFlipper views)) return null;
    View screen = views.getCurrentView();
    Object mode = screens.get(screen);
    return mode != null && mode == Reflect.get(container, "mCurrentSecurityMode") && screen.isShown()
        ? screen : null;
  }

  Object retract(XposedInterface.Chain chain) throws Throwable {
    if (!(chain.getArg(0) instanceof Runnable finish) || current(chain.getThisObject()) == null)
      return chain.proceed();
    retractions++;
    last = "callback";
    finish.run();
    return null;
  }

  private View input(Object manager) throws Throwable {
    Object bouncer = Reflect.get(manager, "mPrimaryBouncerView");
    View screen = current(Reflect.call(bouncer, "getDelegate"));
    return screen != null && Boolean.FALSE.equals(Reflect.call(manager, "needsFullscreenBouncer")) ? screen : null;
  }

  private View cancelable(Object manager) throws Throwable {
    Object primary = Reflect.get(manager, "mPrimaryBouncerInteractor");
    return Boolean.TRUE.equals(Reflect.call(primary, "isFullyShowing")) ? input(manager) : null;
  }

  boolean exiting(View screen) {
    AospBouncerExit running = exit.get();
    return running != null && running.pending(screen);
  }

  // A committed Back can arrive from the dispatcher, navigation keys or SystemUI.
  // Resume the same manager's native Back only while the same screen is still
  // cancelable. Never retain an Xposed chain past its synchronous invocation.
  private boolean animate(Object manager, View screen) {
    if (exiting(screen)) return true;
    AospBouncerExit previous = exit.get();
    if (previous != null) previous.cancel();
    AospBouncerExit next = AospBouncerExit.create(screen, isPassword(screen), () -> {
      completing = screen;
      try { return request(manager, screen); }
      finally { completing = null; }
    });
    if (next == null) return false;
    exit = new WeakReference<>(next);
    next.start();
    return true;
  }

  private boolean isPassword(View screen) {
    return AospCredentialBouncer.modeIndex(screens.get(screen)) == 1;
  }

  Object back(XposedInterface.Chain chain) throws Throwable {
    Object manager = chain.getThisObject();
    View screen = cancelable(manager);
    if (completing == null) {
      backs++;
      if (screen != null && animate(manager, screen)) return null;
    }
    last = "system";
    if (screen == null) return chain.proceed();
    if (isPassword(screen)) {
      // Only a committed Back hides both. IME switches and gesture cancellation
      // can also change the keyboard height, but must leave the bouncer open.
      try {
        WindowInsetsController controller = screen.getWindowInsetsController();
        if (controller != null) controller.hide(WindowInsets.Type.ime());
      } catch (RuntimeException unavailable) { /* SystemUI also hides the IME on pause. */ }
    }
    // The non-scrimmed path can call reset(false) without retracting.
    int before = retractions;
    Object result = chain.proceed();
    if (before != retractions || cancelable(manager) != screen) return result;
    // Only a still-visible, unchanged input after an unhandled Back. These
    // are the same two operations as OOS's retract completion listener.
    Method hide = Reflect.method(manager.getClass(), "hideBouncer", boolean.class);
    Method update = Reflect.method(manager.getClass(), "updateStates");
    hide.invoke(manager, false);
    update.invoke(manager);
    resets++;
    last = "reset";
    return result;
  }

  String report() {
    return " retractions=" + retractions + " backHooks=" + backHook + "/" + retractHook
        + " backPresses=" + backs + " backResets=" + resets + " backLast=" + last
        + " backWindow=" + bindings + "/" + gestures + " backKey=" + keyHook + "/" + keys
        + " backRoute=" + route + edge.report();
  }
}
