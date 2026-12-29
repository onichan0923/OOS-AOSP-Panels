package dev.oos.nativepanels;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One animation per group so the QS options and OOS section can slide in opposite directions. */
final class ExpandableSettings {
  private final View group;
  private final BooleanSupplier shouldShow;
  private final Consumer<Boolean> visibilityChanged;
  private boolean hidden;
  private ValueAnimator motionAnimator;

  ExpandableSettings(View group, BooleanSupplier shouldShow) {
    this(group, shouldShow, null);
  }

  ExpandableSettings(View group, BooleanSupplier shouldShow, Consumer<Boolean> visibilityChanged) {
    this.group = group;
    this.shouldShow = shouldShow;
    this.visibilityChanged = visibilityChanged;
  }

  private void setVisible(boolean visible) {
    int visibility = visible ? View.VISIBLE : View.GONE;
    if (group.getVisibility() == visibility) return;
    group.setVisibility(visibility);
    if (visibilityChanged != null) visibilityChanged.accept(visible);
  }

  void cancel() {
    if (motionAnimator == null) return;
    motionAnimator.removeAllListeners();
    motionAnimator.removeAllUpdateListeners();
    motionAnimator.cancel();
    motionAnimator = null;
  }

  void refresh(boolean animate) {
    boolean hide = !shouldShow.getAsBoolean();
    if (hide == hidden) return;
    hidden = hide;
    int runningHeight = group.getLayoutParams().height;
    int from = group.getVisibility() == View.GONE ? 0
        : motionAnimator != null && runningHeight >= 0 ? runningHeight : group.getHeight();
    float fromAlpha = group.getVisibility() == View.GONE ? 0f : group.getAlpha();
    cancel();
    ViewGroup.LayoutParams lp = group.getLayoutParams();
    boolean motion = animate && ValueAnimator.areAnimatorsEnabled()
        && group.isAttachedToWindow() && ((View)group.getParent()).getWidth() > 0;
    if (!motion) {
      group.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
      lp.height = -2; group.setLayoutParams(lp);
      group.setAlpha(1f);
      setVisible(!hide);
      return;
    }
    // A single clipped container also moves the settings below it. On reversal,
    // start from the current height and alpha, even before the next layout pass.
    int width = group.getWidth();
    if (width <= 0) {
      View parent = (View)group.getParent();
      width = parent.getWidth() - parent.getPaddingStart() - parent.getPaddingEnd();
    }
    setVisible(true);
    group.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int to = hide ? 0 : group.getMeasuredHeight();
    lp.height = from; group.setLayoutParams(lp); group.setAlpha(fromAlpha);
    group.setImportantForAccessibility(hide ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
    motionAnimator = animator;
    animator.setDuration(hide ? 230 : 300);
    animator.setInterpolator(new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f));
    animator.addUpdateListener(a -> {
      float t = (Float)a.getAnimatedValue();
      lp.height = Math.round(from + (to - from) * t);
      group.setLayoutParams(lp);
      group.setAlpha(fromAlpha + ((hide ? 0f : 1f) - fromAlpha) * t);
    });
    animator.addListener(new android.animation.AnimatorListenerAdapter() {
      @Override public void onAnimationEnd(android.animation.Animator ended) {
        motionAnimator = null;
        setVisible(!hide);
        lp.height = -2; group.setLayoutParams(lp);
        group.setAlpha(1f);
        group.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
      }
    });
    animator.start();
  }
}
