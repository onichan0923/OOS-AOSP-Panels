package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.os.Process;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class HubAndBubbleTest {
  @Test public void acceptOnlyLauncherBroadcastWithMatchingIdentity() {
    String launcher = CombinedQsSettings.LAUNCHER_PACKAGE;
    int uid = Process.myUid();
    assertTrue(AppBubbles.trusted(launcher, uid, uid));
    assertFalse(AppBubbles.trusted("other", uid, uid));
    assertFalse(AppBubbles.trusted(null, uid, uid));
    assertFalse(AppBubbles.trusted(launcher, uid + 1, uid));
    assertFalse(AppBubbles.trusted(launcher, -1, -1));
  }

  @Test public void neverListProvidersThatOptOutOfTheLockScreen() {
    assertTrue(HubWidgetPicker.eligible(1, 3, ~8));
    assertTrue(HubWidgetPicker.eligible(2, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(1 | 8, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(4, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(1, 2, ~8));
  }

  @Test public void exitingHubRestoresOnlyOurTransitionAndKeepsCurrentLockScreenAlpha() {
    var root = new FrameLayout(RuntimeEnvironment.getApplication());
    View sibling = new View(root.getContext()), hub = new View(root.getContext());
    root.addView(sibling);
    root.addView(hub);
    assertTrue(LockscreenWidgets.Layers.ancestor(root, hub));
    assertFalse(LockscreenWidgets.Layers.ancestor(sibling, hub));
    var layers = new LockscreenWidgets.Layers();
    sibling.setTransitionAlpha(.8f);
    layers.hide(sibling);
    assertEquals(0f, sibling.getTransitionAlpha(), 0f);
    sibling.setAlpha(.5f);
    layers.restore();
    assertEquals(.5f, sibling.getAlpha(), 0f);
    assertEquals(.8f, sibling.getTransitionAlpha(), 0f);
    layers.hide(sibling);
    sibling.setTransitionAlpha(.25f);
    layers.restore();
    assertEquals(.25f, sibling.getTransitionAlpha(), 0f);
  }
}
