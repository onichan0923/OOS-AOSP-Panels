package dev.oos.nativepanels;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Redirect the OEM Bluetooth list's device gear while retaining its normal activity launch. */
final class WirelessBluetoothDetailsHook {
  private final ModuleEntry module;
  private final ClassLoader loader;

  WirelessBluetoothDetailsHook(ModuleEntry module, ClassLoader loader) {
    this.module = module;
    this.loader = loader;
  }

  void install() throws ReflectiveOperationException {
    // Keep the two known builds on their local helper; an unrecognised
    // build can still launch the same explicitly targeted settings intent.
    List<Method> launches;
    try {
      launches = launchMethods(Class.forName("com.oplus.wirelesssettings.utils.f", false, loader));
    } catch (ClassNotFoundException | SecurityException | LinkageError renamed) {
      launches = List.of();
    }
    if (launches.isEmpty()) {
      installActivityLaunch();
      return;
    }
    RuntimeException failure = null;
    int installed = 0;
    for (Method launch : launches) {
      try {
        installLaunch(launch);
        installed++;
      } catch (RuntimeException unsupported) {
        // A non-hookable overload must not stop discovery of the real gear helper.
        failure = unsupported;
        continue;
      }
      deoptimize(launch);
    }
    if (installed == 0) {
      try { installActivityLaunch(); }
      catch (ReflectiveOperationException | RuntimeException absent) {
        if (failure != null) absent.addSuppressed(failure);
        throw absent;
      }
      return;
    }
    // The shared click listener can also be renamed between builds.
    try {
      Class<?> gearListener = Class.forName("androidx.appcompat.app.e", false, loader);
      deoptimize(gearListener.getDeclaredMethod("onClick", View.class));
    } catch (ReflectiveOperationException | LinkageError ignored) { /* The launch hooks remain active. */ }
  }

  private void deoptimize(Method method) {
    try { module.deoptimize(method); }
    catch (RuntimeException ignored) { /* The hook itself remains valid. */ }
  }

  private void installActivityLaunch() throws NoSuchMethodException {
    // Installed only in Wireless Settings. Requests expecting a result must
    // keep their original target, result contract and options.
    Method start = Activity.class.getDeclaredMethod("startActivityForResult", Intent.class, int.class, Bundle.class);
    module.hook(start).setId("native-panels:wireless-bluetooth-details-activity")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if ((Integer)chain.getArg(1) >= 0 || !(chain.getThisObject() instanceof Activity owner)
              || !BluetoothDetailsIntents.WIRELESS.equals(owner.getPackageName())) return chain.proceed();
          return launch(chain, owner, 0);
        });
  }

  private void installLaunch(Method launch) {
    module.hook(launch).setId("native-panels:wireless-bluetooth-details-" + launch.getName())
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> launch(chain, (Context)chain.getArg(0), 1));
  }

  private Object launch(XposedInterface.Chain chain, Context context, int index) throws Throwable {
    Intent original = (Intent)chain.getArg(index);
    if (context == null || original == null || original.getComponent() == null
        || !BluetoothDetailsIntents.SUB_SETTINGS.equals(original.getComponent().getClassName()))
      return chain.proceed();
    Intent target = BluetoothDetailsIntents.fromWireless(context, original,
        () -> BluetoothDetailsSettings.readEnabled(module, context));
    if (target == original) return chain.proceed();
    Object[] args = chain.getArgs().toArray();
    args[index] = target;
    return chain.proceed(args);
  }

  static List<Method> launchMethods(Class<?> utility) {
    List<Method> matches = new ArrayList<>();
    for (Method method : utility.getDeclaredMethods()) {
      if (!Modifier.isStatic(method.getModifiers())) continue;
      Class<?>[] params = method.getParameterTypes();
      if (params.length == 2 && params[0] == Context.class && params[1] == Intent.class
          && (method.getReturnType() == boolean.class || method.getReturnType() == void.class)) {
        matches.add(method);
      }
    }
    return matches;
  }
}
