package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Dialog;
import android.content.Context;
import android.os.Process;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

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
}
