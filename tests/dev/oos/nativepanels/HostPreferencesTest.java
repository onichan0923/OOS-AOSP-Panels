package dev.oos.nativepanels;

import static dev.oos.nativepanels.CombinedQsSettings.*;
import static org.junit.Assert.*;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.function.Supplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class HostPreferencesTest {
  private final Context app = RuntimeEnvironment.getApplication();
  private final SharedPreferences remote = app.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
  private final Context offline = new ContextWrapper(app) {
    @Override public ContentResolver getContentResolver() {
      throw new AssertionError("A synced host must not try to wake the module");
    }
  };

  static XposedInterface framework(long properties, Supplier<SharedPreferences> prefs) {
    return (XposedInterface) Proxy.newProxyInstance(XposedInterface.class.getClassLoader(),
        new Class<?>[]{XposedInterface.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getFrameworkProperties" -> properties;
          case "getRemotePreferences" -> {
            assertEquals(REMOTE_GROUP, args[0]);
            yield prefs.get();
          }
          default -> throw new AssertionError(method);
        });
  }

  @Test public void newScreenshotWindowsSeeAllThreeOptionsWithoutStartingTheApp() {
    XposedInterface framework = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    remote.edit().putBoolean(SCREENSHOT, true).putBoolean(HIDE_MIND_SPACE, true)
        .putBoolean(SHOW_DELETE, false).commit();
    Bundle first = ScreenshotPreview.settings(framework, offline);
    assertTrue(first.getBoolean(SCREENSHOT));
    assertTrue(first.getBoolean(HIDE_MIND_SPACE));
    assertFalse(first.getBoolean(SHOW_DELETE, true));
    remote.edit().putBoolean(SCREENSHOT, false).putBoolean(HIDE_MIND_SPACE, false)
        .putBoolean(SHOW_DELETE, true).commit();
    Bundle next = ScreenshotPreview.settings(framework, offline);
    assertFalse(next.getBoolean(SCREENSHOT, true));
    assertFalse(next.getBoolean(HIDE_MIND_SPACE, true));
    assertTrue(next.getBoolean(SHOW_DELETE));
    assertTrue(first.getBoolean(SCREENSHOT));
  }

  @Test public void onlyKnownGallerySharesUseScreenshotsChooserWhenShareStylingIsOn() {
    XposedInterface framework = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    Intent gallery = new Intent("oplus.intent.action.SCREENSHOT_GALLERY_SHARE").setPackage("com.coloros.gallery3d");
    Intent legacy = new Intent("oplus.intent.action.GALLERY_SHARE").setPackage("com.coloros.gallery3d");
    remote.edit().putBoolean(SCREENSHOT, true).putBoolean(SHARE_SHEET, false).commit();
    assertSame(gallery, ScreenshotShare.select(framework, offline, gallery));
    remote.edit().putBoolean(SHARE_SHEET, true).commit();
    assertNull(ScreenshotShare.select(framework, offline, gallery));
    assertNull(ScreenshotShare.select(framework, offline, legacy));
    Intent other = new Intent(gallery).setPackage("other.gallery");
    assertSame(other, ScreenshotShare.select(framework, offline, other));
    Intent edit = new Intent(Intent.ACTION_EDIT).setPackage("com.coloros.gallery3d");
    assertSame(edit, ScreenshotShare.select(framework, offline, edit));
    assertTrue(setEnabled(app, SHARE_SHEET, true));
    assertNull(ScreenshotShare.select(null, app, gallery));
    assertTrue(setEnabled(app, SHARE_SHEET, false));
    assertSame(gallery, ScreenshotShare.select(null, app, gallery));
  }

  @Test public void lockScreenUsesOneExplicitStartupChoiceWithoutWakingTheApp() throws Exception {
    XposedInterface framework = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    assertFalse(bouncer.readRemoteChoice(framework));
    assertNull(bouncer.choice());
    remote.edit().putBoolean(AOSP_CREDENTIAL_BOUNCER, false).commit();
    assertTrue(bouncer.readRemoteChoice(framework));
    bouncer.install(); // No reflection or hooks when disabled.
    remote.edit().putBoolean(AOSP_CREDENTIAL_BOUNCER, true).commit();
    assertTrue(bouncer.readRemoteChoice(framework));
    assertFalse(bouncer.readEnabled(offline));
    var restarted = new AospCredentialBouncer(null);
    assertTrue(restarted.readRemoteChoice(framework));
    assertTrue(restarted.readEnabled(offline));
  }

  @Test public void remoteOffAndOnBypassProviderAndUpdateSystemUiCache() {
    XposedInterface framework = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    for (boolean enabled : new boolean[]{true, false}) {
      remote.edit().putBoolean(PERMISSION_DIALOG, enabled).putBoolean(BLUETOOTH_DETAILS, enabled)
          .putBoolean(QUERY, enabled).putBoolean(HOME_BATTERY, !enabled).commit();
      assertEquals(enabled, PermissionDialogSettings.readEnabled(framework, offline));
      assertEquals(enabled, BluetoothDetailsSettings.readEnabled(framework, offline));
      var qs = SystemUiStartupSettings.read(framework, offline, QUERY);
      assertEquals(enabled, qs.enabled());
      assertEquals("LSPosed", qs.source());
      assertEquals(!enabled, SystemUiStartupSettings.read(framework, offline, HOME_BATTERY).enabled());
      assertEquals(enabled, SystemUiStartupSettings.read(offline, QUERY, () -> null).enabled());
      assertEquals(!enabled, SystemUiStartupSettings.read(offline, HOME_BATTERY, () -> null).enabled());
    }
  }

  @Test public void unsupportedUninitializedAndBrokenFrameworksKeepLegacySettings() {
    assertTrue(setEnabled(app, SCREENSHOT, true));
    assertTrue(setEnabled(app, SHOW_DELETE, true));
    assertTrue(setEnabled(app, PERMISSION_DIALOG, true));
    XposedInterface unsupported = framework(XposedInterface.PROP_CAP_SYSTEM,
        () -> { throw new AssertionError("Unsupported framework"); });
    XposedInterface empty = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    XposedInterface broken = framework(XposedInterface.PROP_CAP_REMOTE,
        () -> { throw new UnsupportedOperationException(); });
    for (var framework : new XposedInterface[]{unsupported, empty, broken}) {
      assertTrue(ScreenshotPreview.settings(framework, app).getBoolean(SCREENSHOT));
      assertTrue(PermissionDialogSettings.readEnabled(framework, app));
    }
    remote.edit().putBoolean(SCREENSHOT, false).putBoolean(SHOW_DELETE, false)
        .putString(PERMISSION_DIALOG, "invalid").commit();
    Bundle fallback = ScreenshotPreview.settings(empty, app);
    assertTrue(fallback.getBoolean(SCREENSHOT));
    assertTrue(fallback.getBoolean(SHOW_DELETE));
    assertTrue(PermissionDialogSettings.readEnabled(empty, app));
  }

  @Test public void systemUiCanStartBeforeMigrationAndUsesRemoteOffAfterMigration() {
    XposedInterface framework = framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    Context noProvider = new ContextWrapper(app) {
      @Override public ContentResolver getContentResolver() {
        throw new IllegalArgumentException("Unknown authority " + AUTHORITY);
      }
    };
    assertTrue(setEnabled(app, QUERY, true));
    var first = SystemUiStartupSettings.read(framework, app, QUERY);
    assertTrue(first.enabled());
    assertEquals("provider", first.source());
    var cached = SystemUiStartupSettings.read(framework, noProvider, QUERY);
    assertTrue(cached.enabled());
    assertTrue(cached.source().startsWith("SystemUI cache"));
    remote.edit().putBoolean(QUERY, false).commit();
    assertFalse(SystemUiStartupSettings.read(framework, app, QUERY).enabled());
    assertFalse(SystemUiStartupSettings.read(null, noProvider, QUERY).enabled());
  }
}
