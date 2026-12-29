package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NotificationControlCornersTest {
  static float[] corners(float top, float bottom) {
    return new float[] {top, top, top, top, bottom, bottom, bottom, bottom};
  }

  static class Normal {
    final float[] mCornerRadii = corners(56, 14);
    final GradientDrawable base = new GradientDrawable();
    GradientDrawable getBaseBackgroundLayer() { return base; }
  }

  static class Card extends FrameLayout {
    final Normal mBackgroundNormal = new Normal();
    Card(Activity activity) { super(activity); }
  }

  static class Guts extends FrameLayout {
    final GradientDrawable mBackground = new GradientDrawable();
    Guts(Activity activity) { super(activity); }
  }

  @Test public void firstLastMiddleAndStandaloneKeepTheirPaintedCornersUntilRebound() {
    try (var controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
      Activity activity = controller.get();
      Card row = new Card(activity);
      Guts guts = new Guts(activity);
      row.addView(guts);
      activity.setContentView(row);
      guts.mBackground.setCornerRadius(3f);
      var sibling = (GradientDrawable) guts.mBackground.getConstantState().newDrawable();
      View content = new View(activity);
      row.mBackgroundNormal.base.setCornerRadii(corners(84, 14));
      NotificationControlCorners.bind(content);
      guts.addView(content);
      assertArrayEquals(corners(84, 14), guts.mBackground.getCornerRadii(), 0);
      int height = 300;
      for (float[] radii : new float[][] {corners(14, 84), corners(14, 14), corners(84, 84)}) {
        row.mBackgroundNormal.base.setCornerRadii(radii);
        content.layout(0, 0, 600, height++);
        assertArrayEquals(radii, guts.mBackground.getCornerRadii(), 0);
      }
      assertNull(sibling.getCornerRadii());
      NotificationControlCorners.bind(content);
      guts.removeView(content);
      assertNull(guts.mBackground.getCornerRadii());
      assertEquals(3f, guts.mBackground.getCornerRadius(), 0);
      assertArrayEquals(corners(84, 84), row.mBackgroundNormal.base.getCornerRadii(), 0);
      guts.addView(content);
      assertArrayEquals(corners(84, 84), guts.mBackground.getCornerRadii(), 0);
      guts.removeView(content);
      assertEquals(3f, guts.mBackground.getCornerRadius(), 0);
    }
  }

  @Test public void fallbackCopiesSystemUiRadiiWithoutSharingTheLiveArray() throws Exception {
    Normal normal = new Normal();
    float[] copy = NotificationControlCorners.radii(normal);
    normal.mCornerRadii[0] = 0;
    assertArrayEquals(corners(56, 14), copy, 0);
    assertNull(NotificationControlCorners.radii(new Object() { final float[] mCornerRadii = new float[4]; }));
  }
}
