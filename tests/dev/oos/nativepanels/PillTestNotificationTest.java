package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.service.notification.StatusBarNotification;
import android.view.View;
import java.util.HashSet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ja-rJP-w360dp-h800dp-xhdpi")
public class PillTestNotificationTest {
  private final android.app.Application app = RuntimeEnvironment.getApplication();
  private final NotificationManager manager = app.getSystemService(NotificationManager.class);

  @Test public void eachClickPostsOneDistinctCardEvenWhenAndroidOverridesGroups() {
    shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View root = controller.get().getWindow().getDecorView();
      View test = root.findViewWithTag("send_test_notification");
      assertSame(root.findViewWithTag(Protocol.LOCK_OVERFLOW),
          ((View) test.getParent()).findViewWithTag(Protocol.LOCK_OVERFLOW));
      assertEquals(0, manager.getActiveNotifications().length);
      for (int i = 1; i <= 7; i++) {
        assertTrue(test.performClick());
        assertEquals(i, manager.getActiveNotifications().length);
      }
      controller.recreate();
      controller.get().getWindow().getDecorView().findViewWithTag("send_test_notification").performClick();
      var groups = new HashSet<String>();
      var keys = new HashSet<String>();
      var icons = new HashSet<Integer>();
      var titles = new HashSet<CharSequence>();
      for (StatusBarNotification posted : manager.getActiveNotifications()) {
        Notification notification = posted.getNotification();
        assertTrue(posted.isClearable());
        assertFalse(PillTestGrouping.isTestSummary(posted));
        assertTrue(groups.add(notification.getGroup()));
        assertTrue(keys.add(PillTestGrouping.groupKey(posted, "forced")));
        assertTrue(titles.add(notification.extras.getCharSequence(Notification.EXTRA_TITLE)));
        icons.add(notification.getSmallIcon().getResId());
      }
      assertEquals(8, keys.size());
      assertEquals(6, icons.size());
      assertNull(manager.getNotificationChannel(Protocol.PILL_TEST_CHANNEL).getSound());
    }
  }

  @Test public void permissionIsOnlyRequestedOnTapAndDenialDoesNotPost() {
    shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      assertNull(shadowOf(activity).getLastRequestedPermission());
      activity.getWindow().getDecorView().findViewWithTag("send_test_notification").performClick();
      var asked = shadowOf(activity).getLastRequestedPermission();
      assertArrayEquals(new String[]{Manifest.permission.POST_NOTIFICATIONS}, asked.requestedPermissions);
      activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, new int[]{-1});
      assertEquals(0, manager.getActiveNotifications().length);
    }
  }

  @Test public void onlyTestChannelSummariesAreExcluded() {
    for (String pkg : new String[]{BuildConfig.APPLICATION_ID, "com.other"}) {
      for (String channel : new String[]{Protocol.PILL_TEST_CHANNEL, "other"}) {
        Notification summary = new Notification.Builder(app, channel)
            .setGroup("auto").setGroupSummary(true).setSmallIcon(R.drawable.ic_channels).build();
        StatusBarNotification posted = new StatusBarNotification(pkg, pkg, 99, null, 10001, 0, 0,
            summary, android.os.Process.myUserHandle(), 100);
        assertEquals(BuildConfig.APPLICATION_ID.equals(pkg) && Protocol.PILL_TEST_CHANNEL.equals(channel),
            PillTestGrouping.isTestSummary(posted));
        assertEquals("auto", PillTestGrouping.groupKey(posted, "auto"));
      }
    }
  }
}
