package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeTitleTest {
  @Test public void onlyConsecutiveVersionTapsToggleTheJapaneseTitle() {
    checkToggle(822, true);
  }

  @Test @Config(qualifiers = "ja-rJP-w320dp-h720dp-night-xhdpi")
  public void compactJapaneseTitleRestoresTheWordmarkInDarkMode() {
    checkToggle(640, true);
  }

  @Test @Config(qualifiers = "zh-rTW-w320dp-h720dp-night-xhdpi")
  public void separateVersionStillTogglesInOtherLanguages() {
    checkToggle(640, false);
  }

  private void checkToggle(int width, boolean japanese) {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      TextView title = heading(controller.get(), width);
      TextView version = controller.get().getWindow().getDecorView().findViewWithTag("home_version");
      String label = title.getText().toString();
      Bitmap original = draw(title);
      Bitmap number = draw(version);
      assertEquals(japanese ? "しらさぎ" : "Shirasagi", label);
      if (japanese) assertWordmark(title, original);
      assertTrue(version.getTop() >= title.getBottom());
      assertTrue(version.getText().toString().startsWith(GitHubUpdates.INSTALLED_LABEL));
      float x = version.getWidth() / 2f, y = version.getHeight() / 2f;
      for (int i = 0; i < 6; i++) tapVersion(version, x, y, HapticFeedbackConstants.CLOCK_TICK);
      ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
      tapVersion(version, x, y, HapticFeedbackConstants.CLOCK_TICK);
      assertTrue(original.sameAs(draw(title)));
      tap(title, 10, title.getHeight() / 2f);
      for (int i = 0; i < 6; i++) tapVersion(version, x, y, HapticFeedbackConstants.CLOCK_TICK);
      assertTrue(original.sameAs(draw(title)));
      tapVersion(version, x, y, HapticFeedbackConstants.CONFIRM);
      Bitmap bird = draw(title);
      assertFalse(original.sameAs(bird));
      assertEquals(label, title.getText().toString());
      assertTrue(number.sameAs(draw(version)));

      controller.recreate();
      title = heading(controller.get(), width);
      version = controller.get().getWindow().getDecorView().findViewWithTag("home_version");
      assertTrue(bird.sameAs(draw(title)));
      for (int i = 0; i < 6; i++) tapVersion(version, x, y, HapticFeedbackConstants.CLOCK_TICK);
      tapVersion(version, x, y, HapticFeedbackConstants.CONFIRM);
      assertTrue(original.sameAs(draw(title)));
    }
  }

  private static void assertWordmark(TextView title, Bitmap actual) {
    Drawable wordmark = title.getContext().getDrawable(R.drawable.shirasagi_wordmark).mutate();
    wordmark.setTint(title.getCurrentTextColor());
    int height = title.getHeight();
    int width = Math.round(height * ((float)wordmark.getIntrinsicWidth() / wordmark.getIntrinsicHeight()));
    Bitmap expected = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    wordmark.setBounds(0, 0, width, height);
    wordmark.draw(new Canvas(expected));
    assertTrue(expected.sameAs(Bitmap.createBitmap(actual, (title.getWidth() - width) / 2, 0, width, height)));
  }

  private static TextView heading(MainActivity activity, int width) {
    ShadowLooper.idleMainLooper();
    View root = activity.getWindow().getDecorView();
    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, width, 1782);
    return root.findViewWithTag("home_title");
  }

  private static void tapVersion(View view, float x, float y, int feedback) {
    tap(view, x, y);
    assertEquals(feedback, shadowOf(view).lastHapticFeedbackPerformed());
  }

  private static void tap(View view, float x, float y) {
    long time = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
      view.dispatchTouchEvent(event);
      event.recycle();
    }
    ShadowLooper.idleMainLooper();
  }

  private static Bitmap draw(View view) {
    Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(bitmap));
    return bitmap;
  }
}
