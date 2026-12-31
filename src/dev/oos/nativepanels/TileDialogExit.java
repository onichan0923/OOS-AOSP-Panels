package dev.oos.nativepanels;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;

/** Return the tile to Compose before its QS host moves out from under a closing dialog. */
final class TileDialogExit {
  interface OpenDialogs { Collection<?> get() throws Throwable; }

  private final OpenDialogs dialogs;
  private final ArrayList<WeakReference<Object>> sources = new ArrayList<>();
  private int finished;

  TileDialogExit(OpenDialogs dialogs) { this.dialogs = dialogs; }

  void track(Object source) {
    if (source == null) return;
    sources.removeIf(ref -> ref.get() == null || ref.get() == source);
    sources.add(new WeakReference<>(source));
  }

  void clear() { sources.clear(); }
  int finished() { return finished; }

  private boolean owns(Object identity) {
    if (identity == null) return false;
    for (var ref : sources) if (ref.get() == identity) return true;
    return false;
  }

  private static boolean closing(float previous, float current) {
    // The ROM can report a fully open shade just below 1 during layout.
    return previous > .001f && current >= 0f && current < .999f && current < previous;
  }

  void expansion(float oldShade, float shade, float oldQs, float qs) throws Throwable {
    if (sources.isEmpty() || (!closing(oldShade, shade) && !closing(oldQs, qs))) return;
    try {
      // AnimatedDialog keeps drawing the source in its own window until the exit spring
      // settles. end() runs its normal cleanup, which can remove the dialog from this set.
      for (Object dialog : dialogs.get().toArray()) {
        if (!owns(Reflect.call(dialog, "getDialogIdentity"))
            || !Boolean.TRUE.equals(Reflect.get(dialog, "isDismissing"))) continue;
        Object animation = Reflect.call(dialog, "getAnimation");
        if (animation != null && Boolean.TRUE.equals(Reflect.call(animation, "isRunning"))) {
          Reflect.call(animation, "end");
          finished++;
        }
      }
    } finally {
      clear();
    }
  }
}
