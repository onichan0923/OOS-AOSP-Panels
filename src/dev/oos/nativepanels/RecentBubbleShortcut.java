package dev.oos.nativepanels;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Process;
import android.os.SystemClock;
import android.view.View;
import android.widget.AdapterView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Add an ordinary Launcher3 shortcut to the task menu during its synchronous build only. */
final class RecentBubbleShortcut {
  interface Factory {
    Object create(Context context, Object item, View card, Runnable select) throws Exception;
  }
  private static final ThreadLocal<Menu> building = new ThreadLocal<>();

  static void captureGroup(Context context, int group) {
    Menu menu = building.get();
    if (menu != null) {
      menu.context = context;
      menu.group = group;
    }
  }

  private static final class Menu {
    Object shortcut, popup;
    int group, index = -1;
    Context context;
  }

  static void install(ModuleEntry module, ClassLoader loader, Class<?> shortcut, Factory factory)
      throws ReflectiveOperationException {
    Class<?> task = loader.loadClass("com.android.systemui.shared.recents.model.Task");
    Method label = Reflect.uniqueMethod(shortcut, m -> m.getName().equals("getIconAndLabelForPopupListWindow")
        && !m.isBridge() && m.getParameterCount() == 3 && m.getParameterTypes()[0] == Context.class
        && m.getParameterTypes()[2] == int.class);
    var builder = label.getParameterTypes()[1].getDeclaredConstructor();
    builder.setAccessible(true);
    Method items = Reflect.method(loader.loadClass("com.coui.appcompat.poplist.c"), "E", List.class);
    Method listener = Reflect.method(loader.loadClass("com.coui.appcompat.poplist.a"), "H",
        AdapterView.OnItemClickListener.class);
    Method show = menuMethod(loader, task);
    Class<?> holder = show.getParameterTypes()[0];
    Field cardField = Reflect.field(holder, "f"), image = Reflect.field(holder, "a");
    Field taskField = Reflect.field(holder, "b");
    Method model = Reflect.method(holder, "a");
    Method getId = Reflect.method(task, "getId"), user = Reflect.method(task, "getUserId");
    Method userId = Reflect.method(android.os.UserHandle.class, "getIdentifier");
    Method pkg = Reflect.method(task, "getPackageName");
    var safe = XposedInterface.ExceptionMode.PROTECTIVE;
    module.hook(listener).setId("native-panels:recents-click-list").setExceptionMode(safe).intercept(chain -> {
      Menu menu = building.get();
      Object handler = chain.getArg(0);
      if (menu != null && handler != null && menu.popup == chain.getThisObject() && menu.index >= 0) {
        Object actions = Reflect.instanceField(handler.getClass(), ArrayList.class).get(handler);
        if (actions instanceof ArrayList<?> list && list.size() == menu.index && list.stream().allMatch(shortcut::isInstance)) {
          @SuppressWarnings("unchecked") var mutable = (ArrayList<Object>)list;
          mutable.add(menu.shortcut);
        }
      }
      return chain.proceed();
    });
    module.hook(items).setId("native-panels:recents-row").setExceptionMode(safe).intercept(chain -> {
      Menu menu = building.get();
      if (menu == null || menu.context == null || menu.popup != null || !(chain.getArg(0) instanceof List<?> original)
          || original.isEmpty() || !original.stream().allMatch(label.getReturnType()::isInstance)) return chain.proceed();
      Object row = label.invoke(menu.shortcut, menu.context, builder.newInstance(), menu.group);
      if (row == null) return chain.proceed();
      List<Object> rows = new ArrayList<>(original);
      menu.index = rows.size();
      menu.popup = chain.getThisObject();
      rows.add(row);
      return chain.proceed(new Object[]{rows});
    });
    module.deoptimize(show);
    module.hook(show).setId("native-panels:recents-menu").setExceptionMode(safe).intercept(chain -> {
      if (!BubbleShortcut.enabled || building.get() != null) return chain.proceed();
      Object container = chain.getArg(0);
      Object info = taskField.get(container);
      if (info == null || !user.invoke(info).equals(userId.invoke(Process.myUserHandle()))) return chain.proceed();
      int id = (int)getId.invoke(info);
      String name = (String)pkg.invoke(info);
      View card = (View)cardField.get(container);
      View preview = (View)image.get(container);
      if (id < 0 || name == null || card == null || preview == null || !card.isAttachedToWindow()) return chain.proceed();
      Context context = card.getContext();
      Intent main = context.getPackageManager().getLaunchIntentForPackage(name);
      if (main == null || main.getComponent() == null) return chain.proceed();
      var source = new Source(new WeakReference<>(card), new WeakReference<>(preview), id, main.getComponent());
      Menu menu = new Menu();
      menu.shortcut = factory.create(context, model.invoke(container), card, source::select);
      building.set(menu);
      try { return chain.proceed(); } finally { building.remove(); }
    });
  }

