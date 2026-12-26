package dev.oos.nativepanels;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import com.google.android.material.snackbar.Snackbar;

/** One ordinary, dismissible notification per tap. Rotate icons to make the pill easy to check. */
final class PillTestNotification {
  private static final String CHANNEL = Protocol.PILL_TEST_CHANNEL;
  private static final int[] ICONS = {R.drawable.ic_channels, R.drawable.ic_clock,
      R.drawable.ic_wifi, R.drawable.ic_audio, R.drawable.ic_bluetooth, R.drawable.ic_flashlight};

  static void send(Activity activity, View anchor) {
    NotificationManager manager = activity.getSystemService(NotificationManager.class);
    try {
      if (!manager.areNotificationsEnabled()) {
        blocked(activity, anchor, false);
        return;
      }
      NotificationChannel channel = new NotificationChannel(CHANNEL,
          activity.getString(R.string.pill_test_channel), NotificationManager.IMPORTANCE_DEFAULT);
      channel.setSound(null, null);
      channel.enableVibration(false);
      manager.createNotificationChannel(channel);
      NotificationChannel current = manager.getNotificationChannel(CHANNEL);
      if (current == null || current.getImportance() == NotificationManager.IMPORTANCE_NONE) {
        blocked(activity, anchor, true);
        return;
      }
      var prefs = activity.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE);
      int id = 1 + prefs.getInt("last", 0) % Integer.MAX_VALUE;
      Notification test = new Notification.Builder(activity, CHANNEL)
          .setSmallIcon(ICONS[(id - 1) % ICONS.length])
          .setContentTitle(activity.getString(R.string.pill_test_title, id))
          .setContentText(activity.getString(R.string.lock_overflow))
          .setVisibility(Notification.VISIBILITY_PUBLIC)
          .setGroup(CHANNEL + "." + id)
          .build();
      manager.notify(CHANNEL, id, test);
      prefs.edit().putInt("last", id).apply();
    } catch (SecurityException denied) {
      blocked(activity, anchor, false);
    }
  }

  static void blocked(Activity activity, View anchor, boolean channelOnly) {
    Snackbar.make(anchor, R.string.pill_test_blocked, Snackbar.LENGTH_LONG)
        .setAction(R.string.pill_test_settings, v -> {
          Intent settings = new Intent(channelOnly ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
              : Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
          if (channelOnly) settings.putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL);
          if (settings.resolveActivity(activity.getPackageManager()) != null) activity.startActivity(settings);
        }).show();
  }
}
