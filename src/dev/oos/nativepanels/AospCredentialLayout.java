package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.RelativeLayout;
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
    Placement placement = new Placement(screen, container, messages, entry, pattern);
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

  private static View find(View root, String name) {
    int id = root.getResources().getIdentifier(name, "id", Protocol.TARGET);
    return id == 0 ? null : root.findViewById(id);
  }

  static final class Placement implements View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
    private final WeakReference<View> screen, topRow;
    private final Shift keyboard, messages;
    private final boolean pattern;
    private Shift external;
    private ViewTreeObserver observer;

    Placement(View screen, View container, View messages, View topRow, boolean pattern) {
      this.pattern = pattern;
      this.screen = new WeakReference<>(screen); this.topRow = new WeakReference<>(topRow);
      keyboard = new Shift(container); this.messages = new Shift(messages);
    }

    @Override public void onViewAttachedToWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      observer = view.getViewTreeObserver(); observer.addOnGlobalLayoutListener(this);
      refresh();
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
      observer = null; restore();
    }

    @Override public void onGlobalLayout() { refresh(); }

    void refresh() {
      View root = screen.get(), row = topRow.get(), message = messages.view.get();
      if (root == null || !root.isShown()) { restore(); return; }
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
      if (external == null) {
        View outside = find(root.getRootView(), "keyguard_message_area_container");
        if (outside != null && !inside(outside, root)) external = new Shift(outside);
      }
      if (external != null) external.apply(down);
    }

    private static boolean inside(View child, View ancestor) {
      for (android.view.ViewParent parent = child.getParent(); parent instanceof View; parent = parent.getParent())
        if (parent == ancestor) return true;
      return child == ancestor;
    }

    private void restore() {
      keyboard.restore(); messages.restore(); if (external != null) external.restore();
    }
  }

  private static final class Shift {
    final WeakReference<View> view;
    final float baseline;
    float applied = Float.NaN;
    Shift(View view) {
      this.view = new WeakReference<>(view);
      Shift previous = shiftOwners.get(view);
      baseline = previous == null ? view.getTranslationY() : previous.baseline;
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
