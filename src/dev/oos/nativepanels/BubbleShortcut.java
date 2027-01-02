package dev.oos.nativepanels;

import android.app.BroadcastOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Process;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.WeakHashMap;
import java.util.stream.Stream;

/** Add an entry through Launcher3's own shortcut factory, including the OOS popup list. */
final class BubbleShortcut {
  static volatile boolean enabled;
  private record Target(ComponentName component, String label, Runnable recent) {}

  static void send(Context host, Intent request) {
    host.sendBroadcast(request, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
  }

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    if (Build.VERSION.SDK_INT < 34) return;
    Class<?> launcher = loader.loadClass("com.android.launcher.Launcher");
    String base = "com.android.launcher3.popup.SystemShortcut";
    Class<?> shortcut = loader.loadClass(base);
    Class<?> factory = loader.loadClass(base + "$Factory");
    Class<?> appInfo = loader.loadClass(base + "$AppInfo");
    Class<?> item = loader.loadClass("com.android.launcher3.model.data.ItemInfo");
    Constructor<?> create = appInfo.getDeclaredConstructor(Context.class, item, View.class);
    Method component = item.getMethod("getTargetComponent");
    Method user = item.getMethod("getUser");
    Method intent = item.getMethod("getIntent");
    Field icon = Reflect.field(shortcut, "mIconResId");
    Field action = Reflect.field(shortcut, "mAccessibilityActionId");
    Method dismiss = Reflect.method(shortcut, "dismissTaskMenuView", Context.class);
    Method shortcuts = Reflect.method(launcher, "getSupportedShortcuts");
    if (!Stream.class.isAssignableFrom(shortcuts.getReturnType())) return;
    WeakHashMap<Object, Target> entries = new WeakHashMap<>();
    Object addition = Proxy.newProxyInstance(loader, new Class<?>[]{factory}, (proxy, method, args) -> {
      switch (method.getName()) {
        case "toString": return "ShirasagiAppBubble";
        case "equals": return proxy == args[0];
        case "hashCode": return System.identityHashCode(proxy);
        case "getShortcut": break;
        default: return null;
      }
      if (!enabled || args == null || args.length != 3 || !(args[0] instanceof Context host)
          || !item.isInstance(args[1]) || !(args[2] instanceof View)) return null;
      try {
        if (!Process.myUserHandle().equals(user.invoke(args[1]))
            || !(component.invoke(args[1]) instanceof ComponentName app)
            || !(intent.invoke(args[1]) instanceof Intent launch)
            || !Intent.ACTION_MAIN.equals(launch.getAction()) || !launch.hasCategory(Intent.CATEGORY_LAUNCHER)
            || host.getPackageName().equals(app.getPackageName())) return null;
        ActivityInfo info = host.getPackageManager().getActivityInfo(app, 0);
        if (!info.exported || !info.enabled) return null;
        String label = host.createPackageContext(BuildConfig.APPLICATION_ID, 0).getString(R.string.bubble_open);
        Object result = create.newInstance(args);
        icon.setInt(result, android.R.drawable.sym_action_chat);
        // App info and the bubble entry must be distinct in TalkBack as well.
        action.setInt(result, android.R.drawable.sym_action_chat);
        entries.put(result, new Target(app, label, null));
        return result;
      } catch (Exception | LinkageError unavailable) { return null; }
    });

    module.hook(Reflect.method(appInfo, "createAccessibilityAction", Context.class))
        .setId("native-panels:bubble-accessibility").intercept(chain -> {
          Target target = entries.get(chain.getThisObject());
          return target == null ? chain.proceed()
              : new AccessibilityAction(android.R.drawable.sym_action_chat, target.label);
        });
    module.hook(Reflect.method(appInfo, "onClick", View.class)).setId("native-panels:bubble-click")
        .intercept(chain -> {
          Target target = entries.get(chain.getThisObject());
          if (target == null) return chain.proceed();
          if (!enabled) return null;
          if (target.recent != null) {
            target.recent.run();
            return null;
          }
          Context host = ((View)chain.getArg(0)).getContext();
          Intent request = new Intent(AppBubbles.ACTION).setPackage(Protocol.TARGET)
              .putExtra(Intent.EXTRA_COMPONENT_NAME, target.component);
          try {
            send(host, request);
            dismiss.invoke(null, host);
          } catch (ReflectiveOperationException | RuntimeException unavailable) {
            android.util.Log.w("OOSNativePanels", "Launcher bubble action unavailable", unavailable);
          }
          return null;
        });
    module.hook(Reflect.method(shortcut, "setIconAndLabelFor", TextView.class, View.class))
        .setId("native-panels:bubble-label").intercept(chain -> {
          Object result = chain.proceed();
          Target target = entries.get(chain.getThisObject());
          if (target != null) ((TextView)chain.getArg(0)).setText(target.label);
          return result;
        });
    for (Method method : shortcut.getDeclaredMethods()) {
      if (!method.getName().equals("getIconAndLabelForPopupListWindow") || method.isBridge()) continue;
      Field title = Reflect.field(method.getReturnType(), "m");
      if (title.getType() != String.class) return;
      module.hook(method).setId("native-panels:bubble-popup").intercept(chain -> {
        Object result = chain.proceed();
        Target target = entries.get(chain.getThisObject());
        if (target != null && result != null) title.set(result, target.label);
        else if (enabled && chain.getArgs().size() == 3 && chain.getArg(0) instanceof Context context
            && chain.getArg(2) instanceof Integer group) RecentBubbleShortcut.captureGroup(context, group);
        return result;
      });
    }
    module.installPart("recents-bubble", () -> RecentBubbleShortcut.install(module, loader, shortcut,
        (context, model, card, select) -> {
          Object result = create.newInstance(context, model, card);
          icon.setInt(result, android.R.drawable.sym_action_chat);
          action.setInt(result, android.R.drawable.sym_action_chat);
          String label = context.createPackageContext(BuildConfig.APPLICATION_ID, 0).getString(R.string.bubble_open);
          entries.put(result, new Target(null, label, select));
          return result;
        }));
    module.hook(shortcuts).setId("native-panels:bubble-factory").intercept(chain -> {
      Object original = chain.proceed();
      return enabled && original instanceof Stream<?> stream ? Stream.concat(stream, Stream.of(addition)) : original;
    });
  }
}
