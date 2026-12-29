package dev.oos.nativepanels;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.animation.AnimationUtils;
import java.util.function.BooleanSupplier;

/** View equivalent of Android 17's fromBouncerTransition for a committed Back. */
final class AospBouncerExit extends AnimatorListenerAdapter {
  private final View screen, content, host, parent;
  private final ColorDrawable background, tail;
  private final float alpha, y, distance;
  private final boolean password;
  private final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
  private BooleanSupplier dismiss;
  private boolean overlay, restored;

  static AospBouncerExit create(View screen, boolean password, BooleanSupplier dismiss) {
    View content = AospBouncerSurface.animatedContent(screen);
    if (content == null || !content.isLaidOut() || !screen.isShown()
        || !ValueAnimator.areAnimatorsEnabled()) return null;
    View host = (View) content.getParent();
    if (!(host.getParent() instanceof View parent)) return null;
    return new AospBouncerExit(screen, content, host, parent, password, dismiss);
  }

  private AospBouncerExit(View screen, View content, View host, View parent, boolean password, BooleanSupplier dismiss) {
    this.screen = screen;
    this.content = content;
    this.host = host;
    this.parent = parent;
    this.password = password;
    this.dismiss = dismiss;
    background = (ColorDrawable) host.getBackground();
    tail = new ColorDrawable(background.getColor());
    alpha = content.getAlpha();
    y = content.getTranslationY();
    distance = 48 * screen.getResources().getDisplayMetrics().density;
    animator.setDuration(500);
    animator.setInterpolator(AnimationUtils.loadInterpolator(screen.getContext(), android.R.interpolator.fast_out_slow_in));
    animator.addUpdateListener(a -> frame(a.getAnimatedFraction()));
    animator.addListener(this);
  }

  void start() { animator.start(); }
  void cancel() { animator.cancel(); }
  boolean pending(View view) { return animator.isStarted() && !restored && screen == view; }

  void frame(float progress) {
    if (dismiss != null) {
      if (!screen.isShown() || AospBouncerSurface.animatedContent(screen) != content
          || host.getBackground() != background) {
        cancel();
        return;
      }
      content.setTranslationY(y + distance * progress);
      content.setAlpha(alpha * Math.max(0f, 1f - 2f * progress));
      if (progress < .5f) return;
      // PasswordBouncer.shouldImeBeVisible keeps the IME until 75% of the
      // transition. Pausing its controller sooner would start hiding it early.
      if (password && progress < .75f) {
        background.setAlpha(Math.round(255f * (2f - 2f * progress)));
        return;
      }
      // Let SystemUI remove the now invisible keypad. Only the flat scrim
      // continues on the shade, never a snapshot of the credential view.
      BooleanSupplier finish = dismiss;
      dismiss = null;
      if (!finish.getAsBoolean()) {
        cancel();
        return;
      }
    }
    if (!parent.isShown() || (host.isShown() && (restored || host.getBackground() != background
        || !screen.isShown()))) {
      cancel();
      return;
    }
    // The binder may hide the host between two frames. Transfer the color
    // on the same frame as dismissal to avoid a flash or double scrim.
    tail.setAlpha(Math.round(255f * (2f - 2f * progress)));
    if (!overlay) {
      background.setAlpha(0);
      tail.setBounds(host.getLeft(), host.getTop(), host.getRight(), host.getBottom());
      parent.getOverlay().add(tail);
      overlay = true;
    }
    if (!host.isShown()) restore();
  }

  private void restore() {
    if (restored) return;
    restored = true;
    content.setTranslationY(y);
    content.setAlpha(alpha);
    content.setScaleX(1f);
    content.setScaleY(1f);
    background.setAlpha(255);
  }

  @Override public void onAnimationEnd(Animator animation) {
    restore();
    if (overlay) parent.getOverlay().remove(tail);
    dismiss = null;
  }
}
