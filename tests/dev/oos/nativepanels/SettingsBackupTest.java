package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SettingsBackupTest {
  private final Context app = RuntimeEnvironment.getApplication();

  private String document() throws Exception {
    CombinedQsSettings.settings(app).edit().putBoolean(CombinedQsSettings.QUERY, true)
        .putBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true)
        .putString(CombinedQsSettings.LAUNCHER_SHAPE, "CIRCLE")
        .putString("diagnostics", "private test data").commit();
    var editor = CombinedQsSettings.settings(app).edit();
    for (String key : Protocol.KEYS) editor.putBoolean(key, "privacy".equals(key));
    editor.putBoolean("extra", true).commit();
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    SettingsBackup.write(SettingsBackup.capture(app), output);
    return output.toString("UTF-8");
  }

  private boolean saveLocal(Bundle copy) throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      return SettingsBackup.saveLocal(app, copy, restore(host, SettingsBackup.systemUi(copy)).values());
    }
  }

  private static Bundle parse(String json) throws IOException {
    return SettingsBackup.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
  }

  @Test public void exportsOnlyUserPreferencesAndRestoresBothStores() throws Exception {
    String json = document();
    assertFalse(json.contains("diagnostics"));
    assertFalse(json.contains("extra"));
    Bundle restored = parse(json);
    assertEquals(Protocol.KEYS.length + SettingsPublisher.KEYS.size() + 1, restored.size());
    assertTrue(restored.getBoolean("privacy"));
    CombinedQsSettings.settings(app).edit().remove(CombinedQsSettings.QUERY)
        .remove(CombinedQsSettings.LAUNCHER_SHAPE).commit();
    assertTrue(saveLocal(restored));
    assertEquals(LauncherIconShape.CIRCLE, LauncherIconShape.read(app));
    assertTrue(CombinedQsSettings.enabled(app));
    assertEquals("private test data", CombinedQsSettings.settings(app).getString("diagnostics", null));
    try (var host = new TestSystemUiReceiver()) {
      var ime = new ImeMenuStyle(app.getContentResolver(), host.preferences, app::getString);
      Reflect.field(PanelRuntime.class, "imeMenu").set(host.runtime, ime);
      Bundle copy = SettingsBackup.systemUi(restored);
      assertEquals(Protocol.KEYS.length, copy.size());
      assertFalse(copy.containsKey(CombinedQsSettings.QUERY));
      RuntimeReply result = restore(host, copy);
      assertEquals(1, result.code());
      assertTrue(host.preferences.getBoolean("privacy", false));
      assertTrue(result.values().getBundle(Protocol.EFFECTIVE).getBoolean("privacy"));
      copy.putBoolean("media", true);
      RuntimeReply partial = restore(host, copy);
      assertEquals(Protocol.PARTIAL, partial.code());
      assertFalse(host.preferences.getBoolean("media", false));
      restored.putBoolean("media", true);
      assertTrue(SettingsBackup.saveLocal(app, restored, partial.values()));
      assertFalse(SettingsBackup.capture(app).getBoolean("media"));
      assertTrue(SettingsBackup.capture(app).getBoolean("privacy"));
      copy.putBoolean("privacy", false);
      copy.putString("media", "true");
      assertEquals(-1, restore(host, copy).code());
      assertTrue(host.preferences.getBoolean("privacy", false));
    }
  }

  private RuntimeReply restore(TestSystemUiReceiver host, Bundle copy) {
    return host.runtime.handleCommand(new Intent().putExtra("command", Protocol.RESTORE)
        .putExtra(Protocol.RESTORE, copy));
  }

  @Test public void bubblesAndWidgetsAreOptInForExistingInstallsAndBackups() throws Exception {
    String json = document();
    for (String key : new String[]{CombinedQsSettings.LOCK_WIDGETS, CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT}) {
      String entry = "\"" + key + "\": false,";
      assertTrue(json.contains(entry));
      assertFalse(parse(json.replace(entry, "")).getBoolean(key, true));
      assertTrue(parse(json.replace(entry, entry.replace("false", "true"))).getBoolean(key));
    }
  }

  @Test public void earlierBackupsKeepNativeCapsuleTextAndNewBackupsRestoreTheChoice() throws Exception {
    String json = document();
    String entry = "\"" + Protocol.LOCK_CAPSULE_TEXT + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(Protocol.LOCK_CAPSULE_TEXT, true));
    Bundle enabled = parse(json.replace(entry, entry.replace("false", "true")));
    assertTrue(SettingsBackup.systemUi(enabled).getBoolean(Protocol.LOCK_CAPSULE_TEXT));
  }

  @Test public void mediaMyfcIsOffForOldBackupsAndRetainedWhileThePlayerOptionIsOff() throws Exception {
    String json = document();
    String entry = "\"" + Protocol.MEDIA_OUTPUT_MYFC + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(Protocol.MEDIA_OUTPUT_MYFC, true));
    Bundle enabled = parse(json.replace(entry, entry.replace("false", "true")));
    try (var host = new TestSystemUiReceiver()) {
      var ime = new ImeMenuStyle(app.getContentResolver(), host.preferences, app::getString);
      Reflect.field(PanelRuntime.class, "imeMenu").set(host.runtime, ime);
      assertEquals(1, restore(host, SettingsBackup.systemUi(enabled)).code());
      assertTrue(host.preferences.getBoolean(Protocol.MEDIA_OUTPUT_MYFC, false));
      assertFalse(host.runtime.enabled(Protocol.MEDIA_OUTPUT_MYFC));
    }
  }

  @Test public void oplusFeedbackIsOptInAndRestoresAsOneSetting() throws Exception {
    String json = document();
    String entry = "\"" + Protocol.OPLUS_HAPTICS + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(Protocol.OPLUS_HAPTICS, true));
    Bundle enabled = parse(json.replace(entry, entry.replace("false", "true")));
    assertTrue(SettingsBackup.systemUi(enabled).getBoolean(Protocol.OPLUS_HAPTICS));
  }

  @Test public void oldBackupsLeaveCredentialScreenDisabled() throws Exception {
    String json = document();
    String key = CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER;
    String entry = "\"" + key + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(key, true));
    assertTrue(parse(json.replace(entry, entry.replace("false", "true"))).getBoolean(key));
  }

  @Test public void autoConfirmIsOptInForOldBackupsAndRoundTripsWithoutThePinLength() throws Exception {
    String json = document();
    String entry = "\"" + Protocol.PIN_AUTO_CONFIRM + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(Protocol.PIN_AUTO_CONFIRM, true));
    Bundle enabled = parse(json.replace(entry, entry.replace("false", "true")));
    assertTrue(SettingsBackup.systemUi(enabled).getBoolean(Protocol.PIN_AUTO_CONFIRM));
    assertFalse(json.contains("pin_length"));
  }

  @Test public void optionalAppActionsAreOptInAndNotSystemUiPreferences() throws Exception {
    checkOptionalKey(CombinedQsSettings.SHARE_SHEET);
    checkOptionalKey(AppInfoOpenSettingsProvider.KEY);
    checkOptionalKey(VpnSuggestionHook.KEY);
  }

  private void checkOptionalKey(String key) throws Exception {
    String json = document();
    String entry = "\"" + key + "\": false,";
    assertTrue(json.contains(entry));
    Bundle old = parse(json.replace(entry, ""));
    assertFalse(old.getBoolean(key, true));
    Bundle restored = parse(json.replace(entry, entry.replace("false", "true")));
    assertTrue(restored.getBoolean(key));
    assertFalse(SettingsBackup.systemUi(restored).containsKey(key));
  }

  @Test public void legacyCardPreferenceIsIgnoredWithoutLosingOtherSettings() throws Exception {
    String json = document();
    assertFalse(Protocol.isFeature("notification_cards"));
    assertFalse(json.contains("notification_cards"));
    String old = json.replace("{", "{\"notification_cards\":true,");
    Bundle restored = parse(old);
    assertFalse(restored.containsKey("notification_cards"));
    assertTrue(restored.getBoolean("privacy"));
    assertEquals("CIRCLE", restored.getString(CombinedQsSettings.LAUNCHER_SHAPE));
    assertThrows(IOException.class, () -> parse(old.replace("{", "{\"notification_cards\":false,")));
    assertThrows(IOException.class, () -> parse(old.replace("notification_cards\":true", "notification_cards\":123")));
  }

  @Test public void onlyAnExplicitHidePreferenceSuppressesTheBatteryEstimate() throws Exception {
    String json = document();
    String entry = "\"" + Protocol.QS_HIDE_ESTIMATE + "\": false,";
    assertTrue(json.contains(entry));
    assertFalse(parse(json.replace(entry, "")).getBoolean(Protocol.QS_HIDE_ESTIMATE, true));
    Bundle enabled = parse(json.replace(entry, entry.replace("false", "true")));
    assertTrue(SettingsBackup.systemUi(enabled).getBoolean(Protocol.QS_HIDE_ESTIMATE));
  }

  @Test public void retiredEstimatePreferenceIsAcceptedButNeverRestoredOrExported() throws Exception {
    String json = document();
    String key = "qs_battery_estimate";
    assertFalse(Protocol.isFeature(key));
    assertFalse(json.contains(key));
    String old = json.replace("{", "{\"qs_battery_estimate\":false,");
    for (String backup : new String[]{old, old.replace("estimate\":false", "estimate\":true")}) {
      Bundle restored = parse(backup);
      assertFalse(restored.containsKey(key));
      assertFalse(SettingsBackup.systemUi(restored).containsKey(key));
      assertTrue(restored.getBoolean("privacy"));
    }
    assertThrows(IOException.class, () -> parse(old.replace("{", "{\"qs_battery_estimate\":true,")));
    assertThrows(IOException.class, () -> parse(old.replace("estimate\":false", "estimate\":123")));
  }

  @Test public void oldShapesIncludePresetsAndNewBackupsRetainAnOptOut() throws Exception {
    String key = CombinedQsSettings.LAUNCHER_PRESETS;
    String json = document();
    String old = json.replace("\"" + key + "\": true,", "");
    assertNotEquals(json, old);
    assertTrue(parse(old).getBoolean(key));
    assertTrue(CombinedQsSettings.setEnabled(app, key, false));
    Bundle saved = parse(document());
    assertTrue(saveLocal(parse(old)));
    assertTrue(CombinedQsSettings.enabled(app, key));
    assertTrue(saveLocal(saved));
    assertFalse(CombinedQsSettings.enabled(app, key));
    assertEquals(LauncherIconShape.CIRCLE, LauncherIconShape.read(app));
  }

  @Test public void oldBackupNeverGrantsFrameworkMaskAndNewBackupCanRestoreIt() throws Exception {
    String json = document();
    String key = CombinedQsSettings.SYSTEM_ICON_MASK;
    String old = json.replace("\"" + key + "\": false,", "");
    assertNotEquals(json, old);
    assertFalse(parse(old).getBoolean(key, true));
    assertTrue(CombinedQsSettings.setEnabled(app, key, true));
    assertTrue(parse(document()).getBoolean(key));
    assertTrue(saveLocal(parse(old)));
    assertFalse(CombinedQsSettings.enabled(app, key));
    assertEquals(LauncherIconShape.CIRCLE, LauncherIconShape.read(app));
  }

  @Test public void rejectsInvalidBackupsBeforeOverwritingAnything() throws Exception {
    String json = document();
    for (String broken : new String[]{"{}", json + "{}", json.replace("CIRCLE", "TRIANGLE"),
        json.replace("-v1", "-v9"), json.replace("privacy", "unrecognized"),
        json.replace("true", "\"true\""), json.replace("{", "{\"privacy\":false,"),
        json.replace("{", "{\"format\":\"shirasagi-settings-v1\","), " ".repeat(65536) + json})
      assertThrows(IOException.class, () -> parse(broken));
    assertTrue(CombinedQsSettings.enabled(app));
  }

  @Test public void footerRequiresCombinedQsAndACompleteNativeLayout() {
    View history = new View(app), clear = new View(app), settings = new View(app);
    assertTrue(NotificationFooter.useNative(true, false, history, clear, settings));
    assertFalse(NotificationFooter.useNative(false, false, history, clear, settings));
    assertFalse(NotificationFooter.useNative(true, true, history, clear, settings));
    assertFalse(NotificationFooter.useNative(true, null, history, clear, settings));
    assertFalse(NotificationFooter.useNative(true, false, null, clear, settings));
    assertFalse(NotificationFooter.useNative(true, false, history, null, settings));
    assertFalse(NotificationFooter.useNative(true, false, history, clear, null));
  }
}
