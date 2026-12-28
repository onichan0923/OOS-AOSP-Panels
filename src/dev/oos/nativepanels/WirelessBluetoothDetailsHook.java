package dev.oos.nativepanels;

import android.content.Context;
import android.content.Intent;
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
    // R8 renames the static (Context, Intent) launch helper across Wireless Settings
    // builds (e.g. V in 17.5.17, Q in 17.5.18). Hook all matching helpers on utils.f
    // and guard strictly on BluetoothDetailsIntents.isWirelessDetails(original).
    Class<?> utility = Class.forName("com.oplus.wirelesssettings.utils.f", false, loader);
    List<Method> launches = launchMethods(utility);
    if (launches.isEmpty()) throw new NoSuchMethodException("No static (Context, Intent) helper on " + utility.getName());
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
    if (installed == 0 && failure != null) throw failure;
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

  private void installLaunch(Method launch) {
    module.hook(launch).setId("native-panels:wireless-bluetooth-details-" + launch.getName())
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Intent original = (Intent)chain.getArg(1);
          if (!BluetoothDetailsIntents.isWirelessDetails(original)) return chain.proceed();
          Context context = (Context)chain.getArg(0);
          if (context == null) return chain.proceed();
          Intent target = BluetoothDetailsIntents.fromWireless(context, original,
              BluetoothDetailsSettings.readEnabled(module, context));
          return target == original ? chain.proceed() : chain.proceed(new Object[]{context, target});
        });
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
