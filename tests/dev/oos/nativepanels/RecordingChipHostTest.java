package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class RecordingChipHostTest {
  private final Looper main = Looper.getMainLooper();
  private final RecordingChipHost host = new RecordingChipHost(new Handler(main));

  @Test public void countdownBecomesOneClickableTimerUntilRecordingEnds() {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      var row = new LinearLayout(activity.get());
      var slot = new View(activity.get());
      var chip = new View(activity.get());
      row.addView(slot);
      activity.get().setContentView(row);
      Object countdown = new Object(), timer = new Object();
      host.show(row, slot, chip, countdown, false);
      assertFalse(host.replacesAlert(countdown));
      assertSame(chip, host.viewFor(row));
      AtomicInteger clicks = new AtomicInteger();
      chip.setOnClickListener(view -> clicks.incrementAndGet());
      host.show(row, slot, chip, timer, true);
      Shadows.shadowOf(main).idleFor(Duration.ofSeconds(6));
      assertEquals(2, row.getChildCount());
      assertSame(chip, row.getChildAt(0));
      assertEquals(0, clicks.get());
      assertTrue(chip.performClick());
      assertEquals(1, clicks.get());
      assertTrue(host.replacesAlert(timer));
      assertFalse(host.replacesAlert(countdown));
      assertFalse(host.replacesAlert(new Object()));
      row.setVisibility(View.GONE);
      assertFalse(host.replacesAlert(timer));
      host.clear();
      assertFalse(host.showing(timer));
      assertEquals(1, row.getChildCount());
      assertSame(slot, row.getChildAt(0));
    }
  }

  @Test public void anAbandonedCountdownExpires() {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      var row = new LinearLayout(activity.get());
      var slot = new View(activity.get());
      row.addView(slot);
      activity.get().setContentView(row);
      host.show(row, slot, new View(activity.get()), new Object(), false);
      Shadows.shadowOf(main).idleFor(Duration.ofMillis(4500));
      assertEquals(1, row.getChildCount());
      assertSame(slot, row.getChildAt(0));
    }
  }

  @Test public void replacingTheStatusBarDoesNotLoseTheNewTimerOrLeaveAStaleOne() {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      var first = new LinearLayout(activity.get());
      var second = new LinearLayout(activity.get());
      first.addView(new View(activity.get()));
      second.addView(new View(activity.get()));
      Object timer = new Object();
      activity.get().setContentView(first);
      host.show(first, first.getChildAt(0), new View(activity.get()), timer, true);
      activity.get().setContentView(second);
      assertFalse(host.replacesAlert(timer));
      assertNull(host.viewFor(second));
      host.show(second, second.getChildAt(0), new View(activity.get()), timer, true);
      Shadows.shadowOf(main).idle();
      assertEquals(1, first.getChildCount());
      assertTrue(host.replacesAlert(timer));
      activity.get().setContentView(first);
      Shadows.shadowOf(main).idle();
      assertNull(host.viewFor(second));
      assertFalse(host.replacesAlert(timer));
    }
  }
}
