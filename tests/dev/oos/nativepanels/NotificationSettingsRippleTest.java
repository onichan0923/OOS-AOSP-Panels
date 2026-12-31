package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.ImageButton;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NotificationSettingsRippleTest {
  private static RippleDrawable ripple() {
    return new RippleDrawable(ColorStateList.valueOf(0x30808080), null, null);
  }

  private static ImageButton gear(int nativeRadius, ColorStateList... palette) {
    Context app = RuntimeEnvironment.getApplication();
    Resources base = app.getResources();
    var res = new Resources(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration()) {
      @Override public int getIdentifier(String name, String type, String pkg) {
        if (Protocol.TARGET.equals(pkg)) {
          if (palette.length > 0 && "notification_ripple_untinted_color".equals(name) && "color".equals(type))
            return 789;
          if ("info".equals(name) && "id".equals(type)) return 123;
          if ("ripple_drawable_20dp".equals(name) && "drawable".equals(type)) return 456;
        }
        return super.getIdentifier(name, type, pkg);
      }

      @Override public ColorStateList getColorStateList(int id, Theme theme) {
        return id == 789 ? palette[0] : super.getColorStateList(id, theme);
      }

      @Override public Drawable getDrawable(int id, Theme theme) {
        if (id != 456) return super.getDrawable(id, theme);
        if (nativeRadius == 0) throw new NotFoundException();
        var small = ripple();
        small.setRadius(nativeRadius);
        return small;
      }
    };
    var button = new ImageButton(new ContextWrapper(app) {
      @Override public Resources getResources() { return res; }
    });
    button.setId(123);
    return button;
  }

  @Test public void rebindsNotificationColoursWithoutReplacingTheRippleOrItsFixedRadius() {
    var palette = new ColorStateList[]{ColorStateList.valueOf(0x28000000)};
    var button = gear(40, palette);
    var ripple = new RippleDrawable(ColorStateList.valueOf(Color.WHITE), null, null) {
      ColorStateList applied;

      @Override public void setColor(ColorStateList value) {
        super.setColor(value);
        applied = value;
      }
    };
    ripple.setRadius(35);
    button.setBackground(ripple);
    NotificationControls.bindHeaderRipples(button);
    assertSame(palette[0], ripple.applied);
    palette[0] = ColorStateList.valueOf(0x30ffffff);
    NotificationControls.bindHeaderRipples(button);
    assertSame(palette[0], ripple.applied);
    assertSame(ripple, button.getBackground());
    assertEquals(35, ripple.getRadius());
  }

  @Test public void usesHostRadiusAfterLayoutWithoutChangingHitAreaOrSharedState() {
    var button = gear(60);
    var original = ripple();
    var sibling = (RippleDrawable) original.getConstantState().newDrawable();
    button.setBackground(original);
    button.setPadding(48, 48, 48, 48);
    NotificationControls.bindHeaderRipples(button);
    button.layout(0, 0, 168, 168);
    original.setBounds(0, 0, 168, 168);
    assertFalse(original.isProjected());
    assertEquals(60, original.getRadius());
    assertEquals(RippleDrawable.RADIUS_AUTO, sibling.getRadius());
    assertSame(original, button.getBackground());
    assertEquals(168, button.getWidth());
    assertEquals(48, button.getPaddingRight());
  }

  @Test public void fitsSmallerButtonsAndFallsBackWhenTheHostDrawableIsMissing() {
    for (int nativeRadius : new int[]{0, 60}) {
      var button = gear(nativeRadius);
      var ripple = ripple();
      button.setBackground(ripple);
      button.layout(0, 0, 96, 84);
      ripple.setBounds(0, 0, 96, 84);
      assertTrue(ripple.isProjected());
      NotificationControls.bindHeaderRipples(button);
      assertEquals(42, ripple.getRadius());
      assertFalse(ripple.isProjected());
    }
  }

  @Test public void respectsFixedRadiusMasksAndReplacementBeforeLayout() {
    var button = gear(40);
    var fixed = ripple();
    fixed.setRadius(35);
    button.setBackground(ripple());
    NotificationControls.bindHeaderRipples(button);
    button.setBackground(fixed);
    button.layout(0, 0, 112, 112);
    assertEquals(35, fixed.getRadius());
    var masked = new RippleDrawable(ColorStateList.valueOf(Color.GRAY), null, new ColorDrawable(Color.WHITE));
    button.setBackground(masked);
    NotificationControls.bindHeaderRipples(button);
    assertEquals(RippleDrawable.RADIUS_AUTO, masked.getRadius());
  }
}
