package dev.oos.nativepanels;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import java.lang.ref.WeakReference;

/** BouncerContent.ActionArea's independent rise and fade, relative to its live layout. */
final class AospActionEntrance {
  private static final int DELAY = 133, DURATION = 450;
  private final PathInterpolator fade = new PathInterpolator(0, 0, .2f, 1);
  private final PathInterpolator rise = new PathInterpolator(0, 0, 0, 1);
  private ValueAnimator clock;
  private boolean finished;

  int offset(View action) {
    if (clock == null || finished) return 0;
    float progress = Math.max(0f, (clock.getAnimatedFraction() * (DELAY + DURATION) - DELAY) / DURATION);
    float alpha = fade.getInterpolation(progress);
    finished = progress >= 1f;
    if (action.getAlpha() != alpha) action.setAlpha(alpha);
    return Math.round(80 * action.getResources().getDisplayMetrics().density * (1 - rise.getInterpolation(progress)));
  }

  void show(View action) {
    if (clock != null || !action.isShown() || action.getHeight() == 0 || !ValueAnimator.areAnimatorsEnabled()) return;
    // The PIN entrance also writes to the action container. Its final alpha is 1.
    finished = false;
    WeakReference<View> target = new WeakReference<>(action);
    clock = ValueAnimator.ofFloat(0, 1).setDuration(DELAY + DURATION);
    clock.setInterpolator(new LinearInterpolator());
    clock.addUpdateListener(animation -> {
      View view = target.get();
      if (view != null) view.invalidate();
    });
    clock.start();
  }

  void reset(View action) {
    if (clock == null) return;
    clock.cancel();
    clock = null;
    if (action != null && !finished) action.setAlpha(1f);
  }
}
