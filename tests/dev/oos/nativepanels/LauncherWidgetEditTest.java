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

  @Test public void transitionStartsAtTheRestoredWidgetBounds() throws Exception {
    try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
      View host = new View(controller.get());
      assertNull(LauncherWidgetEdit.launchOptions(host));
      controller.get().setContentView(host);
      host.layout(34, 85, 334, 245);
      int[] origin = new int[2];
      host.getLocationOnScreen(origin);
      ActivityOptions options = LauncherWidgetEdit.launchOptions(host);
      assertNotNull(options);
      assertEquals(origin[0], Reflect.method(ActivityOptions.class, "getStartX").invoke(options));
      assertEquals(origin[1], Reflect.method(ActivityOptions.class, "getStartY").invoke(options));
      assertEquals(300, Reflect.method(ActivityOptions.class, "getWidth").invoke(options));
      assertEquals(160, Reflect.method(ActivityOptions.class, "getHeight").invoke(options));
      host.setVisibility(View.INVISIBLE);
      assertNull(LauncherWidgetEdit.launchOptions(host));
    }
  }
}
