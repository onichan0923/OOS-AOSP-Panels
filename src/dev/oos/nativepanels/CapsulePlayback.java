package dev.oos.nativepanels;

import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.util.ArrayList;

/** Read the state OOS publishes for this lock-screen player, including buffering transitions. */
final class CapsulePlayback {
  private Field instance, notification, legacyPlaying;

  CapsulePlayback(PanelRuntime runtime) {
    try {
      Class<?> controller = runtime.type("com.oplus.systemui.media.seedling.livealert.MediaLiveAlertController");
      instance = Reflect.field(controller, "instance");
      notification = Reflect.field(controller, "sbn");
    } catch (ReflectiveOperationException | LinkageError unavailable) { /* Older media service. */ }
    try {
      legacyPlaying = Reflect.field(runtime.type("com.oplus.systemui.seedlingservice.mediaControl.MediaControlTip"),
          "isStatusBarPlaying");
    } catch (ReflectiveOperationException | LinkageError unavailable) { /* Live alerts only. */ }
  }

  boolean playing(Bundle extras, String pkg) {
    try {
      Boolean active = state(extras, pkg);
      if (active != null) return active;
      Object host = notification == null ? null : instance.get(null);
      if (host != null && notification.get(host) instanceof StatusBarNotification posted) {
        active = state(posted.getNotification().extras, pkg);
        if (active != null) return active;
      }
      return legacyPlaying != null && legacyPlaying.getBoolean(null);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
  }

  static Boolean state(Bundle extras, String pkg) {
    if (extras == null) return null;
    Boolean direct = player(extras, null);
    if (direct != null) return direct;
    Bundle media = extras.getBundle("oplus.mediaData");
    if (media == null) return null;
    ArrayList<Bundle> players = media.getParcelableArrayList("playerArr", Bundle.class);
    if (players == null || players.isEmpty()) return null;
    // The mini-card index is a position in the stack, not a player index.
    boolean match = players.size() > 1 && pkg != null && !Protocol.TARGET.equals(pkg) && !pkg.isEmpty();
    for (int i = 0; i < players.size(); i++) {
      Boolean state = player(players.get(i), match ? pkg : null);
      if (state != null) return state;
    }
    return null;
  }

  private static Boolean player(Bundle player, String pkg) {
    if (player == null) return null;
    Bundle card = player.getBundle("oplus.livealert.card");
    Bundle primary = card == null ? null : card.getBundle("primaryData");
    if (pkg != null && (primary == null || !pkg.equals(primary.getString("pkg")))) return null;
    if (primary == null || !primary.containsKey("active")) {
      Bundle capsule = player.getBundle("oplus.livealert.capsule");
      primary = capsule == null ? null : capsule.getBundle("primaryData");
    }
    return primary != null && primary.containsKey("active") ? primary.getBoolean("active") : null;
  }
}
