package dev.oos.nativepanels;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Give SystemUI its own long-press content after the vendor menu passes policy checks. */
final class NotificationControls {
  private static final String ROW = "com.android.systemui.statusbar.notification.row.";
  private static final String ITEM = "com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin$MenuItem";
  // Keep the listener with its row. A process-wide map of listeners would retain
  // the controllers and their views, even with weak keys.
  private static final int PRESS_TAG = 0x7e000000 | View.generateViewId();
  private final PanelRuntime runtime;
  private final WeakHashMap<View, Press> origins = new WeakHashMap<>();

  NotificationControls(PanelRuntime runtime) { this.runtime = runtime; }

  record Press(WeakReference<Object> entry, int x, int y) {
    boolean matches(Object current, View row) {
      return current != null && entry.get() == current && x >= 0 && x < row.getWidth()
          && y >= 0 && y < row.getHeight();
    }
  }

  void install(Class<?> menu, Class<?> row) {
    try {
      Method init = menu.getDeclaredMethod("init", row.getMethod("getEntry").getReturnType(), row);
      Field listener = Reflect.field(row, "mLongPressListener");
      Method press = Reflect.method(listener.getType(), "onLongPress", row, int.class, int.class, runtime.type(ITEM));
      // RowController installs the AOSP listener just before OPlus replaces it.
      // Leave OPlus in charge of the gesture and its asynchronous policy checks.
      runtime.module.hook(init).setId("native-panels:notification-controller")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            View source = (View) chain.getArg(1);
            Object original = listener.get(source);
            if (original != null && original.getClass().getName().startsWith(ROW + "ExpandableNotificationRowController$"))
              remember(source, chain.getArg(0), original, press);
            else if (source.getTag(PRESS_TAG) instanceof ControllerPress previous && previous.entry.get() != chain.getArg(0))
              source.setTag(PRESS_TAG, null);
            return chain.proceed();
          });
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // The direct NotificationGutsManager path is still usable.
    }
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

  record ControllerPress(WeakReference<Object> entry, Object listener, Method press) {}

  static void remember(View row, Object entry, Object listener, Method press) {
    row.setTag(PRESS_TAG, new ControllerPress(new WeakReference<>(entry), listener, press));
  }

  static ControllerPress controller(View row, Object entry) {
    return row.getTag(PRESS_TAG) instanceof ControllerPress saved && entry != null && saved.entry.get() == entry
        ? saved : null;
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

  record Request(Object receiver, Method open, Object item, int x, int y, String type, boolean controller) {
    boolean show(View row) throws Throwable {
      return Boolean.TRUE.equals(Reflect.invoke(open, receiver, row, x, y, item));
    }
  }

  Request prepare(Object manager, View row, Object entry, boolean summary) throws Throwable {
    Press press = origins.remove(row);
    boolean located = press != null && press.matches(entry, row);
    int x = located ? press.x : row.getWidth() / 2, y = located ? press.y : row.getHeight() / 2;
    ControllerPress controller = controller(row, entry);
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
    // The original listener expands ordinary summaries without opening controls
    // for the summary's channel. Never send them directly to the guts manager.
    if (summary && !(Boolean) Reflect.get(row, "mIsBundle")) {
      return controller != null && contract.isInstance(item)
          ? new Request(controller.listener, controller.press, item, x, y, "group", true) : null;
    }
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
    NotificationControlCorners.bind(view);
    String type = view.getClass().getSimpleName();
    if (controller != null) return new Request(controller.listener, controller.press, item, x, y, type, true);
    Method open = Reflect.method(manager.getClass(), "openGuts", View.class, int.class, int.class, contract);
    return new Request(manager, open, item, x, y, type, false);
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
