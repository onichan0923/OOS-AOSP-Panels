package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.ActivityOptions;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LauncherWidgetEditTest {
  static class Menu {
    Runnable end;
    boolean open = true;
    boolean getMIsOpen() { return open; }
    void setEndRunnable(Runnable action) { end = action; }
  }

  private static final List<String> events = new ArrayList<>();
  private static void dismiss(boolean animate) { events.add(animate ? "animated" : "instant"); }

  @Test public void waitsForTheNativeMenuToReleaseTheWidgetBeforeLaunch() throws Exception {
    Menu menu = new Menu();
    events.clear();
    LauncherWidgetEdit.closeMenu(menu, Reflect.method(getClass(), "dismiss", boolean.class),
        () -> events.add("configure"));
    assertEquals(List.of("animated"), events);
    menu.end.run();
    menu.end.run();
    assertEquals(List.of("animated", "configure"), events);
  }

  @Test public void launcherWithoutEndCallbackStillOpensTheEditor() throws Exception {
    events.clear();
    LauncherWidgetEdit.closeMenu(new Object(), Reflect.method(getClass(), "dismiss", boolean.class),
        () -> events.add("configure"));
    assertEquals(List.of("animated", "configure"), events);
  }

  @Test public void anAlreadyClosedPopupNeverLeavesAnEditWaiting() throws Exception {
    Menu menu = new Menu();
    menu.open = false;
    events.clear();
    LauncherWidgetEdit.closeMenu(menu, Reflect.method(getClass(), "dismiss", boolean.class),
        () -> events.add("configure"));
    assertNull(menu.end);
    assertEquals(List.of("animated", "configure"), events);
  }

  static class Launcher {
    final ActivityOptions options = ActivityOptions.makeBasic();
    java.lang.ref.WeakReference<View> viewRef;
    Object item;
    View preloaded;
    Launcher getActivityLaunchOptions(View host, Object info) {
      viewRef = new java.lang.ref.WeakReference<>(host);
      item = info;
      return this;
    }
    Launcher getAppTransitionManager() { return this; }
    Launcher getAppLaunchRunner() { return this; }
    void preLoadIcon(View host) { preloaded = host; }
  }

  @Test public void quickstepReceivesTheRestoredWidgetAndOnlyPreloadsItsOwnSurface() throws Exception {
    try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
      View host = new View(controller.get());
      Launcher launcher = new Launcher();
      Object item = new Object();
      var method = Reflect.method(Launcher.class, "getActivityLaunchOptions", View.class, Object.class);
      assertNull(LauncherWidgetEdit.launchOptions(method, launcher, host, item));
      controller.get().setContentView(host);
      host.layout(34, 85, 334, 245);
      assertNull(LauncherWidgetEdit.launchOptions(null, launcher, host, item));
      assertSame(launcher.options, LauncherWidgetEdit.launchOptions(method, launcher, host, item));
      assertSame(item, launcher.item);
      assertSame(host, launcher.viewRef.get());
      LauncherWidgetEdit.preload(launcher, new View(controller.get()));
      assertNull(launcher.preloaded);
      LauncherWidgetEdit.preload(launcher, host);
      assertSame(host, launcher.preloaded);
      host.setVisibility(View.INVISIBLE);
      assertNull(LauncherWidgetEdit.launchOptions(method, launcher, host, item));
    }
  }
}
