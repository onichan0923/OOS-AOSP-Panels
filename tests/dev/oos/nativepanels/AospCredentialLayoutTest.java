package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import android.widget.ViewFlipper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port-mdpi")
public class AospCredentialLayoutTest {
  @Test public void nativeMaxWidthContainerAndItsHeadingAreCenteredInTheFullWidthParent() {
    try (ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      RelativeLayout pin = new RelativeLayout(activity.get());
      FrameLayout container = new FrameLayout(activity.get());
      View heading = new View(activity.get());
      activity.get().setContentView(pin);
      pin.addView(container, new RelativeLayout.LayoutParams(420, 1000));
      container.addView(heading, new FrameLayout.LayoutParams(-1, 50));
      layout(pin);
      assertEquals(0, container.getLeft());
      assertTrue(AospCredentialLayout.centerContainer(pin, container));
      layout(pin);
      assertEquals(40, container.getLeft()); assertEquals(420, container.getWidth());
      assertEquals(250, container.getLeft() + heading.getLeft() + heading.getWidth() / 2);
      assertEquals(1000, container.getHeight());
      assertEquals(1, container.getScaleX(), 0); assertEquals(1, container.getScaleY(), 0);
      assertFalse(AospCredentialLayout.centerContainer(pin, container));
      pin.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); layout(pin);
      assertEquals(40, container.getLeft());
    }
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void predictiveBackScalesOnlyContentAndKeepsAllFourCornersCovered() {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      FrameLayout outer = new FrameLayout(activity.get()), content = new FrameLayout(activity.get());
      outer.setId(View.generateViewId());
      content.setId(View.generateViewId());
      outer.setBackgroundColor(0xff112233);
      content.setBackgroundColor(0xff445566);
      var originalOuter = outer.getBackground();
      var originalContent = content.getBackground();
      ViewFlipper flipper = new ViewFlipper(activity.get());
      View screen = new View(activity.get());
      screen.setBackgroundColor(0xff000000);
      flipper.addView(screen);
      flipper.addView(new View(activity.get()));
      content.addView(flipper, new FrameLayout.LayoutParams(100, 100, Gravity.CENTER));
      outer.addView(content);
      activity.get().setContentView(outer);
      int scrim = 0xffffeeee;
      var binding = new AospBouncerSurface.Binding(screen, outer.getId(), content.getId(), scrim);
      binding.listen();
      layout(outer);
      Bitmap image = Bitmap.createBitmap(500, 1000, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(image);
      for (float scale : new float[]{1f, .9f, .8f, 1f}) {
        content.setScaleX(scale);
        content.setScaleY(scale);
        image.eraseColor(0);
        outer.draw(canvas);
        for (int x : new int[]{0, 499}) {
          for (int y : new int[]{0, 999}) assertEquals(scrim, image.getPixel(x, y));
        }
        assertEquals(scrim, image.getPixel(100, 200));
        assertEquals(0xff000000, image.getPixel(250, 500));
        assertEquals(scale == 1f ? 0xff000000 : scrim, image.getPixel(202, 500));
      }
      flipper.setDisplayedChild(1);
      binding.onGlobalLayout();
      assertSame(originalOuter, outer.getBackground());
      assertSame(originalContent, content.getBackground());
      flipper.setDisplayedChild(0);
      binding.onGlobalLayout();
      outer.removeView(content);
      assertSame(originalOuter, outer.getBackground());
      assertSame(originalContent, content.getBackground());
    }
  }

