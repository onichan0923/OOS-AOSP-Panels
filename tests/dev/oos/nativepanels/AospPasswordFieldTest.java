package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port-night-mdpi")
public class AospPasswordFieldTest {
  Activity activity;
  FrameLayout row;
  EditText mPasswordEntry;
  ImageView mSwitchImeButton;
  Drawable mDefaultPasswordFieldBackground, mFocusedPasswordFieldBackground;
  int clicks;

  @Before public void setUp() {
    activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    FrameLayout screen = new FrameLayout(activity);
    row = new FrameLayout(activity);
    screen.addView(row, new FrameLayout.LayoutParams(280, -2));
    mPasswordEntry = new EditText(activity);
    mPasswordEntry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    row.addView(mPasswordEntry);
    mSwitchImeButton = new ImageView(activity);
    mSwitchImeButton.setImageDrawable(new ColorDrawable(Color.BLACK));
    mSwitchImeButton.setImageTintList(ColorStateList.valueOf(Color.BLACK));
    mSwitchImeButton.setOnClickListener(v -> clicks++);
    FrameLayout.LayoutParams button = new FrameLayout.LayoutParams(-2, -2);
    button.bottomMargin = 12;
    row.addView(mSwitchImeButton, button);
    activity.setContentView(screen);
    AospPasswordField.attach(screen, this);
    layout();
  }

  private void layout() {
    row.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    row.layout(0, 0, 280, row.getMeasuredHeight());
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void darkSwitcherAndOutlineShareTheSystemColorEvenAfterAControllerReset() {
    int color = activity.getColor(android.R.color.system_on_surface_variant_dark);
    assertTrue(Color.luminance(color) >
        Color.luminance(activity.getColor(android.R.color.system_on_surface_variant_light)));
    assertEquals(color, mSwitchImeButton.getImageTintList().getDefaultColor());
    assertSame(mDefaultPasswordFieldBackground, mPasswordEntry.getBackground());
    assertSame(mDefaultPasswordFieldBackground, mFocusedPasswordFieldBackground);
    assertEquals(276, mPasswordEntry.getWidth());
    assertEquals(56, mPasswordEntry.getHeight());
    assertEquals(48, mSwitchImeButton.getWidth());
    assertEquals(48, mSwitchImeButton.getHeight());
    assertEquals(4, mSwitchImeButton.getTop());
    assertEquals(274, mSwitchImeButton.getRight());
    assertEquals(16, mPasswordEntry.getPaddingStart());
    assertEquals(56, mPasswordEntry.getPaddingEnd());
    assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, mPasswordEntry.getGravity());
    assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, mPasswordEntry.getInputType());
    mSwitchImeButton.performClick();
    assertEquals(1, clicks);

    mPasswordEntry.setBackgroundTintList(ColorStateList.valueOf(Color.RED));
    Drawable outline = mPasswordEntry.getBackground();
    outline.setBounds(0, 0, 276, 56);
    Bitmap pixels = Bitmap.createBitmap(276, 56, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(pixels);
    outline.setState(new int[]{android.R.attr.state_enabled, android.R.attr.state_focused});
    outline.draw(canvas);
    assertEquals(color, pixels.getPixel(138, 1));
    assertEquals(Color.TRANSPARENT, pixels.getPixel(0, 0));
    assertEquals(Color.TRANSPARENT, pixels.getPixel(138, 28));
    pixels.eraseColor(0);
    outline.setState(new int[]{android.R.attr.state_enabled});
    outline.draw(canvas);
    assertEquals(color, pixels.getPixel(138, 0));
    assertEquals(Color.TRANSPARENT, pixels.getPixel(138, 1));
  }

  @Test @Config(qualifiers = "port-notnight-mdpi")
  public void lightPaletteAndNoSwitcherCenterTheSameEditor() {
    assertEquals(activity.getColor(android.R.color.system_on_surface_variant_light),
        mSwitchImeButton.getImageTintList().getDefaultColor());
    mSwitchImeButton.setVisibility(View.GONE);
    layout();
    assertEquals(Gravity.CENTER, mPasswordEntry.getGravity());
    assertEquals(16, mPasswordEntry.getPaddingEnd());
    assertEquals(2, mPasswordEntry.getLeft());
    mSwitchImeButton.setVisibility(View.VISIBLE);
    layout();
    assertEquals(56, mPasswordEntry.getPaddingEnd());
    assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, mPasswordEntry.getGravity());
  }
}
