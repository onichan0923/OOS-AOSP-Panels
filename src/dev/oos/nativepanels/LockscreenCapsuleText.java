package dev.oos.nativepanels;

import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Use a slightly smaller version of the ROM's scaled capsule type on both card families. */
final class LockscreenCapsuleText implements View.OnAttachStateChangeListener {
  private record Size(float original, float applied, int[] autoSizes) {}
  private final WeakHashMap<TextView, Size> sizes = new WeakHashMap<>();
  private final WeakHashMap<View, Boolean> hosts = new WeakHashMap<>();
  private Configuration configuration;
  private float target;
  private int titleId, contentId;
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
          if (data == null) return result;
          Display display = host.getDisplay();
          if (display == null || display.getState() != Display.STATE_ON) return result;
          // The plugin's own Resources can have different IDs. Ask the same
          // SystemUI helper used for notification titles and bodies once per configuration.
          Configuration current = host.getResources().getConfiguration();
          if (configuration == null || !current.equals(configuration)) {
            TextView sample = new TextView(host.getContext());
            size.invoke(null, sample);
            target = compactSize(sample.getTextSize());
            titleId = host.getResources().getIdentifier("tv_capsule_title", "id", Protocol.TARGET);
            contentId = host.getResources().getIdentifier("tv_capsule_content", "id", Protocol.TARGET);
            configuration = new Configuration(current);
          }
          if (target <= 0) return result;
          if (mini.getDeclaringClass().isInstance(data)) {
            if (mini.invoke(data) instanceof View card) apply(card, target);
          } else {
            applyNotification(host, titleId, contentId, target);
          }
          return result;
        });
    ready = true;
  }

  static float compactSize(float scaledSize) {
    // The G3 helper has already applied the user's font scale to the 12dp base.
    return scaledSize * (11f / 12f);
  }

  // Incoming and outgoing notification cards can coexist. Leave the count badge alone.
  void applyNotification(View child, int title, int content, float px) {
    if (child instanceof ViewGroup group) {
      for (int i = 0; i < group.getChildCount(); i++)
        applyNotification(group.getChildAt(i), title, content, px);
    } else if (child.getId() > 0 && (child.getId() == title || child.getId() == content)) {
      apply(child, px);
    }
  }

  void apply(View child, float px) {
    if (child instanceof ViewGroup group) {
      for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i), px);
    } else if (child instanceof TextView label && !(label instanceof Button) && !(label instanceof EditText)
        && !(label instanceof Chronometer) && !label.isClickable()) {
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
