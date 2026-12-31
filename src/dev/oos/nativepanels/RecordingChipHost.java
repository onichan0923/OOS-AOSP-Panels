package dev.oos.nativepanels;

import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** One ComposeView for the countdown and the subsequent SystemUI recording timer. */
final class RecordingChipHost implements View.OnAttachStateChangeListener {
  private final Handler main;
  private final Runnable expireCountdown = this::clear;
  private View view;
  private Object model;
  private boolean timer;

  RecordingChipHost(Handler main) { this.main = main; }

  View viewFor(LinearLayout row) {
    if (view != null && view.getParent() != row) clear();
    return view;
  }

  boolean showing(Object value) {
    return model == value && view != null && view.isAttachedToWindow();
  }

  boolean replacesAlert(Object value) {
    return timer && showing(value) && view.isShown();
  }

  void show(LinearLayout row, View slot, View content, Object value, boolean running) {
    if (view != content) {
      clear();
      view = content;
      view.addOnAttachStateChangeListener(this);
      var params = new LinearLayout.LayoutParams(-2, -2);
      params.gravity = Gravity.CENTER_VERTICAL;
      row.addView(view, row.indexOfChild(slot), params);
    } else main.removeCallbacks(expireCountdown);
    model = value;
    timer = running;
    // Only a lost countdown needs a timeout. SystemUI drives and ends the timer.
    if (!running) main.postDelayed(expireCountdown, 4500);
  }

  void clear() {
    main.removeCallbacks(expireCountdown);
    model = null;
    timer = false;
    if (view == null) return;
    view.removeOnAttachStateChangeListener(this);
    if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
    view = null;
  }

  @Override public void onViewAttachedToWindow(View v) {}

  @Override public void onViewDetachedFromWindow(View v) {
    // Wait for ViewGroup to finish dispatching detachment to its children.
    main.post(() -> {
      if (view == v && !v.isAttachedToWindow()) clear();
    });
  }
}
