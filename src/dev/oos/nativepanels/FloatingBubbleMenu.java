package dev.oos.nativepanels;

import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.AdapterView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.WeakHashMap;

/** The OPlus freeform menu owns its popup, click guard and dismissal animation. */
final class FloatingBubbleMenu {
  private record Item(Object row, int id, String app, Object token) {}

  static void install(PanelRuntime runtime, AppBubbles bubbles) throws ReflectiveOperationException {
    Class<?> menu = runtime.type("com.oplus.flexibletask.menu.FlexibleMenuManager");
    Class<?> builder = runtime.type("com.coui.appcompat.poplist.PopupListItem$Builder");
    var create = builder.getConstructor();
    Method icon = Reflect.method(builder, "setIcon", Drawable.class);
    Method title = Reflect.method(builder, "setTitle", String.class);
    Method enable = Reflect.method(builder, "setIsEnable", boolean.class);
    Method build = Reflect.method(builder, "build");
    Field context = Reflect.field(menu, "mContext"), task = Reflect.field(menu, "mTaskInfo");
    Field id = Reflect.field(menu, "mTaskId"), clicked = Reflect.field(menu, "mClicked");
    Field list = Reflect.field(menu, "mPopupListItems");
    Field token = Reflect.field(RunningTaskInfo.class, "token");
    Method init = Reflect.method(menu, "initPopupList", boolean.class);
    Method set = Reflect.method(init.getReturnType(), "setItemList", List.class);
    Method dismiss = Reflect.method(menu, "dismissPopupWindowMenu");
    Method done = Reflect.method(menu, "realExeDismiss");
    Method click = Reflect.uniqueMethod(menu, m -> m.getName().startsWith("lambda$initListener$")
        && java.util.Arrays.equals(m.getParameterTypes(),
            new Class<?>[]{AdapterView.class, View.class, int.class, long.class}));
    var rows = new WeakHashMap<Object, Item>();
    var pending = new WeakHashMap<Object, Item>();
    ModuleEntry module = runtime.module;
    var safe = XposedInterface.ExceptionMode.PROTECTIVE;
    module.deoptimize(dismiss);
    module.deoptimize(Reflect.method(menu, "initListener"));
    // R8 dispatches clicks through a static bridge, not through initListener itself.
    for (Method method : menu.getDeclaredMethods()) {
      if (method.getName().startsWith("lambda$showPopupWindowMenu$")
          || method.isSynthetic() && java.util.Arrays.equals(method.getParameterTypes(),
              new Class<?>[]{menu, AdapterView.class, View.class, int.class, long.class}))
        module.deoptimize(method);
    }
    module.hook(done).setId("native-panels:floating-bubble-dismiss").setExceptionMode(safe).intercept(chain -> {
      Object owner = chain.getThisObject();
      Item chosen = pending.remove(owner);
      rows.remove(owner);
      Object result = chain.proceed();
      if (chosen != null && chosen.id == id.getInt(owner)) bubbles.floating(chosen.id, chosen.app, chosen.token);
      return result;
    });
    module.hook(click).setId("native-panels:floating-bubble-click").setExceptionMode(safe).intercept(chain -> {
      Object owner = chain.getThisObject();
      Item item = rows.get(owner);
      int index = (int)chain.getArg(2);
      if (item == null || !(list.get(owner) instanceof List<?> items)
          || index < 0 || index >= items.size() || items.get(index) != item.row) return chain.proceed();
      if (!clicked.getBoolean(owner) && item.id == id.getInt(owner)) {
        bubbles.floatingClick();
        clicked.setBoolean(owner, true);
        pending.put(owner, item);
        dismiss.invoke(owner);
      }
      return null;
    });
    module.hook(init).setId("native-panels:floating-bubble-menu").setExceptionMode(safe).intercept(chain -> {
      Object popup = chain.proceed();
      Object owner = chain.getThisObject();
      rows.remove(owner);
      pending.remove(owner);
      if (popup == null || !bubbles.enabled() || !(task.get(owner) instanceof RunningTaskInfo info)
          || info.taskId != id.getInt(owner) || info.baseActivity == null) return popup;
      @SuppressWarnings("unchecked") List<Object> items = (List<Object>) list.get(owner);
      Object row = create.newInstance();
      title.invoke(row, runtime.text(R.string.bubble_open));
      icon.invoke(row, ((Context)context.get(owner)).getDrawable(android.R.drawable.sym_action_chat));
      enable.invoke(row, true);
      Object action = build.invoke(row);
      items.add(action);
      try {
        set.invoke(popup, items);
        rows.put(owner, new Item(action, info.taskId, info.baseActivity.getPackageName(), token.get(info)));
      } catch (ReflectiveOperationException failure) {
        items.remove(action);
        throw failure;
      }
      return popup;
    });
  }
}
