package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Resources;
import android.os.BatteryManager;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ja-rJP")
public class QsBatteryEstimateTest {
  private final Context app = RuntimeEnvironment.getApplication();
  private final TextView label = new TextView(app);
  private final Intent discharge = new Intent(Intent.ACTION_BATTERY_CHANGED)
      .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
      .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);

  @Test public void readsAutomaticallyOnExpansionAndIgnoresLateResultsAfterCollapseOrPlugIn() {
    var pending = new ArrayDeque<Runnable>();
    var estimate = new QsBatteryEstimate(label, pending::add, () -> "18:45 まで");
    estimate.battery(discharge);
    assertTrue(pending.isEmpty());
    estimate.expanded(true);
    for (int i = 0; i < 200; i++) estimate.expanded(true);
    assertEquals(1, pending.size());
    estimate.expanded(false);
    estimate.expanded(true);
    pending.remove().run();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.GONE, label.getVisibility());
    pending.remove().run();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.VISIBLE, label.getVisibility());
    assertEquals("18:45 まで", label.getText().toString());
    estimate.battery(new Intent(discharge).putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB));
    assertEquals(View.GONE, label.getVisibility());
    estimate.battery(new Intent(discharge).putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_FULL));
    estimate.battery(new Intent(discharge).putExtra(BatteryManager.EXTRA_PRESENT, false));
    assertTrue(pending.isEmpty());
    estimate.battery(discharge);
    estimate.battery(new Intent(discharge).putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC));
    pending.remove().run();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
    assertTrue(pending.isEmpty());
    assertEquals(View.GONE, label.getVisibility());
  }

  @Test public void hidingStopsRefreshAndRejectsPendingResultsUntilShownAgain() {
    var pending = new ArrayDeque<Runnable>();
    var estimate = new QsBatteryEstimate(label, pending::add, () -> "Until 18:45");
    estimate.battery(discharge);
    estimate.expanded(true);
    estimate.hidden(true);
    pending.remove().run();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
    assertTrue(pending.isEmpty());
    assertEquals(View.GONE, label.getVisibility());
    estimate.hidden(false);
    pending.remove().run();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.VISIBLE, label.getVisibility());
    estimate.hidden(true);
    assertEquals(View.GONE, label.getVisibility());
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
    assertTrue(pending.isEmpty());
  }

  @Test public void missingOrDeniedEstimatesNeverLeaveStaleLabels() {
    var count = new AtomicInteger();
    var estimate = new QsBatteryEstimate(label, Runnable::run, () -> switch (count.getAndIncrement()) {
      case 0 -> "Until 12:15";
      case 1 -> null;
      default -> throw new SecurityException();
    });
    estimate.expanded(true);
    estimate.battery(discharge);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.VISIBLE, label.getVisibility());
    for (int i = 0; i < 2; i++) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1));
      assertEquals(View.GONE, label.getVisibility());
    }
    assertEquals(3, count.get());
    estimate.expanded(false);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
    assertEquals(3, count.get());
  }

  @Test public void expandedHeaderIgnoresOldOptOutButStillHidesTheEstimateOnLockScreen() throws Exception {
    try (TestSystemUiReceiver system = new TestSystemUiReceiver()) {
      system.selectCombinedQs();
      system.preferences.edit().putBoolean("qs_battery_estimate", false).commit();
      system.runtime.graph = null; // The estimate needs no clock or media dependency graph.
      ShadeLayout layout = system.runtime.combinedQs.layout;
      FrameLayout frame = new FrameLayout(app);
      ShadeDecor decor = new ShadeDecor(frame, layout, system.runtime);
      Reflect.field(ShadeLayout.class, "decor").set(layout, new java.lang.ref.WeakReference<>(decor));
      decor.install();
      var estimate = (QsBatteryEstimate) Reflect.get(decor, "estimate");
      try {
        decor.setOpen(true, false);
        decor.onViewAttachedToWindow(frame);
        estimate.battery(discharge);
        decor.positionHeader(Float.NaN, 0);
        assertEquals("idle", estimate.status());
        decor.expansion(1f);
        decor.positionHeader(Float.NaN, 0);
        assertEquals("pending", estimate.status());
        Intent command = new Intent().putExtra("command", "set").putExtra("feature", Protocol.QS_HIDE_ESTIMATE);
        assertEquals(1, system.runtime.handleCommand(command.putExtra("enabled", true)).code());
        assertEquals("hidden", estimate.status());
        assertEquals(1, system.runtime.handleCommand(command.putExtra("enabled", false)).code());
        assertEquals("pending", estimate.status());
        decor.expansion(0f);
        decor.positionHeader(Float.NaN, 0);
        assertEquals("idle", estimate.status());
        decor.setOpen(true, true);
        decor.expansion(1f);
        decor.positionHeader(1f, 0);
        assertEquals("idle", estimate.status());
      } finally {
        decor.onViewDetachedFromWindow(frame);
        decor.dispose();
      }
    }
  }

  @Test public void usesSystemUiTimeAndDurationTemplatesOnlyWithUsablePredictions() {
    Resources base = app.getResources();
    Resources res = new Resources(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration()) {
      @Override public int getIdentifier(String name, String type, String pkg) {
        assertEquals(Protocol.TARGET, pkg);
        assertEquals("string", type);
        return switch (name) {
          case "power_discharge_by_only_short" -> 1;
          case "power_remaining_duration_only_short" -> 2;
          default -> throw new AssertionError(name);
        };
      }
      @Override public String getString(int id, Object... args) {
        return (id == 1 ? "by " : "remaining ") + args[0];
      }
    };
    Context context = new ContextWrapper(app) {
      @Override public Resources getResources() { return res; }
    };
    assertNull(QsBatteryEstimate.format(context, Duration.ZERO, 0));
    assertNull(QsBatteryEstimate.format(context, Duration.ofMillis(-1), 0));
    assertNull(QsBatteryEstimate.format(context, null, 0));
    assertNull(QsBatteryEstimate.format(app, Duration.ofHours(1), 0));
    assertEquals("by " + android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(900000)),
        QsBatteryEstimate.format(context, Duration.ofMinutes(9), 0));
    assertTrue(QsBatteryEstimate.format(context, Duration.ofHours(24), 0).startsWith("by "));
    assertTrue(QsBatteryEstimate.format(context, Duration.ofHours(26), 0).startsWith("remaining "));
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void weekdayYieldsToEstimateAndReturnsAfterIconsShrinkInBothDirections() {
    for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
      ShadeDecor decor = new ShadeDecor(new FrameLayout(app), null, null);
      decor.install();
      FrameLayout host = decor.createHeaderHost(app);
      LinearLayout row = (LinearLayout) host.getChildAt(0);
      row.setLayoutDirection(direction);
      var date = (android.widget.TextClock) row.getChildAt(1);
      var estimate = (TextView) row.getChildAt(3);
      estimate.setText("18:45 まで");
      estimate.setVisibility(View.VISIBLE);
      var icons = (LinearLayout) row.getChildAt(2);
      View privacy = new View(app);
      icons.addView(privacy, 60, 22);
      decor.expansion(1f);
      decor.positionHeader(Float.NaN, 0);
      String full = date.getFormat24Hour().toString();
      String shortDay = android.text.format.DateFormat.getBestDateTimePattern(date.getTextLocale(), "MMMd");
      var sample = new android.widget.TextClock(app);
      sample.setFormat12Hour(shortDay);
      sample.setFormat24Hour(shortDay);
      int compact = (int)Math.ceil(date.getPaint().measureText(sample.getText().toString()));
      int height = decor.expandedHeight();
      int width = 960;
      for (int pass = 0; pass < 4; pass++) {
        host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, width, height);
        assertTrue(estimate.getWidth() > 0);
        assertEquals(pass == 2 ? View.INVISIBLE : View.VISIBLE, date.getVisibility());
        assertEquals(pass == 1 || pass == 2 ? shortDay : full, date.getFormat24Hour());
        assertEquals(date.getFormat12Hour(), date.getFormat24Hour());
        if (pass != 2) assertEquals(0, date.getLayout().getEllipsisCount(0));
        if (direction == View.LAYOUT_DIRECTION_LTR) {
          assertEquals(row.getPaddingLeft(), date.getLeft());
          assertTrue(date.getRight() <= icons.getLeft());
        } else {
          assertEquals(row.getWidth() - row.getPaddingRight(), date.getRight());
          assertTrue(date.getLeft() >= icons.getRight());
        }
        if (pass == 0) width -= date.getWidth() - compact - 3;
        if (pass == 1) { privacy.getLayoutParams().width += 12; privacy.requestLayout(); }
        if (pass == 2) privacy.setVisibility(View.GONE);
      }
      decor.dispose();
    }
  }

  @Test public void estimateAndPercentFallbackFollowBatteryDensityRegardlessOfFontScale() {
    for (int dpi : new int[]{320, 480, 560, 640}) {
      var config = new android.content.res.Configuration();
      config.densityDpi = dpi;
      config.fontScale = 1.5f;
      Context display = app.createConfigurationContext(config);
      ShadeDecor decor = new ShadeDecor(new FrameLayout(display), null, null);
      decor.install();
      LinearLayout row = (LinearLayout) decor.createHeaderHost(display).getChildAt(0);
      TextView percent = (TextView) ((LinearLayout) row.getChildAt(2)).getChildAt(0);
      TextView remaining = (TextView) row.getChildAt(3);
      float expected = 11.5f * dpi / 160f * 14f / 13f;
      assertEquals(expected, remaining.getTextSize(), .01f);
      assertEquals(expected, percent.getTextSize(), .01f);
      decor.dispose();
    }
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void oversizedEstimateYieldsToIconsAndReturnsWhenSpaceAllows() {
    ShadeDecor decor = new ShadeDecor(new FrameLayout(app), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(app);
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    TextView date = (TextView) row.getChildAt(1);
    LinearLayout details = (LinearLayout) row.getChildAt(2);
    TextView estimate = (TextView) row.getChildAt(3);
    assertEquals(11.5f * 14f / 13f * app.getResources().getDisplayMetrics().density, estimate.getTextSize(), .01f);
    assertEquals(date.getTypeface(), estimate.getTypeface());
    assertEquals(date.getLetterSpacing(), estimate.getLetterSpacing(), 0f);
    details.addView(new View(app), 96, 22);
    date.setText("12月27日(日)");
    estimate.setText("18:45 まで");
    estimate.setVisibility(View.VISIBLE);
    decor.expansion(1f);
    View indicator = new View(app);
    details.addView(indicator, 0, 22);
    int[] widths = {960, 960, 960, 960, 240, 960};
    int estimateWidth = 0;
    for (int i = 0; i < widths.length; i++) {
      int width = widths[i];
      // Cover the old 720px indicator case and then leave too little room
      // even for the estimate alone, independent of the test font's metrics.
      indicator.getLayoutParams().width = i == 1 ? 720 : i == 2 ? 960 - 96 - estimateWidth : 0;
      indicator.requestLayout();
      host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(decor.expandedHeight(), View.MeasureSpec.EXACTLY));
      host.layout(0, 0, width, decor.expandedHeight());
      if (i == 0) {
        estimateWidth = estimate.getWidth();
        assertTrue(estimateWidth > 0);
      }
      int space = width - row.getPaddingLeft() - row.getPaddingRight() - details.getWidth()
          - ((LinearLayout.LayoutParams) date.getLayoutParams()).rightMargin;
      assertEquals(space >= estimateWidth ? estimateWidth : 0, estimate.getWidth());
      if (i == 2) assertEquals(0, estimate.getWidth());
      assertTrue(details.getWidth() >= 96);
      if (date.getVisibility() == View.VISIBLE) assertEquals(0, date.getLayout().getEllipsisCount(0));
    }
    decor.dispose();
  }
}
