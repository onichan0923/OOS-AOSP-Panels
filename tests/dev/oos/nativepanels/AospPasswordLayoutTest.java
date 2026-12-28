package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ViewFlipper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port-mdpi")
public class AospPasswordLayoutTest {
  FrameLayout screen, panel;
  ViewFlipper flipper;
  View message, row, actions;
  AospPasswordLayout layout;
  int ime;

  @Before public void prepare() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    flipper = new ViewFlipper(activity);
    screen = new FrameLayout(activity) {
      @Override public WindowInsets getRootWindowInsets() {
        return new WindowInsets.Builder()
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 24))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, ime)).build();
      }
    };
    panel = new FrameLayout(activity);
    screen.addView(panel);
    flipper.addView(screen);
    flipper.addView(new View(activity));
    panel.addView(message = new View(activity));
    panel.addView(row = new View(activity));
    panel.addView(actions = new View(activity));
    activity.setContentView(flipper);
    screen.getRootView().layout(0, 0, 411, 905);
    flipper.layout(0, 0, 411, 905);
    screen.layout(0, 0, 411, 905);
    panel.layout(0, 0, 411, 905);
    message.layout(0, 0, 411, 56);
    row.layout(65, 635, 345, 691);
    actions.layout(0, 845, 411, 893);
    layout = new AospPasswordLayout(screen, panel, message, row, actions);
  }

  @Test public void rootInsetsKeepPromptBelowTheLockAndControlsAboveTheKeyboard() {
    layout.onPreDraw();
    assertEquals(92, message.getY(), 0);
    assertEquals(92 + 56 + 96, row.getY(), 0);
    assertEquals(905 - 24 - 48, actions.getY() + actions.getHeight(), 0);
    ime = 405;
    screen.setTranslationY(7);
    layout.onPreDraw();
    assertEquals(7, screen.getTranslationY(), 0);
    assertEquals((500 * 0.55f - 56 - 56) / 2, message.getY(), 0.5f);
    assertTrue(row.getY() >= message.getY() + message.getHeight());
    assertTrue(row.getY() + row.getHeight() <= actions.getY() - 32);
    assertEquals(500 - 48, actions.getY() + actions.getHeight(), 0);
    // If SystemUI also resizes, the same keyboard must only be counted once.
    panel.setBottom(500);
    layout.onPreDraw();
    assertEquals(500 - 48, actions.getY() + actions.getHeight(), 0);
    panel.setBottom(905);
    ime = 0;
    layout.onPreDraw();
    assertEquals(244, row.getY(), 0);
    assertEquals(905 - 24 - 48, actions.getY() + actions.getHeight(), 0);
  }

  @Test public void tightHeightsCollapseSpacersAndNeverRepositionOtherModes() {
    for (int height = 160; height < 500; height += 5) {
      layout.place(height, 720);
      assertTrue(message.getY() >= 0);
      assertTrue(row.getY() >= message.getY() + message.getHeight());
      assertTrue(actions.getY() >= row.getY() + row.getHeight());
      assertTrue(actions.getY() + actions.getHeight() <= height);
    }
    flipper.setDisplayedChild(1);
    row.setTranslationY(13);
    layout.onPreDraw();
    assertEquals(13, row.getTranslationY(), 0);
  }

  @Test public void landscapeRetainsSeparateActionAndInputPanes() {
    message.layout(0, 0, 400, 56);
    actions.layout(0, 302, 400, 350);
    row.layout(475, 202, 755, 258);
    layout.place(180, 411);
    assertEquals(475, row.getX(), 0);
    assertEquals(90, row.getY() + row.getHeight() / 2f, 0);
    assertTrue(message.getY() + message.getHeight() <= actions.getY());
    assertEquals(156, actions.getY() + actions.getHeight(), 0);
  }
}
