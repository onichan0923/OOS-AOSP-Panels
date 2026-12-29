package dev.oos.nativepanels;

import android.content.Context;
import android.content.Intent;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.TextView;
import java.time.Duration;
import java.util.Date;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;

/** Reads only the system's discharge prediction. OOS 17.0.2's EnhancedEstimates returns -1. */
final class QsBatteryEstimate {
  private final TextView label;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Executor worker;
  private final Supplier<String> read;
  private final Runnable refresh = this::request;
  private boolean expanded, discharging, hidden, active;
  private int generation;
  private String status = "idle";

  QsBatteryEstimate(Context context, TextView label) {
    this(label, ForkJoinPool.commonPool(), () -> prediction(context));
  }

  QsBatteryEstimate(TextView label, Executor worker, Supplier<String> read) {
    this.label = label;
    this.worker = worker;
    this.read = read;
    label.setVisibility(View.GONE);
  }

  void hidden(boolean value) {
    if (hidden == value) return;
    hidden = value;
    sync();
  }

  void expanded(boolean value) {
    if (expanded == value) return;
    expanded = value;
    sync();
  }

  void battery(Intent intent) {
    discharging = intent != null && intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
        && intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
        && intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_DISCHARGING;
    sync();
  }

  private void sync() {
    boolean next = !hidden && expanded && discharging;
    if (next == active) return;
    active = next;
    generation++;
    if (active) request();
    else {
      main.removeCallbacks(refresh);
      if ("pending".equals(status)) status = "idle";
      label.setVisibility(View.GONE);
    }
  }

  private void request() {
    int current = generation;
    status = "pending";
    worker.execute(() -> {
      String text = readSafely();
      main.post(() -> {
        if (current != generation) return;
        boolean valid = !TextUtils.isEmpty(text);
        status = valid ? "ready" : "unavailable";
        if (valid && !TextUtils.equals(label.getText(), text)) label.setText(text);
        label.setVisibility(valid ? View.VISIBLE : View.GONE);
        main.postDelayed(refresh, 60_000);
      });
    });
  }

  private String readSafely() {
    try { return read.get(); }
    catch (RuntimeException | LinkageError unavailable) { return null; }
  }

  String status() { return hidden ? "hidden" : status; }

  private static String prediction(Context context) {
    if (Build.VERSION.SDK_INT < 31) return null;
    PowerManager power = context.getSystemService(PowerManager.class);
    Duration remaining = power == null ? null : power.getBatteryDischargePrediction();
    return format(context, remaining, System.currentTimeMillis());
  }

  // Match BatteryControllerImpl.generateTimeRemainingString using the ROM's localized strings.
  static String format(Context context, Duration remaining, long now) {
    if (remaining == null || remaining.isNegative() || remaining.isZero()) return null;
    var res = context.getResources();
    if (remaining.compareTo(Duration.ofDays(1)) <= 0) {
      int by = res.getIdentifier("power_discharge_by_only_short", "string", Protocol.TARGET);
      if (by == 0) return null;
      long quarter = 15 * 60_000L;
      long until = (now + remaining.toMillis() + quarter / 2) / quarter * quarter;
      return res.getString(by, DateFormat.getTimeFormat(context).format(new Date(until)));
    }
    int duration = res.getIdentifier("power_remaining_duration_only_short", "string", Protocol.TARGET);
    if (duration == 0) return null;
    long hours = Math.round(remaining.toMinutes() / 60d);
    var formatter = MeasureFormat.getInstance(res.getConfiguration().getLocales().get(0),
        MeasureFormat.FormatWidth.SHORT);
    Measure days = new Measure(hours / 24, MeasureUnit.DAY);
    String text = hours % 24 == 0 ? formatter.format(days)
        : formatter.formatMeasures(days, new Measure(hours % 24, MeasureUnit.HOUR));
    return res.getString(duration, text);
  }
}
