package dev.oos.nativepanels;

import android.app.Activity;
import android.content.Context;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Restores the system controller's own grant UI, leaving all permission decisions untouched. */
final class PermissionDialogHook {
  private static final String UI = "com.android.permissioncontroller.permission.ui.";
  private final ModuleEntry module;
  private final ClassLoader loader;
  private final PermissionDialogInflation inflation = new PermissionDialogInflation();
  private final PermissionDialogResources resources = new PermissionDialogResources();
  private final PermissionDialogSettings.Reporter diagnostics = new PermissionDialogSettings.Reporter();
  private final Set<String> warnings = ConcurrentHashMap.newKeySet();

  PermissionDialogHook(ModuleEntry module, ClassLoader loader) {
    this.module = module;
    this.loader = loader;
  }

  record Binding(Field activity, Method createView) {
    static Binding resolve(PermissionControllerHost host, Class<?> handler, Class<?> grantActivity)
        throws ReflectiveOperationException {
      Field field = activityField(host, handler, grantActivity);
      Method create;
      try { create = handler.getDeclaredMethod("createView"); }
      catch (NoSuchMethodException missing) {
        if (host != PermissionControllerHost.ANDROID) throw missing;
        create = Reflect.uniqueMethod(handler, method -> Modifier.isPublic(method.getModifiers())
            && !method.isSynthetic() && !method.isBridge() && isViewFactory(method));
      }
      if (!isViewFactory(create))
        throw new NoSuchMethodException("Unsupported permission grant view signature");
      return new Binding(field, create);
    }

    private static Field activityField(PermissionControllerHost host, Class<?> handler, Class<?> activity)
        throws NoSuchFieldException {
      Field named = Reflect.optionalField(handler, "mActivity");
      if (named != null && holdsActivity(named, activity)) return named;
      Field match = null;
      if (host == PermissionControllerHost.ANDROID) {
        for (Field field : handler.getDeclaredFields()) {
          if (field.isSynthetic() || !holdsActivity(field, activity)) continue;
          if (match != null) throw new NoSuchFieldException("Ambiguous grant activity");
          match = field;
        }
      }
      if (match == null) throw new NoSuchFieldException("Missing grant activity");
      match.setAccessible(true);
      return match;
    }

    private static boolean holdsActivity(Field field, Class<?> activity) {
      return !Modifier.isStatic(field.getModifiers()) && Activity.class.isAssignableFrom(field.getType())
          && field.getType().isAssignableFrom(activity);
    }

    private static boolean isViewFactory(Method method) {
      return !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers())
          && method.getParameterCount() == 0 && View.class.isAssignableFrom(method.getReturnType());
    }
  }

  void install(PermissionControllerHost host) throws ReflectiveOperationException {
    Class<?> activityType = Class.forName(UI + "GrantPermissionsActivity", false, loader);
    Class<?> handlerType = Class.forName(UI + "handheld.GrantPermissionsViewHandlerImpl", false, loader);
    Binding binding = Binding.resolve(host, handlerType, activityType);
    Field activityField = binding.activity();
    Method createView = binding.createView();

    Method from = LayoutInflater.class.getMethod("from", Context.class);
    module.hook(from).setId("native-panels:permission-inflater")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c -> {
          LayoutInflater original = (LayoutInflater)c.proceed();
          try { return inflation.select((Context)c.getArg(0), original); }
          catch (RuntimeException failure) {
            warnOnce("inflater", "Permission inflater kept original context", failure);
            return original;
          }
        });
    // LayoutInflater.from is small enough to have been inlined into this caller.
    if (!module.deoptimize(createView))
      module.log(Log.WARN, "OOSNativePanels", "Permission view deoptimisation unavailable", null);
    module.hook(createView).setId("native-panels:permission-view")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c -> {
          Activity activity = (Activity)activityField.get(c.getThisObject());
          if (!activityType.isInstance(activity)
              || !PermissionControllerHost.systemApp(activity.getApplicationInfo())) return c.proceed();
          if (!PermissionDialogSettings.readEnabled(module, activity)) return c.proceed();
          Context presentation;
          try { presentation = resources.create(activity); }
          catch (RuntimeException | java.io.IOException failure) {
            warnOnce("resources", "Permission UI kept original resources", failure);
            reportLater(activity, "Grant UI: original\n" + failure);
            return c.proceed();
          }
          // The handler runs exactly once and binds all listeners and permission decisions.
          Object view = inflation.run(activity, presentation, c::proceed);
          boolean applied = view instanceof View root && root.getResources() == presentation.getResources();
          String background = null;
          if (applied) {
            try { background = PermissionDialogColors.apply((View)view); }
            catch (RuntimeException failure) {
              // A cosmetic failure must not rerun the handler or interrupt its permission request.
              warnOnce("background", "Permission prompt kept its original background", failure);
            }
          }
          String fallback = host == PermissionControllerHost.ANDROID
              ? "original (no matching inflation)" : "original (inflater not reached)";
          reportLater(activity, "Package: " + activity.getPackageName()
              + (host == PermissionControllerHost.ANDROID
                  ? "\nGrant handler: " + activityField.getName() + "/" + createView.getName() : "")
              + "\nGrant UI: " + (applied ? "native APK resources" : fallback)
              + "\nPrompt background: " + (background != null ? background : "unchanged"));
          return view;
        });
  }

  private void reportLater(Activity activity, String text) {
    // An optional diagnostic write must never block the permission UI on a cold app provider.
    Context app = activity.getApplicationContext();
    java.util.concurrent.ForkJoinPool.commonPool().execute(() -> diagnostics.report(app, text));
  }

  private void warnOnce(String part, String message, Throwable failure) {
    if (warnings.add(part)) module.log(Log.WARN, "OOSNativePanels", message, failure);
  }
}
