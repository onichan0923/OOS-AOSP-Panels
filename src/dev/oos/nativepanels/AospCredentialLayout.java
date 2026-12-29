package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.RelativeLayout;
import android.widget.ViewFlipper;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Changes only presentation coordinates; native input, size and animations are retained. */
final class AospCredentialLayout {
  private static final WeakHashMap<View, Shift> shiftOwners = new WeakHashMap<>();
  private final WeakHashMap<View, Placement> placements = new WeakHashMap<>();

  void attach(View screen, boolean pattern) {
    if (placements.containsKey(screen)) return;
    View container = find(screen, pattern ? "pattern_container" : "pin_container");
    View messages = find(screen, "keyguard_bouncer_message_container");
    if (container == null) return;
    centerContainer(screen, container);
    if (messages == null) return;
    View entry = find(screen, pattern ? "lockPatternView" : "row0");
    Placement placement = new Placement(screen, container, messages, entry, pattern,
        pattern ? entry : find(screen, "key1"), pattern ? entry : find(screen, "key0"),
        find(screen, "keyguard_selector_fade_container"));
    placements.put(screen, placement);
    screen.addOnAttachStateChangeListener(placement);
    if (screen.isAttachedToWindow()) placement.onViewAttachedToWindow(screen);
  }

  static boolean centerContainer(View screen, View container) {
    // Retained XML uses layout_gravity, which RelativeLayout ignores. Its native
    // maxWidth can make this direct child narrower than the full-screen input view.
    if (container.getParent() != screen || !(container.getLayoutParams() instanceof RelativeLayout.LayoutParams params)
        || params.getRule(RelativeLayout.CENTER_HORIZONTAL) != 0) return false;
    params.addRule(RelativeLayout.CENTER_HORIZONTAL);
    container.setLayoutParams(params);
    return true;
  }

  String report() {
    for (Placement placement : placements.values()) {
      View root = placement.screen.get(), keyboard = placement.keyboard.view.get(), messages = placement.messages.view.get();
      if (root != null && root.isShown() && keyboard != null && messages != null)
        return (placement.pattern ? "Pattern" : "PIN") + " position: keyboardY=" + keyboard.getTranslationY()
            + " promptDeltaY=" + (keyboard.getTranslationY() + messages.getTranslationY());
    }
    return "Input position: hidden";
  }

  static View find(View root, String name) {
    int id = root.getResources().getIdentifier(name, "id", Protocol.TARGET);
    return id == 0 ? null : root.findViewById(id);
  }

  // Measure in layout coordinates, excluding temporary entrance and Back transforms.
  static int availableHeight(View panel, int bottom) {
    View root = panel.getRootView();
    int available = root.getHeight() - bottom;
    for (View view = panel; view != root && view.getParent() instanceof View parent; view = parent)
      available -= view.getTop() - parent.getScrollY();
    return Math.min(panel.getHeight(), available);
  }

  static final class Placement implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private final WeakReference<View> screen, first, last;
    private final Shift keyboard, messages, entry, actions;
    private final AospActionEntrance entrance = new AospActionEntrance();
    private final boolean pattern;
    private Shift external;
    private boolean searched;
    private ViewTreeObserver observer;

    Placement(View screen, View container, View messages, View topRow, boolean pattern,
        View first, View last, View actions) {
      this.pattern = pattern;
      this.screen = new WeakReference<>(screen);
      this.first = new WeakReference<>(first); this.last = new WeakReference<>(last);
      entry = new Shift(topRow); this.actions = new Shift(actions);
      keyboard = new Shift(container); this.messages = new Shift(messages);
    }