  @Test public void nativeScrimCoversContainerAndRestoresItForOtherScreens() {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      FrameLayout host = new FrameLayout(activity.get());
      host.setId(View.generateViewId());
      host.setBackgroundColor(0xff123456);
      var original = host.getBackground();
      View screen = new View(activity.get());
      activity.get().setContentView(host);
      var binding = new AospBouncerSurface.Binding(screen, 0, host.getId(), 0xccffeeee);
      binding.listen();
      host.addView(screen, new FrameLayout.LayoutParams(420, 1000));
      assertEquals(0xccffeeee, ((android.graphics.drawable.ColorDrawable)host.getBackground()).getColor());
      assertNull(screen.getBackground());
      screen.setVisibility(View.GONE);
      binding.onGlobalLayout();
      assertSame(original, host.getBackground());
      screen.setVisibility(View.VISIBLE);
      binding.onGlobalLayout();
      host.removeView(screen);
      assertSame(original, host.getBackground());
      host.addView(screen);
      View incoming = new View(activity.get());
      new AospBouncerSurface.Binding(incoming, 0, host.getId(), 0xcc334455).listen();
      host.addView(incoming);
      host.removeView(screen);
      host.removeView(incoming);
      assertSame(original, host.getBackground());
      host.addView(screen);
      var other = new android.graphics.drawable.ColorDrawable(0xff998877);
      host.setBackground(other);
      host.removeView(screen);
      assertSame(other, host.getBackground());
    }
  }

  private static void layout(View view) {
    view.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
    view.layout(0, 0, 500, 1000);
  }

  @Test public void movesKeyboardAndHeadingInOppositeDirectionsWithoutChangingKeysOrRootAnimation() {
    try (Fixture f = new Fixture()) {
      f.pin.setTranslationY(7);
      f.placement.refresh();
      assertEquals(-64, f.keyboard.getTranslationY(), 0);
      assertEquals(95, f.keyboard.getTranslationY() + f.messages.getTranslationY(), 0);
      assertEquals(7, f.pin.getTranslationY(), 0);
      assertEquals(250, f.key.getWidth()); assertEquals(250, f.key.getHeight());
      assertEquals(1, f.keyboard.getScaleX(), 0); assertEquals(1, f.keyboard.getScaleY(), 0);
      Rect hit = new Rect(); f.keyboard.getHitRect(hit);
      assertEquals(-64, hit.top);
      f.pin.setTranslationY(20); f.placement.refresh();
      assertEquals(20, f.pin.getTranslationY(), 0);
      assertEquals(-64, f.keyboard.getTranslationY(), 0);
    }
  }

  @Test public void repeatedLayoutsNeverAccumulateAndHiddenOrDetachedInputsRestorePresentation() {
    try (Fixture f = new Fixture()) {
      for (int i = 0; i < 10; i++) f.placement.refresh();
      assertEquals(-64, f.keyboard.getTranslationY(), 0);
      assertEquals(159, f.messages.getTranslationY(), 0);
      f.pin.setVisibility(View.GONE); f.placement.refresh();
      assertEquals(0, f.keyboard.getTranslationY(), 0); assertEquals(0, f.messages.getTranslationY(), 0);
      f.pin.setVisibility(View.VISIBLE); f.placement.refresh();
      assertEquals(-64, f.keyboard.getTranslationY(), 0);
      f.placement.onViewDetachedFromWindow(f.pin);
      assertEquals(0, f.keyboard.getTranslationY(), 0); assertEquals(0, f.messages.getTranslationY(), 0);
    }
  }

  @Test public void shortWindowsKeepEntryRowClearOfTheLoweredHeading() {
    try (Fixture f = new Fixture()) {
      f.row.layout(0, 219, 500, 259);
      f.placement.refresh();
      assertEquals(-16, f.keyboard.getTranslationY(), 0);
      float headingBottom = f.messages.getBottom() + f.keyboard.getTranslationY() + f.messages.getTranslationY();
      assertTrue(f.row.getTop() + f.keyboard.getTranslationY() >= headingBottom + 8);
    }
  }

  @Test public void patternHeadingClearsTheWholeGridEvenWithAShortWindow() {
    try (Fixture f = new Fixture()) {
      f.row.layout(0, 200, 500, 700);
      var placement = new AospCredentialLayout.Placement(f.pin, f.keyboard, f.messages, f.row, true, f.row, f.row, null);
      placement.refresh();
      float headingBottom = f.messages.getBottom() + f.keyboard.getTranslationY() + f.messages.getTranslationY();
      assertEquals(f.row.getTop() + f.keyboard.getTranslationY() - 8, headingBottom, 0);
      assertEquals(500, f.row.getHeight());
      assertEquals(0, f.row.getTranslationX(), 0);
      assertEquals(0, f.row.getTranslationY(), 0);
      placement.onViewDetachedFromWindow(f.pin);
    }
  }

  @Test public void veryShortWindowsAlsoLimitThePromptMovement() {
    try (Fixture f = new Fixture()) {
      f.row.layout(0, 140, 500, 180);
      f.placement.refresh();
      assertEquals(0, f.keyboard.getTranslationY(), 0);
      assertEquals(32, f.messages.getTranslationY(), 0);
    }
  }

  @Test @Config(qualifiers = "port-476dpi")
  public void fractionalDisplayDensityKeepsBothTextTransformsOnPhysicalPixels() {
    try (Fixture f = new Fixture()) {
      f.pin.layout(0, 0, 1272, 2772); f.keyboard.layout(0, 0, 1249, 2772);
      f.messages.layout(0, 0, 1249, 267); f.row.layout(0, 736, 1249, 938);
      f.placement.refresh();
      assertEquals(2.975f, f.pin.getResources().getDisplayMetrics().density, .0001f);
      assertEquals(-190, f.keyboard.getTranslationY(), 0);
      assertEquals(283, f.keyboard.getTranslationY() + f.messages.getTranslationY(), 0);
      assertEquals(Math.round(f.messages.getTranslationY()), f.messages.getTranslationY(), 0);
      assertTrue(Math.abs(95 * 2.975f - 283) < .5f);
      assertEquals(1, f.messages.getScaleX(), 0); assertEquals(1, f.messages.getScaleY(), 0);
    }
  }

  @Test public void pinCollapsesItsSpacersBeforeMovingControlsTogether() {
    try (Fixture f = new Fixture()) {
      f.pin.getRootView().layout(0, 0, 500, 1200);
      f.pin.layout(0, 0, 500, 1000);
      f.keyboard.layout(0, 0, 500, 1000);
      View first = new View(f.activity.get()), action = new View(f.activity.get());
      f.keyboard.addView(first);
      f.keyboard.addView(action);
      f.messages.layout(0, 0, 500, 56);
      f.row.layout(0, 240, 500, 280);
      first.layout(30, 500, 110, 580);
      f.key.layout(210, 800, 290, 880);
      action.layout(0, 920, 500, 968);
      var placement = new AospCredentialLayout.Placement(f.pin, f.keyboard, f.messages, f.row,
          false, first, f.key, action);
      placement.refresh();
      assertEquals(92, f.keyboard.getY() + f.messages.getY(), 0);
      assertEquals(92 + 56 + 96, f.keyboard.getY() + f.row.getY() + 5, 0);
      assertEquals(1000 - 48 - 48, f.keyboard.getY() + action.getY(), 0);
      assertEquals(32, action.getY() - f.key.getBottom(), 0);
      for (int height = 514; height <= 900; height += 7) {
        int start = height - 450;
        f.keyboard.setBottom(height);
        first.layout(30, start, 110, start + 80);
        f.key.layout(210, start + 300, 290, start + 380);
        action.layout(0, height - 60, 500, height - 12);
        placement.refresh();
        assertTrue(f.keyboard.getY() + f.messages.getY() >= 0);
        assertTrue(f.row.getY() + 5 >= f.messages.getY() + 56);
        assertTrue(first.getTop() >= f.row.getY() + 35);
        assertTrue(action.getY() >= f.key.getBottom());
        assertTrue(f.keyboard.getY() + action.getY() + 48 <= height);
      }
      placement.onViewDetachedFromWindow(f.pin);
      assertEquals(0, action.getTranslationY(), 0);
      assertEquals(0, f.row.getTranslationY(), 0);
    }
  }

  @Test public void splitPatternCentersTheWholeGridIndependentlyOfTheOtherPane() {
    try (Fixture f = new Fixture()) {
      f.pin.getRootView().layout(0, 0, 900, 500);
      f.pin.layout(0, 0, 900, 400);
      f.keyboard.layout(0, 0, 900, 400);
      View action = new View(f.activity.get());
      f.keyboard.addView(action);
      f.messages.layout(0, 0, 450, 56);
      f.row.layout(500, 20, 850, 370);
      action.layout(0, 340, 450, 388);
      var placement = new AospCredentialLayout.Placement(f.pin, f.keyboard, f.messages, f.row,
          true, f.row, f.row, action);
      placement.refresh();
      assertEquals(25, f.keyboard.getY() + f.row.getTop(), 0);
      assertEquals(48, f.keyboard.getY() + f.messages.getY(), 0);
      assertEquals(400 - 48, f.keyboard.getY() + action.getY() + 48, 0);
      assertEquals(0, f.row.getTranslationY(), 0);
      placement.onViewDetachedFromWindow(f.pin);
    }
  }

  private static final class Fixture implements AutoCloseable {
    final ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).setup().visible();
    final FrameLayout pin = new FrameLayout(activity.get()), keyboard = new FrameLayout(activity.get());
    final View messages = new View(activity.get()), row = new View(activity.get()), key = new View(activity.get());
    final AospCredentialLayout.Placement placement;
    Fixture() {
      activity.get().setContentView(pin); pin.addView(keyboard);
      keyboard.addView(messages); keyboard.addView(row); keyboard.addView(key);
      pin.layout(0, 0, 500, 1000); keyboard.layout(0, 0, 500, 1000);
      messages.layout(0, 0, 500, 100); row.layout(0, 350, 500, 400); key.layout(100, 500, 350, 750);
      placement = new AospCredentialLayout.Placement(pin, keyboard, messages, row, false, null, null, null);
      assertTrue(pin.isShown());
    }
    @Override public void close() { placement.onViewDetachedFromWindow(pin); activity.pause().stop().destroy(); }
  }
}
