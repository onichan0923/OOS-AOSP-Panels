package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Path;
import android.graphics.drawable.RippleDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Give SystemUI its own long-press content after the vendor menu passes policy checks. */
final class NotificationControls {
  private static final String ROW = "com.android.systemui.statusbar.notification.row.";
  private static final String ITEM = "com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin$MenuItem";
  private final PanelRuntime runtime;
  private final WeakHashMap<View, Press> origins = new WeakHashMap<>();
  private String corners = "idle";
  private boolean clipInstalled;

  NotificationControls(PanelRuntime runtime) { this.runtime = runtime; }

  String corners() { return corners; }

  // Only devices with COE corners tighter than the parent mask need this hook.
  private void installClip() {
    if (clipInstalled) return;
    try {
      Class<?> guts = runtime.type(ROW + "NotificationGuts");
      Method path = runtime.type(ROW + "ExpandableNotificationRow").getDeclaredMethod("getCustomClipPath", View.class);
      if (path.getReturnType() != Path.class) return;
      runtime.module.hook(path).setId("native-panels:notification-controls-clip")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (result instanceof Path original && chain.getArg(0) instanceof ViewGroup child && guts.isInstance(child))
              return NotificationControlCorners.clip(child, original);
            return result;
          });
      clipInstalled = true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // The panel background can still follow the visible card.
    }
  }

  record Press(WeakReference<Object> entry, int x, int y) {
    boolean matches(Object current, View row) {
      return current != null && entry.get() == current && x >= 0 && x < row.getWidth()
          && y >= 0 && y < row.getHeight();
    }
  }

  void install(Class<?> menu, Class<?> row) {
    try {
      // The posted popup action no longer carries the touch coordinates.
      Method press = runtime.type(menu.getName() + "$init$1").getDeclaredMethod(
          "onLongPress", row, int.class, int.class, runtime.type(ITEM));
      runtime.module.hook(press).setId("native-panels:notification-origin")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (chain.getArg(0) instanceof View source && runtime.enabled("channels") && !runtime.locked()) {
              origins.put(source, new Press(new WeakReference<>(Reflect.call(source, "getEntry")),
                  (int) chain.getArg(1), (int) chain.getArg(2)));
            }
            return chain.proceed();
          });
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Older versions can still open from the center of the row.
    }
  }

  enum Kind {
    NORMAL("notification_2025_info", "NotificationInfo"),
    PARTIAL("notification_2025_partial_conversation_info", "PartialConversationInfo"),
    CONVERSATION("notification_2025_conversation_info", "NotificationConversationInfo");

    final String layout, type;
    Kind(String layout, String type) { this.layout = layout; this.type = ROW + type; }
  }

  static Kind kind(int peopleType) {
    return switch (peopleType) {
      case 0 -> Kind.NORMAL;
      case 1 -> Kind.PARTIAL;
      case 2, 3 -> Kind.CONVERSATION;
      default -> null;
    };
  }

  record Request(Object receiver, Method open, Object item, int x, int y, String type) {
    boolean show(View row) throws Throwable {
      return Boolean.TRUE.equals(Reflect.invoke(open, receiver, row, x, y, item));
    }
  }

  Request prepare(Object manager, View row, Object entry) throws Throwable {
    Press press = origins.remove(row);
    boolean located = press != null && press.matches(entry, row);
    int x = located ? press.x : row.getWidth() / 2, y = located ? press.y : row.getHeight() / 2;
    // The posted reveal unconditionally calls mListContainer.onHeightChanged.
    if (Reflect.get(manager, "mListContainer") == null
        || (Reflect.call(row, "getGuts") == null && Reflect.get(row, "mGutsStub") == null)) return null;
    Object adapter = Reflect.call(row, "getEntryAdapter");
    if (adapter == null || Reflect.call(adapter, "getRanking") == null) return null;
    Class<?> contract = runtime.type(ITEM);
    Object provider = Reflect.call(row, "getProvider");
    Context context = row.getContext();
    Object item = provider == null ? null : Reflect.invoke(
        Reflect.method(provider.getClass(), "getLongpressMenuItem", Context.class), provider, context);
    Object content = item == null ? null : Reflect.call(item, "getGutsContent");
    // Preserve special items already selected by NotificationMenuRow (bundled,
    // promoted, bridged). OPlus substitutes a popup item for the three common cases.
    if (content == null || content.getClass().getName().equals("com.oplus.systemui.notification.row.OplusGutsContent")) {
      Kind kind = kind((Integer) Reflect.call(adapter, "getPeopleNotificationType"));
      if (kind == null) return null;
      int layout = context.getResources().getIdentifier(kind.layout, "layout", Protocol.TARGET);
      int description = context.getResources().getIdentifier("notification_menu_gear_description", "string", Protocol.TARGET);
      if (layout == 0 || description == 0) return null;
      View view = LayoutInflater.from(context).inflate(layout, null, false);
      if (!runtime.type(kind.type).isInstance(view)) return null;
      item = runtime.type(ROW + "NotificationMenuRow$NotificationMenuItem")
          .getConstructor(Context.class, String.class, runtime.type(ROW + "NotificationGuts$GutsContent"), int.class)
          .newInstance(context, context.getString(description), view, -1);
      content = view;
    }
    if (!contract.isInstance(item) || !(content instanceof View view)
        || !(runtime.type(Kind.NORMAL.type).isInstance(view) || runtime.type(Kind.PARTIAL.type).isInstance(view)
        || runtime.type(Kind.CONVERSATION.type).isInstance(view))) return null;
    isolateEditor(view);
    bindHeaderRipples(view);
    corners = NotificationControlCorners.bind(view, row, runtime.notificationFooter.notificationHook(), this::installClip);
    String type = view.getClass().getSimpleName();
    Method open = Reflect.method(manager.getClass(), "openGuts", View.class, int.class, int.class, contract);
    return new Request(manager, open, item, x, y, type);
  }

  static void bindHeaderRipples(View content) {
    Resources resources = content.getResources();
    // The shade theme can supply an opaque highlight. Use SystemUI's own notification
    // ripple on every bind, including fixed-radius buttons reused after a theme change.
    ColorStateList colours = null;
    int colour = resources.getIdentifier("notification_ripple_untinted_color", "color", Protocol.TARGET);
    if (colour != 0) {
      try { colours = content.getContext().getColorStateList(colour); }
      catch (Resources.NotFoundException unavailable) { /* Keep the host theme. */ }
    }
    for (String name : new String[]{"info", "app_settings", "feedback"}) {
      int id = resources.getIdentifier(name, "id", Protocol.TARGET);
      if (id == 0 || !(content.findViewById(id) instanceof ImageButton button)
          || !(button.getBackground() instanceof RippleDrawable ripple) || ripple.getNumberOfLayers() != 0)
        continue;
      if (colours != null) {
        ripple.mutate();
        ripple.setColor(colours);
      }
      fitHeaderRipple(button);
    }
  }

  // An unbounded auto-radius ripple projects behind NotificationGuts and spills past the card.
  private static final View.OnLayoutChangeListener HEADER_LAYOUT =
      (button, l, t, r, b, ol, ot, or, ob) -> fitHeaderRipple(button);

  private static void fitHeaderRipple(View button) {
    button.removeOnLayoutChangeListener(HEADER_LAYOUT);
    if (!(button.getBackground() instanceof RippleDrawable ripple)
        || ripple.getNumberOfLayers() != 0 || ripple.getRadius() != RippleDrawable.RADIUS_AUTO) return;
    int radius = Math.min(button.getWidth(), button.getHeight()) / 2;
    if (radius == 0) {
      button.addOnLayoutChangeListener(HEADER_LAYOUT);
      return;
    }
    try {
      int id = button.getResources().getIdentifier("ripple_drawable_20dp", "drawable", Protocol.TARGET);
      if (id != 0 && button.getContext().getDrawable(id) instanceof RippleDrawable small && small.getRadius() > 0)
        radius = Math.min(radius, small.getRadius());
    } catch (Resources.NotFoundException unavailable) {
      // ROMs without this drawable use the largest circle inside the touch target.
    }
    ripple.mutate();
    ripple.setRadius(radius);
  }

  private void isolateEditor(View content) throws Throwable {
    Field field = Reflect.optionalField(content.getClass(), "mChannelEditorDialogController");
    if (field == null) return;
    // bindGuts assigns the process-wide editor asynchronously. Replace only the
    // bound view's copy before the user can open the second-level channel list.
    Object editor = runtime.channels.newEditor();
    if (!field.getType().isInstance(editor)) return;
    content.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
      @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
        v.removeOnLayoutChangeListener(this);
        try { field.set(v, editor); }
        catch (IllegalAccessException | RuntimeException unavailable) { /* Keep the ROM editor. */ }
      }
    });
  }
}
