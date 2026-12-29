package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import com.google.android.material.textview.MaterialTextView;

/** The version unlocks an alternate home title. The app and launcher names never change. */
final class HomeTitle extends MaterialTextView {
  private static final String EGRET = "egret";
  private static final int TAPS = 7, MAX_GAP_MS = 700;
  private final SharedPreferences preferences;
  private Drawable artwork;
  private boolean showingEgret;
  private int taps;
  private long lastTap;

  HomeTitle(Context context) {
    super(context);
    preferences = context.getSharedPreferences("home_title", Context.MODE_PRIVATE);
    updateArtwork(preferences.getBoolean(EGRET, false));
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
      updateArtwork(!showingEgret);
      preferences.edit().putBoolean(EGRET, showingEgret).apply();
    });
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) taps = 0;
    return super.onTouchEvent(event);
  }

  private void updateArtwork(boolean showEgret) {
    showingEgret = showEgret;
    boolean japanese = "ja".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
    int id = showEgret ? R.drawable.shirasagi_egret : japanese ? R.drawable.shirasagi_wordmark : 0;
    artwork = id == 0 ? null : getContext().getDrawable(id).mutate();
    invalidate();
  }

  @Override protected void onDraw(Canvas canvas) {
    if (artwork == null) {
      super.onDraw(canvas);
      return;
    }
    // Keep the original title metrics and spoken name, even when the artwork changes.
    float ratio = (float) artwork.getIntrinsicWidth() / artwork.getIntrinsicHeight();
    int height = Math.round(Math.min(getHeight(), getWidth() / ratio));
    int width = Math.round(height * ratio);
    int x = (getWidth() - width) / 2, y = (getHeight() - height) / 2;
    artwork.setBounds(x, y, x + width, y + height);
    artwork.setTint(getCurrentTextColor());
    artwork.draw(canvas);
  }
}
