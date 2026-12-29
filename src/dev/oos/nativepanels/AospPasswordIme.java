package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ViewFlipper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Predicate;

/** Restore the shade's normal IME policy only for the displayed AOSP password view. */
final class AospPasswordIme {
  private final Predicate<View> exiting;
  private String last = "idle";
  private int applied, requests, shown;

  AospPasswordIme(Predicate<View> exiting) { this.exiting = exiting; }

  String report() { return " passwordIme=" + last + "/" + applied + "/" + requests + "/" + shown; }

  void attach(View screen, Object controller) {
    try {
      Object manager = Reflect.get(controller, "mKeyguardViewController");
      Object window = Reflect.get(manager, "mNotificationShadeWindowController");
      Object monitor = Reflect.get(window, "mKeyguardUpdateMonitor");
      // OOS returns early from setKeyguardNeedsInput on this path. Do not change
      // biometric policy or override the normal setter on other builds.
      if (!Boolean.TRUE.equals(Reflect.method(monitor.getClass(), "useOplusBiometricUnlock").invoke(monitor))) return;
      if (!(Reflect.get(controller, "mPasswordEntry") instanceof EditText entry)
          || !(Reflect.get(window, "mWindowRootView") instanceof View root)) return;
      Binding binding = new Binding(screen, entry, root, window, Reflect.get(window, "mCurrentState"), manager);
      screen.addOnAttachStateChangeListener(binding);
      if (screen.isAttachedToWindow()) binding.onViewAttachedToWindow(screen);
    } catch (Exception | LinkageError unavailable) { last = "unsupported"; }
  }

  /** PasswordBouncer's IME threshold translated to the legacy panel's reversed expansion. */
  private static final class Entrance {
    final Object manager;
    Field tracking;
    Object expansion;
    Method value;
    boolean swipe;

    Entrance(Object manager) {
      this.manager = manager;
      try {
        tracking = Reflect.field(manager.getClass(), "mTracking");
        Object interactor = Reflect.get(manager, "mPrimaryBouncerInteractor");
        Object repository = Reflect.get(interactor, "repository");
        expansion = Reflect.method(repository.getClass(), "getPanelExpansionAmount").invoke(repository);
        if (expansion != null) value = Reflect.method(expansion.getClass(), "getValue");
      } catch (Exception unavailable) { /* Fall back to window focus on other builds. */ }
    }

    boolean ready() {
      if (value == null) return true;
      try {
        boolean dragging = tracking.getBoolean(manager);
        swipe |= dragging;
        float remaining = ((Number) value.invoke(expansion)).floatValue();
        return !dragging && remaining <= (swipe ? 0f : .25f);
      } catch (ReflectiveOperationException | RuntimeException unavailable) {
        value = null;
        return true;
      }
    }
  }

  private final class Binding implements View.OnAttachStateChangeListener,
      ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
    final View screen, root;
    final EditText entry;
    final Object window, state;
    final Field needsInput, showing;
    final Method apply;
    final Entrance entrance;
    ViewTreeObserver observer;
    boolean watching, owned, posted, seen;
    int attempts;
    final Runnable show = this::showKeyboard;

    Binding(View screen, EditText entry, View root, Object window, Object state, Object manager)
        throws ReflectiveOperationException {
      this.screen = screen;
      this.entry = entry;
      this.root = root;
      this.window = window;
      this.state = state;
      entrance = new Entrance(manager);
      needsInput = Reflect.field(state.getClass(), "keyguardNeedsInput");
      showing = Reflect.field(state.getClass(), "bouncerShowing");
      apply = Reflect.method(window.getClass(), "apply", state.getClass());
    }

    @Override public void onViewAttachedToWindow(View view) {
      observer = screen.getViewTreeObserver();
      observer.addOnGlobalLayoutListener(this);
      onGlobalLayout();
    }

    @Override public void onGlobalLayout() {
      if (observer == null) return;
      boolean active = current() && screen.getRootView() == root.getRootView()
          && entry.getRootView() == screen.getRootView();
      if (active == watching) return;
      if (active) {
        watching = true;
        observer.addOnPreDrawListener(this);
        last = "waiting";
      } else stop();
    }

    private boolean current() {
      return screen.getWindowVisibility() == View.VISIBLE && screen.isShown()
          && screen.getParent() instanceof ViewFlipper flipper && flipper.getCurrentView() == screen;
    }

    @Override public boolean onPreDraw() {
      if (!watching) return true;
      if (!current()) { stop(); return true; }
      try {
        // The flipper can become visible before the entrance animation finishes.
        if (!showing.getBoolean(state)) {
          restore();
        } else if (exiting.test(screen)) {
          // A quick Back can commit before the initial show request or its retry.
          if (posted) entry.removeCallbacks(show);
          posted = false;
        } else if (!needsInput.getBoolean(state)) {
          entrance.ready(); // Remember a swipe even if it ends before focus arrives.
          owned = true;
          needsInput.setBoolean(state, true);
          apply.invoke(window, state);
          applied++;
          last = "enabled";
          // Let WindowManager accept the new flags before requesting the IME.
          screen.postInvalidateOnAnimation();
        } else if (owned && !seen && !keyboardVisible() && !posted && attempts == 0
            && entrance.ready() && ready() && entry.requestFocus()) {
          // Wait until ViewRoot has processed both the focus and the new window flags.
          posted = entry.post(show);
        }
      } catch (ReflectiveOperationException | RuntimeException unavailable) {
        if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
        stop();
        last = "unavailable";
      }
      return true;
    }

    private boolean ready() {
      return entry.isEnabled() && entry.isShown() && entry.hasWindowFocus();
    }

    private boolean keyboardVisible() {
      WindowInsets insets = entry.getRootWindowInsets();
      if (insets == null || !insets.isVisible(WindowInsets.Type.ime())) return false;
      entry.removeCallbacks(show);
      posted = false;
      seen = true;
      shown++;
      last = "visible";
      return true;
    }

    private void showKeyboard() {
      posted = false;
      try {
        if (!watching || !owned || seen || !current() || exiting.test(screen) || !showing.getBoolean(state)
            || !needsInput.getBoolean(state) || keyboardVisible() || !entrance.ready()
            || !ready() || !entry.isFocused()) return;
        attempts++;
        // Use the focused editor's input connection. A show() on the shade alone can
        // be ignored while SystemUI is still switching the window's IME target.
        InputMethodManager imm = entry.getContext().getSystemService(InputMethodManager.class);
        boolean accepted = imm != null && imm.showSoftInput(entry, 0);
        if (!accepted) {
          WindowInsetsController ime = entry.getWindowInsetsController();
          if (ime != null) ime.show(WindowInsets.Type.ime());
        }
        requests++;
        last = accepted ? "requested" : "insets";
        // Allow one retry after the 300ms KeyguardPasswordView entrance. Once the
        // keyboard has appeared, closing it must leave it closed until the next visit.
        if (attempts == 1) posted = entry.postDelayed(show, 350);
      } catch (ReflectiveOperationException | RuntimeException unavailable) {
        attempts = 2;
        last = "show-failed";
      }
    }

    private void restore() {
      entrance.swipe = false;
      if (!owned) return;
      entry.removeCallbacks(show);
      owned = posted = seen = false;
      attempts = 0;
      try {
        if (!needsInput.getBoolean(state)) return;
        needsInput.setBoolean(state, false);
        apply.invoke(window, state);
      } catch (ReflectiveOperationException | RuntimeException unavailable) { last = "restore-failed"; }
    }

    private void stop() {
      if (watching && observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
      watching = false;
      restore();
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      stop();
      observer = null;
    }
  }
}
