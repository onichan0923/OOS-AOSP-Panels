package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.ViewFlipper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Restore the shade's normal IME policy only for the displayed AOSP password view. */
final class AospPasswordIme {
  private String last = "idle";
  private int applied, requests;

  String report() { return " passwordIme=" + last + "/" + applied + "/" + requests; }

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
      Binding binding = new Binding(screen, entry, root, window, Reflect.get(window, "mCurrentState"));
      screen.addOnAttachStateChangeListener(binding);
      if (screen.isAttachedToWindow()) binding.onViewAttachedToWindow(screen);
    } catch (Exception | LinkageError unavailable) { last = "unsupported"; }
  }

  private final class Binding implements View.OnAttachStateChangeListener,
      ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
    final View screen, root;
    final EditText entry;
    final Object window, state;
    final Field needsInput, showing;
    final Method apply;
    ViewTreeObserver observer;
    boolean watching, owned, requested;

    Binding(View screen, EditText entry, View root, Object window, Object state) throws ReflectiveOperationException {
      this.screen = screen;
      this.entry = entry;
      this.root = root;
      this.window = window;
      this.state = state;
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
        } else if (!needsInput.getBoolean(state)) {
          owned = true;
          needsInput.setBoolean(state, true);
          apply.invoke(window, state);
          applied++;
          last = "enabled";
          // Let WindowManager accept the new flags before requesting the IME.
          screen.postInvalidateOnAnimation();
        } else if (owned && !requested && entry.isEnabled() && entry.isShown() && entry.hasWindowFocus()) {
          WindowInsets insets = entry.getRootWindowInsets();
          WindowInsetsController ime = entry.getWindowInsetsController();
          if (insets != null && ime != null) {
            if (insets.isVisible(WindowInsets.Type.ime())) {
              requested = true;
              last = "visible";
            } else if (entry.requestFocus()) {
              requested = true;
              ime.show(WindowInsets.Type.ime());
              requests++;
              last = "requested";
            }
          }
        }
      } catch (ReflectiveOperationException | RuntimeException unavailable) {
        if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
        stop();
        last = "unavailable";
      }
      return true;
    }

    private void restore() {
      if (!owned) return;
      owned = requested = false;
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
