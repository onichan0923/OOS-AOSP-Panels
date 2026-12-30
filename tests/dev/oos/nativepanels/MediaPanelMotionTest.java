package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;

public class MediaPanelMotionTest {
  interface Controller {
    Object getDialogIdentity();
    void startDrawingInOverlayOf(Object overlay);
    boolean shouldAnimateExit();
    void onExitAnimationCancelled();
  }

  private static final class Player implements Controller {
    final Object card = new Object();
    Object overlay;
    boolean hidden;

    @Override public Object getDialogIdentity() { return card; }
    @Override public void startDrawingInOverlayOf(Object overlay) {
      this.overlay = overlay;
      hidden = true;
    }
    @Override public boolean shouldAnimateExit() { return true; }
    @Override public void onExitAnimationCancelled() { hidden = false; }
  }

  @Test public void preserveLaunchAndLetSystemUiRestoreTheRealPlayerOnDismiss() {
    Player original = new Player();
    Controller transition = (Controller) PanelMotion.mediaCardExit(Controller.class, original);
    assertSame(original.card, transition.getDialogIdentity());
    Object overlay = new Object();
    transition.startDrawingInOverlayOf(overlay);
    assertSame(overlay, original.overlay);
    assertTrue(original.hidden);

    assertFalse(transition.shouldAnimateExit());
    assertTrue(original.shouldAnimateExit());
    // AnimatedDialog calls this before falling back to its window exit animation.
    transition.onExitAnimationCancelled();
    assertFalse(original.hidden);
  }
}
