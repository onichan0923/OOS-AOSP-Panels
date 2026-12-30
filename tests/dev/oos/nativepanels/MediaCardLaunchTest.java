package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MediaCardLaunchTest {
  private static final String PLAYER = "example.media";
  private static final ComponentName HOME = new ComponentName(PLAYER, PLAYER + ".Home");
  private static final int UID = 10421;
  private Context user;

  @Before public void setUp() {
    user = RuntimeEnvironment.getApplication();
  }

  private void installPlayer(boolean exported) {
    var packages = shadowOf(user.getPackageManager());
    ActivityInfo info = packages.addActivityIfNotPresent(HOME);
    info.exported = exported;
    info.enabled = true;
    info.applicationInfo.enabled = true;
    info.applicationInfo.uid = UID;
    packages.addOrUpdateActivity(info);
    IntentFilter launcher = new IntentFilter(Intent.ACTION_MAIN);
    launcher.addCategory(Intent.CATEGORY_LAUNCHER);
    packages.addIntentFilterForActivity(HOME, launcher);
  }

  public static class Card {
    public String getPackageName() { return PLAYER; }
    public int getAppUid() { return UID; }
  }

  private XposedInterface.Chain tap(PendingIntent original) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "proceed" -> original;
          case "getThisObject" -> new Card();
          default -> throw new AssertionError(method);
        });
  }

  @Test public void lockScreenPlayerCanOpenOutputWhenEnabledAndSystemUiIsReady() throws Throwable {
    var runtime = new PanelRuntime(null, getClass().getClassLoader());
    var prefs = user.getSharedPreferences("media-test", Context.MODE_PRIVATE);
    Reflect.field(PanelRuntime.class, "app").set(runtime, user);
    Reflect.field(PanelRuntime.class, "prefs").set(runtime, prefs);
    shadowOf(user.getSystemService(KeyguardManager.class)).setKeyguardLocked(true);
    assertTrue(runtime.locked());

    prefs.edit().putBoolean("media", true).apply();
    assertFalse(runtime.shouldReplaceMediaOutput());
    runtime.graph = new Object();
    assertTrue(runtime.shouldReplaceMediaOutput());
    assertTrue(runtime.locked());
    prefs.edit().putBoolean("media", false).apply();
    assertFalse(runtime.shouldReplaceMediaOutput());
  }

  @Test public void keepsNativeIntentsAndOnlyFillsMissingOnesInUnlockedQuickSettings() throws Throwable {
    installPlayer(true);
    var runtime = new PanelRuntime(null, getClass().getClassLoader());
    Reflect.field(PanelRuntime.class, "app").set(runtime, user);
    var activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    FrameLayout frame = new FrameLayout(activity);
    activity.setContentView(frame);
    ShadeLayout layout = runtime.combinedQs.layout;
    var decor = new ShadeDecor(frame, layout, runtime);
    Reflect.field(ShadeLayout.class, "decor").set(layout, new WeakReference<>(decor));
    var hook = runtime.settingsLaunch.mediaFallbackHook(Card.class);
    assertNull(hook.intercept(tap(null)));
    Reflect.field(ShadeLayout.class, "open").setBoolean(layout, true);
    var keyguard = shadowOf(user.getSystemService(KeyguardManager.class));
    keyguard.setKeyguardLocked(true);
    assertNull(hook.intercept(tap(null)));
    keyguard.setKeyguardLocked(false);
    PendingIntent deepLink = PendingIntent.getActivity(user, 9,
        new Intent(Intent.ACTION_VIEW).setComponent(HOME), PendingIntent.FLAG_IMMUTABLE);
    assertSame(deepLink, hook.intercept(tap(deepLink)));
    assertTrue(runtime.settingsLaunch.report().contains("mediaFallbacks=0"));
    runtime.graph = new Object() {
      final Object provideUserTrackerProvider = this;
      Object get() { return this; }
      Context getUserContext() { return user; }
    };
    assertNotNull(hook.intercept(tap(null)));
    Reflect.field(ShadeLayout.class, "qsExpansion").setFloat(layout, 1f);
    assertNotNull(hook.intercept(tap(null)));
    assertTrue(runtime.settingsLaunch.report().contains("mediaFallbacks=2"));
    decor.dispose();
  }

  @Test public void providesImmutableLauncherForNativeDispatchWithoutStartingIt() {
    installPlayer(true);
    PendingIntent result = CombinedSettingsLaunch.mediaLauncher(user, PLAYER, UID);
    assertNotNull(result);
    assertTrue(result.isActivity());
    assertTrue(result.isImmutable());
    Intent intent = shadowOf(result).getSavedIntent();
    assertEquals(HOME, intent.getComponent());
    assertEquals(Intent.ACTION_MAIN, intent.getAction());
    assertTrue(intent.hasCategory(Intent.CATEGORY_LAUNCHER));
    assertNull(shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity());
  }

  @Test public void anotherProfileOrReinstalledPackageCannotReceiveTheTap() {
    installPlayer(true);
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, PLAYER, 100000 + UID));
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, PLAYER, UID + 1));
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, PLAYER, -1));
  }

  @Test public void privateActivityCannotBeLaunchedBySystemUi() {
    installPlayer(false);
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, PLAYER, UID));
  }

  @Test public void absentAppOrUnknownOwnerLeavesTheCardAlone() {
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, PLAYER, UID));
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, null, UID));
    assertNull(CombinedSettingsLaunch.mediaLauncher(user, "", UID));
    assertNull(CombinedSettingsLaunch.mediaLauncher(null, PLAYER, UID));
  }
}
