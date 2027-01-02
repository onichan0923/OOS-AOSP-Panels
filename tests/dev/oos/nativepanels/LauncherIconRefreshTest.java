package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBinder;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LauncherIconRefreshTest {
  private int accent, reloads;
  private String pack = "example.monet";
  private boolean ready = true;
  private Context context;
  private LauncherIconRefresh watcher;
  private LauncherIconSource source;
  private File choices;
  private final LauncherIconRefresh.Icons icons = new LauncherIconRefresh.Icons() {
    public String pack(Configuration configuration) { return pack; }
    public boolean reload() {
      if (ready) reloads++;
      return ready;
    }
  };

  @Before public void setup() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    Resources system = app.getResources();
    Resources resources = new Resources(system.getAssets(), system.getDisplayMetrics(),
        new Configuration(system.getConfiguration())) {
      @Override public int getColor(int id, Theme theme) {
        return id == android.R.color.system_accent2_500 ? accent : super.getColor(id, theme);
      }
      @Override public Drawable getDrawable(int id, Theme theme) {
        if (id == R.drawable.ic_refresh) return new ColorDrawable(accent);
        return super.getDrawable(id, theme);
      }
    };
    context = new ContextWrapper(app) {
      @Override public Resources getResources() { return resources; }
      @Override public Context createPackageContext(String name, int flags) throws android.content.pm.PackageManager.NameNotFoundException {
        return getPackageName().equals(name) ? this : super.createPackageContext(name, flags);
      }
    };
    choices = Files.createTempDirectory(app.getCacheDir().toPath(), "icon-choices").toFile();
    source = new LauncherIconSource(choices);
    watcher = new LauncherIconRefresh(context, icons, source);
  }

  private void settle() {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));
  }

  public static class ExtraConfig {
    public long mUxIconConfig;
    public String mIconPackName;
  }

  // The Android test SDK has no OplusBaseConfiguration. A static accessor lets the
  // adapter exercise the same reflected return type with the SDK's final Configuration.
  public static class OosConfiguration {
    public static final ExtraConfig extra = new ExtraConfig();
    public static ExtraConfig getOplusExtraConfiguration() { return extra; }
  }

  public static class Desktop {
    static Desktop state;
    boolean bound, allowReload;
    int flags, resets;
    public static Desktop getInstanceNoCreate() { return state; }
    public Desktop getModel() { return this; }
    public boolean hasCallbacks() { return bound; }
    public static void resetAppsIconsCtrl() { state.resets++; }
    public boolean refreshAndReloadLauncherCompat(int changes) {
      flags = changes;
      return allowReload;
    }
  }

  @Test public void missingRefreshAndPaletteApisAreIndependent() throws Exception {
    Configuration config = context.getResources().getConfiguration();
    var themeOnly = new LauncherIconRefresh.OosIcons(null, null, OosConfiguration.class);
    OosConfiguration.extra.mUxIconConfig = 0x21;
    assertTrue(themeOnly.classic(config));
    assertFalse(themeOnly.supportsReload());
    assertFalse(themeOnly.reload());
    var refreshOnly = new LauncherIconRefresh.OosIcons(Desktop.class, Desktop.class, Configuration.class);
    assertNull(refreshOnly.pack(config));
    assertFalse(refreshOnly.classic(config));
    Desktop.state = new Desktop();
    try {
      Desktop.state.bound = Desktop.state.allowReload = true;
      assertTrue(refreshOnly.reload());
    } finally { Desktop.state = null; }
  }

  @Test public void nativePackAndReloadWorkWithoutThePrivateLauncherWrapper() throws Exception {
    LauncherIconRefresh.OosIcons nativeIcons = new LauncherIconRefresh.OosIcons(
        Desktop.class, Desktop.class, OosConfiguration.class);
    Configuration config = context.getResources().getConfiguration();
    OosConfiguration.extra.mIconPackName = "example.pack";
    OosConfiguration.extra.mUxIconConfig = 0x4b177012d40051L;
    assertEquals("example.pack", nativeIcons.pack(config));
    assertFalse(nativeIcons.classic(config));
    OosConfiguration.extra.mUxIconConfig = 0x4b177012d40021L;
    assertNull(nativeIcons.pack(config));
    assertTrue(nativeIcons.classic(config));

    Desktop.state = null;
    assertFalse(nativeIcons.reload());
    Desktop desktop = Desktop.state = new Desktop();
    try {
      assertFalse(nativeIcons.reload());
      assertEquals(0, desktop.resets);
      desktop.bound = true;
      assertFalse(nativeIcons.reload());
      assertEquals(2, desktop.flags);
      desktop.allowReload = true;
      assertTrue(nativeIcons.reload());
      assertEquals(2, desktop.resets);
    } finally { Desktop.state = null; }
  }

  @Test public void packPaletteAndNightChangesRefreshOnceAndRotationDoesNot() {
    watcher.setEnabled(true);
    settle();
    assertEquals(1, reloads);
    Configuration config = context.getResources().getConfiguration();
    config.orientation = Configuration.ORIENTATION_LANDSCAPE;
    watcher.onConfigurationChanged(config);
    settle();
    assertEquals(1, reloads);
    accent++;
    watcher.onConfigurationChanged(config);
    watcher.onConfigurationChanged(config);
    settle();
    assertEquals(2, reloads);
    config.uiMode ^= Configuration.UI_MODE_NIGHT_MASK;
    watcher.onConfigurationChanged(config);
    settle();
    assertEquals(3, reloads);
    pack = "another.pack";
    watcher.onConfigurationChanged(config);
    settle();
    assertEquals(4, reloads);
  }

  @Test public void frameworkChangesRefreshAndDisableIconsWithoutAProviderNotification() {
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    String key = CombinedQsSettings.LAUNCHER_ICONS;
    remote.edit().putBoolean(key, false).commit();
    watcher.resume(HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote));
    settle();
    assertEquals(0, reloads);
    remote.edit().putBoolean(key, true).commit();
    settle();
    assertEquals(1, reloads);
    remote.edit().putBoolean(key, false).commit();
    settle();
    accent++;
    watcher.onConfigurationChanged(context.getResources().getConfiguration());
    settle();
    assertEquals(1, reloads);
  }

  @Test public void disabledOrStockSkipsWorkAndUnreadyLauncherCanRetry() {
    assertFalse(CombinedQsSettings.enabled(context, CombinedQsSettings.LAUNCHER_ICONS));
    watcher.onConfigurationChanged(context.getResources().getConfiguration());
    settle();
    pack = null;
    watcher.setEnabled(true);
    settle();
    assertEquals(0, reloads);
    pack = "example.monet";
    ready = false;
    watcher.refreshIfNeeded();
    ready = true;
    watcher.refreshIfNeeded();
    assertEquals(1, reloads);
    LauncherIconRefresh recreated = new LauncherIconRefresh(context, icons, source);
    recreated.setEnabled(true);
    settle();
    assertEquals(1, reloads);
    accent++;
    recreated.onConfigurationChanged(context.getResources().getConfiguration());
    recreated.setEnabled(false);
    settle();
    assertEquals(1, reloads);
  }

  @Test public void shapeChangesAndResetReloadEvenWithoutMonetOrAPack() {
    pack = null;
    String key = CombinedQsSettings.LAUNCHER_SHAPE;
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false).putString(key, "CIRCLE").commit();
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    ready = false;
    watcher.resume(framework);
    settle();
    assertEquals(0, reloads);
    ready = true;
    watcher.resume(framework);
    settle();
    assertEquals(1, reloads);
    watcher.resume(framework);
    settle();
    assertEquals(1, reloads);
    remote.edit().putString(key, "SQUIRCLE").commit();
    settle();
    assertEquals(2, reloads);
    remote.edit().putString(key, "SYSTEM").commit();
    settle();
    assertEquals(3, reloads);
    remote.edit().putString(key, "unknown").commit();
    settle();
    assertEquals(3, reloads);
  }

  @Test public void presetChangeRefreshesTheSameShapeOnceAndSurvivesLatePreferencesAndColdStarts() {
    pack = null;
    String presets = CombinedQsSettings.LAUNCHER_PRESETS;
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false)
        .putString(CombinedQsSettings.LAUNCHER_SHAPE, "CIRCLE").commit();
    assertTrue(LauncherIconShape.CIRCLE.save(context));
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    watcher.resume(framework);
    settle();
    assertEquals(1, reloads);
    assertTrue(CombinedQsSettings.setEnabled(context, presets, false));
    var intent = shadowOf(RuntimeEnvironment.getApplication()).getBroadcastIntents().stream()
        .filter(value -> CombinedQsSettings.LAUNCHER_CHANGED.equals(value.getAction())).reduce((a,b) -> b).orElseThrow();
    assertFalse(intent.getBooleanExtra(presets, true));
    watcher.receiveChoice(intent.getExtras());
    settle();
    assertEquals(2, reloads);
    watcher.resume(framework);
    settle();
    assertEquals(2, reloads);
    remote.edit().putBoolean(presets, false).commit();
    settle();
    assertEquals(2, reloads);
    remote.edit().putBoolean(presets, true).commit();
    settle();
    assertEquals(3, reloads);
    var offline = context.getSharedPreferences("test.offline", Context.MODE_PRIVATE);
    offline.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false).putBoolean(presets, false)
        .putString(CombinedQsSettings.LAUNCHER_SHAPE, "CIRCLE").commit();
    for (int n = 0; n < 2; n++) {
      var cold = new LauncherIconSource(choices);
      cold.initialShape(LauncherIconShape.CIRCLE, false);
      new LauncherIconRefresh(context, icons, cold).resume(
          HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> offline));
      settle();
      assertEquals(4, reloads);
    }
  }

  @Test public void signedChangeWinsOverDelayedRemotePreferencesAndRetriesAnUnboundModel() {
    pack = null;
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    String key = CombinedQsSettings.LAUNCHER_SHAPE;
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false).putString(key, "SYSTEM").commit();
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    watcher.resume(framework);
    ready = false;
    assertTrue(LauncherIconShape.COOKIE_7.save(context));
    var intent = shadowOf(RuntimeEnvironment.getApplication()).getBroadcastIntents().stream()
        .filter(value -> CombinedQsSettings.LAUNCHER_CHANGED.equals(value.getAction())).reduce((a,b) -> b).orElseThrow();
    assertEquals(LauncherIconRefresh.PACKAGE, intent.getPackage());
    watcher.receiveChoice(intent.getExtras());
    watcher.resume(framework);
    settle();
    assertEquals(LauncherIconShape.COOKIE_7, source.shape());
    assertEquals(0, reloads);
    ready = true;
    settle();
    assertEquals(1, reloads);
    remote.edit().putString(key, "COOKIE_7").commit();
    settle();
    assertEquals(1, reloads);
    remote.edit().putString(key, "SYSTEM").commit();
    settle();
    assertEquals(LauncherIconShape.SYSTEM, source.shape());
    assertEquals(2, reloads);
  }

  @Test public void shapeOnlyEvictsSourceOncePerComponentEvenWhenRestoringSystem() throws Throwable {
    Method clear = getClass().getDeclaredMethod("clearActivityIcon", android.content.pm.PackageManager.class, ComponentName.class);
    var component = new ComponentName("example.app", "Main");
    var render = chain(component, () -> null);
    evictions = 0;
    source.initialShape(LauncherIconShape.SQUIRCLE, true);
    source.loadIcon(render, context, Process.myUserHandle(), component, clear);
    assertEquals(0, evictions);
    for (var shape : List.of(LauncherIconShape.COOKIE_7, LauncherIconShape.CIRCLE, LauncherIconShape.SYSTEM)) {
      source.setShape(shape, true);
      for (int n = 0; n < 2; n++) source.loadIcon(render, context, Process.myUserHandle(), component, clear);
    }
    assertEquals(3, evictions);
  }

  @Test public void previouslyZoomedBitmapsAreInvalidatedOnlyOnce() {
    var cache = context.getSharedPreferences("dev.oos.nativepanels.launcher_icons", Context.MODE_PRIVATE);
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    int expected = 0;
    for (String old : List.of("COOKIE_4", "COOKIE_4_contour", "CIRCLE", "CIRCLE_native_bounds", "CIRCLE_ux_plate", "COOKIE_4_contour_native_bounds")) {
      LauncherIconShape shape = old.startsWith("COOKIE") ? LauncherIconShape.COOKIE_4 : LauncherIconShape.CIRCLE;
      cache.edit().putString("applied_icon_shape", old).commit();
      source.setShape(shape, true);
      remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false)
          .putString(CombinedQsSettings.LAUNCHER_SHAPE, shape.name()).commit();
      watcher.resume(framework);
      settle();
      expected++;
      assertEquals(old, expected, reloads);
      watcher.resume(framework);
      settle();
      assertEquals(old, expected, reloads);
    }
  }

  @Test public void shapeAndPaletteUpdatesShareOneCacheReload() {
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, true)
        .putString(CombinedQsSettings.LAUNCHER_SHAPE, "ARCH").commit();
    watcher.resume(HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote));
    settle();
    assertEquals(1, reloads);
    accent++;
    watcher.onConfigurationChanged(context.getResources().getConfiguration());
    remote.edit().putString(CombinedQsSettings.LAUNCHER_SHAPE, "GHOSTISH").commit();
    settle();
    assertEquals(2, reloads);
  }

  @Test public void coldStartReusesMatchingCacheAndResetsWhileLauncherWasStopped() {
    var remote = context.getSharedPreferences("test.remote", Context.MODE_PRIVATE);
    String key = CombinedQsSettings.LAUNCHER_SHAPE;
    remote.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false).putString(key, "CIRCLE").commit();
    var framework = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> remote);
    source.setShape(LauncherIconShape.CIRCLE, true);
    watcher.resume(framework);
    settle();
    assertEquals(1, reloads);
    var warm = new LauncherIconSource(choices);
    warm.setShape(LauncherIconShape.CIRCLE, true);
    new LauncherIconRefresh(context, icons, warm).resume(framework);
    settle();
    assertEquals(1, reloads);
    var reset = context.getSharedPreferences("test.reset", Context.MODE_PRIVATE);
    reset.edit().putBoolean(CombinedQsSettings.LAUNCHER_ICONS, false).putString(key, "SYSTEM").commit();
    new LauncherIconRefresh(context, icons, new LauncherIconSource(choices)).resume(
        HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> reset));
    settle();
    assertEquals(2, reloads);
  }

  @Test public void individualEditUsesItsOwnPackAndSourceAfterPaletteChangesEvenOnStockTheme() throws Exception {
    pack = null;
    ComponentName component = new ComponentName("example.edited", "example.edited.Home");
    File cfg = new File(choices, "example.edited.cfg");
    String selection = "chosse_icon_pack_name=" + context.getPackageName() + "\nchoose_drawable_res_name=ic_refresh\n";
    Files.write(cfg.toPath(), selection.getBytes(StandardCharsets.UTF_8));
    File png = new File(choices, "example.edited.png");
    byte[] oldPreview = {1, 2, 3};
    Files.write(png.toPath(), oldPreview);
    watcher.setEnabled(true);
    settle();
    assertEquals(1, reloads);
    assertEquals(accent, ((ColorDrawable) source.edited(context, component)).getColor());
    accent++;
    watcher.onConfigurationChanged(context.getResources().getConfiguration());
    settle();
    assertEquals(2, reloads);
    assertEquals(accent, ((ColorDrawable) source.edited(context, component)).getColor());
    assertArrayEquals(selection.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(cfg.toPath()));
    assertArrayEquals(oldPreview, Files.readAllBytes(png.toPath()));
    Files.delete(cfg.toPath());
    assertFalse(source.hasEdits());
    assertNull(source.edited(context, component));
  }

  @Test public void dialerAndContactsKeepSeparateChoicesAndMissingPackFallsBack() throws Exception {
    ComponentName dialer = ComponentName.unflattenFromString("com.android.contacts/.DialtactsActivityAlias");
    ComponentName contacts = ComponentName.unflattenFromString("com.android.contacts/.PeopleActivityAlias");
    Files.write(new File(choices, "dialer_com.android.contacts.cfg").toPath(),
        ("chosse_icon_pack_name=" + context.getPackageName() + "\nchoose_drawable_res_name=ic_refresh\n").getBytes(StandardCharsets.UTF_8));
    Files.write(new File(choices, "com.android.contacts.cfg").toPath(),
        "chosse_icon_pack_name=uninstalled.pack\nchoose_drawable_res_name=some_icon\n".getBytes(StandardCharsets.UTF_8));
    assertNotNull(source.edited(context, dialer));
    assertNull(source.edited(context, contacts));
  }

  private static int evictions;
  public static void clearActivityIcon(android.content.pm.PackageManager pm, ComponentName component) {
    evictions++;
  }

  private interface NativeCall { Object run() throws Throwable; }

  private XposedInterface.Chain chain(ComponentName arg, NativeCall proceed) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getArg" -> arg;
          case "proceed" -> proceed.run();
          default -> throw new AssertionError(method);
        });
  }

  @Test public void renderingEvictsOncePerPaletteAndProfileAndScopesTheEditedDrawable() throws Throwable {
    ComponentName component = new ComponentName("example.edited", "example.edited.Main");
    Files.write(new File(choices, "example.edited.cfg").toPath(),
        ("chosse_icon_pack_name=" + context.getPackageName() + "\nchoose_drawable_res_name=ic_refresh\n").getBytes(StandardCharsets.UTF_8));
    Method clear = getClass().getDeclaredMethod("clearActivityIcon", android.content.pm.PackageManager.class, ComponentName.class);
    UserHandle user = Process.myUserHandle();
    Object stock = new Object();
    XposedInterface.Chain pm = chain(component, () -> stock);
    XposedInterface.Chain render = chain(null, () -> source.activityIcon(pm));
    evictions = 0;
    assertSame(stock, source.loadIcon(render, context, user, component, clear));
    assertEquals(0, evictions);

    source.setPalette("light");
    XposedInterface.Chain nested = chain(null, () -> {
      assertSame(stock, source.activityIcon(chain(new ComponentName("other", "Main"), () -> stock)));
      assertSame(stock, source.loadIcon(render, context, UserHandle.getUserHandleForUid(1000000), component, clear));
      return source.activityIcon(pm);
    });
    assertEquals(accent, ((ColorDrawable) source.loadIcon(nested, context, user, component, clear)).getColor());
    source.loadIcon(render, context, user, component, clear);
    assertEquals(2, evictions);
    assertSame(stock, source.activityIcon(pm));

    source.setPalette("dark");
    accent++;
    assertEquals(accent, ((ColorDrawable) source.loadIcon(render, context, user, component, clear)).getColor());
    assertThrows(IllegalStateException.class, () -> source.loadIcon(
        chain(null, () -> { throw new IllegalStateException(); }), context, user, component, clear));
    assertEquals(3, evictions);
    assertSame(stock, source.activityIcon(pm));
    source.setPalette(null);
    assertSame(stock, source.loadIcon(render, context, user, component, clear));
  }

  @Test public void scopeIsRequestedOnlyOnEnableAndOnlyForSystemLauncher() {
    java.util.ArrayList<OptionalSettingsScope.RestartResult> jobs = new java.util.ArrayList<>();
    OptionalSettingsScope scope = new OptionalSettingsScope(context, CombinedQsSettings.LAUNCHER_ICONS,
        List.of(LauncherIconRefresh.PACKAGE), (allowed, result) -> jobs.add(result), false);
    scope.bind(new OptionalSettingsScope.Backend() {
      List<String> packages = List.of();
      public List<String> scope() { return packages; }
      public void request(List<String> missing, OptionalSettingsScope.Result callback) {
        assertEquals(List.of("com.android.launcher"), missing);
        packages = List.copyOf(missing);
        callback.approved(packages);
      }
    });
    assertEquals(OptionalSettingsScope.State.OFF, scope.state());
    assertTrue(CombinedQsSettings.setEnabled(context, CombinedQsSettings.LAUNCHER_ICONS, true));
    scope.refresh();
    assertEquals(OptionalSettingsScope.State.MISSING, scope.state());
    scope.request();
    settle();
    assertEquals(OptionalSettingsScope.State.ADDED, scope.state());
    assertTrue(jobs.isEmpty());
    org.robolectric.util.ReflectionHelpers.setField(RuntimeEnvironment.getApplication(), "launcherScope", scope);
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      screen.get().getWindow().getDecorView().findViewWithTag(SettingsPage.LAUNCHER).performClick();
      settle();
      var root = screen.get().getWindow().getDecorView();
      android.widget.Button button = root.findViewWithTag("launcher_restart");
      var status = root.findViewWithTag("launcher_scope_status");
      assertEquals(screen.get().getString(R.string.restart_launcher), button.getText());
      assertTrue(button.isShown());
      button.performClick();
      assertTrue(status.isShown());
      assertFalse(button.isEnabled());
      scope.restart();
      assertEquals(1, jobs.size());
      jobs.get(0).completed(RootRestart.Result.REQUESTED);
      settle();
      assertFalse(button.isShown());
      assertFalse(status.isShown());
      assertEquals(OptionalSettingsScope.State.READY, scope.state());
      scope.request(); // Shape changes are delivered live to an already scoped launcher.
      assertFalse(button.isShown());
      assertEquals(1, jobs.size());
      root.findViewWithTag(CombinedQsSettings.APP_BUBBLES).performClick();
      settle();
      assertTrue(button.isShown());
      assertTrue(button.isEnabled());
      assertEquals(1, jobs.size());
      root.findViewWithTag(CombinedQsSettings.APP_BUBBLES).performClick();
      settle();
      assertFalse(button.isShown());
    }
  }

  @Test public void manualRestartsSurviveReopeningUntilAppliedOrRebooted() {
    var jobs = new java.util.ArrayList<OptionalSettingsScope.RestartResult>();
    var key = CombinedQsSettings.LAUNCHER_ICONS;
    var hosts = List.of(LauncherIconRefresh.PACKAGE);
    class Service implements OptionalSettingsScope.Backend {
      List<String> packages = hosts;
      public List<String> scope() { return packages; }
      public void request(List<String> missing, OptionalSettingsScope.Result result) {
        fail("An existing grant does not require another request");
      }
      OptionalSettingsScope open() {
        var scope = new OptionalSettingsScope(context, key, hosts, (allowed, result) -> jobs.add(result), false);
        scope.bind(this);
        return scope;
      }
    }
    Service service = new Service();
    Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 10);
    assertTrue(CombinedQsSettings.setEnabled(context, key, true));
    var scope = service.open();
    scope.request();
    scope.restart();
    assertFalse(scope.needsRestart());
    assertTrue(jobs.isEmpty());
    service.packages = List.of();
    scope.refresh();
    assertFalse(scope.needsRestart());
    service.packages = hosts;
    scope = service.open();
    assertTrue(scope.needsRestart());
    scope.restart();
    assertFalse(scope.needsRestart());
    jobs.get(0).completed(RootRestart.Result.TIMEOUT);
    settle();
    assertTrue(scope.needsRestart());
    service.open().restart();
    jobs.get(1).completed(RootRestart.Result.NOT_RUNNING);
    settle();
    assertFalse(service.open().needsRestart());
    service.packages = List.of();
    scope.refresh();
    service.packages = hosts;
    assertTrue(service.open().needsRestart());
    Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 11);
    assertFalse(service.open().needsRestart());
  }

  @Test public void systemLauncherCanReadItsSwitchWithoutASystemUiPermission() {
    LauncherIconSettingsProvider provider = Robolectric.setupContentProvider(LauncherIconSettingsProvider.class);
    PackageInfo info = new PackageInfo();
    info.packageName = LauncherIconRefresh.PACKAGE;
    info.applicationInfo = new ApplicationInfo();
    info.applicationInfo.packageName = info.packageName;
    info.applicationInfo.uid = 10431;
    info.applicationInfo.flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
    shadowOf(context.getPackageManager()).installPackage(info);
    String key = CombinedQsSettings.LAUNCHER_ICONS;
    assertTrue(CombinedQsSettings.setEnabled(context, key, true));
    assertTrue(LauncherIconShape.ROUNDED_SQUARE.save(context));
    assertTrue(CombinedQsSettings.setEnabled(context, CombinedQsSettings.LAUNCHER_PRESETS, false));
    try {
      ShadowBinder.setCallingUid(info.applicationInfo.uid);
      var result = context.getContentResolver().call(CombinedQsSettings.LAUNCHER_URI, key, null, null);
      assertTrue(result.getBoolean(key));
      assertFalse(result.getBoolean(CombinedQsSettings.LAUNCHER_PRESETS, true));
      assertEquals("ROUNDED_SQUARE", result.getString(CombinedQsSettings.LAUNCHER_SHAPE));
      assertThrows(IllegalArgumentException.class, () -> provider.call(CombinedQsSettings.BLUETOOTH_DETAILS, null, null));
      ShadowBinder.setCallingUid(10432);
      assertThrows(SecurityException.class, () -> provider.call(key, null, null));
    } finally { ShadowBinder.reset(); }
  }
}
