package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

/** Exercise the real service 101 helper, whose registerListener replaces a single listener. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class ScopeServiceConnectionTest {
  @After public void resetAfter() throws Exception { resetHelper(); }

  @Test public void cachedFrameworkBindingReachesBothLateObserversWithoutReplacingHelperListener()
      throws Exception {
    // Simulate delivery before Application.onCreate, which now registers the settings publisher.
    resetHelper();
    Transport framework = new Transport(List.of());
    receive(framework);
    ScopeServiceConnection connection = new ScopeServiceConnection();
    Listener permission = new Listener();
    Listener bluetooth = new Listener();

    connection.listen(permission);
    Object registered = helperListener();
    connection.listen(bluetooth);

    assertNotNull(registered);
    assertSame(registered, helperListener());
    assertEquals(1, permission.bound.size());
    assertEquals(1, bluetooth.bound.size());
    assertSame(permission.bound.get(0), bluetooth.bound.get(0));
    framework.die();
    assertEquals(permission.bound, permission.died);
    assertEquals(bluetooth.bound, bluetooth.died);
  }

  @Test public void publisherMigratesExistingSwitchesAndFollowsEditsEvenAfterRebinding() throws Exception {
    var app = application();
    var local = CombinedQsSettings.settings(app);
    local.edit().putBoolean(CombinedQsSettings.SCREENSHOT, true)
        .putBoolean(CombinedQsSettings.ABOUT_PHONE, true)
        .putString("private", "local only").commit();
    Transport first = new Transport(List.of());
    first.properties = XposedService.PROP_CAP_REMOTE;
    first.values.put(CombinedQsSettings.QUERY, true);
    receive(first);
    ShadowLooper.idleMainLooper();
    assertEquals(1, first.commits);
    assertEquals("Remote settings: SYNCED", app.publisher().diagnostic());
    assertEquals(Map.ofEntries(
        Map.entry(CombinedQsSettings.SCREENSHOT, true), Map.entry(CombinedQsSettings.HIDE_MIND_SPACE, true),
        Map.entry(CombinedQsSettings.SHOW_DELETE, false), Map.entry(CombinedQsSettings.QUERY, false),
        Map.entry(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, false),
        Map.entry(CombinedQsSettings.WIDGET_EDIT, false),
        Map.entry(CombinedQsSettings.APP_BUBBLES, false), Map.entry(CombinedQsSettings.LOCK_WIDGETS, false),
        Map.entry(CombinedQsSettings.HOME_BATTERY, false), Map.entry(CombinedQsSettings.BLUETOOTH_DETAILS, false),
        Map.entry(CombinedQsSettings.PERMISSION_DIALOG, false), Map.entry(CombinedQsSettings.LAUNCHER_ICONS, false),
        Map.entry(CombinedQsSettings.LAUNCHER_PRESETS, true),
        Map.entry(CombinedQsSettings.LAUNCHER_SHAPE, "SYSTEM"), Map.entry(CombinedQsSettings.SYSTEM_ICON_MASK, false),
        Map.entry(AppInfoOpenSettingsProvider.KEY, false), Map.entry(VpnSuggestionHook.KEY, false),
        Map.entry(CombinedQsSettings.SHARE_SHEET, false)), first.values);
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.SCREENSHOT, false));
    assertEquals(false, first.values.get(CombinedQsSettings.SCREENSHOT));
    assertEquals(2, first.commits);
    first.die();
    ShadowLooper.idleMainLooper();
    assertEquals("Remote settings: DISCONNECTED", app.publisher().diagnostic());
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.LAUNCHER_ICONS, true));
    assertEquals(2, first.commits);
    Transport next = new Transport(List.of());
    next.properties = XposedService.PROP_CAP_REMOTE;
    receive(next);
    ShadowLooper.idleMainLooper();
    assertEquals(true, next.values.get(CombinedQsSettings.LAUNCHER_ICONS));
    assertEquals(false, next.values.get(CombinedQsSettings.SCREENSHOT));
    assertEquals(true, next.values.get(CombinedQsSettings.HIDE_MIND_SPACE));
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.HIDE_MIND_SPACE, false));
    assertEquals(false, next.values.get(CombinedQsSettings.HIDE_MIND_SPACE));
    assertTrue(LauncherIconShape.SQUIRCLE.save(app));
    assertEquals("SQUIRCLE", next.values.get(CombinedQsSettings.LAUNCHER_SHAPE));
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.LAUNCHER_PRESETS, false));
    assertEquals(false, next.values.get(CombinedQsSettings.LAUNCHER_PRESETS));
    assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.SYSTEM_ICON_MASK, true));
    assertEquals(LauncherIconShape.SQUIRCLE, SystemIconMask.selection(next.values));
    assertTrue(LauncherIconShape.SYSTEM.save(app));
    assertEquals(LauncherIconShape.SYSTEM, SystemIconMask.selection(next.values));
    assertEquals(false, next.values.get(CombinedQsSettings.SYSTEM_ICON_MASK));
    assertEquals("local only", local.getString("private", null));
  }

  @Test public void publishesOnlyMigratedSwitchesAndBatchesChangesWithoutSharingSystemData() throws Exception {
    var local = CombinedQsSettings.settings(application());
    Transport framework = new Transport(List.of());
    framework.properties = XposedService.PROP_CAP_REMOTE;
    receive(framework);
    ShadowLooper.idleMainLooper();
    assertFalse(framework.values.containsKey("channels"));
    int initial = framework.commits;
    var editor = local.edit().putBoolean("ime", true).putString("ime_style_before_replacement", "3");
    for (String key : SystemUiSwitches.KEYS) editor.putBoolean(key, !"channels".equals(key));
    assertTrue(editor.commit());
    assertEquals(initial + 1, framework.commits);
    assertEquals(false, framework.values.get("channels"));
    assertEquals(true, framework.values.get(Protocol.LOCK_OVERFLOW));
    assertFalse(framework.values.containsKey("ime"));
    assertFalse(framework.values.containsKey("ime_style_before_replacement"));
    assertTrue(CombinedQsSettings.setEnabled(application(), "channels", true));
    assertEquals(true, framework.values.get("channels"));
  }

  @Test public void failedIpcRetriesDespiteTheServiceLibraryUpdatingItsLocalCache() throws Exception {
    Transport framework = new Transport(List.of());
    framework.properties = XposedService.PROP_CAP_REMOTE;
    framework.failWrite = true;
    receive(framework);
    ShadowLooper.idleMainLooper();
    assertEquals(1, framework.commits);
    assertTrue(framework.values.isEmpty());
    assertEquals("Remote settings: FAILED", application().publisher().diagnostic());
    framework.failWrite = false;
    org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    assertEquals(2, framework.commits);
    assertEquals(SettingsPublisher.KEYS.size() + 1, framework.values.size());
    assertEquals("Remote settings: SYNCED", application().publisher().diagnostic());
  }

  @Test public void aFailedRetryStopsUntilTheAppReturnsOrASwitchChanges() throws Exception {
    Transport framework = new Transport(List.of());
    framework.properties = XposedService.PROP_CAP_REMOTE;
    framework.failWrite = true;
    receive(framework);
    org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1));
    assertEquals(2, framework.commits);
    framework.failWrite = false;
    application().publisher().retryIfNeeded();
    assertEquals(SettingsPublisher.KEYS.size() + 1, framework.values.size());
    application().publisher().retryIfNeeded();
    assertEquals(3, framework.commits);
  }

  @Test public void scopeOnlyFrameworkDoesNotReceivePreferenceRequests() throws Exception {
    Transport framework = new Transport(List.of());
    receive(framework);
    ShadowLooper.idleMainLooper();
    assertTrue(CombinedQsSettings.setEnabled(application(), CombinedQsSettings.QUERY, true));
    assertTrue(CombinedQsSettings.enabled(application()));
    assertEquals(0, framework.reads);
    assertEquals(0, framework.commits);
    assertEquals("Remote settings: UNSUPPORTED", application().publisher().diagnostic());
  }

  @Test public void futureBindingsFanOutAndOldBinderDeathDoesNotDisconnectItsReplacement()
      throws Exception {
    ScopeServiceConnection connection = application().scopeService();
    Listener permission = new Listener();
    Listener bluetooth = new Listener();
    connection.listen(permission);
    connection.listen(bluetooth);
    Transport old = new Transport(List.of());
    Transport replacement = new Transport(List.of());

    receive(old);
    receive(replacement);
    assertEquals(2, permission.bound.size());
    assertEquals(permission.bound, bluetooth.bound);
    old.die();
    assertTrue(permission.died.isEmpty());
    assertTrue(bluetooth.died.isEmpty());
    replacement.die();
    assertEquals(List.of(permission.bound.get(1)), permission.died);
    assertEquals(permission.died, bluetooth.died);

    Listener afterDeath = new Listener();
    connection.listen(afterDeath);
    assertTrue(afterDeath.bound.isEmpty());
  }

  @Test public void permissionAndBluetoothControllersShareCachedAndFutureFrameworkConnections()
      throws Exception {
    PanelApplication application = application();
    PermissionControllerHostTest.install(PermissionControllerHost.GOOGLE);
    CombinedQsSettings.setEnabled(application, CombinedQsSettings.PERMISSION_DIALOG, true);
    CombinedQsSettings.setEnabled(application, CombinedQsSettings.BLUETOOTH_DETAILS, true);
    List<String> packages = List.of(PermissionControllerHost.GOOGLE.packageName,
        BluetoothDetailsSettings.SETTINGS_PACKAGE, BluetoothDetailsSettings.WIRELESS_PACKAGE);
    Transport cached = new Transport(packages);
    receive(cached);

    PermissionDialogScope permission = application.permissionScope();
    BluetoothDetailsScope bluetooth = application.bluetoothDetailsScope();
    ShadowLooper.idleMainLooper();
    assertEquals(OptionalSettingsScope.State.ADDED, permission.state());
    assertEquals(BluetoothDetailsScope.State.ADDED, bluetooth.state());
    assertEquals(0, cached.requests);

    Transport replacement = new Transport(packages);
    receive(replacement);
    cached.die();
    ShadowLooper.idleMainLooper();
    assertEquals(OptionalSettingsScope.State.ADDED, permission.state());
    assertEquals(BluetoothDetailsScope.State.ADDED, bluetooth.state());
    replacement.die();
    ShadowLooper.idleMainLooper();
    assertEquals(OptionalSettingsScope.State.UNAVAILABLE, permission.state());
    assertEquals(BluetoothDetailsScope.State.UNAVAILABLE, bluetooth.state());
    assertEquals(0, replacement.requests);
  }

  @Test public void updatedWidgetCodeAndSystemUiShareOneConfirmationAndCancelKeepsBoth() throws Exception {
    var app = application();
    var launcher = RootRestart.Host.LAUNCHER;
    var framework = new Transport(List.of(launcher.process, RootRestart.Host.SCREENSHOT.process));
    receive(framework);
    new ScopeUpdates(app);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.WIDGET_EDIT, true);
    app.getSharedPreferences(HostRestarts.PREFS, 0).edit()
        .putString("revision." + launcher.process + "." + CombinedQsSettings.WIDGET_EDIT, "old").apply();
    app.getSharedPreferences("update_restart_prompt", 0).edit()
        .putString("seen_system_ui_revision", "old").apply();
    try (var ui = org.robolectric.Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      var root = ui.get().getWindow().getDecorView();
      android.widget.TextView title = root.findViewWithTag("system_ui_status");
      assertEquals(app.getString(R.string.restart_scopes_required), title.getText().toString());
      root.findViewWithTag("system_ui_status_card").performClick();
      ShadowLooper.idleMainLooper();
      var dialog = (androidx.appcompat.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
      android.widget.TextView message = dialog.findViewById(android.R.id.message);
      assertEquals(app.getString(R.string.scope_ui) + "\n" + app.getString(R.string.scope_launcher),
          message.getText().toString());
      dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertEquals(Set.of(launcher), ScopeUpdatesTest.pending(new ScopeUpdates(app), app.scopeService().grantedPackages(), null));
      assertEquals(0, framework.requests);
    }
  }

  private static PanelApplication application() {
    return (PanelApplication)RuntimeEnvironment.getApplication();
  }

  private static Object helperListener() throws Exception {
    Field field = XposedServiceHelper.class.getDeclaredField("mListener");
    field.setAccessible(true);
    return field.get(null);
  }

  private static void resetHelper() throws Exception {
    Field listener = XposedServiceHelper.class.getDeclaredField("mListener");
    listener.setAccessible(true);
    listener.set(null, null);
    Field cache = XposedServiceHelper.class.getDeclaredField("mCache");
    cache.setAccessible(true);
    ((Set<?>)cache.get(null)).clear();
  }

  private static void receive(Transport framework) throws Exception {
    Method receive = XposedServiceHelper.class.getDeclaredMethod("onBinderReceived", IBinder.class);
    receive.setAccessible(true);
    receive.invoke(null, framework.binder);
  }

  private static final class Listener implements XposedServiceHelper.OnServiceListener {
    final List<XposedService> bound = new ArrayList<>();
    final List<XposedService> died = new ArrayList<>();
    @Override public void onServiceBind(XposedService service) { bound.add(service); }
    @Override public void onServiceDied(XposedService service) { died.add(service); }
  }

  /** A local AIDL transport; the helper still creates and caches its real XposedService. */
  private static final class Transport {
    final List<IBinder.DeathRecipient> deaths = new ArrayList<>();
    final IBinder binder;
    Object service;
    int requests;
    long properties;
    int reads, commits;
    boolean failWrite;
    final HashMap<String, Object> values = new HashMap<>();

    Transport(List<String> packages) throws ClassNotFoundException {
      binder = (IBinder)Proxy.newProxyInstance(IBinder.class.getClassLoader(),
          new Class<?>[]{IBinder.class}, (proxy, method, args) -> switch (method.getName()) {
            case "queryLocalInterface" -> this.service;
            case "linkToDeath" -> { deaths.add((IBinder.DeathRecipient)args[0]); yield null; }
            case "unlinkToDeath" -> deaths.remove(args[0]);
            case "pingBinder", "isBinderAlive" -> true;
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> "Scope test binder";
            default -> null;
          });
      // service 101 exposes the AIDL interface as a runtime dependency only.
      Class<?> remote = Class.forName("io.github.libxposed.service.IXposedService");
      service = Proxy.newProxyInstance(remote.getClassLoader(),
          new Class<?>[]{remote}, (proxy, method, args) -> switch (method.getName()) {
            case "asBinder" -> binder;
            case "getFrameworkProperties" -> properties;
            case "requestRemotePreferences" -> {
              assertEquals(CombinedQsSettings.REMOTE_GROUP, args[0]);
              reads++;
              Bundle result = new Bundle();
              result.putSerializable("map", new HashMap<>(values));
              yield result;
            }
            case "updateRemotePreferences" -> {
              assertEquals(CombinedQsSettings.REMOTE_GROUP, args[0]);
              commits++;
              if (failWrite) throw new RemoteException("temporary failure");
              Bundle update = (Bundle)args[1];
              var changes = (Map<?, ?>)update.getSerializable("put");
              changes.forEach((key, value) -> values.put((String)key, value));
              yield null;
            }
            case "getScope" -> packages;
            case "requestScope" -> { requests++; yield null; }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> "Scope test service";
            default -> null;
          });
    }

    void die() {
      for (IBinder.DeathRecipient death : new ArrayList<>(deaths)) death.binderDied();
    }
  }
}
