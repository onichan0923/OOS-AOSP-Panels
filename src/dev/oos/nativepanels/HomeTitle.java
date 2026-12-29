package dev.oos.nativepanels;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AnimationUtils;
import com.google.android.material.textview.MaterialTextView;

/** Keep the heading's layout and spoken name stable while the egret flies past. */
final class HomeTitle extends MaterialTextView {
  private static final String EGRET = "egret";
  private static final int TAPS = 7, MAX_GAP_MS = 700;
  // The egret and wordmark viewports use the same units in the original artwork.
  private static final float EGRET_HEIGHT_RATIO = 332.5f / 352f;
  private final SharedPreferences preferences;
  private final Drawable wordmark, egret;
  private ValueAnimator flight;
  private boolean showingEgret;
  private int taps;
  private long lastTap;

  HomeTitle(Context context) {
    super(context);
    preferences = context.getSharedPreferences("home_title", Context.MODE_PRIVATE);
    showingEgret = preferences.getBoolean(EGRET, false);
    boolean japanese = "ja".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
    // Preserve the Japanese heading's height independently of the system typeface.
    setHeight(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 44.5f,
        getResources().getDisplayMetrics())));
    wordmark = context.getDrawable(japanese ? R.drawable.shirasagi_wordmark
        : R.drawable.shirasagi_wordmark_latin).mutate();
    egret = context.getDrawable(R.drawable.shirasagi_egret).mutate();
  }

  void bindVersion(View version) {
    version.setOnClickListener(v -> {
      long now = SystemClock.uptimeMillis();
      if (now - lastTap > MAX_GAP_MS) taps = 0;
      lastTap = now;
      boolean toggle = ++taps == TAPS;
      v.performHapticFeedback(toggle ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CLOCK_TICK);
      if (!toggle) return;
      taps = 0;
      showingEgret = !showingEgret;
      preferences.edit().putBoolean(EGRET, showingEgret).apply();
      if (flight == null) fly();
    });
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) taps = 0;
    return super.onTouchEvent(event);
  }

  private void fly() {
    if (!isLaidOut() || !isShown() || !ValueAnimator.areAnimatorsEnabled()) {
      invalidate();
      return;
    }
    // Travel in one direction: off the right edge (0), beside the title (1), off the left (2).
    boolean entering = showingEgret;
    flight = entering ? ValueAnimator.ofFloat(0, 1) : ValueAnimator.ofFloat(1, 2);
    flight.setDuration(entering ? 520 : 600);
    flight.setInterpolator(AnimationUtils.loadInterpolator(getContext(), entering
        ? android.R.interpolator.fast_out_slow_in : android.R.interpolator.fast_out_linear_in));
    flight.addUpdateListener(a -> invalidate());
    flight.addListener(new AnimatorListenerAdapter() {
      @Override public void onAnimationEnd(Animator animation) {
        if (animation != flight) return;
        flight = null;
        invalidate();
        // A second sequence of taps during a flight must not reverse or teleport the bird.
        if (showingEgret != entering) fly();
      }
    });
    flight.start();
  }

  @Override protected void onDetachedFromWindow() {
    ValueAnimator running = flight;
    flight = null;
    if (running != null) running.cancel();
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas canvas) {
    float phase = flight != null ? (float)flight.getAnimatedValue() : showingEgret ? 1f : 0f;
    int w = getWidth(), h = getHeight();
    if (w == 0 || h == 0) return;
    float ratio = (float)wordmark.getIntrinsicWidth() / wordmark.getIntrinsicHeight();
    int titleHeight = Math.round(Math.min(h, w / ratio));
    int titleWidth = Math.round(titleHeight * ratio);
    int x = (w - titleWidth) / 2, y = (h - titleHeight) / 2;
    wordmark.setBounds(x, y, x + titleWidth, y + titleHeight);
    wordmark.setTint(getCurrentTextColor());

    int save = canvas.save();
    if (phase > 0 && phase < 2) {
      float birdHeight = EGRET_HEIGHT_RATIO * titleHeight;
      float birdWidth = birdHeight * egret.getIntrinsicWidth() / egret.getIntrinsicHeight();
      float gap = .32f * birdHeight;
      float fit = Math.min(1f, w / (titleWidth + gap + birdWidth));
      float rest = (w + (titleWidth + gap - birdWidth) * fit) / 2;
      float birdX = phase <= 1 ? w + (rest - w) * phase : rest - (rest + birdWidth * fit) * (phase - 1);
      int width = Math.round(birdWidth * fit), height = Math.round(birdHeight * fit);
      int left = Math.round(birdX), top = (h - height) / 2;
      egret.setBounds(left, top, left + width, top + height);
      egret.setTint(getCurrentTextColor());
      // Dip behind the letters on departure so both silhouettes stay legible.
      float crossing = phase <= 1 ? 0 : (float)Math.sin(Math.PI * (phase - 1));
      egret.setAlpha(Math.round(255 - 190 * crossing));
      egret.draw(canvas);

      float shift = phase <= 1 ? phase : 2 - phase;
      float scale = 1 - (1 - fit) * shift;
      int titleOffset = Math.round((birdWidth + gap) * fit / 2);
      canvas.translate(-titleOffset * shift, 0);
      canvas.scale(scale, scale, w / 2f, h / 2f);
    }
    wordmark.draw(canvas);
    canvas.restoreToCount(save);
  }
}
