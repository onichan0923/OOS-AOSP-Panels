package dev.oos.nativepanels;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.AnimationUtils;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.function.IntConsumer;

/** Follow ScreenshotAnimationController for action reveal and dismiss the whole shelf.
 * Keep the vendor's bitmap animation, swipe handling and window cleanup callbacks. */
final class ScreenshotMotion {
  static void install(ModuleEntry module, Class<?> widget) throws ReflectiveOperationException {
    Method current = widget.getDeclaredMethod("getCurrAnim");
    Method left = widgetMethod(widget, "isWidgetInScreenLeft", "f");
    Method dismiss = widgetMethod(widget, "startExit", "i", boolean.class);
    if (left.getReturnType() != boolean.class || dismiss.getReturnType() != void.class) return;
    module.hook(dismiss).setId("native-panels:screenshot-dismiss")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          try {
            if (chain.getThisObject() instanceof View panel && shelf(panel) != null
                && current.invoke(panel) instanceof ObjectAnimator exit && exit.isRunning())
              fitExit(panel, exit, (boolean) left.invoke(panel));
          } catch (ReflectiveOperationException | RuntimeException ignored) { /* Retain the original animation. */ }
          return result;
        });
  }

  // Prefer the named entry point, even if other parts of this build were minified.
  static Method widgetMethod(Class<?> host, String name, String fallback, Class<?>... args)
      throws NoSuchMethodException {
    try { return host.getDeclaredMethod(name, args); }
    catch (NoSuchMethodException absent) { return host.getDeclaredMethod(fallback, args); }
  }

  static ScreenshotPreview.Shelf shelf(View panel) {
    if (panel instanceof ViewGroup group) {
      for (int i = 0; i < group.getChildCount(); i++)
        if (group.getChildAt(i).getBackground() instanceof ScreenshotPreview.Shelf shelf) return shelf;
    }
    return null;
  }

  static void installEdit(ModuleEntry module, Class<?> layer, Method border) throws ReflectiveOperationException {
    Method click = widgetMethod(layer, "onClickWidget", ScreenshotPreview.alternateActions(layer) ? "j" : "k", View.class);
    Method interrupted = layer.getDeclaredMethod("getInterruptClick");
    if (click.getReturnType() != void.class || interrupted.getReturnType() != boolean.class) return;
    module.hook(click).setId("native-panels:screenshot-edit")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (!(chain.getArg(0) instanceof View image) || !(image.getParent() instanceof ViewGroup panel)
              || panel.getParent() != chain.getThisObject()
              || (boolean) interrupted.invoke(chain.getThisObject())) return chain.proceed();
          ScreenshotPreview.Shelf shelf = shelf(panel);
          Object result = chain.proceed();
          // ColorOS marks accepted preview taps before launching its editor.
          // Waiting for onEditorActivityStart leaves the actions over the editor.
          if (shelf != null && shelf.preview == image && image.isAttachedToWindow() && (boolean) interrupted.invoke(chain.getThisObject())) {
            shelf.motion.edit(color -> {
              try {
                if (border != null) border.invoke(image, color);
                image.invalidate();
              } catch (ReflectiveOperationException | RuntimeException ignored) { /* OEM border. */ }
            });
          }
          return result;
        });
  }

  static void fitExit(View panel, ObjectAnimator animator, boolean left) {
    if (animator.getTarget() != panel || panel.getWidth() == 0 || animator.getValues().length != 1
        || !"translationX".equals(animator.getValues()[0].getPropertyName())) return;
    int[] position = new int[2];
    panel.getLocationOnScreen(position);
    float start = panel.getTranslationX();
    float end = start - position[0] + (left ? -panel.getWidth() : panel.getResources().getDisplayMetrics().widthPixels);
    // The OEM animator only travels to the thumbnail edge. Keep its listeners and duration.
    animator.setFloatValues(start, end);
    float alpha = panel.getAlpha();
    animator.addUpdateListener(a -> panel.setAlpha(alpha * (1f - a.getAnimatedFraction())));
    animator.addListener(new AnimatorListenerAdapter() {
      @Override public void onAnimationCancel(Animator animation) { panel.setAlpha(alpha); }
    });
  }

  private final ViewGroup rail;
  private final View share;
  private final ScreenshotPreview.Shelf shelf;
  private ValueAnimator rise, fade;
  private final ViewTreeObserver.OnPreDrawListener sync = this::sync;

  ScreenshotMotion(ViewGroup rail, View share, ScreenshotPreview.Shelf shelf) {
    this.rail = rail;
    this.share = share;
    this.shelf = shelf;
    rail.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
      @Override public void onViewAttachedToWindow(View v) {
        v.getViewTreeObserver().addOnPreDrawListener(sync);
      }
      @Override public void onViewDetachedFromWindow(View v) {
        v.getViewTreeObserver().removeOnPreDrawListener(sync);
        if (rise != null) rise.cancel();
        if (fade != null) fade.cancel();
        rise = fade = null;
        rail.setTranslationY(0f);
        rail.setAlpha(1f);
      }
    });
    if (rail.isAttachedToWindow()) rail.getViewTreeObserver().addOnPreDrawListener(sync);
    rail.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
      @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
        if (v.getHeight() == 0) return;
        v.removeOnLayoutChangeListener(this);
        if (fade != null || !v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return;
        int[] position = new int[2];
        v.getLocationOnScreen(position);
        float distance = Math.max(v.getHeight(), v.getResources().getDisplayMetrics().heightPixels - position[1]);
        v.setTranslationY(distance);
        rise = ValueAnimator.ofFloat(distance, 0f);
        rise.setStartDelay(200);
        rise.setDuration(500);
        rise.setInterpolator(AnimationUtils.loadInterpolator(v.getContext(), android.R.interpolator.fast_out_slow_in));
        rise.addUpdateListener(a -> v.setTranslationY((float) a.getAnimatedValue()));
        rise.start();
      }
    });
  }

  float alpha() { return rail.getAlpha(); }

  boolean isEditing() { return fade != null; }

  // AOSP ScreenshotAnimationController.fadeForSharedTransition: cancel entry
  // and fade the single actions container in place. Ease out from the first
  // frame because ColorOS can hand the preview to the editor almost immediately.
  ValueAnimator edit(IntConsumer border) {
    if (fade != null) return fade;
    if (rise != null) rise.cancel();
    fade = ValueAnimator.ofFloat(share.getAlpha(), 0f);
    fade.setInterpolator(AnimationUtils.loadInterpolator(rail.getContext(), android.R.interpolator.linear_out_slow_in));
    fade.addUpdateListener(a -> {
      rail.setAlpha((float)a.getAnimatedValue());
      border.accept(shelf.borderColor());
    });
    fade.start();
    sync();
    return fade;
  }

  private boolean sync() {
    if (fade != null) {
      // MenuChangeAnim still runs its cleanup. Do not multiply the group fade
      // by a second fade on each button, or reveal the base through the icons.
      for (int i = 0; i < rail.getChildCount(); i++) {
        View action = rail.getChildAt(i);
        if (action.getVisibility() == View.VISIBLE && action.getAlpha() != 1f) action.setAlpha(1f);
      }
    }
    float alpha = fade == null ? share.getAlpha() : 1f;
    int opacity = Math.round(alpha * 255);
    if (shelf.getAlpha() != opacity) shelf.setAlpha(opacity);
    if (shelf.trash != null) {
      if (shelf.trash.getAlpha() != alpha) shelf.trash.setAlpha(alpha);
      boolean enabled = fade == null && alpha > 0f;
      if (shelf.trash.isEnabled() != enabled) shelf.trash.setEnabled(enabled);
    }
    return true;
  }
}
