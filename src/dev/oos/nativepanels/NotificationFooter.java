package dev.oos.nativepanels;

import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Pick SystemUI's existing footer binding instead of starting OPlus's floating button collector. */
final class NotificationFooter {
  private volatile String state = "unavailable";
  private final NotificationFooterColors colors = new NotificationFooterColors();
  private final NotificationFooterSpacing spacing = new NotificationFooterSpacing();

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    String pkg = "com.android.systemui.statusbar.notification.";
    Class<?> footer = runtime.type(pkg + "footer.ui.view.FooterView");
    Class<?> extension = runtime.type("com.oplus.systemui.notification.container.OplusNotificationFooterViewExImpl");
    Method hide = extension.getDeclaredMethod("hideFooterView", footer);
    if (hide.getReturnType() != boolean.class) return;
    Field history = footer.getField("mHistoryButton");
    Field clear = footer.getField("mClearAllButton");
    Field settings = footer.getField("mSettingsButton");
    Field controller = Reflect.field(extension, "clearAllController");
    Method dismiss = controller.getType().getMethod("setShowDismiss", boolean.class);
    Field separate = Reflect.field(controller.getType(), "separateNotificationAndQSState");
    Method mode = separate.getType().getMethod("getEnableSeparateNotificationAndQS");
    Method value = mode.getReturnType().getMethod("getValue");
    runtime.type(pkg + "footer.ui.viewbinder.FooterViewBinder").getMethod("bindWhileAttached",
        footer, runtime.type(pkg + "footer.ui.viewmodel.FooterViewModel"),
        View.OnClickListener.class, runtime.type(pkg + "NotificationActivityStarter"));
    runtime.module.hook(hide).setId("native-panels:notification-footer")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          View view = (View)chain.getArg(0);
          try {
            Object controls = controller.get(chain.getThisObject());
            Object split = value.invoke(mode.invoke(separate.get(controls)));
            int status = runtime.combinedQs.status;
            // A shade created during boot can bind before the QS fragment factory runs.
            boolean selected = status == R.string.combined_selected
                || (status == R.string.combined_waiting && Boolean.FALSE.equals(split)
                    && SystemUiStartupSettings.read(runtime.module, view.getContext(), CombinedQsSettings.QUERY).enabled());
            Object clearButton = clear.get(view);
            if (useNative(selected, split, history.get(view), clearButton, settings.get(view))) {
              // A previous binding may still have left the floating button visible.
              dismiss.invoke(controls, false);
              spacing.bind(view, (View)clearButton);
              colors.bind(view);
              state = "native";
              return false;
            }
            state = "oos";
          } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            state = e.getClass().getSimpleName();
          }
          spacing.reset();
          colors.bind(null);
          return chain.proceed();
        });
    try {
      Method caller = runtime.type(pkg + "stack.ui.viewbinder.NotificationListViewBinder$bindFooter$2")
          .getDeclaredMethod("invokeSuspend", Object.class);
      runtime.module.deoptimize(caller);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // A renumbered coroutine must not suppress the footer or its colour hooks.
    }
    state = "waiting";
    try { colors.install(runtime, footer, history, clear, settings); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Palette integration is optional. Keep the native actions available.
    }
  }

  static boolean useNative(boolean selected, Object separate, Object history, Object clear, Object settings) {
    return selected && Boolean.FALSE.equals(separate) && history instanceof View
        && clear instanceof View && settings instanceof View;
  }

  Object notificationHook() { return colors.notificationHook(); }
  String state() { return state; }
  String report() { return state + " colours=" + colors.status() + spacing.status(); }
}