    @Override public void onViewAttachedToWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
      observer = view.getViewTreeObserver(); observer.addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
      observer = null; restore(); external = null; searched = false;
    }

    @Override public boolean onPreDraw() { refresh(); return true; }

    void refresh() {
      View root = screen.get(), row = entry.view.get(), message = messages.view.get();
      if (root == null || !root.isShown()
          || (root.getParent() instanceof ViewFlipper flipper && flipper.getCurrentView() != root)) {
        restore(); return;
      }
      if (!searched) {
        searched = true;
        View outside = find(root.getRootView(), "keyguard_message_area_container");
        if (outside != null && !inside(outside, root)) external = new Shift(outside);
      }
      View panel = keyboard.view.get(), start = first.get(), end = last.get(), action = actions.view.get();
      if (panel != null && message != null && row != null && start != null && end != null && action != null
          && message.getParent() == panel && row.getParent() == panel && start.getParent() == panel
          && end.getParent() == panel && action.getParent() == panel && action.getHeight() > 0
          && start.getHeight() > 0 && end.getHeight() > 0 && end.getBottom() > start.getTop()) {
        WindowInsets insets = root.getRootWindowInsets();
        int nav = insets == null ? 0 : insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        int height = availableHeight(panel, nav);
        if (height > 0) {
          if (observer != null) entrance.show(action);
          place(panel, height, message, row, start, end, action);
          return;
        }
      }
      // Unknown OEM layouts may only expose the original row and heading.
      entry.restore(); actions.restore(); entrance.reset(action);
      float density = root.getResources().getDisplayMetrics().density;
      float down = Math.round(95 * density), up = Math.round(64 * density);
      // Keep the entry row clear of the heading on short or landscape windows.
      if (row != null && message != null && row.getHeight() > 0 && (pattern || row.getTop() > 0)) {
        // The whole pattern area is interactive, unlike the centered PIN entry in row0.
        int entryTop = row.getTop();
        if (!pattern) entryTop += Math.max(0, (row.getHeight() - Math.round(42 * density)) / 2);
        int space = Math.max(0, entryTop - message.getBottom() - Math.round(8 * density));
        down = Math.min(down, space);
        up = Math.min(up, space - down);
      }
      keyboard.apply(-up);
      // This group is inside the keyboard container: compensate its upward
      // movement so the heading and its secondary prompt move down together.
      messages.apply(up + down);
      if (external != null) external.apply(down);
    }

    private void place(View panel, int height, View message, View row, View start, View end, View action) {
      float dp = row.getResources().getDisplayMetrics().density;
      int pad = end.getBottom() - start.getTop();
      int available = Math.max(0, height - message.getHeight() - action.getHeight());
      int output = pattern ? 0 : Math.min(row.getHeight(), Math.round(30 * dp));
      int top, input, buttons, outputTop;
      if (action.getWidth() > 0 && end.getWidth() > 0
          && (action.getRight() <= end.getLeft() || end.getRight() <= action.getLeft())) {
        int margin = Math.min(Math.round(48 * dp), Math.max(0, available - output) / 2);
        top = margin;
        input = Math.max(0, (height - pad) / 2);
        buttons = height - margin - action.getHeight();
        outputTop = Math.max(top + message.getHeight(), Math.min((height - output) / 2, buttons - output));
      } else {
        // Collapse the spacers before moving any input under another control.
        int room = Math.max(0, available - pad - output);
        top = Math.min(Math.round(92 * dp), room);
        int spare = room - top;
        int gap = Math.min(Math.round(32 * dp), spare / 2);
        int bottom = Math.min(Math.round(48 * dp), spare - gap);
        int maxGap = Math.round((row.getRootView().getHeight() >= 900 * dp ? 96 : 64) * dp);
        buttons = height - bottom - action.getHeight();
        input = buttons - gap - pad;
        outputTop = top + message.getHeight() + Math.min(maxGap, spare - gap - bottom);
      }
      // Move all keys together. SystemUI remains free to animate individual keys.
      // The non-clipping panel can draw its heading above its own top, but
      // the emergency action must stay within the parent's touch bounds.
      int shift = Math.max(buttons + action.getHeight() - panel.getHeight(), input - start.getTop());
      keyboard.apply(shift);
      messages.apply(top - message.getTop() - shift);
      if (!pattern) {
        int inset = Math.max(0, (row.getHeight() - row.getPaddingBottom() - output) / 2);
        entry.apply(outputTop - row.getTop() - inset - shift);
      }
      actions.apply(buttons - action.getTop() - shift + entrance.offset(action));
      if (external != null) external.apply(top - message.getTop());
    }

    private static boolean inside(View child, View ancestor) {
      for (android.view.ViewParent parent = child.getParent(); parent instanceof View; parent = parent.getParent())
        if (parent == ancestor) return true;
      return child == ancestor;
    }

    private void restore() {
      entrance.reset(actions.view.get());
      entry.restore(); actions.restore(); keyboard.restore(); messages.restore();
      if (external != null) external.restore();
    }
  }

  private static final class Shift {
    final WeakReference<View> view;
    final float baseline;
    float applied = Float.NaN;
    Shift(View view) {
      this.view = new WeakReference<>(view);
      Shift previous = shiftOwners.get(view);
      baseline = view == null ? 0 : previous == null ? view.getTranslationY() : previous.baseline;
    }
    void apply(float offset) {
      View target = view.get(); if (target == null) return;
      // Keep cached text layers on physical pixels at non-integer display scales.
      applied = Math.round(baseline + offset);
      shiftOwners.put(target, this);
      if (target.getTranslationY() != applied) target.setTranslationY(applied);
    }
    void restore() {
      View target = view.get();
      if (target != null && shiftOwners.get(target) == this) {
        if (target.getTranslationY() == applied) target.setTranslationY(baseline);
        shiftOwners.remove(target);
      }
      applied = Float.NaN;
    }
  }
}
