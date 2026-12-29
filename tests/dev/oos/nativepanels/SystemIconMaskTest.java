package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.om.OverlayIdentifier;
import android.content.om.OverlayManagerTransaction;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.View;
import androidx.core.graphics.PathParser;
import com.google.android.material.materialswitch.MaterialSwitch;
import io.github.libxposed.api.XposedInterface;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SystemIconMaskTest {
  private final Context app = RuntimeEnvironment.getApplication();

  @Test public void everyPresetFitsTheFrameworkViewportAndMatchesTheLauncher() {
    assertNull(SystemIconMask.pathData(LauncherIconShape.SYSTEM));
    for (LauncherIconShape shape : LauncherIconShape.values()) {
      if (shape == LauncherIconShape.SYSTEM) continue;
      String data = SystemIconMask.pathData(shape);
      Path parsed = PathParser.createPathFromPathData(data);
      assertTrue(data.endsWith("Z"));
      RectF bounds = new RectF();
      parsed.computeBounds(bounds, true);
      assertEquals(shape.name(), 50, bounds.centerX(), 1);
      assertEquals(shape.name(), 50, bounds.centerY(), 1);
      assertEquals(shape.name(), 100, Math.max(bounds.width(), bounds.height()), 1);
      float[] expected = shape.mask().approximate(.25f);
      float[] actual = parsed.approximate(.25f);
      for (int i = 1; i < expected.length; i += 3) {
        double distance = Double.MAX_VALUE;
        for (int j = 1; j < actual.length; j += 3)
          distance = Math.min(distance, Math.hypot(actual[j] - expected[i] / 1.5,
              actual[j + 1] - expected[i + 1] / 1.5));
        assertTrue(shape + " deviation " + distance, distance < 1.0);
      }
    }
  }

  @Test public void onlyAnEnabledBuiltInPresetCanOverrideTheSystem() {
    String shape = CombinedQsSettings.LAUNCHER_SHAPE;
    String enabled = CombinedQsSettings.SYSTEM_ICON_MASK;
    for (var values : List.of(Map.of(shape, "CIRCLE"), Map.of(enabled, true),
        Map.of(enabled, true, shape, "M0,0L100,100Z"), Map.of(enabled, false, shape, "ARCH"),
        Map.of(enabled, "true", shape, "CIRCLE"), Map.of(enabled, true, shape, "SYSTEM"))) {
      assertSame(LauncherIconShape.SYSTEM, SystemIconMask.selection(values));
    }
    assertSame(LauncherIconShape.ARCH, SystemIconMask.selection(Map.of(enabled, true, shape, "ARCH")));
  }

  public static final class RecordingManager {
    Object info;
    final List<OverlayManagerTransaction> changes = new ArrayList<>();
    public Object getOverlayInfo(OverlayIdentifier id, UserHandle user) {
      assertEquals("android:shirasagi_icon_mask", id.toString());
      return info;
    }
    public void commit(OverlayManagerTransaction transaction) { changes.add(transaction); }
  }

  private Context host(RecordingManager manager) {
    return new ContextWrapper(app) {
      @Override public Object getSystemService(String name) {
        return "overlay".equals(name) ? manager : super.getSystemService(name);
      }
    };
  }

  @Test public void registersAndEnablesInOneTransactionAndOnlyUnregistersOurOverlay() throws Throwable {
    RecordingManager manager = new RecordingManager();
    IconMaskOverlay overlay = new IconMaskOverlay(host(manager));
    overlay.apply(LauncherIconShape.SYSTEM);
    assertTrue(manager.changes.isEmpty());
    overlay.apply(LauncherIconShape.COOKIE_7);
    assertEquals(1, manager.changes.size());
    List<?> requests = (List<?>) Reflect.get(manager.changes.get(0), "mRequests");
    assertEquals(2, requests.size());
    Object register = requests.get(0);
    assertEquals("TYPE_REGISTER_FABRICATED", Reflect.call(register, "typeToString"));
    Object mask = ((Bundle) Reflect.get(register, "extras")).get("fabricated_overlay");
    assertEquals("android", Reflect.get(mask, "targetPackageName"));
    List<?> entries = (List<?>) Reflect.get(mask, "entries");
    assertEquals(1, entries.size());
    assertEquals("android:string/config_icon_mask", Reflect.get(entries.get(0), "resourceName"));
    assertEquals(SystemIconMask.pathData(LauncherIconShape.COOKIE_7), Reflect.get(entries.get(0), "stringData"));
    assertEquals("TYPE_SET_ENABLED", Reflect.call(requests.get(1), "typeToString"));
    manager.info = new Object();
    overlay.apply(LauncherIconShape.SYSTEM);
    List<?> removal = (List<?>) Reflect.get(manager.changes.get(1), "mRequests");
    assertEquals(1, removal.size());
    assertEquals("TYPE_UNREGISTER_FABRICATED", Reflect.call(removal.get(0), "typeToString"));
    assertEquals(Reflect.get(requests.get(1), "overlay"), Reflect.get(removal.get(0), "overlay"));
  }

  private void settle() {
    org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
  }

  @Test public void startupReadsExistingChoiceAndRapidEditsApplyOnlyTheFinalChoice() throws Exception {
    var remote = app.getSharedPreferences("mask.remote", Context.MODE_PRIVATE);
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    remote.edit().putBoolean(CombinedQsSettings.SYSTEM_ICON_MASK, true)
        .putString(CombinedQsSettings.LAUNCHER_SHAPE, "CIRCLE").commit();
    RecordingManager manager = new RecordingManager();
    new SystemIconMaskHook(framework).observe(host(manager), new Handler(Looper.getMainLooper()));
    settle();
    assertEquals(1, manager.changes.size());
    manager.info = new Object();
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, true).commit();
    settle();
    assertEquals(1, manager.changes.size());
    remote.edit().putString(CombinedQsSettings.LAUNCHER_SHAPE, "SQUARE").commit();
    remote.edit().putString(CombinedQsSettings.LAUNCHER_SHAPE, "GHOSTISH").commit();
    settle();
    assertEquals(2, manager.changes.size());
    List<?> requests = (List<?>) Reflect.get(manager.changes.get(1), "mRequests");
    Object mask = ((Bundle)Reflect.get(requests.get(0), "extras")).get("fabricated_overlay");
    Object entry = ((List<?>)Reflect.get(mask, "entries")).get(0);
    assertEquals(SystemIconMask.pathData(LauncherIconShape.GHOSTISH), Reflect.get(entry, "stringData"));
    remote.edit().putBoolean(CombinedQsSettings.SYSTEM_ICON_MASK, false).commit();
    settle();
    assertEquals(3, manager.changes.size());
    assertEquals(1, ((List<?>)Reflect.get(manager.changes.get(2), "mRequests")).size());
  }

  @Test public void onlyRemovingThisModuleCanTriggerCleanup() {
    RecordingManager manager = new RecordingManager();
    var remote = app.getSharedPreferences("mask.remote", Context.MODE_PRIVATE);
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    new SystemIconMaskHook(framework).observe(host(manager), new Handler(Looper.getMainLooper()));
    settle();
    manager.info = new Object();
    var removal = new Intent(Intent.ACTION_PACKAGE_FULLY_REMOVED, Uri.parse("package:other.app"));
    app.sendBroadcast(removal);
    settle();
    removal.setData(Uri.parse("package:" + BuildConfig.APPLICATION_ID));
    app.sendBroadcast(removal.putExtra(Intent.EXTRA_REPLACING, true));
    settle();
    assertTrue(manager.changes.isEmpty());
    app.sendBroadcast(removal.putExtra(Intent.EXTRA_REPLACING, false));
    settle();
    assertEquals(1, manager.changes.size());
  }

  @Test public void frameworkScopeIsExplicitAndIndependentFromLauncherRefresh() {
    var scope = ((PanelApplication)app).frameworkScope();
    List<String> requests = new ArrayList<>();
    scope.bind(new OptionalSettingsScope.Backend() {
      @Override public List<String> scope() { return List.of(); }
      @Override public void request(List<String> packages, OptionalSettingsScope.Result result) {
        requests.addAll(packages);
        result.failed();
      }
    });
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      screen.get().getWindow().getDecorView().findViewWithTag(SettingsPage.LAUNCHER).performClick();
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
      MaterialSwitch toggle = screen.get().getWindow().getDecorView()
          .findViewWithTag(CombinedQsSettings.SYSTEM_ICON_MASK);
      assertFalse(toggle.isShown());
      assertFalse(toggle.isEnabled());
      assertTrue(LauncherIconShape.CIRCLE.save(app));
      screen.recreate();
      View root = screen.get().getWindow().getDecorView();
      toggle = root.findViewWithTag(CombinedQsSettings.SYSTEM_ICON_MASK);
      assertTrue(toggle.isShown());
      assertEquals(app.getString(R.string.system_icon_mask) + "\n" + app.getString(R.string.system_icon_mask_desc),
          toggle.getContentDescription());
      assertFalse(toggle.isChecked());
      assertTrue(requests.isEmpty());
      toggle.performClick();
      ShadowLooper.idleMainLooper();
      assertEquals(List.of("system"), requests);
      assertEquals(OptionalSettingsScope.State.FAILED, scope.state());
      assertTrue(root.findViewWithTag("framework_scope_retry").isShown());
      assertSame(LauncherIconShape.CIRCLE, LauncherIconShape.read(app));
      toggle.performClick();
      assertFalse(CombinedQsSettings.enabled(app, CombinedQsSettings.SYSTEM_ICON_MASK));
      assertSame(LauncherIconShape.CIRCLE, LauncherIconShape.read(app));
      assertFalse(root.findViewWithTag("framework_scope_retry").isShown());
    }
  }

  @Test public void systemResetClearsConsentAndChangingPresetsPreservesIt() {
    assertTrue(LauncherIconShape.ARCH.save(app));
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.SYSTEM_ICON_MASK, true));
    assertTrue(LauncherIconShape.GHOSTISH.save(app));
    assertSame(LauncherIconShape.GHOSTISH, SystemIconMask.selection(CombinedQsSettings.settings(app).getAll()));
    assertTrue(LauncherIconShape.SYSTEM.save(app));
    assertFalse(CombinedQsSettings.enabled(app, CombinedQsSettings.SYSTEM_ICON_MASK));
    assertTrue(LauncherIconShape.SQUARE.save(app));
    assertSame(LauncherIconShape.SYSTEM, SystemIconMask.selection(CombinedQsSettings.settings(app).getAll()));
  }
}
