package dev.oos.nativepanels;

import static org.junit.Assert.assertEquals;

import android.view.View;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port")
public class NotificationRowInsetTest {
  static final class Stack extends View {
    int side = 56, state;
    Stack() { super(RuntimeEnvironment.getApplication()); }
  }

  private final Stack stack = new Stack();
  private float inset(float original) throws ReflectiveOperationException {
    Field side = Reflect.field(Stack.class, "side"), state = Reflect.field(Stack.class, "state");
    return NotificationStackScrim.rowInset(original, stack, side, state);
  }

  @Test public void followsTheActualSideMarginAfterADensityChange() throws Exception {
    assertEquals(56, inset(84), 0f);
    stack.side = 48;
    assertEquals(48, inset(72), 0f);
    assertEquals(0, inset(0), 0f);
    stack.side = 0;
    assertEquals(72, inset(72), 0f);
  }

  @Test public void lockscreenAndLockedShadeKeepTheirOwnPadding() throws Exception {
    for (int state : new int[]{1, 2}) {
      stack.state = state;
      assertEquals(84, inset(84), 0f);
      assertEquals(986, NotificationStackScrim.clipStart(986, 84, inset(84)), 0f);
    }
  }

  @Test public void firstRowRetainsItsRoundedTopWithMediaAndWhileScrolling() throws Exception {
    for (float edge : new float[]{902, 1546, 1421.5f}) {
      float firstRow = edge + inset(84);
      assertEquals(firstRow, NotificationStackScrim.clipStart(edge + 84, 84, inset(84)), 0f);
    }
    assertEquals(0, NotificationStackScrim.clipStart(0, 84, 56), 0f);
    assertEquals(70, NotificationStackScrim.clipStart(70, 84, 56), 0f);
    assertEquals(1000, NotificationStackScrim.clipStart(1000, 0, 56), 0f);
  }

  @Test @Config(qualifiers = "land")
  public void splitShadeKeepsItsOwnPadding() throws Exception {
    assertEquals(84, inset(84), 0f);
  }
}
