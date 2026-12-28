package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ViewFlipper;
import java.lang.reflect.Method;

/** Keep the AOSP scrim behind the content scaled by the system's predictive Back callback. */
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
    int outer = context.getResources().getIdentifier("keyguard_bouncer_container", "id", Protocol.TARGET);
    int content = context.getResources().getIdentifier("keyguard_security_container", "id", Protocol.TARGET);
    Integer color = color(context);
    if (color != null) new Binding(screen, outer, content, color).listen();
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

  static final class Binding implements View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
    private final View screen;
    private final int outerId, contentId;
    private final Surface surface;
    private final Surface transparent = new Surface(0);
    private View host, content;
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

    @Override public void onViewAttachedToWindow(View view) {
      for (View ancestor = screen; ancestor != null;
          ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
        if (contentId != 0 && ancestor.getId() == contentId) content = ancestor;
        if (outerId != 0 && ancestor.getId() == outerId) { host = ancestor; break; }
      }
      // On layouts without a dedicated bouncer parent, keep the original placement.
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
        surface.apply(host);
        // The security container can supply its own opaque fallback when blur is off.
        if (content != null && content.getBackground() != null) transparent.apply(content);
      }
    }

    // A SIM view can reuse the same flipper. Never leave the credential scrim behind.
    private void restore() {
      transparent.restore(content);
      surface.restore(host);
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      restore();
      observer = null;
      host = null;
      content = null;
    }
  }
}
