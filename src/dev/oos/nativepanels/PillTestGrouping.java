package dev.oos.nativepanels;

import android.app.Notification;
import android.service.notification.StatusBarNotification;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Keep test cards separate even when Android 17 force-groups singleton groups after posting. */
final class PillTestGrouping {
  private static final String CHANNEL = Protocol.PILL_TEST_CHANNEL;

  static void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> force = runtime.type("com.oplus.systemui.notification.data.forcegroup.OplusNotificationForceGroupExImpl");
    String pkg = "com.android.systemui.statusbar.notification.collection.";
    Class<?> entry = runtime.type(pkg + "NotificationEntry");
    Field sbn = Reflect.field(entry, "mSbn");
    Method filter = runtime.type(pkg + "ShadeListBuilder").getDeclaredMethod("applyFilters", entry, long.class, List.class);
    Method key = force.getDeclaredMethod("getGroupKey", StatusBarNotification.class);
    if (key.getReturnType() != String.class || filter.getReturnType() != boolean.class
        || sbn.getType() != StatusBarNotification.class) return;
    // Only change the list builder's key. Do not write into rankings or posted notifications.
    runtime.module.hook(key).setId("native-panels:pill-test-key")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          String original = (String) chain.proceed();
          return groupKey((StatusBarNotification) chain.getArg(0), original);
        });
    // An automatic summary would otherwise become an extra, empty card.
    runtime.module.hook(filter).setId("native-panels:pill-test-summary")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain ->
            (boolean) chain.proceed() || isTestSummary((StatusBarNotification) sbn.get(chain.getArg(0))));
  }

  private static boolean testChannel(StatusBarNotification posted) {
    return posted != null && BuildConfig.APPLICATION_ID.equals(posted.getPackageName())
        && CHANNEL.equals(posted.getNotification().getChannelId());
  }

  static boolean isTestSummary(StatusBarNotification posted) {
    return testChannel(posted) && (posted.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
  }

  static String groupKey(StatusBarNotification posted, String original) {
    if (!testChannel(posted) || !CHANNEL.equals(posted.getTag()) || isTestSummary(posted)) return original;
    return BuildConfig.APPLICATION_ID + ":test:" + posted.getKey();
  }
}