  private static Method menuMethod(ClassLoader loader, Class<?> task) throws NoSuchMethodException {
    // C17 task menu names vary across launcher releases. Check the task holder before hooking.
    for (String name : new String[]{"awa", "wya", "vta", "zta", "gsa", "psa"}) {
      try {
        for (Method m : loader.loadClass(name).getDeclaredMethods()) {
          Class<?>[] args = m.getParameterTypes();
          if (!m.getName().equals("f") || args.length != 2 || args[1] != boolean.class
              || m.getReturnType() != boolean.class) continue;
          Field value = Reflect.optionalField(args[0], "b");
          Field card = Reflect.optionalField(args[0], "f");
          if (value != null && value.getType() == task && card != null
              && View.class.isAssignableFrom(card.getType())) return m;
        }
      } catch (ClassNotFoundException | LinkageError ignored) {}
    }
    throw new NoSuchMethodException("Task menu");
  }

  private record Source(WeakReference<View> card, WeakReference<View> image, int id, ComponentName component) {
    Object overview(View view) throws ReflectiveOperationException {
      if (!BubbleShortcut.enabled || view == null || !view.isAttachedToWindow() || !view.isShown()) return null;
      if (!(Reflect.method(view.getClass(), "getTaskIds").invoke(view) instanceof int[] ids)
          || java.util.Arrays.stream(ids).noneMatch(value -> value == id)) return null;
      Object recent = Reflect.method(view.getClass(), "getRecentsView").invoke(view);
      return recent != null && Boolean.TRUE.equals(Reflect.method(recent.getClass(), "getOverviewStateEnabled")
          .invoke(recent)) ? recent : null;
    }

    void select() {
      View view = card.get(), preview = image.get();
      if (view == null || preview == null || !preview.isShown() || preview.getDisplay() == null
          || preview.getDisplay().getDisplayId() != 0) return;
      Matrix global = new Matrix();
      preview.transformMatrixToGlobal(global);
      RectF bounds = new RectF(0, 0, preview.getWidth(), preview.getHeight());
      global.mapRect(bounds);
      Rect start = new Rect();
      bounds.roundOut(start);
      long now = SystemClock.uptimeMillis();
      // The popup will dismiss after onClick. Release Recents' animation leash before Shell takes it.
      view.post(() -> {
        try {
          Object recent = overview(view);
          if (recent == null) return;
          Runnable finish = () -> view.post(() -> {
            try {
              if (SystemClock.uptimeMillis() - now > AppBubbles.MAX_AGE || overview(view) != recent) return;
              BubbleShortcut.send(view.getContext(), new Intent(AppBubbles.ACTION).setPackage(Protocol.TARGET)
                  .putExtra(Intent.EXTRA_COMPONENT_NAME, component).putExtra(AppBubbles.TASK, id)
                  .putExtra(AppBubbles.START, start).putExtra(AppBubbles.TIME, now));
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
          });
          Reflect.method(recent.getClass(), "d2", Runnable.class, boolean.class, boolean.class)
              .invoke(recent, finish, true, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
      });
    }
  }
}
