package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "560dpi")
public class NotificationFooterSpacingTest {
  private static class Algorithm { float mPaddingBetweenElements; }
  private static class Stack extends FrameLayout {
    final Algorithm mStackScrollAlgorithm = new Algorithm();
    Stack(Context context) { super(context); }
  }

  private final Context app = RuntimeEnvironment.getApplication();
  private final Stack stack = new Stack(app);
  private final FrameLayout footer = new FrameLayout(app);
  private final FrameLayout content = new FrameLayout(app);
  private final FrameLayout row = new FrameLayout(app);
  private final Button clear = new Button(app);
  private final NotificationFooterSpacing spacing = new NotificationFooterSpacing();

  private int dp(int value) {
    return Math.round(value * app.getResources().getDisplayMetrics().density);
  }

  public NotificationFooterSpacingTest() {
    stack.addView(footer);
    footer.addView(content, -1, -2);
    content.setPaddingRelative(3, dp(12), 7, 5);
    content.addView(row, -1, -2);
    row.addView(clear, -1, dp(48));
    var fill = new InsetDrawable(new ColorDrawable(Color.RED), 0, dp(4), 0, dp(4));
    clear.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.BLUE), fill, null));
  }

  @Test public void nativeAndThemedDividersGiveTheSamePaintedGapWithoutShrinkingTouchTargets() {
    for (int divider : new int[] {8, 4, 2, 8}) {
      stack.mStackScrollAlgorithm.mPaddingBetweenElements = dp(divider);
      spacing.bind(footer, clear);
      int width = View.MeasureSpec.makeMeasureSpec(dp(320), View.MeasureSpec.EXACTLY);
      footer.measure(width, View.MeasureSpec.UNSPECIFIED);
      footer.layout(0, 0, dp(320), footer.getMeasuredHeight());
      assertEquals(dp(18), dp(divider) + row.getTop() + clear.getTop() + dp(4));
      assertEquals(dp(48), clear.getHeight());
      assertEquals(3, content.getPaddingStart());
      assertEquals(7, content.getPaddingEnd());
      assertEquals(5, content.getPaddingBottom());
    }
    spacing.reset();
    assertEquals(dp(12), content.getPaddingTop());
  }

  @Test @Config(qualifiers = "420dpi")
  public void unsupportedStacksAndInvalidValuesKeepTheOriginalLayout() {
    stack.mStackScrollAlgorithm.mPaddingBetweenElements = dp(8);
    spacing.bind(footer, clear);
    assertEquals(dp(18), dp(8) + content.getPaddingTop() + dp(4));
    for (float invalid : new float[] {-1, Float.NaN, dp(20)}) {
      stack.mStackScrollAlgorithm.mPaddingBetweenElements = invalid;
      spacing.bind(footer, clear);
      assertEquals(dp(12), content.getPaddingTop());
    }
    stack.removeView(footer);
    new FrameLayout(app).addView(footer);
    spacing.bind(footer, clear);
    assertEquals(dp(12), content.getPaddingTop());
    assertEquals("", spacing.status());
  }
}
