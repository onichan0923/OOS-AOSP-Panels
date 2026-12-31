package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import one.dot.couiexpressive.hooks.systemui.NotificationHook;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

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

  @Test public void reusedPanelTakesTheCurrentFillOnEachOpenEvenWithIdenticalCorners() {
    try (var controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
      Activity activity = controller.get();
      Card row = new Card(activity);
      Guts guts = new Guts(activity);
      row.addView(guts);
      activity.setContentView(row);
      guts.mBackground.setColor(Color.WHITE);
      guts.mBackground.setCornerRadii(row.mBackgroundNormal.mCornerRadii);
      var sibling = (GradientDrawable) guts.mBackground.getConstantState().newDrawable();
      Resources base = activity.getResources();
      var resources = new Resources(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration()) {
        int fill, loads;
        @Override public int getIdentifier(String name, String type, String pkg) {
          if (Protocol.TARGET.equals(pkg) && "drawable".equals(type) && "notification_guts_bg".equals(name))
            return 123;
          return super.getIdentifier(name, type, pkg);
        }
        @Override public Drawable getDrawable(int id, Theme theme) {
          if (id != 123) return super.getDrawable(id, theme);
          loads++;
          GradientDrawable fresh = new GradientDrawable();
          fresh.setColor(fill);
          return fresh;
        }
      };
      View content = new View(new ContextWrapper(activity) {
        @Override public Resources getResources() { return resources; }
      });
      for (int color : new int[]{Color.BLACK, Color.WHITE, Color.DKGRAY}) {
        resources.fill = color;
        NotificationControlCorners.bind(content, row, null, () -> {});
        guts.removeAllViews();
        guts.addView(content);
        assertEquals(color, guts.mBackground.getColor().getDefaultColor());
        assertArrayEquals(row.mBackgroundNormal.mCornerRadii, guts.mBackground.getCornerRadii(), 0);
        content.layout(0, 0, 400, 320);
        content.layout(0, 0, 400, 480);
        assertEquals(Color.WHITE, sibling.getColor().getDefaultColor());
      }
      assertEquals(3, resources.loads);
    }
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
      NotificationControlCorners.bind(content, row, null, () -> {});
      guts.addView(content);
      assertArrayEquals(corners(84, 14), guts.mBackground.getCornerRadii(), 0);
      int height = 300;
      for (float[] radii : new float[][] {corners(14, 84), corners(14, 14), corners(84, 84)}) {
        row.mBackgroundNormal.base.setCornerRadii(radii);
        content.layout(0, 0, 600, height++);
        assertArrayEquals(radii, guts.mBackground.getCornerRadii(), 0);
      }
      assertNull(sibling.getCornerRadii());
      NotificationControlCorners.bind(content, row, null, () -> {});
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

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void openingAndRelayoutKeepTheExactCoeSurfaceEvenWhenTheRomDrawableNeverChanges() throws Exception {
    try (var controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
      Activity activity = controller.get();
      Card row = new Card(activity);
      Guts guts = new Guts(activity);
      row.addView(guts);
      activity.setContentView(row);
      View content = new View(activity);
      guts.addView(new View(activity), 0, 0);
      guts.mBackground.setCornerRadius(3f);
      NotificationHook hook = new NotificationHook();
      guts.mBackground.setColor(Color.WHITE);
      TextView label = new TextView(activity);
      label.addTextChangedListener(hook.new HeaderWatcher());
      Object source = NotificationFooterColors.findSource(label);
      hook.drawStates.put(row, new NotificationHook.DrawState(corners(9, 9)));
      for (float[] shape : new float[][] {corners(14, 84), corners(84, 14), corners(84, 84), corners(14, 14),
          corners(10.5f, 102.5f), corners(28, 14), corners(14, 28)}) {
        float[] stock = corners(shape[0] > 14 ? 56 : 14, shape[4] > 14 ? 56 : 14);
        System.arraycopy(stock, 0, row.mBackgroundNormal.mCornerRadii, 0, 8);
        row.mBackgroundNormal.base.setCornerRadii(stock);
        float[] drawn = shape.clone();
        hook.drawStates.put(row.mBackgroundNormal, new NotificationHook.DrawState(drawn));
        boolean[] install = {false};
        assertEquals("COE/" + Math.round(shape[0]) + "/" + Math.round(shape[4]),
            NotificationControlCorners.bind(content, row, source, () -> install[0] = true));
        assertEquals(shape[0] < stock[0] || shape[4] < stock[4], install[0]);
        drawn[0] = 0;
        if (content.getParent() != null) guts.removeView(content);
        assertEquals(3f, guts.mBackground.getCornerRadius(), 0);
        guts.addView(content);
        assertArrayEquals(shape, guts.mBackground.getCornerRadii(), 0);
        content.layout(0, 0, 600, 500);
        content.layout(0, 0, 600, 750);
        assertArrayEquals(shape, guts.mBackground.getCornerRadii(), 0);
        assertArrayEquals(stock, row.mBackgroundNormal.base.getCornerRadii(), 0);
        assertRenderedCorners(guts, shape, stock, install[0]);
      }
      hook.drawStates.clear();
      assertEquals("SystemUI", NotificationControlCorners.bind(content, row, source, () -> {}));
      guts.removeView(content);
      guts.addView(content);
      assertArrayEquals(row.mBackgroundNormal.mCornerRadii, guts.mBackground.getCornerRadii(), 0);
    }
  }

  private static void assertRenderedCorners(Guts guts, float[] visible, float[] stock, boolean customClip) {
    // Reproduce the parent row's rounded clip around the taller NotificationGuts background.
    Bitmap result = Bitmap.createBitmap(360, 460, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(result);
    Path clip = new Path();
    clip.addRoundRect(0, 10, 360, 440, stock, Path.Direction.CW);
    Path actual = NotificationControlCorners.clip(guts, clip);
    assertEquals(customClip, actual != clip);
    canvas.clipPath(actual);
    guts.mBackground.setBounds(0, 10, 360, 440);
    guts.mBackground.draw(canvas);
    assertEquals(0, Color.alpha(result.getPixel(180, 9)));
    assertEquals(0, Color.alpha(result.getPixel(180, 440)));
    for (int corner = 0; corner < 4; corner++) {
      // The diagonal crosses a circular corner at r * (1 - 1/sqrt(2)).
      int crossing = Math.round(visible[corner * 2] * .29289322f);
      for (int distance : new int[]{crossing - 2, crossing + 2}) {
        int x = corner == 0 || corner == 3 ? distance : 359 - distance;
        int y = corner < 2 ? 10 + distance : 439 - distance;
        assertEquals(distance < crossing ? 0 : 255, Color.alpha(result.getPixel(x, y)));
      }
    }
  }

  @Test public void staleOrInvalidCoeGeometryFallsBackToTheCurrentCard() {
    try (var controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
      Activity activity = controller.get();
      Card first = new Card(activity), next = new Card(activity);
      View content = new View(activity);
      NotificationHook hook = new NotificationHook();
      for (float[] invalid : new float[][] {null, new float[4], corners(Float.NaN, 84), corners(14, -1)}) {
        hook.drawStates.put(first.mBackgroundNormal, new NotificationHook.DrawState(invalid));
        assertEquals("SystemUI", NotificationControlCorners.bind(content, first, hook, () -> {}));
      }
      assertEquals("SystemUI", NotificationControlCorners.bind(content, first, new Object(), () -> {}));
      hook.drawStates.put(first.mBackgroundNormal, new NotificationHook.DrawState(corners(0, 84)));
      assertEquals("COE/0/84", NotificationControlCorners.bind(content, first, hook, () -> {}));
      Guts guts = new Guts(activity);
      next.addView(guts);
      activity.setContentView(next);
      guts.addView(content);
      assertArrayEquals(next.mBackgroundNormal.mCornerRadii, guts.mBackground.getCornerRadii(), 0);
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
