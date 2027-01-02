package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.util.List;

/** An existing LSPosed grant alone tells us nothing about a pending restart.
 * Keep outstanding work by package, so restarting both Settings hosts also
 * satisfies App info. A device reboot starts all hosts with the new scope. */
final class HostRestarts {
  static final String PREFS = "pending_host_restarts";
  private final List<String> hosts;
  private final SharedPreferences pending;
  private final int boot;

  HostRestarts(Context context, List<String> hosts) {
    this.hosts = hosts;
    pending = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
  }

  // Record missing packages before leaving for LSPosed. An approval can arrive
  // on resume or after the app was killed. Only a granted scope can show a button.
  void observe(List<String> granted) {
    for (String host : hosts) {
      if (!granted.contains(host)) mark(host);
    }
  }

  private void mark(String host) {
    if (pending.getInt(host, -2) != boot) pending.edit().putInt(host, boot).apply();
  }

  // A pre-existing launcher grant may still be running an older shortcut factory.
  // Track each newly enabled shortcut separately from actual scope changes.
  private static final List<String> SHORTCUTS =
      List.of(CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT);

  void shortcutChanged(String key, boolean enabled) {
    if (!hosts.contains(LauncherIconRefresh.PACKAGE) || !SHORTCUTS.contains(key)) return;
    if (enabled) mark(key);
    else pending.edit().remove(key).apply();
  }

  boolean needed() {
    if (hosts.contains(LauncherIconRefresh.PACKAGE))
      for (String key : SHORTCUTS) if (pending.getInt(key, -2) == boot) return true;
    for (String host : hosts) if (pending.getInt(host, -2) == boot) return true;
    return false;
  }

  void started() {
    for (String host : hosts) mark(host);
  }

  void applied() {
    var edit = pending.edit();
    ScopeUpdates.applied(edit, hosts);
    for (String host : hosts) edit.remove(host);
    if (hosts.contains(LauncherIconRefresh.PACKAGE))
      for (String key : SHORTCUTS) edit.remove(key);
    edit.apply();
  }
}
