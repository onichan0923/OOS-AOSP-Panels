package dev.oos.nativepanels;

import android.app.Fragment;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** Restore AOSP's ShadeLayoutChangeListener width input for the selected QS fragment only. */
final class QsPanelWidth {
  private Method setter;
  private int panelId, stackId;
  private Boolean applied;
  private int stackWidth, panelWidth;

  void install(PanelRuntime runtime, Class<?> compose, ShadeLayout layout) throws ReflectiveOperationException {
    Method target = compose.getDeclaredMethod("setIsNotificationPanelFullWidth", boolean.class);
    runtime.module.hook(target).setId("native-panels:qs-panel-width")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (!layout.isSelected(chain.getThisObject())) return chain.proceed();
          // OOS 17.0.2 passes false even for a full-width stack. Correct only
          // the input to Compose, leaving OOS notification and scrim policy alone.
          Boolean full = measure(((Fragment)chain.getThisObject()).getView());
          boolean reported = (boolean)chain.getArg(0);
          if (full == null) {
            applied = null;
            return chain.proceed();
          }
          Object result = full == reported ? chain.proceed() : chain.proceed(new Object[]{full});
          applied = full;
          return result;
        });
    setter = target;
  }

  // Fragment binding can precede the first layout. A pull also covers a
  // recreated fragment in a shade window whose bounds never changed.
  void onOpen(Fragment fragment) throws ReflectiveOperationException {
    if (setter == null) return;
    Boolean full = measure(fragment.getView());
    if (full != null && !full.equals(applied)) setter.invoke(fragment, full);
  }

  void reset() {
    applied = null;
    stackWidth = panelWidth = 0;
  }

  private Boolean measure(View frame) {
    if (frame == null) return null;
    if (panelId == 0) panelId = frame.getResources().getIdentifier("notification_panel", "id", Protocol.TARGET);
    if (stackId == 0) stackId = frame.getResources().getIdentifier("notification_stack_scroller", "id", Protocol.TARGET);
    return measure(frame, panelId, stackId);
  }

  Boolean measure(View frame, int panelId, int stackId) {
    stackWidth = panelWidth = 0;
    if (panelId == 0 || stackId == 0) return null;
    for (View v = frame; v != null; v = v.getParent() instanceof View parent ? parent : null) {
      if (v.getId() != panelId) continue;
      View stack = v.findViewById(stackId);
      panelWidth = v.getWidth();
      stackWidth = stack == null ? 0 : stack.getWidth();
      // Use layout widths as in Android 17. A transformed or clipped stack
      // has the same width throughout a pull. Never infer full width from 0 == 0.
      if (panelWidth <= 0 || stackWidth <= 0) return null;
      return stackWidth == panelWidth;
    }
    return null;
  }

  String report() {
    return " stack/panel=" + stackWidth + "/" + panelWidth + " fullWidth=" + applied;
  }
}
