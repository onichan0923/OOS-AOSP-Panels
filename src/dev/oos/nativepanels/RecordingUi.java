package dev.oos.nativepanels;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** Presentation only. SystemUI owns the recording, clock, chip model and composable. */
final class RecordingUi {
  private static final String CHIPS = "com.android.systemui.statusbar.chips.ui.";
  private static final String LIVE = "com.oplus.systemui.statusbar.seeding.";
  private final PanelRuntime runtime;
  private WeakReference<View> bar = new WeakReference<>(null);
  private Class<?> active, countdown;
  private Method content, seconds, icon, chip;
  private View host;
  private Object current;
  private final Runnable detach = this::remove;
  private volatile String status = "unavailable";
  private volatile int oldIcon, savedIcon, replaced;
  private volatile int carried, merged;

  RecordingUi(PanelRuntime runtime) { this.runtime = runtime; }

  void resolveIcons(Context context) {
    var res = context.getResources();
    oldIcon = res.getIdentifier("ic_screenrecord", "drawable", Protocol.TARGET);
    savedIcon = res.getIdentifier("vd_screenrecord", "drawable", Protocol.TARGET);
  }

  static boolean saved(String channel, String group, String pkg, int id, int source, int replacement) {
    return "screen_record".equals(channel) && "screen_record_saved".equals(group)
        && Protocol.TARGET.equals(pkg) && source != 0 && id == source && replacement != 0;
  }

