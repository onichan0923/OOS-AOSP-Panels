package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NotificationBoundsTest {
  static class Stack extends View {
    int mStatusBarState;
    float mExpandedHeight = 90f;
    boolean mInHeadsUpPinnedMode, mHeadsUpAnimatingAway, mLaunchingNotification, mLaunchingNotificationNeedsToBeClipped;
    Stack() { super(RuntimeEnvironment.getApplication()); layout(0, 0, 150, 200); }
  }

  @Test public void followCurrentHeightUnlessSystemUiOwnsTheTransition() throws Exception {
    Stack stack = new Stack();
    var bounds = new NotificationBounds(Stack.class);
    assertEquals(0f, bounds.edge(stack, NotificationStackScrim.progress(.3f, 0)), 0);
    assertEquals(90f, bounds.edge(stack, NotificationStackScrim.progress(1f, .4f)), 0);
    assertTrue(Float.isNaN(bounds.edge(stack, 1)));
    stack.mInHeadsUpPinnedMode = true;
    assertTrue(Float.isNaN(bounds.edge(stack, 0)));
    stack.mInHeadsUpPinnedMode = false;
    stack.mHeadsUpAnimatingAway = true;
    assertTrue(Float.isNaN(bounds.edge(stack, .6f)));
    stack.mHeadsUpAnimatingAway = false;
    stack.mLaunchingNotification = true;
    assertFalse(bounds.ordinary(stack));
    stack.mLaunchingNotification = false;
    stack.mStatusBarState = CombinedQsExpansion.KEYGUARD;
    assertFalse(bounds.ordinary(stack));
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void clipOnlyForThisDrawAndRestoreEvenOnThrow() throws Throwable {
    Stack view = new Stack();
    Canvas canvas = new Canvas(Bitmap.createBitmap(150, 200, Bitmap.Config.ARGB_8888));
    Rect before = canvas.getClipBounds();
    var chain = (XposedInterface.Chain)Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> {
          if (method.getName().equals("getArg")) return canvas;
          assertEquals("proceed", method.getName());
          assertEquals(new Rect(0, 8, 150, 80), canvas.getClipBounds());
          throw new IllegalStateException();
        });
    assertNull(NotificationBounds.draw(chain, view, 0, 0));
    assertThrows(IllegalStateException.class, () -> NotificationBounds.draw(chain, view, 8, 80));
    assertEquals(before, canvas.getClipBounds());
    assertEquals(1, canvas.getSaveCount());
  }
}
