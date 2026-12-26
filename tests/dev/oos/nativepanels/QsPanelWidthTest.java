package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class QsPanelWidthTest {
  private final Context context = RuntimeEnvironment.getApplication();
  private final FrameLayout panel = new FrameLayout(context);
  private final FrameLayout column = new FrameLayout(context);
  private final View qs = new View(context), stack = new View(context);
  private final QsPanelWidth width = new QsPanelWidth();

  @org.junit.Before public void createShade() {
    panel.setId(View.generateViewId());
    stack.setId(View.generateViewId());
    panel.addView(column);
    column.addView(qs);
    column.addView(stack);
  }

  private Boolean fullWidth() {
    return width.measure(qs, panel.getId(), stack.getId());
  }

  @Test public void closingUnderADialogDoesNotChangeTheWidthInput() {
    panel.layout(0, 0, 1440, 3168);
    stack.layout(0, 0, 1440, 3168);
    assertEquals(Boolean.TRUE, fullWidth());
    qs.setTranslationY(-1546f);
    stack.setScaleX(.92f);
    stack.setVisibility(View.INVISIBLE);
    assertEquals(Boolean.TRUE, fullWidth());
    stack.setVisibility(View.VISIBLE);
    qs.setTranslationY(0);
    assertEquals(Boolean.TRUE, fullWidth());
  }

  @Test public void rotationAndInsetsUseTheStackAndPanelInTheSameWindow() {
    FrameLayout window = new FrameLayout(context);
    window.addView(panel);
    window.layout(0, 0, 3168, 1440);
    panel.layout(96, 0, 3072, 1440);
    stack.layout(1488, 0, 2976, 1440);
    assertEquals(Boolean.FALSE, fullWidth());
    stack.layout(0, 0, 2976, 1440);
    assertEquals(Boolean.TRUE, fullWidth());
    panel.layout(0, 0, 1440, 3168);
    stack.layout(0, 0, 1440, 3168);
    assertEquals(Boolean.TRUE, fullWidth());
  }

  @Test public void missingOrUnmeasuredViewsLeaveTheHostValueAlone() {
    assertNull(fullWidth());
    panel.layout(0, 0, 1440, 3168);
    assertNull(fullWidth());
    stack.layout(0, 0, 1440, 3168);
    assertNull(width.measure(qs, 0, stack.getId()));
    assertNull(width.measure(qs, panel.getId(), 0));
    column.removeView(stack);
    assertNull(fullWidth());
    column.addView(stack);
    column.removeView(qs);
    assertNull(fullWidth());
  }
}
