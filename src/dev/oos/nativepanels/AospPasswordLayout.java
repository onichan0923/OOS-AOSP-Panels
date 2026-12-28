package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.widget.ViewFlipper;
import java.util.List;

/** Android 17 BouncerContent spacing for the retained password MotionLayout. */
final class AospPasswordLayout extends WindowInsetsAnimation.Callback
    implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
  private final View screen, panel, message, row, actions;
  private ViewTreeObserver observer;
  private WindowInsetsAnimation keyboard;
  private int bottom = -1;

  static void attach(View screen) {
    View panel = AospCredentialLayout.find(screen, "password_container");
    View message = AospCredentialLayout.find(screen, "keyguard_bouncer_message_container");
    View row = AospCredentialLayout.find(screen, "passwordEntry_container");
    View actions = AospCredentialLayout.find(screen, "keyguard_selector_fade_container");
    if (panel == null || message == null || row == null || actions == null
        || message.getParent() != panel || row.getParent() != panel || actions.getParent() != panel) return;
    AospCredentialLayout.centerContainer(screen, panel);
    var placement = new AospPasswordLayout(screen, panel, message, row, actions);
    screen.addOnAttachStateChangeListener(placement);
    if (screen.isAttachedToWindow()) placement.onViewAttachedToWindow(screen);
  }

  AospPasswordLayout(View screen, View panel, View message, View row, View actions) {
    super(DISPATCH_MODE_CONTINUE_ON_SUBTREE);
    this.screen = screen;
    this.panel = panel;
    this.message = message;
    this.row = row;
    this.actions = actions;
  }

  @Override public void onViewAttachedToWindow(View view) {
    // OPlus skips the flipper's AOSP animation callback on its biometric path.
    // Listen on this password view only, without replacing the flipper's listener.
    screen.setWindowInsetsAnimationCallback(this);
    observer = view.getViewTreeObserver();
    observer.addOnPreDrawListener(this);
  }

  @Override public void onViewDetachedFromWindow(View view) {
    screen.setWindowInsetsAnimationCallback(null);
    keyboard = null;
    bottom = -1;
    if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
    observer = null;
  }

  private static int bottomInset(WindowInsets insets) {
    return insets == null ? 0
        : insets.getInsets(WindowInsets.Type.ime() | WindowInsets.Type.navigationBars()).bottom;
  }

  @Override public void onPrepare(WindowInsetsAnimation animation) {
    if ((animation.getTypeMask() & WindowInsets.Type.ime()) == 0) return;
    // WindowManager publishes the final layout before the first animation frame.
    // Keep the last rendered position until the real keyboard starts moving.
    if (bottom < 0) bottom = bottomInset(screen.getRootWindowInsets());
    keyboard = animation;
  }

  @Override public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) {
    if (keyboard != null && running.contains(keyboard)) {
      bottom = bottomInset(insets);
      // The first progress callback can come after this view's pre-draw listener.
      position();
    }
    return insets;
  }

  @Override public void onEnd(WindowInsetsAnimation animation) {
    if (keyboard != animation) return;
    keyboard = null;
    screen.postInvalidateOnAnimation();
  }

  @Override public boolean onPreDraw() {
    position();
    return true;
  }

  private void position() {
    if (!screen.isShown() || !(screen.getParent() instanceof ViewFlipper flipper)
        || flipper.getCurrentView() != screen || row.getHeight() == 0) return;
    // OPlus consumes the keyboard inset without padding the security container. Use
    // the window boundary, allowing for a parent that has already resized or scrolled.
    if (keyboard == null) bottom = bottomInset(screen.getRootWindowInsets());
    View root = screen.getRootView();
    int available = root.getHeight() - bottom;
    for (View view = panel; view != root && view.getParent() instanceof View parent; view = parent)
      available -= view.getTop() - parent.getScrollY();
    // Ignore ancestor translations and scales so predictive Back still moves the whole page.
    place(Math.min(panel.getHeight(), available), root.getHeight());
  }

  void place(int height, int windowHeight) {
    if (height <= 0) return;
    float dp = panel.getResources().getDisplayMetrics().density;
    int text = message.getHeight(), field = row.getHeight(), buttons = actions.getHeight();
    int top, input, action;
    if (actions.getRight() <= row.getLeft() || row.getRight() <= actions.getLeft()) {
      // Keep the ROM's two landscape panes. Only move controls on the vertical axis.
      action = Math.max(0, height - buttons - Math.round(24 * dp));
      input = Math.max(0, (height - field) / 2);
      top = Math.max(0, (action - text) / 2);
    } else {
      // The password variant gives the upper column 55% of the visible height.
      // Collapse the dynamic spacers before allowing the field to cover an action.
      int lockSpace = Math.round(80 * dp), actionGap = Math.round(32 * dp);
      int spare = Math.max(0, height - buttons - text - field - actionGap);
      int footer = Math.min(Math.round(48 * dp), Math.max(0, spare - lockSpace));
      action = Math.max(0, height - buttons - footer);
      int room = spare - footer;
      int half = Math.max(0, Math.round(height * 0.55f) - text - field) / 2;
      // The retained lock icon stays above the message even when the IME is tall.
      top = Math.min(room, Math.max(lockSpace, Math.min(Math.round(92 * dp), half)));
      int gap = Math.min(half, Math.round((windowHeight >= 900 * dp ? 96 : 64) * dp));
      input = top + text + Math.min(room - top, gap);
      input = Math.min(input, Math.max(0, height - field));
    }
    move(message, top);
    move(row, input);
    move(actions, action);
  }

  private static void move(View view, int top) {
    int offset = top - view.getTop();
    if (view.getTranslationY() != offset) view.setTranslationY(offset);
  }
}
