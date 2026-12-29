package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Keep the AOSP scrim behind the content scaled by the system's predictive Back callback. */
final class AospBouncerSurface {
  private final Method surfaceColor;
  final EnteringLock entering = new EnteringLock();

  AospBouncerSurface(PanelRuntime runtime) {
    Method method = null;
    try {
      method = Reflect.method(runtime.type("com.android.systemui.bouncer.ui.BouncerColors"),
          "surfaceColor", Context.class, boolean.class);
    } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
      // Older SystemUI branches may only ship the fallback resource.
    }
    surfaceColor = method;
  }

  void installLockTransition(PanelRuntime runtime) {
    try {
      Class<?> ext = runtime.type("com.oplus.keyguard.OplusLockIconViewExImpl");
      Method changed = ext.getDeclaredMethod("onKeyguardBouncerStateChanged", boolean.class);
      Method view = Reflect.method(ext, "getView");
      Class<?> lockView = runtime.type("com.android.keyguard.OplusLockIconView");
      runtime.module.hook(changed).setId("native-panels:credential-lock-transition")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            // This callback immediately tints the lock white, before the async flipper
            // has a visible page. Let the ROM restore its wallpaper tint before release.
            if (!Boolean.TRUE.equals(chain.getArg(0)) || !Boolean.TRUE.equals(runtime.credentialBouncer.choice())) {
              try { return chain.proceed(); }
              finally { entering.clear(); }
            }
            if (runtime.graph != null && view.invoke(chain.getThisObject()) instanceof View icon
                && lockView.isInstance(icon) && icon.isAttachedToWindow()) {
              Object model = runtime.provider("keyguardSecurityModelProvider");
              Object user = Reflect.call(runtime.provider("selectedUserInteractorProvider"), "getSelectedUserId");
              Object mode = Reflect.invoke(Reflect.method(model.getClass(), "getSecurityMode", int.class), model, user);
              entering.begin(icon, mode);
            }
            return chain.proceed();
          });
      runtime.module.deoptimize(runtime.type("com.android.keyguard.OplusLegacyLockIconViewController$4")
          .getDeclaredMethod("onKeyguardBouncerStateChanged", boolean.class));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // The per-page binding still handles ROMs without this callback.
    }
  }

  static final class EnteringLock implements View.OnAttachStateChangeListener {
    private View icon;

    void begin(View next, Object mode) {
      if (AospCredentialBouncer.modeIndex(mode) < 0) { clear(); return; }
      if (icon == next) return;
      clear();
      icon = next;
      HiddenControl.hide(next);
      next.addOnAttachStateChangeListener(this);
    }

    void clear() {
      if (icon == null) return;
      icon.removeOnAttachStateChangeListener(this);
      HiddenControl.release(icon);
      icon = null;
    }

    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { clear(); }
  }

  void attach(View screen) {
    Binding binding = binding(screen, screen.getContext());
    if (binding != null) binding.listen();
  }

  Binding binding(View screen, Context context) {
    int outer = context.getResources().getIdentifier("keyguard_bouncer_container", "id", Protocol.TARGET);
    int content = context.getResources().getIdentifier("keyguard_security_container", "id", Protocol.TARGET);
    Integer color = color(context);
    return color == null ? null : new Binding(screen, outer, content, color);
  }

  private Integer color(Context context) {
    try {
      if (surfaceColor != null) {
        WindowManager windows = context.getSystemService(WindowManager.class);
        boolean blur = windows != null && windows.isCrossWindowBlurEnabled();
        return (Integer) surfaceColor.invoke(null, context, blur);
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Use the same opaque fallback as BouncerColors when blur is unavailable.
    }
    int id = context.getResources().getIdentifier("bouncer_fallback_bg", "color", Protocol.TARGET);
    return id == 0 ? null : context.getColor(id);
  }

  private static final class Surface extends ColorDrawable {
    private Drawable original;
    Surface(int color) { super(color); }

    void apply(View view) {
      Drawable current = view.getBackground();
      if (current == this) return;
      // A new input can attach before the previous input's detach callback.
      original = current instanceof Surface previous ? previous.original : current;
      view.setBackground(this);
    }

    void restore(View view) {
      if (view != null && view.getBackground() == this) view.setBackground(original);
      original = null;
    }
  }

  // Only animate a layout with a separate, module-owned full-screen background.
  static View animatedContent(View screen) {
    if (!(screen.getParent() instanceof ViewFlipper flipper)
        || flipper.getCurrentView() != screen
        || !(flipper.getParent() instanceof View content)
        || !(content.getParent() instanceof View host)
        || !(host.getBackground() instanceof Surface scrim) || scrim.getAlpha() == 0) return null;
    return content;
  }

  // Temporarily hide the shared lock or OEM password shortcut without
  // interrupting the controller's own alpha and visibility animations.
  static final class HiddenControl {
    private static final WeakHashMap<View, HiddenControl> hidden = new WeakHashMap<>();
    private final float alpha;
    private final int accessibility;
    private final boolean clickable, longClickable;
    private final int focusable;
    private int users;

    private HiddenControl(View view) {
      alpha = view.getTransitionAlpha();
      accessibility = view.getImportantForAccessibility();
      clickable = view.isClickable();
      longClickable = view.isLongClickable();
      focusable = view.getFocusable();
    }

    static void hide(View view) {
      if (hidden.computeIfAbsent(view, HiddenControl::new).users++ != 0) return;
      view.setTransitionAlpha(0f);
      view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
      view.setClickable(false);
      view.setLongClickable(false);
      view.setFocusable(View.NOT_FOCUSABLE);
    }

    static void release(View view) {
      HiddenControl state = hidden.get(view);
      if (state == null || --state.users > 0) return;
      hidden.remove(view);
      if (view.getTransitionAlpha() == 0f) view.setTransitionAlpha(state.alpha);
      if (view.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
        view.setImportantForAccessibility(state.accessibility);
      if (state.clickable) view.setClickable(true);
      if (state.longClickable) view.setLongClickable(true);
      if (view.getFocusable() == View.NOT_FOCUSABLE) view.setFocusable(state.focusable);
    }
  }

  static final class Binding implements View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
    private final View screen;
    private final int outerId, contentId;
    private final Surface surface;
    private final Surface transparent = new Surface(0);
    private View host, content, lockIcon;
    private ViewFlipper replacement;
    private boolean iconHidden;
    private ViewTreeObserver observer;

    Binding(View screen, int outerId, int contentId, int color) {
      this.screen = screen;
      this.outerId = outerId;
      this.contentId = contentId;
      surface = new Surface(color);
    }

    void listen() {
      screen.addOnAttachStateChangeListener(this);
      if (screen.isAttachedToWindow()) onViewAttachedToWindow(screen);
    }

    // reinflateViewFlipper removes the prompt before its asynchronous replacement
    // exists. Keep just the outer scrim and lock state during the empty frames.
    void switchingToCredentials() {
      if (host != null && host != screen && screen.getParent() instanceof ViewFlipper flipper
          && flipper.getCurrentView() == screen) replacement = flipper;
    }

    @Override public void onViewAttachedToWindow(View view) {
      for (View ancestor = screen; ancestor != null;
          ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
        if (contentId != 0 && ancestor.getId() == contentId) content = ancestor;
        if (outerId != 0 && ancestor.getId() == outerId) { host = ancestor; break; }
      }
      // On layouts without a dedicated bouncer parent, keep the original placement.
      if (host != null && host.getParent() instanceof View parent) {
        View icon = AospCredentialLayout.find(parent, "lock_icon_view");
        if (icon != null && icon.getParent() == parent
            && "com.android.keyguard.OplusLockIconView".equals(icon.getClass().getName())) lockIcon = icon;
      }
      if (host == null) {
        host = content != null ? content : screen;
        content = null;
      }
      observer = screen.getViewTreeObserver();
      observer.addOnGlobalLayoutListener(this);
      onGlobalLayout();
    }

    @Override public void onGlobalLayout() {
      if (host == null) return;
      if (!screen.isShown() || (screen.getParent() instanceof ViewFlipper flipper
          && flipper.getCurrentView() != screen)) {
        restore();
      } else {
        if (lockIcon != null && !iconHidden) {
          HiddenControl.hide(lockIcon);
          iconHidden = true;
        }
        surface.apply(host);
        // The security container can supply its own opaque fallback when blur is off.
        if (content != null && content.getBackground() != null) transparent.apply(content);
      }
    }

    // A SIM view can reuse the same flipper. Never leave the credential scrim behind.
    private void restore() {
      if (iconHidden) {
        HiddenControl.release(lockIcon);
        iconHidden = false;
      }
      transparent.restore(content);
      surface.restore(host);
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      observer = null;
      if (replacement != null && replacement.isAttachedToWindow()) {
        new Handoff(replacement).start();
        replacement = null;
      } else clear();
    }

    private void clear() {
      restore();
      host = null;
      content = null;
      lockIcon = null;
    }

    private final class Handoff implements ViewTreeObserver.OnPreDrawListener, Runnable {
      final ViewFlipper flipper;
      final ViewTreeObserver tree;

      Handoff(ViewFlipper flipper) {
        this.flipper = flipper;
        tree = flipper.getViewTreeObserver();
      }

      void start() {
        tree.addOnPreDrawListener(this);
        // Also clean up if a cancelled or failed inflation stops drawing.
        flipper.postDelayed(this, 500);
      }

      @Override public boolean onPreDraw() {
        if (!flipper.isShown() || flipper.getCurrentView() != null) run();
        return true;
      }

      @Override public void run() {
        if (tree.isAlive()) tree.removeOnPreDrawListener(this);
        flipper.removeCallbacks(this);
        clear();
      }
    }
  }
}
