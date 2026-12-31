package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Process;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PrivacyPanelTest {
  private static int highlight(Context context) {
    var attrs = context.obtainStyledAttributes(new int[]{android.R.attr.colorControlHighlight});
    try {
      return attrs.getColorStateList(0).getDefaultColor();
    } finally {
      attrs.recycle();
    }
  }

  @Test public void cardInflaterAndDrawablesUseTheNativeWindowHighlightInBothThemes() {
    for (boolean dark : new boolean[]{true, false}) {
      int lightTheme = android.R.style.Theme_DeviceDefault_Light_Dialog;
      int darkTheme = android.R.style.Theme_DeviceDefault_Dialog;
      int theme = dark ? darkTheme : lightTheme;
      var shade = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), dark ? lightTheme : darkTheme);
      var original = LayoutInflater.from(shade);
      int before = highlight(shade);
      int expected = highlight(new Dialog(shade, theme).getContext());
      assertNotEquals(before, expected);
      var request = new PrivacyPanel.Request(shade, theme, Process.myUserHandle(), dark);
      assertEquals(expected, highlight(request));
      assertEquals(expected, highlight(LayoutInflater.from(request).getContext()));
      assertEquals(before, highlight(shade));
      assertSame(original, LayoutInflater.from(shade));
    }
  }

  @Test public void missingDialogStyleKeepsTheOriginalInflaterAndTheme() {
    Context shade = RuntimeEnvironment.getApplication();
    var request = new PrivacyPanel.Request(shade, 0, Process.myUserHandle(), false);
    assertSame(LayoutInflater.from(shade), LayoutInflater.from(request));
    assertSame(shade.getTheme(), request.getTheme());
  }

  @Test public void outsideTapsReachNativeBackdropOnlyAfterCardAppears() {
    try (var host = Robolectric.buildActivity(Activity.class).setup().visible()) {
      Context context = host.get();
      FrameLayout decor = new FrameLayout(context);
      FrameLayout backdrop = new FrameLayout(context);
      FrameLayout guard = new FrameLayout(context);
      FrameLayout card = new FrameLayout(context);
      View body = new View(context);
      body.setId(android.R.id.content);
      card.addView(body);
      card.setClickable(true);
      guard.setClickable(true);
      guard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      int[] dismissals = {0};
      backdrop.setOnClickListener(v -> dismissals[0]++);
      decor.addView(new View(context), 0, 0);
      backdrop.addView(new View(context), 0, 0);
      backdrop.addView(guard, -1, -1);
      backdrop.addView(card, new FrameLayout.LayoutParams(-1, 100, Gravity.CENTER));
      decor.addView(backdrop, -1, -1);
      host.get().setContentView(decor);
      ShadowLooper.idleMainLooper();

      // Leave a different, interactive sibling alone, even at the same index.
      guard.setOnClickListener(v -> fail());
      PrivacyPanel.restoreOutsideDismiss(decor);
      decor.getViewTreeObserver().dispatchOnPreDraw();
      assertEquals(View.VISIBLE, guard.getVisibility());
      guard.setOnClickListener(null);

      card.setVisibility(View.INVISIBLE);
      PrivacyPanel.restoreOutsideDismiss(decor);
      decor.getViewTreeObserver().dispatchOnPreDraw();
      tap(decor, 10);
      assertEquals(0, dismissals[0]);
      card.setVisibility(View.VISIBLE);
      decor.getViewTreeObserver().dispatchOnPreDraw();
      assertEquals(View.GONE, guard.getVisibility());
      tap(decor, decor.getHeight() / 2);
      assertEquals(0, dismissals[0]);
      tap(decor, 10);
      tap(decor, decor.getHeight() - 10);
      assertEquals(2, dismissals[0]);

      // The module's preview has no chip transition.
      guard.setVisibility(View.VISIBLE);
      PrivacyPanel.restoreOutsideDismiss(decor);
      decor.getViewTreeObserver().dispatchOnPreDraw();
      tap(decor, 10);
      assertEquals(3, dismissals[0]);
    }
  }

  private static void tap(View view, int y) {
    long time = SystemClock.uptimeMillis();
    for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(time, time, action, view.getWidth() / 2f, y, 0);
      assertTrue(view.dispatchTouchEvent(event));
      event.recycle();
    }
    ShadowLooper.idleMainLooper();
  }
}
