package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MediaPanelMotionTest {
  @Test public void onlyTheOutputButtonBoundsParticipateInBothDirections() throws Exception {
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      FrameLayout player = new FrameLayout(activity.get());
      ImageButton button = new ImageButton(activity.get());
      player.addView(button);
      activity.get().setContentView(player);
      button.layout(480, 28, 564, 112);
      button.setTranslationX(-10);
      View anchor = PanelMotion.outputAnchor(button, FrameLayout.class);
      assertEquals(1, player.getChildCount());
      assertSame(button, player.getChildAt(0));
      assertSame(player, anchor.getParent());
      assertTrue(anchor.isAttachedToWindow());
      assertEquals(470, anchor.getLeft());
      assertEquals(28, anchor.getTop());
      assertEquals(84, anchor.getWidth());
      assertEquals(84, anchor.getHeight());
      var shape = (GradientDrawable) anchor.getBackground();
      assertEquals(42f, shape.getCornerRadius(), .01f);
      assertEquals(Color.TRANSPARENT, shape.getColor().getDefaultColor());
      assertFalse(anchor.isClickable());
      assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, anchor.getImportantForAccessibility());

      anchor.setVisibility(View.INVISIBLE);
      assertTrue(button.isShown());
      assertTrue(player.isShown());
      anchor.setVisibility(View.VISIBLE);
      button.layout(28, 14, 76, 62);
      assertSame(anchor, PanelMotion.outputAnchor(button, FrameLayout.class));
      assertEquals(18, anchor.getLeft());
      assertEquals(48, anchor.getWidth());
      assertEquals(24f, shape.getCornerRadius(), .01f);
      player.removeView(button);
      assertNull(PanelMotion.outputAnchor(button, FrameLayout.class));
    }
  }
}
