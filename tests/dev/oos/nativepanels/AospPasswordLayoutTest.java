package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.widget.FrameLayout;
import android.widget.ViewFlipper;
import java.util.List;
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
    assertEquals(615, message.getX() + message.getWidth() / 2f, 0);
    assertEquals(22, message.getY(), 0);
    assertEquals(102, row.getY(), 0);
    assertEquals(156, actions.getY() + actions.getHeight(), 0);
    layout.place(104, 411);
    assertEquals(0, message.getTranslationX(), 0);
    assertEquals(56, actions.getY(), 0);
    assertEquals(52, row.getY() + row.getHeight() / 2f, 0);
    actions.layout(420, 302, 820, 350);
    row.layout(65, 202, 345, 258);
    message.layout(420, 0, 820, 56);
    layout.place(120, 411);
    assertEquals(205, message.getX() + message.getWidth() / 2f, 0);
    assertEquals(120, row.getY() + row.getHeight(), 0);
    actions.layout(0, 845, 411, 893);
    message.layout(0, 0, 411, 56);
    layout.place(905, 905);
    assertEquals(0, message.getTranslationX(), 0);
  }

  private static WindowInsets frameInsets(int bottom) {
    return new WindowInsets.Builder()
        .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, bottom))
        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 24)).build();
  }

  @Test public void systemAnimationDrivesBothDirectionsEvenWhenRootAlreadyReportsTheEnd() throws Exception {
    layout.onViewAttachedToWindow(screen);
    layout.onPreDraw();
    var clock = (android.animation.ValueAnimator) Reflect.get(Reflect.get(layout, "entrance"), "clock");
    assertEquals(583, clock.getDuration());
    clock.setCurrentPlayTime(120);
    layout.onPreDraw();
    assertEquals(0, actions.getAlpha(), 0);
    assertEquals(905 - 24 - 48 - 48 + 80, actions.getY(), 0);
    clock.setCurrentPlayTime(300);
    layout.onPreDraw();
    assertTrue(actions.getAlpha() > 0 && actions.getAlpha() < 1);
    clock.end();
    layout.onPreDraw();
    assertEquals(1, actions.getAlpha(), 0);
    float initial = actions.getY();
    WindowInsetsAnimation show = new WindowInsetsAnimation(WindowInsets.Type.ime(), null, 300);
    screen.dispatchWindowInsetsAnimationPrepare(show);
    ime = 405;
    layout.onPreDraw();
    assertEquals(initial, actions.getY(), 0);
    for (int height : new int[]{24, 90, 201, 377, 405}) {
      WindowInsets insets = frameInsets(height);
      assertSame(insets, screen.dispatchWindowInsetsAnimationProgress(insets, List.of(show)));
      layout.onPreDraw();
      assertEquals(905 - height - 48 - 48, actions.getY(), 0);
    }
    screen.dispatchWindowInsetsAnimationEnd(show);
    float open = row.getY();
    WindowInsetsAnimation hide = new WindowInsetsAnimation(WindowInsets.Type.ime(), null, 200);
    screen.dispatchWindowInsetsAnimationPrepare(hide);
    ime = 0;
    layout.onPreDraw();
    assertEquals(open, row.getY(), 0);
    screen.dispatchWindowInsetsAnimationProgress(frameInsets(380), List.of(hide));
    assertTrue(row.getY() > open && row.getY() < 244);
    screen.dispatchWindowInsetsAnimationProgress(frameInsets(180), List.of(hide));
    assertEquals(905 - 180 - 48 - 48, actions.getY(), 0);
    screen.dispatchWindowInsetsAnimationEnd(hide);
    layout.onPreDraw();
    assertEquals(initial, actions.getY(), 0);
    assertEquals(244, row.getY(), 0);
    layout.onViewDetachedFromWindow(screen);
  }

  @Test public void interruptedAnimationIgnoresStaleEndAndUnrelatedBars() {
    layout.onPreDraw();
    WindowInsetsAnimation show = new WindowInsetsAnimation(WindowInsets.Type.ime(), null, 300);
    WindowInsetsAnimation hide = new WindowInsetsAnimation(WindowInsets.Type.ime(), null, 200);
    WindowInsetsAnimation bars = new WindowInsetsAnimation(WindowInsets.Type.statusBars(), null, 200);
    layout.onPrepare(show);
    layout.onProgress(frameInsets(220), List.of(show));
    layout.onPrepare(hide);
    layout.onEnd(show);
    layout.onPrepare(bars);
    layout.onProgress(frameInsets(0), List.of(bars));
    layout.onEnd(bars);
    layout.onPreDraw();
    assertEquals(905 - 220 - 48 - 48, actions.getY(), 0);
    layout.onProgress(frameInsets(115), List.of(hide));
    assertEquals(905 - 115 - 48 - 48, actions.getY(), 0);
    layout.onEnd(hide);
    layout.onPreDraw();
    assertEquals(905 - 24 - 48 - 48, actions.getY(), 0);
  }
}
