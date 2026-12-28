package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ViewFlipper;
import java.lang.reflect.Method;

/** Apply the ROM's AOSP scrim to the full security container, outside the width-limited keypad. */
final class AospBouncerSurface {
  private final Method surfaceColor;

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

  void attach(View screen) {
    Context context = screen.getContext();
    int host = context.getResources().getIdentifier("keyguard_security_container", "id", Protocol.TARGET);
    Integer color = color(context);
    if (color != null) new Binding(screen, host, color).listen();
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
    Drawable original;
    Surface(int color) { super(color); }
  }

  static final class Binding implements View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
    private final View screen;
    private final int hostId;
    private final Surface surface;
    private View host;
    private ViewTreeObserver observer;

    Binding(View screen, int hostId, int color) {
      this.screen = screen;
      this.hostId = hostId;
      surface = new Surface(color);
    }

    void listen() {
      screen.addOnAttachStateChangeListener(this);
      if (screen.isAttachedToWindow()) onViewAttachedToWindow(screen);
    }

    @Override public void onViewAttachedToWindow(View view) {
      host = screen;
      for (View ancestor = screen; hostId != 0 && ancestor != null;
          ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
        if (ancestor.getId() == hostId) { host = ancestor; break; }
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
      } else if (host.getBackground() != surface) {
        // A new input can attach before the previous input's detach callback.
        Drawable current = host.getBackground();
        surface.original = current instanceof Surface previous ? previous.original : current;
        host.setBackground(surface);
      }
    }

    // A SIM view can reuse the same flipper. Never leave the credential scrim behind.
    private void restore() {
      if (host != null && host.getBackground() == surface) host.setBackground(surface.original);
      surface.original = null;
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      restore();
      observer = null;
      host = null;
    }
  }
}
