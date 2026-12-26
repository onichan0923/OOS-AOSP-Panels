package dev.oos.nativepanels;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.AnimationUtils;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** Follow ScreenshotAnimationController for action reveal and dismiss the whole shelf.
 * Keep the vendor's bitmap animation, swipe handling and window cleanup callbacks. */
final class ScreenshotMotion {
  static void install(ModuleEntry module, Class<?> widget) throws ReflectiveOperationException {
    Method current = widget.getDeclaredMethod("getCurrAnim");
    Method left = widget.getDeclaredMethod("f");
    Method dismiss = widget.getDeclaredMethod("i", boolean.class);
    if (left.getReturnType() != boolean.class || dismiss.getReturnType() != void.class) return;
    module.hook(dismiss).setId("native-panels:screenshot-dismiss")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          try {
            if (chain.getThisObject() instanceof View panel && panel.getBackground() instanceof ScreenshotPreview.Shelf
                && current.invoke(panel) instanceof ObjectAnimator exit && exit.isRunning())
              fitExit(panel, exit, (boolean) left.invoke(panel));
          } catch (ReflectiveOperationException | RuntimeException ignored) { /* Retain the original animation. */ }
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

  static void enter(View rail, ScreenshotPreview.Shelf shelf) {
    rail.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
      @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
        if (v.getHeight() == 0) return;
        v.removeOnLayoutChangeListener(this);
        if (!v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return;
        int[] position = new int[2];
        v.getLocationOnScreen(position);
        float distance = Math.max(v.getHeight(), v.getResources().getDisplayMetrics().heightPixels - position[1]);
        v.setTranslationY(distance);
        shelf.offset(distance);
        ValueAnimator rise = ValueAnimator.ofFloat(distance, 0f);
        rise.setStartDelay(200);
        rise.setDuration(500);
        rise.setInterpolator(AnimationUtils.loadInterpolator(v.getContext(), android.R.interpolator.fast_out_slow_in));
        rise.addUpdateListener(a -> {
          float y = (float) a.getAnimatedValue();
          v.setTranslationY(y);
          shelf.offset(y);
        });
        rise.start();
      }
    });
  }
}
