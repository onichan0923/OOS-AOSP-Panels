package dev.oos.nativepanels;

import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Match live mini cards to the ROM's ordinary notification capsule. */
final class LockscreenCapsuleText implements View.OnAttachStateChangeListener {
  private record Size(float original, float applied, int[] autoSizes) {}
  private final WeakHashMap<TextView, Size> sizes = new WeakHashMap<>();
  private final WeakHashMap<View, Boolean> hosts = new WeakHashMap<>();
  private Configuration configuration;
  private float target;
  volatile boolean ready;

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    String base = "com.oplus.systemui.notification.lockscreen.";
    Class<?> item = runtime.type(base + "capsule.CapsuleItemView");
    Method entry = item.getMethod("getEntry");
    Method mini = runtime.type(base + "seedling.CapsuleSeedingData").getMethod("getMiniCardView");
    Method size = runtime.type(base + "notification.CapsuleNotificationCardView")
        .getMethod("applyG3TextSize", TextView.class);
    Method layout = item.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
    runtime.module.hook(layout).setId("native-panels:lock-capsule-text")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          View host = (View) chain.getThisObject();
          if (hosts.put(host, true) == null) host.addOnAttachStateChangeListener(this);
          if (!runtime.enabled(Protocol.LOCK_CAPSULE_TEXT)) return result;
          Object data = entry.invoke(host);
          if (!mini.getDeclaringClass().isInstance(data) || !(mini.invoke(data) instanceof View card))
            return result;
          Display display = host.getDisplay();
          if (display == null || display.getState() != Display.STATE_ON) return result;
          // The plugin's own Resources can have different IDs. Ask the same
          // SystemUI helper used for notification titles and bodies once per configuration.
          Configuration current = host.getResources().getConfiguration();
          if (configuration == null || !current.equals(configuration)) {
            TextView sample = new TextView(host.getContext());
            size.invoke(null, sample);
            target = sample.getTextSize();
            configuration = new Configuration(current);
          }
          if (target > 0) apply(card, target);
          return result;
        });
    ready = true;
  }

  void apply(View child, float px) {
    if (child instanceof ViewGroup group) {
      for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i), px);
    } else if (child instanceof TextView label && !(label instanceof Button) && !(label instanceof EditText)) {
      float current = label.getTextSize();
      boolean automatic = label.getAutoSizeTextType() != TextView.AUTO_SIZE_TEXT_TYPE_NONE;
      if (!automatic && Math.abs(current - px) < .5f) return;
      Size previous = sizes.get(label);
      boolean ours = previous != null && current == previous.applied && !automatic;
      float original = ours ? previous.original : current;
      int[] presets = ours ? previous.autoSizes : null;
      if (automatic) {
        // TextView ignores setTextSize while automatic fitting is enabled.
        presets = label.getAutoSizeTextAvailableSizes();
        if (presets.length == 0) return;
        label.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
      }
      if (previous == null) label.addOnAttachStateChangeListener(this);
      label.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
      sizes.put(label, new Size(original, label.getTextSize(), presets));
    }
  }

  // Release labels when the plugin moves them out of the compact card. Don't
  // undo a newer text size supplied by OOS after a rebind or font scale change.
  private void restore(TextView label, Size size) {
    label.removeOnAttachStateChangeListener(this);
    if (label.getTextSize() != size.applied || label.getAutoSizeTextType() != TextView.AUTO_SIZE_TEXT_TYPE_NONE)
      return;
    label.setTextSize(TypedValue.COMPLEX_UNIT_PX, size.original);
    if (size.autoSizes != null)
      label.setAutoSizeTextTypeUniformWithPresetSizes(size.autoSizes, TypedValue.COMPLEX_UNIT_PX);
  }

  @Override public void onViewAttachedToWindow(View view) {}

  @Override public void onViewDetachedFromWindow(View view) {
    if (view instanceof TextView label) {
      Size size = sizes.remove(label);
      if (size != null) restore(label, size);
    } else {
      hosts.remove(view);
      view.removeOnAttachStateChangeListener(this);
    }
  }

  void refresh() {
    sizes.forEach(this::restore);
    sizes.clear();
    for (View host : hosts.keySet()) host.requestLayout();
  }
}
