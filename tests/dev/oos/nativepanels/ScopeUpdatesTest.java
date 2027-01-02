package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.provider.Settings;
import dev.oos.nativepanels.RootRestart.Host;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ScopeUpdatesTest {
  private final Context app = RuntimeEnvironment.getApplication();

  static Set<Host> pending(ScopeUpdates revisions, List<String> grants, PermissionControllerHost permission) {
    var result = EnumSet.noneOf(Host.class);
    revisions.collectPending(result, () -> grants, permission);
    return result;
  }

  private void stale(Host host, String key) {
    app.getSharedPreferences(HostRestarts.PREFS, 0).edit()
        .putString("revision." + host.process + "." + key, "older").apply();
  }

  @Test public void onlyChangedEnabledAndGrantedFeaturesCount() {
    var revisions = new ScopeUpdates(app);
    var grants = List.of(Host.LAUNCHER.process, Host.SCREENSHOT.process, "system");
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.APP_BUBBLES, true);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.SCREENSHOT, true);
    assertTrue(pending(revisions, grants, null).isEmpty());
    stale(Host.LAUNCHER, CombinedQsSettings.WIDGET_EDIT);
    assertTrue(pending(revisions, grants, null).isEmpty());
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.WIDGET_EDIT, true);
    assertTrue(pending(revisions, List.of(), null).isEmpty());
    assertEquals(Set.of(Host.LAUNCHER), pending(revisions, grants, null));
    stale(Host.SCREENSHOT, CombinedQsSettings.SCREENSHOT);
    assertEquals(Set.of(Host.LAUNCHER, Host.SCREENSHOT), pending(new ScopeUpdates(app), grants, null));
    revisions.applied(List.of(Host.SCREENSHOT.process));
    assertEquals(Set.of(Host.LAUNCHER), pending(revisions, grants, null));
    new HostRestarts(app, List.of(Host.LAUNCHER.process)).applied();
    assertTrue(pending(new ScopeUpdates(app), grants, null).isEmpty());
  }

  @Test public void combinedSettingsAndOnlyTheInstalledPermissionControllerAreIncluded() {
    var revisions = new ScopeUpdates(app);
    var grants = List.of(Host.SETTINGS.process, Host.WIRELESS.process,
        Host.GOOGLE_PERMISSION.process, Host.ANDROID_PERMISSION.process);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.BLUETOOTH_DETAILS, true);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.PERMISSION_DIALOG, true);
    for (var feature : ScopeUpdates.FEATURES) stale(feature.host(), feature.setting());
    var hosts = pending(revisions, grants, PermissionControllerHost.ANDROID);
    assertEquals(Set.of(Host.SETTINGS, Host.WIRELESS, Host.ANDROID_PERMISSION), hosts);
    assertEquals(app.getString(R.string.scope_settings) + "\n" + app.getString(R.string.scope_permission),
        RestartDialog.pendingNames(app, hosts));
    revisions.applied(List.of(Host.SETTINGS.process));
    assertEquals(Set.of(Host.WIRELESS), pending(revisions, grants, null));
  }

  @Test public void upgradeFromBeforeFingerprintsKeepsTheEditReminderUntilApplied() throws Exception {
    var info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
    info.lastUpdateTime = System.currentTimeMillis();
    org.robolectric.Shadows.shadowOf(app.getPackageManager()).installPackage(info);
    app.getSharedPreferences("update_restart_prompt", 0).edit()
        .putString("seen_system_ui_revision", "old").apply();
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.WIDGET_EDIT, true);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.SCREENSHOT, true);
    var grants = List.of(Host.LAUNCHER.process, Host.SCREENSHOT.process);
    assertEquals(Set.of(Host.LAUNCHER), pending(new ScopeUpdates(app), grants, null));
    var reopened = new ScopeUpdates(app);
    assertEquals(Set.of(Host.LAUNCHER), pending(reopened, grants, null));
    reopened.applied(List.of(Host.LAUNCHER.process));
    assertTrue(pending(new ScopeUpdates(app), grants, null).isEmpty());
  }

  @Test public void setupRemindersAreMergedAndRevokedScopesAreDropped() {
    var revisions = new ScopeUpdates(app);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.WIDGET_EDIT, true);
    stale(Host.LAUNCHER, CombinedQsSettings.WIDGET_EDIT);
    var hosts = EnumSet.of(Host.SCREENSHOT, Host.SHARE);
    revisions.collectPending(hosts, () -> List.of(Host.LAUNCHER.process, Host.SHARE.process), null);
    assertEquals(Set.of(Host.LAUNCHER, Host.SHARE), hosts);
  }

  @Test public void aRebootAppliesThePreviouslyInstalledBuild() throws Exception {
    Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 30);
    new ScopeUpdates(app);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.LOCK_WIDGETS, true);
    stale(Host.LAUNCHER, CombinedQsSettings.LOCK_WIDGETS);
    var grants = List.of(Host.LAUNCHER.process);
    assertEquals(Set.of(Host.LAUNCHER), pending(new ScopeUpdates(app), grants, null));
    Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 31);
    assertTrue(pending(new ScopeUpdates(app), grants, null).isEmpty());
  }
}
