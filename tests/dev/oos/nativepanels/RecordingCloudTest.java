package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class RecordingCloudTest {
  private static final long NOW = 1_800_000_000_000L;
  private final Context context = RuntimeEnvironment.getApplication();

  private StatusBarNotification alert(String pkg, String tag, String channel) {
    Notification n = new Notification.Builder(context, channel).build();
    return new StatusBarNotification(pkg, pkg, 10000, tag, 1000, 0, 0, n, android.os.Process.myUserHandle(), NOW);
  }

  @Test public void onlySystemUiRecordingAlertsCanSupplyTheKey() {
    assertTrue(RecordingCloud.recordingAlert(alert(Protocol.TARGET, "ScreenRecord", "live_alert")));
    assertFalse(RecordingCloud.recordingAlert(alert(Protocol.TARGET, "ShareToApp", "live_alert")));
    assertFalse(RecordingCloud.recordingAlert(alert(Protocol.TARGET, "CastToOtherDevice", "live_alert")));
    assertFalse(RecordingCloud.recordingAlert(alert("other", "ScreenRecord", "live_alert")));
    assertFalse(RecordingCloud.recordingAlert(alert(Protocol.TARGET, "ScreenRecord", "screen_record")));
    assertFalse(RecordingCloud.recordingAlert(null));
  }

  @Test public void onlySingleClicksOnTheExactRecordingKeyMatch() {
    String key = alert(Protocol.TARGET, "ScreenRecord", "live_alert").getKey();
    String click = "Click-" + key + "-false";
    assertTrue(RecordingCloud.tapped(click, key));
    assertTrue(RecordingCloud.tapped("Click-" + key + "-true", key));
    assertFalse(RecordingCloud.tapped("Long" + click, key));
    assertFalse(RecordingCloud.tapped("Swipe-" + key + "-false", key));
    assertFalse(RecordingCloud.tapped("Click-" + key + "-other-false", key));
    assertFalse(RecordingCloud.tapped(click, key.replace("ScreenRecord", "ShareToApp")));
    assertFalse(RecordingCloud.tapped(click, null));
    assertFalse(RecordingCloud.tapped(null, key));
  }

  @Test public void countdownConvertsOnlyARelativeDeadlineAndSurvivesRebinding() {
    Notification n = new Notification.Builder(context, "live_alert").setWhen(3000)
        .setUsesChronometer(true).setChronometerCountDown(true).build();
    assertTrue(RecordingCloud.configureClock(n, 3, NOW));
    assertEquals(NOW + 3000, n.when);
    assertTrue(RecordingCloud.configureClock(n, 3, NOW + 800));
    assertEquals(NOW + 3000, n.when);
    assertTrue(n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
    assertFalse(RecordingCloud.configureClock(n, 0, NOW));
  }

  @Test public void capsuleShowsBareSecondsThenReturnsToElapsedTime() {
    Notification n = new Notification.Builder(context, "live_alert").setWhen(NOW + 3000)
        .setUsesChronometer(true).setChronometerCountDown(true).build();
    for (int seconds = 3; seconds > 0; seconds--) {
      assertTrue(RecordingCloud.configureClock(n, seconds, NOW + (3 - seconds) * 1000L));
      assertEquals(Integer.toString(seconds), n.extras.getString("android.shortCriticalText"));
      assertEquals(NOW + 3000, n.when);
    }
    n.extras.putBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false);
    assertTrue(RecordingCloud.configureClock(n, 0, NOW + 3000));
    assertFalse(n.extras.containsKey("android.shortCriticalText"));
    assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER));
    assertEquals(NOW + 3000, n.when);
  }

  @Test public void onlyTheCapsuleUsesTheRedIconThroughoutRecording() throws Exception {
    PanelRuntime runtime = new PanelRuntime(null, getClass().getClassLoader());
    runtime.attach(RuntimeEnvironment.getApplication());
    RecordingCloud cloud = runtime.recordingUi.cloud;
    Icon previous = null;
    for (int seconds : new int[]{3, 2, 1, 0, 0}) {
      Notification n = new Notification.Builder(context, "live_alert")
          .setSmallIcon(R.drawable.ic_screenrecord).setWhen(NOW)
          .setUsesChronometer(true).setChronometerCountDown(seconds > 0).build();
      Icon original = n.getSmallIcon();
      assertTrue(cloud.prepare(n, seconds, R.drawable.ic_screenrecord));
      Icon icon = n.extras.getParcelable("oplus_small_icon", Icon.class);
      assertNotNull(icon);
      assertSame(original, n.getSmallIcon());
      assertFalse(n.extras.containsKey("oplus.shortCriticalTextColor"));
      if (previous != null) assertSame(previous, icon);
      previous = icon;
    }
    Bitmap pixels = ((BitmapDrawable)previous.loadDrawable(context)).getBitmap();
    assertEquals(0xffd93025, pixels.getPixel(pixels.getWidth() / 2, pixels.getHeight() / 2));
    assertEquals(0, pixels.getPixel(0, 0));
  }

  @Test public void timerKeepsItsBaseExpandedTitleAndStopAction() {
    var stop = PendingIntent.getService(context, 0, new Intent("stop"), PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(context, "live_alert").setContentTitle("Recording")
        .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
        .setWhen(NOW - 34000).setUsesChronometer(true).build();
    n.extras.putString("android.shortCriticalText", "Recording");
    n.extras.putString("oplusLiveAlertOptions", "original");
    assertTrue(RecordingCloud.configureClock(n, 0, NOW));
    assertEquals(NOW - 34000, n.when);
    assertFalse(n.extras.containsKey("android.shortCriticalText"));
    assertEquals("Recording", n.extras.getCharSequence(Notification.EXTRA_TITLE));
    assertEquals("original", n.extras.getString("oplusLiveAlertOptions"));
    assertSame(stop, n.actions[0].actionIntent);
    assertFalse(RecordingCloud.configureClock(n, 3, NOW));
  }

  @Test public void missingClockLeavesShortTextIntact() {
    Notification n = new Notification.Builder(context, "live_alert").build();
    n.extras.putString("android.shortCriticalText", "Recording");
    assertFalse(RecordingCloud.configureClock(n, 0, NOW));
    assertEquals("Recording", n.extras.getString("android.shortCriticalText"));
  }

  abstract static class Event {}
  abstract static class Presenter {
    public final void post(Event event) {}
    public final void post(String key) {}
    public final void post(int index) {}
  }
  static class Container {
    Presenter presenter;
    public final void bind(Presenter p) { presenter = p; }
    public final void setController(Presenter p) {}
  }
  static class Ambiguous {
    Presenter presenter;
    public final void a(Presenter p) {}
    public final void b(Presenter p) {}
  }

  @Test public void discoversTheDispatcherWithoutObfuscatedNamesAndRejectsAmbiguousBindings() throws Exception {
    assertEquals(Presenter.class.getDeclaredMethod("post", Event.class), RecordingCloud.dispatcher(Container.class));
    assertThrows(NoSuchMethodException.class, () -> RecordingCloud.dispatcher(Ambiguous.class));
  }
}
