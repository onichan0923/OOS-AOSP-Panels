package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class QsBatteryViewTest {
  private final View artwork = new View(RuntimeEnvironment.getApplication());
  private final QsBatteryView host = new QsBatteryView(artwork);

  @Test public void chargeAndDensityChangesKeepTheOriginalComposeSize() {
    for (int pixels : new int[]{23, 40, 35, 46}) {
      for (int width : new int[]{pixels * 2, pixels * 2 + 9}) {
        artwork.setMinimumWidth(width);
        artwork.setMinimumHeight(pixels);
        host.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        host.layout(0, 0, host.getMeasuredWidth(), host.getMeasuredHeight());
        assertEquals(pixels, host.getHeight());
        assertEquals(width, host.getWidth());
        assertEquals(1f, artwork.getScaleX(), 0f);
        assertEquals(1f, artwork.getScaleY(), 0f);
      }
    }
  }

  @Test public void narrowHeaderPreservesAspectAndRecoversWhenSpaceReturns() {
    artwork.setMinimumWidth(100);
    artwork.setMinimumHeight(40);
    for (int available : new int[]{120, 80, 120}) {
      host.measure(View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST),
          View.MeasureSpec.UNSPECIFIED);
      assertEquals(Math.min(available, 100), host.getMeasuredWidth());
      assertEquals(available < 100 ? 32 : 40, host.getMeasuredHeight());
      assertEquals(artwork.getScaleX(), artwork.getScaleY(), 0f);
    }
  }
}
