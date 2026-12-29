package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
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
import org.robolectric.shadows.ShadowChoreographer;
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
      if (japanese) {
        assertWordmark(title, original);
      } else {
        assertEquals(900, title.getTypeface().getWeight());
        assertTrue(title.getTypeface().isItalic());
      }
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
      ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS);
      Bitmap bird = draw(title);
      Rect group = bounds(bird);
      Rect plain = bounds(original);
      assertTrue(group.left < plain.left && group.right > plain.right);
      assertEquals(title.getWidth() / 2f, group.exactCenterX(), 4f);
      assertTrue(group.left > 0 && group.right < title.getWidth());
      // The resting title is shifted intact, with no resampling or overlap.
      Bitmap text = Bitmap.createBitmap(original, plain.left, 0, plain.width(), original.getHeight());
      assertTrue(text.sameAs(Bitmap.createBitmap(bird, group.left, 0, plain.width(), bird.getHeight())));
      int textEnd = group.left + plain.width();
      Rect egret = bounds(Bitmap.createBitmap(bird, textEnd, 0, group.right - textEnd, bird.getHeight()));
      assertTrue(egret.left > 0);
      assertEquals(title.getHeight() / 2f, egret.exactCenterY(), 2f);
      if (japanese) {
        // Visible spans in the original sign, excluding transparent vector margins.
        assertEquals(762f / 1107f, (float)egret.width() / plain.width(), .02f);
        assertEquals(329f / 349f, (float)egret.height() / plain.height(), .03f);
      }
      assertEquals(label, title.getText().toString());
      assertTrue(number.sameAs(draw(version)));

      controller.recreate();
      title = heading(controller.get(), width);
      version = controller.get().getWindow().getDecorView().findViewWithTag("home_version");
      assertTrue(bird.sameAs(draw(title)));
      for (int i = 0; i < 6; i++) tapVersion(version, x, y, HapticFeedbackConstants.CLOCK_TICK);
      tapVersion(version, x, y, HapticFeedbackConstants.CONFIRM);
      ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS);
      assertTrue(original.sameAs(draw(title)));
    }
  }

  private static Rect bounds(Bitmap image) {
    Rect rect = new Rect();
    for (int y = 0; y < image.getHeight(); y++)
      for (int x = 0; x < image.getWidth(); x++)
        if (android.graphics.Color.alpha(image.getPixel(x, y)) >= 32) rect.union(x, y, x + 1, y + 1);
    return rect;
  }

  @Test public void entersFromRightAndContinuesOffTheLeftWithoutMovingVersion() {
    boolean paused = ShadowChoreographer.isPaused();
    var delay = ShadowChoreographer.getFrameDelay();
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      TextView title = heading(screen.get(), 822);
      View version = title.getRootView().findViewWithTag("home_version");
      int versionTop = version.getTop();
      Bitmap plain = draw(title);
      ShadowChoreographer.setPaused(true);
      ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(10));
      for (int i = 0; i < 7; i++) version.performClick();
      advance(22);
      Rect entering = bounds(draw(title));
      advance(40);
      Rect parked = bounds(draw(title));
      assertTrue(entering.left < bounds(plain).left);
      assertTrue(parked.left < entering.left && parked.right < entering.right);
      for (int i = 0; i < 7; i++) version.performClick();
      advance(50);
      Rect exiting = bounds(draw(title));
      assertTrue(exiting.left < parked.left && exiting.right < parked.right);
      advance(20);
      assertTrue(plain.sameAs(draw(title)));
      assertEquals(versionTop, version.getTop());
    } finally {
      ShadowChoreographer.setFrameDelay(delay);
      ShadowChoreographer.setPaused(paused);
    }
  }

  private static void advance(int frames) {
    for (int i = 0; i < frames; i++) ShadowLooper.idleMainLooper(10, TimeUnit.MILLISECONDS);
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
