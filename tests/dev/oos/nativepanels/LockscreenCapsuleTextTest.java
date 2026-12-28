package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LockscreenCapsuleTextTest {
  private final Context context = RuntimeEnvironment.getApplication();
  private final LockscreenCapsuleText sizes = new LockscreenCapsuleText();

  @Test public void normalizesLabelsAndRestoresEachOriginalSizeWhenDisabled() {
    FrameLayout card = new FrameLayout(context), details = new FrameLayout(context);
    TextView title = new TextView(context), artist = new TextView(context);
    Button action = new Button(context);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17);
    artist.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15);
    float buttonSize = action.getTextSize();
    card.addView(details);
    details.addView(title);
    details.addView(artist);
    card.addView(action);
    sizes.apply(card, 20);
    sizes.apply(card, 20);
    assertEquals(20, title.getTextSize(), 0);
    assertEquals(20, artist.getTextSize(), 0);
    assertTrue(title.getTypeface().isBold());
    assertEquals(buttonSize, action.getTextSize(), 0);
    sizes.apply(card, 22);
    sizes.refresh();
    assertEquals(17, title.getTextSize(), 0);
    assertEquals(15, artist.getTextSize(), 0);
  }

  @Test public void detachingOrRebindingNeverLeaksTheOverrideIntoAnotherCard() {
    TextView title = new TextView(context);
    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16);
    sizes.apply(title, 20);
    sizes.onViewDetachedFromWindow(title);
    assertEquals(16, title.getTextSize(), 0);
    sizes.apply(title, 20);
    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 19);
    sizes.onViewDetachedFromWindow(title);
    assertEquals(19, title.getTextSize(), 0);
  }

  @Test public void preservesThePluginsAutomaticFittingOptions() {
    TextView title = new TextView(context);
    int[] options = {10, 12, 14};
    title.setAutoSizeTextTypeUniformWithPresetSizes(options, TypedValue.COMPLEX_UNIT_PX);
    sizes.apply(title, 18);
    assertEquals(18, title.getTextSize(), 0);
    sizes.refresh();
    assertEquals(TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM, title.getAutoSizeTextType());
    assertArrayEquals(options, title.getAutoSizeTextAvailableSizes());
  }
}
