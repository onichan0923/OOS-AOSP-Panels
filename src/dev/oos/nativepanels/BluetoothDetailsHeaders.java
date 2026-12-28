package dev.oos.nativepanels;

import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.ToIntFunction;

/** The two Settings LayoutPreferences own their views even while the list recycles rows. */
final class BluetoothDetailsHeaders {
  private final Set<View> bound = Collections.newSetFromMap(new WeakHashMap<>());

  void bind(Object fragment, ToIntFunction<String> id) {
    bind(fragment, id, "general_bluetooth_device_header", false);
    bind(fragment, id, "advanced_bluetooth_device_header", true);
  }

  private void bind(Object fragment, ToIntFunction<String> id, String key, boolean advanced) {
    try {
      int root = id.applyAsInt("entity_header");
      if (root == 0) return;
      Object preference = fragment.getClass().getMethod("findPreference", CharSequence.class).invoke(fragment, key);
      if (preference == null) return;
      Object view = preference.getClass().getMethod("findViewById", int.class).invoke(preference, root);
      if (!(view instanceof ViewGroup header) || !bound.add(header)) return;
      if (!advanced) hideDuplicate(header, id.applyAsInt("bt_header_icon"));
      int status = id.applyAsInt(advanced ? "entity_header_summary" : "bt_header_connection_summary");
      if (status == 0 || !(header.findViewById(status) instanceof TextView summary)) return;
      int container = advanced ? id.applyAsInt("bluetooth_entities_container") : 0;
      Preview preview = container != 0 && header.findViewById(container) instanceof ViewGroup row
          ? new Preview(row, id) : null;
      Status listener = new Status(header, summary, preview);
      header.addOnAttachStateChangeListener(listener);
      if (header.isAttachedToWindow()) listener.onViewAttachedToWindow(header);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      // An unknown preference layout must not affect navigation or the other header.
    }
  }

  // Settings 17.0.0 binds the first icon by ID and leaves a second empty 72dp icon
  // below the summary. Retain the original icon size, title and action spacing.
  private static void hideDuplicate(ViewGroup header, int iconId) {
    if (iconId == 0) return;
    boolean found = false;
    for (int i = 0; i < header.getChildCount(); i++) {
      View child = header.getChildAt(i);
      if (child.getId() != iconId || !(child instanceof ImageView icon)) continue;
      if (found && icon.getDrawable() == null) icon.setVisibility(View.GONE);
      found = true;
    }
  }

  // Controller.refresh() calls setText on the existing view, including on reconnect.
  private record Status(View header, TextView summary, Preview preview)
      implements TextWatcher, View.OnAttachStateChangeListener {
    @Override public void onViewAttachedToWindow(View header) {
      summary.addTextChangedListener(this);
      update();
      if (preview != null) {
        header.getViewTreeObserver().addOnPreDrawListener(preview);
        preview.update();
      }
    }

    @Override public void onViewDetachedFromWindow(View header) {
      summary.removeTextChangedListener(this);
      if (preview != null) header.getViewTreeObserver().removeOnPreDrawListener(preview);
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
    @Override public void afterTextChanged(Editable text) { update(); }

    private void update() {
      summary.setVisibility(TextUtils.isEmpty(summary.getText()) ? View.GONE : View.VISIBLE);
      // Settings updates the battery slots after the summary, sometimes asynchronously.
      if (preview != null) header.invalidate();
    }
  }

  /** Only observe the attached advanced header. Never change the native slots themselves. */
  private static final class Preview implements ViewTreeObserver.OnPreDrawListener {
    private final ViewGroup row;
    private final int[] ids;
    private final int icon, level, ring;
    private View layout;
    private Slot[] slots;
    private boolean collapsed;

    Preview(ViewGroup row, ToIntFunction<String> id) {
      this.row = row;
      ids = new int[]{id.applyAsInt("layout_left"), id.applyAsInt("layout_middle"), id.applyAsInt("layout_right")};
      icon = id.applyAsInt("header_icon");
      level = id.applyAsInt("bt_battery_summary");
      ring = id.applyAsInt("battery_ring");
    }

    @Override public boolean onPreDraw() { return !update(); }

    boolean update() {
      // Settings inflates the three slots on first refresh. Cache lookups for this
      // layout, but let Settings replace it or supply an unknown layout unchanged.
      View current = row.getChildCount() == 1 ? row.getChildAt(0) : null;
      boolean content = true;
      try {
        if (layout != current) {
          layout = current;
          slots = null;
          if (current instanceof ViewGroup group) slots = readSlots(group);
        }
        if (slots != null) content = slots[0].hasContent() || slots[1].hasContent() || slots[2].hasContent();
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
        slots = null;
      }
      if (!collapsed && !content && row.getVisibility() == View.VISIBLE) {
        collapsed = true;
        row.setVisibility(View.GONE);
        return true;
      }
      if (collapsed && content) {
        collapsed = false;
        row.setVisibility(View.VISIBLE);
        return true;
      }
      return false;
    }

    private Slot[] readSlots(ViewGroup group) throws NoSuchMethodException {
      if (group.getChildCount() != ids.length) return null;
      Slot[] result = new Slot[ids.length];
      for (int i = 0; i < ids.length; i++) {
        View slot = ids[i] == 0 ? null : group.findViewById(ids[i]);
        if (slot == null || slot.getParent() != group) return null;
        if (icon != 0 && slot.findViewById(icon) instanceof ImageView art) {
          if (level == 0 || ring == 0 || !(slot.findViewById(level) instanceof TextView text)) return null;
          View indicator = slot.findViewById(ring);
          if (indicator == null) return null;
          result[i] = () -> slot.getVisibility() == View.VISIBLE && (
              (art.getVisibility() == View.VISIBLE && art.getAlpha() == 1f && art.getDrawable() != null)
              || (text.getVisibility() == View.VISIBLE && !TextUtils.isEmpty(text.getText()))
              || indicator.getVisibility() == View.VISIBLE);
        } else {
          // Expressive BluetoothHeaderSubDevice keeps the middle slot visible at
          // -1. While loading, the controller dims the previous artwork to 0.5.
          Method battery = slot.getClass().getMethod("getBatteryLevel");
          Method image = slot.getClass().getMethod("getImage");
          if (battery.getReturnType() != int.class || !Drawable.class.isAssignableFrom(image.getReturnType()))
            return null;
          result[i] = () -> slot.getVisibility() == View.VISIBLE && (
              (int)battery.invoke(slot) >= 0 || (slot.getAlpha() == 1f && image.invoke(slot) != null));
        }
      }
      return result;
    }
  }

  // Check local visibility. isShown() stays false while an empty parent is collapsed.
  private interface Slot {
    boolean hasContent() throws ReflectiveOperationException;
  }
}
