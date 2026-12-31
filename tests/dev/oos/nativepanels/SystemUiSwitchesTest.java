package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import com.google.android.material.materialswitch.MaterialSwitch;
import io.github.libxposed.api.XposedInterface;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SystemUiSwitchesTest {
  private final Context app = RuntimeEnvironment.getApplication();
  private final SharedPreferences local = CombinedQsSettings.settings(app);
  private static final String LOCK = Protocol.LOCK_OVERFLOW;

  private Bundle status(TestSystemUiReceiver host) {
    Intent status = new Intent().putExtra("command", "status");
    SystemUiStartupSettings.include(app, status);
    return host.runtime.handleCommand(status).values();
  }

  @Test public void importsOnlyMissingChoicesAndRepairsAnEmptyCacheInBothDirections() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.preferences.edit().putBoolean("channels", true).putBoolean(LOCK, true)
          .putBoolean("media", true).putBoolean(Protocol.PIN_AUTO_CONFIRM, true).commit();
      local.edit().putBoolean("media", false).commit();
      Bundle first = status(host);
      assertTrue(SystemUiSwitches.accept(app, first, "status", null, 1));
      assertTrue(local.getBoolean("channels", false));
      assertTrue(local.getBoolean(LOCK, false));
      assertFalse(host.runtime.enabled("media"));
      assertTrue(local.getBoolean(Protocol.PIN_AUTO_CONFIRM, false));
      assertFalse(host.runtime.enabled(Protocol.PIN_AUTO_CONFIRM));
      assertEquals(SystemUiSwitches.KEYS.length, SystemUiSwitches.snapshot(app).size());
      host.preferences.edit().clear().commit();
      Bundle recovered = status(host);
      assertTrue(recovered.getBoolean("channels"));
      assertTrue(recovered.getBoolean(LOCK));
      assertTrue(CombinedQsSettings.setEnabled(app, LOCK, false));
      assertTrue(SystemUiSwitches.accept(app, recovered, "status", null, 1));
      assertFalse(status(host).getBoolean(LOCK));
      assertFalse(SettingsBackup.capture(app).getBoolean(LOCK));
    }
  }

  @Test public void remoteStartupNeedsNeitherTheAppProcessNorItsProvider() {
    SharedPreferences remote = app.getSharedPreferences("remote", Context.MODE_PRIVATE);
    var edit = remote.edit();
    for (String key : SystemUiSwitches.KEYS) edit.putBoolean(key, !LOCK.equals(key));
    edit.putString("private", "ignore").putBoolean("ime", true).commit();
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    Context offline = new ContextWrapper(app) {
      @Override public ContentResolver getContentResolver() { throw new AssertionError("Unexpected provider call"); }
    };
    Bundle choices = SystemUiSwitches.startup(framework, offline, local);
    assertEquals(SystemUiSwitches.KEYS.length, choices.size());
    assertFalse(choices.containsKey("ime"));
    assertFalse(choices.containsKey("private"));
    assertFalse(choices.getBoolean(LOCK, true));
    assertTrue(choices.getBoolean("channels"));
  }

  @Test public void aStaleRemoteCopyDoesNotUndoAnEditMadeWhileTheServiceWasDisconnected() {
    SharedPreferences remote = app.getSharedPreferences("remote", Context.MODE_PRIVATE);
    SharedPreferences cache = app.getSharedPreferences("cache", Context.MODE_PRIVATE);
    var edit = remote.edit();
    for (String key : SystemUiSwitches.KEYS) edit.putBoolean(key, false);
    edit.commit();
    assertTrue(CombinedQsSettings.setEnabled(app, LOCK, true));
    cache.edit().putBoolean(LOCK, true).commit();
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    assertTrue(SystemUiSwitches.startup(framework, app, cache).getBoolean(LOCK));
  }

  @Test public void providerAndCachePreserveMissingValuesDuringMigration() {
    local.edit().putBoolean(LOCK, false).putBoolean("ime", true).putString("private", "excluded").commit();
    SharedPreferences cache = app.getSharedPreferences("cache", Context.MODE_PRIVATE);
    cache.edit().putBoolean("channels", true).putBoolean(LOCK, true).commit();
    Bundle choices = SystemUiSwitches.startup(null, app, cache);
    assertEquals(1, choices.size());
    assertTrue(SystemUiSwitches.apply(cache, choices));
    assertTrue(cache.getBoolean("channels", false));
    assertFalse(cache.getBoolean(LOCK, true));
    Context unavailable = new ContextWrapper(app) {
      @Override public ContentResolver getContentResolver() { throw new SecurityException(); }
    };
    assertFalse(SystemUiSwitches.apply(cache, SystemUiSwitches.startup(null, unavailable, cache)));
    assertTrue(cache.getBoolean("channels", false));
  }

  @Test public void ignoresAnIncompatibleResponseAndPreservesAnUnreadableIme() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      local.edit().putBoolean("ime", true).commit();
      Bundle state = status(host);
      state.putString(LOCK, "false");
      assertFalse(Protocol.hasLiveState(state));
      SystemUiSwitches.accept(app, state, "status", null, 1);
      assertFalse(local.contains(LOCK));
      SystemUiSwitches.accept(app, status(host), "status", null, 0);
      assertFalse(local.contains(LOCK));
      state = status(host);
      SystemUiSwitches.accept(app, state, "status", null, 1);
      assertTrue(local.getBoolean("ime", false));
      state.getBundle(Protocol.AVAILABLE).putBoolean("ime", true);
      SystemUiSwitches.accept(app, state, "status", null, 1);
      assertFalse(local.getBoolean("ime", true));
    }
  }

  @Test public void rejectedEnableRollsBackOnlyItsOwnSwitch() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      local.edit().putBoolean("channels", true).putBoolean(LOCK, true).commit();
      var reply = host.runtime.handleCommand(new Intent().putExtra("command", "set")
          .putExtra("feature", "channels").putExtra("enabled", true));
      assertEquals(Protocol.UNAVAILABLE, reply.code());
      assertTrue(SystemUiSwitches.accept(app, reply.values(), "set", "channels", reply.code()));
      assertFalse(local.getBoolean("channels", true));
      assertTrue(local.getBoolean(LOCK, false));
    }
  }

  @Test public void aFailureStaysDisabledUntilTheUserRetries() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      local.edit().putBoolean("privacy", true).commit();
      host.preferences.edit().putBoolean("privacy", false).putBoolean(SystemUiSwitches.DISABLED + "privacy", true).commit();
      Bundle failed = status(host);
      assertFalse(failed.getBoolean("privacy"));
      SystemUiSwitches.accept(app, failed, "status", null, 1);
      assertFalse(local.getBoolean("privacy", true));
      CombinedQsSettings.setEnabled(app, "privacy", true);
      assertEquals(1, host.runtime.handleCommand(new Intent().putExtra("command", "set")
          .putExtra("feature", "privacy").putExtra("enabled", true)).code());
      assertTrue(status(host).getBoolean("privacy"));
      assertFalse(host.preferences.contains(SystemUiSwitches.DISABLED + "privacy"));
    }
  }

  @Test public void switchesRemainCheckedWhileSystemUiRestartsAndSurviveCacheLoss() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      host.runtime.channelsHook = true;
      host.runtime.overflow.ready = true;
      controller.setup().visible();
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      for (String key : new String[]{"channels", LOCK}) {
        root.findViewWithTag(key).performClick();
        assertTrue(local.getBoolean(key, false));
        ShadowLooper.idleMainLooper();
      }
      host.preferences.edit().clear().commit();
      controller.recreate();
      ShadowLooper.idleMainLooper();
      for (String key : new String[]{"channels", LOCK}) assertTrue(host.runtime.enabled(key));
    }
    try (var offline = Robolectric.buildActivity(MainActivity.class).setup()) {
      ShadowLooper.idleMainLooper();
      for (String key : new String[]{"channels", LOCK}) {
        MaterialSwitch toggle = offline.get().getWindow().getDecorView().findViewWithTag(key);
        assertTrue(toggle.isChecked());
        assertFalse(toggle.isEnabled());
      }
    }
  }
}