  void installSavedIcon() throws ReflectiveOperationException {
    // The ROM's 14dp ic_screenrecord is themed as a control. Use SystemUI's
    // white static recording vector for the notification mask. Leave the
    // BigPictureStyle thumbnail, group, actions and pending intents intact.
    Field small = Reflect.field(Notification.class, "mSmallIcon");
    Method notify = NotificationManager.class.getMethod("notify", String.class, int.class, Notification.class);
    runtime.module.hook(notify).setId("native-panels:record-saved-icon")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Notification n = (Notification)c.getArg(2);
          Icon src = n == null ? null : n.getSmallIcon();
          if (src == null || src.getType() != Icon.TYPE_RESOURCE || !saved(n.getChannelId(), n.getGroup(),
              src.getResPackage(), src.getResId(), oldIcon, savedIcon)) return c.proceed();
          Notification copy = n.clone();
          small.set(copy, Icon.createWithResource(Protocol.TARGET, savedIcon));
          copy.icon = savedIcon;
          replaced++;
          return c.proceed(new Object[]{c.getArg(0), c.getArg(1), copy});
        });
  }

  void attach(View view) {
    if (bar.get() != view) bar = new WeakReference<>(view);
  }

  static boolean sameRecording(String recordingKey, String recorder, String shareKey, String sharing,
      boolean hasStop) {
    return hasStop && "ScreenRecord".equals(recordingKey) && "ShareToApp".equals(shareKey)
        && Protocol.TARGET.equals(recorder) && Protocol.TARGET.equals(sharing);
  }

  void installAlerts() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    Class<?> running = runtime.type(model.getName() + "$Active");
    Class<?> timer = runtime.type(model.getName() + "$Content$Timer");
    Method key = running.getMethod("getKey"), body = running.getMethod("getContent");
    Method card = running.getMethod("getChipCardModel");
    Method setCard = running.getMethod("setChipCardModel", card.getReturnType());
    Method copy = running.getDeclaredMethod("copy$default", running, body.getReturnType());
    // ScreenRecordChipViewModel.chipWithConsistentTimer copies Active with
    // the previous chronometer. OOS stores its title and stop callback outside
    // the Kotlin data class constructor, so that copy loses both.
    runtime.module.hook(copy).setId("native-panels:record-chip-timer")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          Object before = c.getArg(0);
          if (timer.isInstance(c.getArg(1)) && "ScreenRecord".equals(key.invoke(before))
              && timer.isInstance(body.invoke(before)) && card.invoke(result) == null) {
            Object controls = card.invoke(before);
            if (controls != null) {
              setCard.invoke(result, controls);
              carried++;
            }
          }
          return result;
        });
    runtime.module.deoptimize(runtime.type(CHIPS + "screenrecord.ui.viewmodel."
        + "ScreenRecordChipViewModel$special$$inlined$map$2$2")
        .getDeclaredMethod("emit", Object.class, runtime.type("kotlin.coroutines.Continuation")));

    Class<?> alert = runtime.type(LIVE + "LiveAlertChipModel");
    Class<?> record = runtime.type(alert.getName() + "$ScreenRecordChipModel");
    Class<?> share = runtime.type(alert.getName() + "$ShareToAppChipModel");
    Method value = alert.getMethod("getModel"), type = alert.getMethod("getChipType");
    Method replace = share.getMethod("copy", type.getReturnType(), model);
    var inactive = runtime.type(model.getName() + "$Inactive").getConstructor(int.class);
    Method owner = card.getReturnType().getMethod("getPackageName");
    Method stop = card.getReturnType().getMethod("getStopIntent");
    Method callback = card.getReturnType().getMethod("getPositivePair");
    Method managing = running.getMethod("getManagingPackageName");
    Method combined = runtime.type(LIVE + "OplusLiveAlertViewModel$internalChips$1")
        .getDeclaredMethod("invokeSuspend", Object.class);
    runtime.module.hook(combined).setId("native-panels:record-live-alert")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          if (!(result instanceof List<?> items) || items.size() < 2
              || !record.isInstance(items.get(0)) || !share.isInstance(items.get(1))) return result;
          Object recording = value.invoke(items.get(0)), sharing = value.invoke(items.get(1));
          if (!running.isInstance(recording) || !running.isInstance(sharing)
              || !timer.isInstance(body.invoke(recording))) return result;
          Object controls = card.invoke(recording);
          if (controls == null || !sameRecording((String)key.invoke(recording), (String)owner.invoke(controls),
              (String)key.invoke(sharing), (String)managing.invoke(sharing),
              stop.invoke(controls) != null && callback.invoke(controls) != null)) return result;
          // OOS requires an Inactive entry to withdraw a previously sent Live Alert.
          // Leave the projection state, system privacy indicators and cast entry alone.
          var output = new ArrayList<Object>(items);
          output.set(1, replace.invoke(items.get(1), type.invoke(items.get(1)), inactive.newInstance(1)));
          merged++;
          return output;
        });
  }

  void installCountdown() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    active = runtime.type(model.getName() + "$Active");
    countdown = runtime.type(model.getName() + "$Content$Countdown");
    content = active.getMethod("getContent");
    icon = active.getMethod("getIcon");
    seconds = countdown.getMethod("getSecondsUntilStarted");
    chip = runtime.type(CHIPS + "compose.OngoingActivityChipKt").getMethod("OngoingActivityChip",
        active, runtime.type("com.android.systemui.statusbar.notification.icon.ui.viewbinder."
            + "NotificationIconContainerViewBinder$IconViewStore"),
        runtime.type("androidx.compose.ui.Modifier"), runtime.type("androidx.compose.runtime.Composer"),
        int.class, int.class);
    // OOS passes the real Countdown through this adapter, but only converts
    // Timer content to a Live Alert. Observe the untouched model before conversion.
    var ctor = runtime.type(LIVE + "LiveAlertChipModel$ScreenRecordChipModel").getDeclaredConstructor(
        runtime.type(LIVE + "OplusLiveAlertViewModel$OplusChipType"), model);
    runtime.module.hook(ctor).setId("native-panels:record-chip")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          Object value = c.getArg(1);
          runtime.main.post(() -> update(value));
          return result;
        });
    status = "ready";
  }

  private void update(Object value) {
    try {
      Object body = active.isInstance(value) ? content.invoke(value) : null;
      // Countdown is the only iconless, noninteractive recording chip. All
      // other states stay on the OEM path, including cancel and recording.
      if (!countdown.isInstance(body) || (Long)seconds.invoke(body) <= 0 || icon.invoke(value) != null
          || runtime.locked()) { remove(); return; }
      View root = bar.get();
      if (root == null || !root.isAttachedToWindow()) { remove(); return; }
      int id = root.getResources().getIdentifier("ongoing_activity_chip_primary", "id", Protocol.TARGET);
      View slot = id == 0 ? null : root.findViewById(id);
      if (slot == null || !(slot.getParent() instanceof LinearLayout row)
          || !HomeStatusBattery.hasOwners(runtime, row)) { remove(); status = "no slot"; return; }
      if (host != null && host.getParent() != row) remove();
      if (host != null && current == value) return;
      current = value;
      Class<?> viewType = runtime.type("androidx.compose.ui.platform.ComposeView");
      if (host == null) host = (View)viewType.getConstructor(Context.class).newInstance(row.getContext());
      Class<?> two = runtime.type("kotlin.jvm.functions.Function2");
      Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
      Object modifier = runtime.type("androidx.compose.ui.Modifier").getField("Companion").get(null);
      Object render = Proxy.newProxyInstance(runtime.loader, new Class<?>[]{two}, (p, method, args) ->
          switch (method.getName()) {
            case "invoke" -> {
              // IconViewStore is only read for notification icons, never a countdown.
              chip.invoke(null, value, null, modifier, args[0], 0, 0);
              yield unit;
            }
            case "equals" -> p == args[0];
            case "hashCode" -> System.identityHashCode(p);
            case "toString" -> "SystemUI recording countdown";
            default -> throw new UnsupportedOperationException(method.getName());
          });
      viewType.getMethod("setContent", two).invoke(host, render);
      if (host.getParent() == null) {
        var params = new LinearLayout.LayoutParams(-2, -2);
        params.gravity = Gravity.CENTER_VERTICAL;
        row.addView(host, row.indexOfChild(slot), params);
      }
      status = "native";
      // Cleanup only if the adapter disappears without sending a terminal state.
      runtime.main.removeCallbacks(detach);
      runtime.main.postDelayed(detach, 4500);
    } catch (ReflectiveOperationException | RuntimeException unsupported) {
      remove();
      status = unsupported.getClass().getSimpleName();
    }
  }

  private void remove() {
    runtime.main.removeCallbacks(detach);
    if (host != null && host.getParent() instanceof ViewGroup parent) parent.removeView(host);
    host = null;
    current = null;
  }

  String report() { return "Recording: countdown=" + status + " savedIcons=" + replaced
      + " restoredControls=" + carried + " mergedAlerts=" + merged; }
}
